package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import kotlin.math.abs

/**
 * Promotes a draft layout profile only after repeated, independent on-device
 * observations reproduce every configured board/bench anchor.
 *
 * This verifier does not create coordinates or infer the grid. The calibration
 * UI must first collect the user's anchor selections; this class only checks
 * that the selected geometry is stable across fresh frames from one game build.
 */
object BoardCalibrationVerifier {
    data class FrameSample(
        val frameId: String,
        val frameFingerprint: String,
        val width: Int,
        val height: Int,
        val gameBuild: String,
        val detectedCenters: List<NormalizedPoint>
    )

    data class VerificationResult(
        val verifiedProfile: BoardLayoutCalibration?,
        val reason: String
    ) {
        val accepted: Boolean get() = verifiedProfile != null
    }

    fun verify(
        draft: BoardLayoutCalibration,
        samples: List<FrameSample>,
        minimumFrames: Int = 3
    ): VerificationResult {
        fun reject(reason: String) = VerificationResult(null, reason)
        if (draft.verifiedOnDevice) return reject("draft_already_marked_verified")
        if (minimumFrames !in 3..10 || samples.size < minimumFrames) {
            return reject("insufficient_independent_frames")
        }
        if (draft.calibrationId.isBlank() || draft.gameBuild.isBlank() ||
            !draft.frameAspectRatio.isFinite() || draft.frameAspectRatio <= 1f ||
            draft.boardAnchors.size != 28 || draft.benchAnchors.size != 9 ||
            draft.benchAnchors.map { it.benchIndex }.toSet() != (0..8).toSet()
        ) return reject("invalid_draft_profile")
        val anchors = draft.boardAnchors.map { it.detectionCenter } +
            draft.benchAnchors.map { it.detectionCenter }
        val targetPoints = draft.boardAnchors.map { it.boardPosition }
        fun validPoint(point: NormalizedPoint) =
            point.x.isFinite() && point.y.isFinite() &&
                point.x in 0f..1f && point.y in 0f..1f
        if (anchors.any { !validPoint(it) } || targetPoints.any { !validPoint(it) }) {
            return reject("invalid_anchor_geometry")
        }
        if (anchors.distinct().size != anchors.size ||
            draft.boardAnchors.map { it.boardPosition }.distinct().size != 28
        ) return reject("duplicate_draft_anchor")
        if (samples.any {
                it.frameId.isBlank() || !it.frameFingerprint.matches(Regex("^[a-fA-F0-9]{64}$")) ||
                    it.width <= 0 || it.height <= 0 ||
                    it.gameBuild != draft.gameBuild ||
                    abs(it.width.toFloat() / it.height - draft.frameAspectRatio) > 0.025f ||
                    it.detectedCenters.size != anchors.size
            }) return reject("frame_metadata_or_anchor_count_mismatch")
        if (samples.map { it.frameId }.distinct().size != samples.size) {
            return reject("duplicate_frame_id")
        }
        if (samples.map { it.frameFingerprint }.distinct().size != samples.size) {
            return reject("duplicate_frame_content")
        }

        val toleranceX = draft.detectionToleranceX
        val toleranceY = draft.detectionToleranceY
        if (!toleranceX.isFinite() || !toleranceY.isFinite() ||
            toleranceX !in 0.001f..0.12f || toleranceY !in 0.001f..0.12f
        ) return reject("invalid_detection_tolerance")

        for (sample in samples) {
            val unmatched = sample.detectedCenters.toMutableList()
            for (anchor in anchors) {
                val matchIndex = unmatched.indices
                    .filter { index ->
                        val point = unmatched[index]
                        point.x.isFinite() && point.y.isFinite() &&
                            abs(point.x - anchor.x) <= toleranceX &&
                            abs(point.y - anchor.y) <= toleranceY
                    }
                    .minByOrNull { index ->
                        val point = unmatched[index]
                        abs(point.x - anchor.x) / toleranceX +
                            abs(point.y - anchor.y) / toleranceY
                    } ?: return reject("anchor_not_stable_across_frames")
                unmatched.removeAt(matchIndex)
            }
            if (unmatched.isNotEmpty()) return reject("ambiguous_anchor_assignment")
        }
        return VerificationResult(draft.copy(verifiedOnDevice = true), "verified")
    }
}
