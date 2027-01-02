package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import java.util.Collections
import kotlin.math.abs

/**
 * Static, screen-space geometry for the 28 board hexes and 9 bench slots.
 *
 * These points are visual cell/slot centers, not unit health-bar detections and
 * not occupancy labels. The grid verifier observes the visible placement lattice;
 * the per-frame scanner separately classifies every cell.
 */
class BoardGridGeometryCalibration(
    val calibrationId: String,
    val gameBuild: String,
    val frameAspectRatio: Float,
    val detectionToleranceX: Float,
    val detectionToleranceY: Float,
    boardCellCenters: List<NormalizedPoint>,
    benchSlotCenters: List<NormalizedPoint>,
    val verifiedOnDevice: Boolean
) {
    // Calibration coordinates are trust-bearing state. Freeze defensive copies so
    // callers cannot mutate a verified geometry after validation or persistence.
    val boardCellCenters: List<NormalizedPoint> = Collections.unmodifiableList(boardCellCenters.toList())
    val benchSlotCenters: List<NormalizedPoint> = Collections.unmodifiableList(benchSlotCenters.toList())

    fun copy(
        calibrationId: String = this.calibrationId,
        gameBuild: String = this.gameBuild,
        frameAspectRatio: Float = this.frameAspectRatio,
        detectionToleranceX: Float = this.detectionToleranceX,
        detectionToleranceY: Float = this.detectionToleranceY,
        boardCellCenters: List<NormalizedPoint> = this.boardCellCenters,
        benchSlotCenters: List<NormalizedPoint> = this.benchSlotCenters,
        verifiedOnDevice: Boolean = this.verifiedOnDevice
    ) = BoardGridGeometryCalibration(
        calibrationId, gameBuild, frameAspectRatio, detectionToleranceX, detectionToleranceY,
        boardCellCenters, benchSlotCenters, verifiedOnDevice
    )
    // Preserve the value semantics and destructuring API of the former data class.
    operator fun component1() = calibrationId
    operator fun component2() = gameBuild
    operator fun component3() = frameAspectRatio
    operator fun component4() = detectionToleranceX
    operator fun component5() = detectionToleranceY
    operator fun component6() = boardCellCenters
    operator fun component7() = benchSlotCenters
    operator fun component8() = verifiedOnDevice

    override fun equals(other: Any?): Boolean =
        this === other || (other is BoardGridGeometryCalibration &&
            calibrationId == other.calibrationId && gameBuild == other.gameBuild &&
            frameAspectRatio == other.frameAspectRatio &&
            detectionToleranceX == other.detectionToleranceX &&
            detectionToleranceY == other.detectionToleranceY &&
            boardCellCenters == other.boardCellCenters &&
            benchSlotCenters == other.benchSlotCenters &&
            verifiedOnDevice == other.verifiedOnDevice)

    override fun hashCode(): Int {
        var result = calibrationId.hashCode()
        result = 31 * result + gameBuild.hashCode()
        result = 31 * result + frameAspectRatio.hashCode()
        result = 31 * result + detectionToleranceX.hashCode()
        result = 31 * result + detectionToleranceY.hashCode()
        result = 31 * result + boardCellCenters.hashCode()
        result = 31 * result + benchSlotCenters.hashCode()
        result = 31 * result + verifiedOnDevice.hashCode()
        return result
    }

    override fun toString(): String =
        "BoardGridGeometryCalibration(calibrationId=$calibrationId, gameBuild=$gameBuild, " +
            "frameAspectRatio=$frameAspectRatio, detectionToleranceX=$detectionToleranceX, " +
            "detectionToleranceY=$detectionToleranceY, boardCellCenters=$boardCellCenters, " +
            "benchSlotCenters=$benchSlotCenters, verifiedOnDevice=$verifiedOnDevice)"

    fun isValidFor(width: Int, height: Int, actualGameBuild: String): Boolean {
        if (!verifiedOnDevice || calibrationId.isBlank() || gameBuild.isBlank() ||
            actualGameBuild.isBlank() || gameBuild != actualGameBuild ||
            width <= 0 || height <= 0 || !frameAspectRatio.isFinite() ||
            frameAspectRatio <= 1f ||
            abs(width.toFloat() / height - frameAspectRatio) > 0.025f ||
            !detectionToleranceX.isFinite() || !detectionToleranceY.isFinite() ||
            detectionToleranceX !in 0.001f..0.12f ||
            detectionToleranceY !in 0.001f..0.12f ||
            boardCellCenters.size != 28 || benchSlotCenters.size != 9
        ) return false

        fun valid(point: NormalizedPoint) =
            point.x.isFinite() && point.y.isFinite() &&
                point.x in 0f..1f && point.y in 0f..1f
        val all = boardCellCenters + benchSlotCenters
        return all.all(::valid) && all.distinct().size == 37
    }
}

/**
 * Verifies static geometry landmarks across independent frames where the
 * placement overlay exposes the 7×4 hex lattice. It does not require any cell
 * to contain a unit. Occupancy belongs to BoardScanCoverageVerifier.
 */
object BoardGridGeometryVerifier {
    data class FrameSample(
        val frameId: String,
        val frameFingerprint: String,
        val capturedAtElapsedRealtimeMs: Long,
        val width: Int,
        val height: Int,
        val gameBuild: String,
        val gridOverlayVisible: Boolean,
        val detectedBoardCellCenters: List<NormalizedPoint>,
        val detectedBenchSlotCenters: List<NormalizedPoint>
    )

    data class VerificationResult(
        val verifiedCalibration: BoardGridGeometryCalibration?,
        val reason: String
    ) {
        val accepted: Boolean get() = verifiedCalibration != null
    }

    fun verify(
        draft: BoardGridGeometryCalibration,
        samples: List<FrameSample>,
        minimumFrames: Int = 3,
        minimumStableDurationMs: Long = 1_200L
    ): VerificationResult {
        fun reject(reason: String) = VerificationResult(null, reason)
        if (draft.verifiedOnDevice) return reject("draft_already_verified")
        if (minimumFrames !in 3..10 || samples.size < minimumFrames) {
            return reject("insufficient_independent_frames")
        }
        if (minimumStableDurationMs !in 500L..10_000L) {
            return reject("invalid_stability_duration")
        }
        if (draft.calibrationId.isBlank() || draft.gameBuild.isBlank() ||
            !draft.frameAspectRatio.isFinite() || draft.frameAspectRatio <= 1f ||
            draft.boardCellCenters.size != 28 || draft.benchSlotCenters.size != 9
        ) return reject("invalid_draft_geometry")

        val anchors = draft.boardCellCenters + draft.benchSlotCenters
        fun valid(point: NormalizedPoint) =
            point.x.isFinite() && point.y.isFinite() &&
                point.x in 0f..1f && point.y in 0f..1f
        if (!anchors.all(::valid) || anchors.distinct().size != 37) {
            return reject("invalid_or_duplicate_geometry")
        }
        if (!draft.detectionToleranceX.isFinite() || !draft.detectionToleranceY.isFinite() ||
            draft.detectionToleranceX !in 0.001f..0.12f ||
            draft.detectionToleranceY !in 0.001f..0.12f
        ) return reject("invalid_detection_tolerance")

        if (samples.any { sample ->
                sample.frameId.isBlank() ||
                    !sample.frameFingerprint.matches(Regex("^[a-fA-F0-9]{64}$")) ||
                    sample.width <= 0 || sample.height <= 0 ||
                    sample.gameBuild != draft.gameBuild ||
                    abs(sample.width.toFloat() / sample.height - draft.frameAspectRatio) > 0.025f ||
                    !sample.gridOverlayVisible ||
                    sample.detectedBoardCellCenters.size != 28 ||
                    sample.detectedBenchSlotCenters.size != 9
            }) return reject("frame_metadata_or_geometry_mismatch")
        if (samples.any { it.capturedAtElapsedRealtimeMs <= 0L }) {
            return reject("invalid_frame_timestamp")
        }
        if (samples.map { it.frameId }.distinct().size != samples.size) {
            return reject("duplicate_frame_id")
        }
        // Identical pixels are valid across independently acquired static frames.
        // Independent frame identity and monotonic capture timestamps are checked above.
        if (samples.zipWithNext().any { (first, next) ->
                next.capturedAtElapsedRealtimeMs <= first.capturedAtElapsedRealtimeMs
            }) return reject("non_monotonic_frame_timestamps")
        if (samples.last().capturedAtElapsedRealtimeMs -
            samples.first().capturedAtElapsedRealtimeMs < minimumStableDurationMs
        ) return reject("insufficient_frame_time_span")

        for (sample in samples) {
            val detected = sample.detectedBoardCellCenters + sample.detectedBenchSlotCenters
            if (!detected.all(::valid) || detected.distinct().size != 37) {
                return reject("invalid_detected_geometry")
            }
            // Preserve the semantic index of each cell/bench slot. Set-wise matching
            // would allow two cells to be swapped while still passing calibration.
            for (index in anchors.indices) {
                val anchor = anchors[index]
                val point = detected[index]
                if (abs(point.x - anchor.x) > draft.detectionToleranceX ||
                    abs(point.y - anchor.y) > draft.detectionToleranceY
                ) return reject("geometry_not_stable_across_frames")
                // Tolerance rectangles may overlap. Merely matching the
                // indexed anchor's rectangle can accept a swapped neighbor.
                // Require the declared anchor to be uniquely closest among
                // all eligible board/bench anchors using normalized distance.
                fun score(other: NormalizedPoint): Float =
                    abs(point.x - other.x) / draft.detectionToleranceX +
                        abs(point.y - other.y) / draft.detectionToleranceY
                val intended = score(anchor)
                if (anchors.indices.any { otherIndex ->
                        if (otherIndex == index) false else {
                            val other = anchors[otherIndex]
                            abs(point.x - other.x) <= draft.detectionToleranceX &&
                                abs(point.y - other.y) <= draft.detectionToleranceY &&
                                score(other) <= intended + 0.000001f
                        }
                    }) return reject("ambiguous_or_misindexed_geometry")
            }
        }
        return VerificationResult(draft.copy(verifiedOnDevice = true), "verified_geometry")
    }
}
