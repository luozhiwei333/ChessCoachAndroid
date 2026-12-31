package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint

/**
 * Converts only temporally confirmed, current-frame unit bars into cell evidence.
 * It does not infer identities, occupancy from pixel changes, or occlusion.
 */
internal object BoardUnitPositiveEvidenceAssembler {
    data class Result(
        val evidence: List<BoardCellPositiveEvidence>,
        val rejectedCandidates: Int,
        val ambiguousCellCollisions: Int,
        val reason: String
    )

    fun assemble(
        frameId: String,
        width: Int,
        height: Int,
        gameBuild: String,
        stableCandidates: List<BoardUnitTemporalTracker.StableCandidate>,
        profile: UnitGroundPointProfile?,
        geometry: BoardGridGeometryCalibration?,
        minimumSupportingFrames: Int = 2
    ): Result {
        fun empty(reason: String) = Result(emptyList(), stableCandidates.size, 0, reason)
        if (frameId.isBlank() || width <= 0 || height <= 0 || gameBuild.isBlank() ||
            minimumSupportingFrames !in 2..5
        ) return empty("invalid_frame_or_threshold")
        if (profile == null || geometry == null ||
            !profile.isValidFor(width, height, gameBuild) ||
            !geometry.isValidFor(width, height, gameBuild) ||
            profile.calibrationId != geometry.calibrationId
        ) return empty("missing_or_untrusted_ground_point_calibration")

        data class Mapped(
            val region: BoardScanRegion,
            val index: Int,
            val confidence: Float
        )
        val mapped = mutableListOf<Mapped>()
        var rejected = 0
        stableCandidates.forEach { stable ->
            if (stable.frameId != frameId || stable.gameBuild != gameBuild ||
                stable.supportingFrames < minimumSupportingFrames ||
                stable.windowSize < minimumSupportingFrames
            ) {
                rejected++
                return@forEach
            }
            val candidate = stable.candidate
            if (!candidate.left.isFinite() || !candidate.right.isFinite() ||
                !candidate.top.isFinite() || !candidate.bottom.isFinite() ||
                candidate.left !in 0f..1f || candidate.right !in 0f..1f ||
                candidate.top !in 0f..1f || candidate.bottom !in 0f..1f ||
                candidate.right <= candidate.left || candidate.bottom <= candidate.top
            ) {
                rejected++
                return@forEach
            }
            val center = NormalizedPoint(
                (candidate.left + candidate.right) / 2f,
                (candidate.top + candidate.bottom) / 2f
            )
            val result = UnitGroundPointMapper.map(
                UnitGroundPointMapper.Candidate(center, candidate.confidence),
                width, height, gameBuild, profile, geometry
            )
            val match = result.match
            if (match == null) {
                rejected++
            } else {
                mapped += Mapped(
                    if (match.region == UnitGroundPointMapper.Region.BOARD) BoardScanRegion.BOARD
                    else BoardScanRegion.BENCH,
                    match.index,
                    match.confidence
                )
            }
        }
        val grouped = mapped.groupBy { it.region to it.index }
        val collisions = grouped.values.count { it.size > 1 }
        val evidence = grouped.values.mapNotNull { matches ->
            matches.singleOrNull()?.let {
                BoardCellPositiveEvidence(it.region, it.index, frameId, profile.calibrationId, it.confidence)
            }
        }.sortedWith(compareBy<BoardCellPositiveEvidence> { it.region.ordinal }.thenBy { it.index })
        return Result(
            evidence = evidence,
            rejectedCandidates = rejected,
            ambiguousCellCollisions = collisions,
            reason = when {
                evidence.isEmpty() -> "no_unique_stable_unit_cell_matches"
                collisions > 0 -> "unique_matches_only_collisions_rejected"
                else -> "same_frame_stable_unit_matches"
            }
        )
    }
}
