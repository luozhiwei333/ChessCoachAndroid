package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import kotlin.math.abs

/**
 * Maps a detected health-bar center to a board/bench cell through a separately
 * calibrated vertical ground-point offset. Health-bar centers are NOT cell
 * centers. No mapping is returned when the candidate is ambiguous or outside
 * the calibrated tolerance.
 *
 * This is a pure mapping primitive; it does not detect bars, infer occupancy,
 * or make a calibration trustworthy. Profiles must be independently verified
 * on the target device/build before use.
 */
data class UnitGroundPointProfile(
    val calibrationId: String,
    val gameBuild: String,
    val frameAspectRatio: Float,
    val boardOffsetY: Float,
    val benchOffsetY: Float,
    val toleranceX: Float,
    val toleranceY: Float,
    val verifiedOnDevice: Boolean
) {
    fun isValidFor(width: Int, height: Int, actualGameBuild: String): Boolean =
        verifiedOnDevice && calibrationId.isNotBlank() && gameBuild.isNotBlank() &&
            actualGameBuild.isNotBlank() && gameBuild == actualGameBuild &&
            width > 0 && height > 0 && frameAspectRatio.isFinite() &&
            frameAspectRatio > 1f &&
            abs(width.toFloat() / height - frameAspectRatio) <= 0.025f &&
            boardOffsetY.isFinite() && boardOffsetY in 0f..0.35f &&
            benchOffsetY.isFinite() && benchOffsetY in 0f..0.20f &&
            toleranceX.isFinite() && toleranceX in 0.001f..0.04f &&
            toleranceY.isFinite() && toleranceY in 0.001f..0.04f
}

object UnitGroundPointMapper {
    const val MIN_CANDIDATE_CONFIDENCE = 0.65f

    enum class Region { BOARD, BENCH }

    data class Candidate(
        val healthBarCenter: NormalizedPoint,
        val confidence: Float
    )

    data class Match(
        val region: Region,
        val index: Int,
        val groundPoint: NormalizedPoint,
        val confidence: Float,
        val normalizedDistance: Float
    )

    data class Result(val match: Match?, val reason: String)

    fun map(
        candidate: Candidate,
        width: Int,
        height: Int,
        actualGameBuild: String,
        profile: UnitGroundPointProfile?,
        geometry: BoardGridGeometryCalibration?
    ): Result {
        fun reject(reason: String) = Result(null, reason)
        if (profile == null || geometry == null) return reject("missing_calibration")
        if (!profile.isValidFor(width, height, actualGameBuild) ||
            !geometry.isValidFor(width, height, actualGameBuild) ||
            profile.calibrationId != geometry.calibrationId
        ) return reject("calibration_not_valid_for_frame")
        val p = candidate.healthBarCenter
        if (!p.x.isFinite() || !p.y.isFinite() || p.x !in 0f..1f || p.y !in 0f..1f ||
            !candidate.confidence.isFinite() || candidate.confidence !in 0f..1f
        ) return reject("invalid_candidate")
        if (candidate.confidence < MIN_CANDIDATE_CONFIDENCE) return reject("low_candidate_confidence")

        data class Option(val region: Region, val index: Int, val point: NormalizedPoint, val score: Float)
        val options = ArrayList<Option>()
        fun collect(region: Region, centers: List<NormalizedPoint>, offsetY: Float) {
            val groundY = p.y + offsetY
            // A lower-screen bar can be outside the board's projected ground
            // coordinate while still valid for the bench. Never construct an
            // invalid NormalizedPoint, clamp it, or suppress the other region.
            if (groundY !in 0f..1f) return
            val ground = NormalizedPoint(p.x, groundY)
            centers.forEachIndexed { index, center ->
                val dx = abs(ground.x - center.x)
                val dy = abs(ground.y - center.y)
                if (dx <= profile.toleranceX && dy <= profile.toleranceY) {
                    val score = dx / profile.toleranceX + dy / profile.toleranceY
                    options.add(Option(region, index, ground, score))
                }
            }
        }
        collect(Region.BOARD, geometry.boardCellCenters, profile.boardOffsetY)
        collect(Region.BENCH, geometry.benchSlotCenters, profile.benchOffsetY)
        if (options.isEmpty()) return reject("no_cell_within_ground_point_tolerance")
        val sorted = options.sortedBy { it.score }
        if (sorted.size > 1 && sorted[1].score - sorted[0].score < 0.20f) {
            return reject("ambiguous_ground_point_match")
        }
        val best = sorted.first()
        return Result(
            Match(best.region, best.index, best.point, candidate.confidence, best.score),
            "matched"
        )
    }
}
