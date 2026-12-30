package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardCalibrationVerifierTest {
    private fun draft(): BoardLayoutCalibration {
        val board = (0 until 28).map { index ->
            val x = 0.12f + (index % 7) * 0.11f
            val y = 0.35f + (index / 7) * 0.07f
            BoardLayoutCalibration.BoardAnchor(
                NormalizedPoint(x + 0.005f, y + 0.005f),
                NormalizedPoint(x, y)
            )
        }
        val bench = (0 until 9).map { index ->
            val x = 0.10f + index * 0.10f
            BoardLayoutCalibration.BenchAnchor(
                NormalizedPoint(x + 0.005f, 0.835f), index
            )
        }
        return BoardLayoutCalibration(
            calibrationId = "draft-001",
            gameBuild = "jcc-cn-s19-build-001",
            frameAspectRatio = 1280f / 576f,
            detectionToleranceX = 0.03f,
            detectionToleranceY = 0.04f,
            boardAnchors = board,
            benchAnchors = bench,
            verifiedOnDevice = false
        )
    }

    private fun sample(
        id: String,
        centers: List<NormalizedPoint> = (draft().boardAnchors.map { it.detectionCenter } +
            draft().benchAnchors.map { it.detectionCenter }).map {
                NormalizedPoint(it.x + 0.001f, it.y + 0.001f)
            }
    ) = BoardCalibrationVerifier.FrameSample(
        frameId = id,
        frameFingerprint = id.hashCode().toUInt().toString(16).padStart(64, '0'),
        width = 1280,
        height = 576,
        gameBuild = "jcc-cn-s19-build-001",
        detectedCenters = centers
    )

    @Test fun verifiesOnlyAfterThreeDistinctFramesReproduceAll37Anchors() {
        val result = BoardCalibrationVerifier.verify(
            draft(), listOf(sample("f1"), sample("f2"), sample("f3"))
        )
        assertTrue(result.accepted)
        assertTrue(result.verifiedProfile!!.verifiedOnDevice)
        assertEquals("verified", result.reason)
    }

    @Test fun rejectsPartialBoardOrBenchCalibration() {
        val profile = draft()
        assertEquals("invalid_draft_profile", BoardCalibrationVerifier.verify(
            profile.copy(boardAnchors = profile.boardAnchors.dropLast(1)),
            listOf(sample("f1"), sample("f2"), sample("f3"))
        ).reason)
        assertEquals("invalid_draft_profile", BoardCalibrationVerifier.verify(
            profile.copy(benchAnchors = profile.benchAnchors.dropLast(1)),
            listOf(sample("f1"), sample("f2"), sample("f3"))
        ).reason)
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
            detectedCenters = sample("f2").detectedCenters.dropLast(1)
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

    @Test fun rejectsOutOfRangeBoardAndDetectionAnchors() {
        val profile = draft()
        val badBoardTarget = profile.copy(
            boardAnchors = profile.boardAnchors.mapIndexed { index, anchor ->
                if (index == 0) anchor.copy(boardPosition = NormalizedPoint(1.2f, 0.5f))
                else anchor
            }
        )
        assertEquals("invalid_anchor_geometry", BoardCalibrationVerifier.verify(
            badBoardTarget, listOf(sample("f1"), sample("f2"), sample("f3"))
        ).reason)
        val badDetection = profile.copy(
            benchAnchors = profile.benchAnchors.mapIndexed { index, anchor ->
                if (index == 0) anchor.copy(detectionCenter = NormalizedPoint(-0.1f, 0.8f))
                else anchor
            }
        )
        assertEquals("invalid_anchor_geometry", BoardCalibrationVerifier.verify(
            badDetection, listOf(sample("f1"), sample("f2"), sample("f3"))
        ).reason)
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
