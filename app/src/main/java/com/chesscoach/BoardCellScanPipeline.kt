package com.chesscoach

import kotlin.math.abs

/** Pure fail-closed composition of pixel classification and 37-cell coverage. */
object BoardCellScanPipeline {
    data class Result(
        val accepted: Boolean,
        val reason: String,
        val cells: List<BoardCellScanResult>,
        val coverage: BoardScanCoverageVerifier.Result
    )

    fun scan(
        frameId: String,
        width: Int,
        height: Int,
        gameBuild: String,
        argb: IntArray,
        geometry: BoardGridGeometryCalibration?,
        emptyProfile: BoardCellEmptyAppearanceProfile?,
        positiveEvidence: List<BoardCellPositiveEvidence> = emptyList(),
        occlusionEvidence: List<BoardCellOcclusionEvidence> = emptyList(),
        minimumConfidence: Float = 0.90f,
        minimumPositiveConfidence: Float = 0.65f
    ): Result {
        val trustedGeometry = geometry?.takeIf { it.isValidFor(width, height, gameBuild) }
        val profile = emptyProfile?.takeIf { candidate ->
            candidate.isValid() && trustedGeometry != null &&
                candidate.calibrationId == trustedGeometry.calibrationId &&
                candidate.gameBuild == trustedGeometry.gameBuild &&
                candidate.matchesGeometry(trustedGeometry) &&
                abs(candidate.frameAspectRatio - trustedGeometry.frameAspectRatio) <= 0.001f &&
                abs(width.toFloat() / height - candidate.frameAspectRatio) <= 0.025f
        }
        val rejection = when {
            trustedGeometry == null -> "missing_or_untrusted_geometry"
            profile == null && emptyProfile == null -> "missing_or_untrusted_empty_profile"
            profile == null -> "empty_profile_geometry_mismatch"
            else -> null
        }
        val classification = if (rejection == null) {
            BoardCellPixelClassifier.classify(
                frameId, width, height, gameBuild, argb, profile,
                positiveEvidence, occlusionEvidence, minimumConfidence, minimumPositiveConfidence
            )
        } else BoardCellPixelClassifier.Result(emptyList(), false, rejection)

        // If geometry is trusted, failed classification yields 37 UNKNOWN cells;
        // if geometry is not trusted, no cell index is considered addressable.
        val assembled = BoardFrameScanAssembler.assemble(
            frameId, width, height, gameBuild, trustedGeometry,
            classification.assessments, minimumConfidence, minimumPositiveConfidence
        )
        val accepted = classification.accepted && assembled.coverage.complete
        val reason = when {
            !classification.accepted -> classification.reason
            !assembled.coverage.complete -> assembled.coverage.reason
            else -> "complete_same_frame_scan"
        }
        return Result(accepted, reason, assembled.cells, assembled.coverage)
    }
}
