package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import kotlin.math.abs

/** A manually labeled health-bar-to-cell correspondence from one real capture frame. */
data class UnitGroundPointCalibrationSample(
    val frameId: String,
    val frameFingerprint: String,
    val capturedAtElapsedRealtimeMs: Long,
    val width: Int,
    val height: Int,
    val gameBuild: String,
    val region: UnitGroundPointMapper.Region,
    val cellIndex: Int,
    val healthBarCenter: NormalizedPoint
)

data class UnitGroundPointCalibrationDraft(
    val calibrationId: String,
    val gameBuild: String,
    val frameAspectRatio: Float,
    val samples: List<UnitGroundPointCalibrationSample>
)

object UnitGroundPointCalibrationVerifier {
    data class Result(val profile: UnitGroundPointProfile?, val reason: String) {
        val accepted: Boolean get() = profile != null
    }

    fun verify(
        draft: UnitGroundPointCalibrationDraft,
        geometry: BoardGridGeometryCalibration?,
        minimumStableDurationMs: Long = 1_200L,
        minimumBoardSamples: Int = 3,
        minimumBenchSamples: Int = 2
    ): Result {
        fun reject(reason: String) = Result(null, reason)
        if (minimumStableDurationMs !in 500L..10_000L ||
            minimumBoardSamples !in 2..20 || minimumBenchSamples !in 2..20
        ) return reject("invalid_verification_threshold")
        if (draft.calibrationId.isBlank() || draft.gameBuild.isBlank() ||
            !draft.frameAspectRatio.isFinite() || draft.frameAspectRatio <= 1f
        ) return reject("invalid_draft_metadata")
        val samples = draft.samples
        if (samples.size !in 5..60) return reject("invalid_sample_count")
        val first = samples.first()
        if (samples.any { sample ->
                sample.frameId.isBlank() ||
                    !sample.frameFingerprint.matches(Regex("^[a-fA-F0-9]{64}$")) ||
                    sample.capturedAtElapsedRealtimeMs <= 0L ||
                    sample.width <= 0 || sample.height <= 0 ||
                    sample.gameBuild != draft.gameBuild ||
                    abs(sample.width.toFloat() / sample.height - draft.frameAspectRatio) > 0.025f ||
                    sample.width != first.width || sample.height != first.height ||
                    !sample.healthBarCenter.x.isFinite() || !sample.healthBarCenter.y.isFinite() ||
                    sample.healthBarCenter.x !in 0f..1f || sample.healthBarCenter.y !in 0f..1f ||
                    when (sample.region) {
                        UnitGroundPointMapper.Region.BOARD -> sample.cellIndex !in 0 until 28
                        UnitGroundPointMapper.Region.BENCH -> sample.cellIndex !in 0 until 9
                    }
            }) return reject("sample_metadata_or_position_invalid")
        if (draft.frameAspectRatio != first.width.toFloat() / first.height) {
            return reject("draft_aspect_ratio_mismatch")
        }
        if (samples.map { it.frameId to it.region to it.cellIndex }.distinct().size != samples.size) {
            return reject("duplicate_frame_cell_label")
        }
        val frames = samples.groupBy { it.frameId }.values.map { group ->
            val timestamps = group.map { it.capturedAtElapsedRealtimeMs }.distinct()
            if (timestamps.size != 1) return reject("inconsistent_frame_timestamp")
            group.first().frameId to timestamps.single()
        }.sortedBy { it.second }
        if (frames.size < 3) return reject("insufficient_independent_frames")
        if (frames.zipWithNext().any { (a, b) -> b.second <= a.second }) {
            return reject("non_monotonic_frame_timestamps")
        }
        if (frames.last().second - frames.first().second < minimumStableDurationMs) {
            return reject("insufficient_frame_time_span")
        }
        val trustedGeometry = geometry?.takeIf {
            it.isValidFor(first.width, first.height, draft.gameBuild) &&
                it.calibrationId == draft.calibrationId
        } ?: return reject("geometry_not_trusted_for_frame")
        val samplesByFrame = samples.groupBy { it.frameId }
        // Every independent frame must contribute both board and bench correspondences.
        // Otherwise a nominally multi-frame draft could derive one offset from a single
        // frame while unrelated labels merely satisfy the temporal-span requirement.
        if (samplesByFrame.values.any { frameSamples ->
                frameSamples.none { it.region == UnitGroundPointMapper.Region.BOARD } ||
                    frameSamples.none { it.region == UnitGroundPointMapper.Region.BENCH }
            }
        ) return reject("incomplete_region_coverage_per_frame")
        val board = samples.filter { it.region == UnitGroundPointMapper.Region.BOARD }
        val bench = samples.filter { it.region == UnitGroundPointMapper.Region.BENCH }
        if (board.size < minimumBoardSamples || bench.size < minimumBenchSamples) {
            return reject("insufficient_board_or_bench_labels")
        }

        fun median(values: List<Float>): Float {
            val sorted = values.sorted()
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 0) {
                (sorted[middle - 1] + sorted[middle]) / 2f
            } else sorted[middle]
        }
        val boardOffsets = board.map {
            trustedGeometry.boardCellCenters[it.cellIndex].y - it.healthBarCenter.y
        }
        val benchOffsets = bench.map {
            trustedGeometry.benchSlotCenters[it.cellIndex].y - it.healthBarCenter.y
        }
        val boardOffset = median(boardOffsets)
        val benchOffset = median(benchOffsets)
        if (!boardOffset.isFinite() || boardOffset !in 0f..0.35f) return reject("invalid_board_ground_offset")
        if (!benchOffset.isFinite() || benchOffset !in 0f..0.20f) return reject("invalid_bench_ground_offset")

        val xResiduals = samples.map { sample ->
            val center = if (sample.region == UnitGroundPointMapper.Region.BOARD) {
                trustedGeometry.boardCellCenters[sample.cellIndex]
            } else trustedGeometry.benchSlotCenters[sample.cellIndex]
            abs(center.x - sample.healthBarCenter.x)
        }
        val yResiduals = samples.map { sample ->
            val offset = if (sample.region == UnitGroundPointMapper.Region.BOARD) boardOffset else benchOffset
            val center = if (sample.region == UnitGroundPointMapper.Region.BOARD) {
                trustedGeometry.boardCellCenters[sample.cellIndex]
            } else trustedGeometry.benchSlotCenters[sample.cellIndex]
            abs(center.y - (sample.healthBarCenter.y + offset))
        }
        val toleranceX = maxOf(
            minOf(0.01f, trustedGeometry.detectionToleranceX),
            xResiduals.maxOrNull()!! + 0.005f
        )
        val toleranceY = maxOf(
            minOf(0.01f, trustedGeometry.detectionToleranceY),
            yResiduals.maxOrNull()!! + 0.005f
        )
        val maximumToleranceX = minOf(0.04f, trustedGeometry.detectionToleranceX)
        val maximumToleranceY = minOf(0.04f, trustedGeometry.detectionToleranceY)
        if (!toleranceX.isFinite() || !toleranceY.isFinite() ||
            toleranceX > maximumToleranceX || toleranceY > maximumToleranceY
        ) return reject("ground_point_residual_too_large")

        val profile = UnitGroundPointProfile(
            calibrationId = draft.calibrationId,
            gameBuild = draft.gameBuild,
            frameAspectRatio = draft.frameAspectRatio,
            boardOffsetY = boardOffset,
            benchOffsetY = benchOffset,
            toleranceX = toleranceX,
            toleranceY = toleranceY,
            verifiedOnDevice = true
        )
        return if (profile.isValidFor(first.width, first.height, draft.gameBuild)) {
            Result(profile, "verified_ground_point_offsets")
        } else reject("derived_profile_invalid")
    }
}
