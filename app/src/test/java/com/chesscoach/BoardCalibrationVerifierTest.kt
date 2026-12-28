package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardCalibrationVerifierTest {
    private fun draft() = BoardLayoutCalibration(
        calibrationId = "draft-001",
        gameBuild = "jcc-cn-s19-build-001",
        frameAspectRatio = 1280f / 576f,
        detectionToleranceX = 0.03f,
        detectionToleranceY = 0.04f,
        boardAnchors = listOf(
            BoardLayoutCalibration.BoardAnchor(
                NormalizedPoint(0.25f, 0.40f), NormalizedPoint(0.25f, 0.61f)
            ),
            BoardLayoutCalibration.BoardAnchor(
                NormalizedPoint(0.50f, 0.40f), NormalizedPoint(0.50f, 0.61f)
            )
        ),
        benchAnchors = listOf(
            BoardLayoutCalibration.BenchAnchor(NormalizedPoint(0.75f, 0.82f), 4)
        ),
        verifiedOnDevice = false
    )

    private fun sample(id: String, centers: List<NormalizedPoint> = listOf(
        NormalizedPoint(0.251f, 0.401f),
        NormalizedPoint(0.501f, 0.402f),
        NormalizedPoint(0.751f, 0.821f)
    )) = BoardCalibrationVerifier.FrameSample(
        frameId = id,
        frameFingerprint = id.hashCode().toUInt().toString(16).padStart(64, '0'),
        width = 1280,
        height = 576,
        gameBuild = "jcc-cn-s19-build-001",
        detectedCenters = centers
    )

    @Test fun verifiesOnlyAfterThreeDistinctFramesReproduceAllAnchors() {
        val result = BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), sample("f2"), sample("f3"))
        )
        assertTrue(result.accepted)
        assertTrue(result.verifiedProfile!!.verifiedOnDevice)
        assertEquals("verified", result.reason)
    }

    @Test fun rejectsInsufficientFramesAndDuplicateFrameIds() {
        assertFalse(BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), sample("f2"))
        ).accepted)
        val duplicate = BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), sample("f1"), sample("f3"))
        )
        assertFalse(duplicate.accepted)
        assertEquals("duplicate_frame_id", duplicate.reason)
    }

    @Test fun rejectsDifferentFrameIdsWithIdenticalImageContent() {
        val repeatedContent = sample("f2").copy(frameFingerprint = sample("f1").frameFingerprint)
        val result = BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), repeatedContent, sample("f3"))
        )
        assertFalse(result.accepted)
        assertEquals("duplicate_frame_content", result.reason)
    }

    @Test fun rejectsBuildAspectAndUnstableAnchorMismatch() {
        val wrongBuild = sample("f2").copy(gameBuild = "other")
        assertFalse(BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), wrongBuild, sample("f3"))
        ).accepted)
        val wrongAspect = sample("f2").copy(width = 1000, height = 1000)
        assertFalse(BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), wrongAspect, sample("f3"))
        ).accepted)
        val missingAnchor = sample("f2").copy(
            detectedCenters = listOf(NormalizedPoint(0.25f, 0.40f))
        )
        val result = BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), missingAnchor, sample("f3"))
        )
        assertFalse(result.accepted)
        assertNull(result.verifiedProfile)
    }

    @Test fun rejectsMalformedDraftProfileBeforePromotion() {
        val malformed = draft().copy(frameAspectRatio = Float.NaN)
        val result = BoardCalibrationVerifier.verify(
            malformed, listOf(sample("f1"), sample("f2"), sample("f3"))
        )
        assertFalse(result.accepted)
        assertEquals("invalid_draft_profile", result.reason)
    }

    @Test fun refusesToReverifyAlreadyTrustedProfile() {
        val result = BoardCalibrationVerifier.verify(
            draft().copy(verifiedOnDevice = true),
            listOf(sample("f1"), sample("f2"), sample("f3"))
        )
        assertFalse(result.accepted)
        assertEquals("draft_already_marked_verified", result.reason)
    }
}
