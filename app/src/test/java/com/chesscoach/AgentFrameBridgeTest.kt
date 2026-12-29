package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class AgentFrameBridgeTest {
    @Test fun observationKeepsOriginalScreenCaptureTimestamp() {
        val capturedAt = 1_700_000_000_000L
        fun <T> observed(value: T) = ObservedValue(value, 0.99f, ObservationSource.OCR, capturedAt)
        val hud = HudObservation(
            stage = observed("2-1"),
            gold = observed(20),
            health = observed(100),
            level = observed(3),
            experience = observed(0),
            isLikelyGameScreen = true,
            recognizedLineCount = 5
        )

        val observation = HudAgentObservationAdapter.convert(
            hud = hud,
            width = 1280,
            height = 576,
            frameId = "capture-frame",
            capturedAtEpochMs = capturedAt
        )

        assertEquals(capturedAt, observation.frame.capturedAtEpochMs)
        assertEquals("capture-frame", observation.frame.frameId)
        assertTrue(observation.gold?.frameId == "capture-frame")
    }

    @Test fun verifiedShopEvidenceCanConfirmGameScreenWithoutHudStageText() {
        val points = listOf(0.22f, 0.36f, 0.50f, 0.64f, 0.78f).map {
            com.chesscoach.automation.agent.NormalizedPoint(it, 0.38f)
        }
        val calibration = ShopRegionCalibrationFactory.fromTapPoints(
            points, "1.15.36", 1280, 576, "shop-test"
        )!!
        val row = ShopChampionDiagnostics.RowHypothesis(
            candidates = points.mapIndexed { index, point ->
                ShopChampionDiagnostics.Candidate(
                    "unit_$index", "测试弈子", 2, point.x, point.y, 0.96f, "测试弈子"
                )
            },
            normalizedCenterY = 0.38f,
            verticalBand = "top",
            spacingCoefficientOfVariation = 0f
        )
        val validation = calibration.validate(row, "shop-frame", 1280, 576, "1.15.36")
        val evidence = FrameShopEvidence.fromValidation("shop-frame", calibration, validation)
        assertTrue(evidence != null)
        val unknownHud = HudObservation(
            stage = ObservedValue(null, 0f, ObservationSource.OCR, 1_700_000_000_000L),
            gold = ObservedValue(null, 0f, ObservationSource.OCR, 1_700_000_000_000L),
            health = ObservedValue(null, 0f, ObservationSource.OCR, 1_700_000_000_000L),
            level = ObservedValue(null, 0f, ObservationSource.OCR, 1_700_000_000_000L),
            experience = ObservedValue(null, 0f, ObservationSource.OCR, 1_700_000_000_000L),
            isLikelyGameScreen = false,
            recognizedLineCount = 5
        )
        val observation = HudAgentObservationAdapter.convert(
            unknownHud, 1280, 576, "shop-frame", 1_700_000_000_000L,
            shopEvidence = evidence,
            expectedCalibrationId = "shop-test",
            expectedGameBuild = "1.15.36"
        )
        assertEquals(com.chesscoach.automation.agent.GameScreenState.IN_GAME, observation.screenState)
        assertEquals(5, observation.shop.size)
    }

    @Test fun calibratedBoardEvidenceIsBoundToExactFrameAndBuild() {
        val calibration = BoardLayoutCalibration(
            calibrationId = "device-layout-v1",
            gameBuild = "jcc-cn-s19-test-build",
            frameAspectRatio = 1280f / 576f,
            detectionToleranceX = 0.06f,
            detectionToleranceY = 0.05f,
            boardAnchors = listOf(
                BoardLayoutCalibration.BoardAnchor(
                    com.chesscoach.automation.agent.NormalizedPoint(0.30f, 0.42f),
                    com.chesscoach.automation.agent.NormalizedPoint(0.30f, 0.62f)
                )
            ),
            benchAnchors = emptyList(),
            verifiedOnDevice = true
        )
        val geometry = BoardUnitVision.UnitCandidate(
            0.28f, 0.41f, 0.32f, 0.43f, null,
            BoardUnitVision.Area.UNKNOWN, 0.82f
        )
        val candidate = ChampionPortraitMatcher.Candidate("unit-a", "测试弈子", null, 0.97f)
        val recognition = BoardVisionAnalyzer.UnitRecognition(
            geometry,
            ChampionPortraitMatcher.Result(listOf(candidate), true, null),
            emptyList()
        )
        val evidence = FrameBoardEvidence.fromAnalysis(
            "board-frame", 1280, 576, "jcc-cn-s19-test-build", calibration, listOf(recognition)
        )
        assertTrue(evidence != null)

        val observed = ObservedValue("2-1", 0.99f, ObservationSource.OCR, 1_700_000_000_000L)
        val hud = HudObservation(
            stage = observed,
            gold = ObservedValue(20, 0.99f, ObservationSource.OCR, 1_700_000_000_000L),
            health = ObservedValue(100, 0.99f, ObservationSource.OCR, 1_700_000_000_000L),
            level = ObservedValue(3, 0.99f, ObservationSource.OCR, 1_700_000_000_000L),
            experience = ObservedValue(0, 0.99f, ObservationSource.OCR, 1_700_000_000_000L),
            isLikelyGameScreen = true,
            recognizedLineCount = 5
        )
        val observation = HudAgentObservationAdapter.convert(
            hud, 1280, 576, "board-frame", 1_700_000_000_000L,
            boardEvidence = evidence, expectedBoardCalibrationId = "device-layout-v1",
            expectedGameBuild = "jcc-cn-s19-test-build"
        )
        assertEquals(1, observation.board.size)
        assertEquals("unit-a", observation.board.single().championId?.value)
        assertEquals("board-frame", observation.board.single().championId?.frameId)
        // Partial unit detections are useful context, never proof of full board+bench coverage.
        assertFalse(observation.boardEvidenceComplete)

        val staleFrame = HudAgentObservationAdapter.convert(
            hud, 1280, 576, "different-frame", 1_700_000_000_000L,
            boardEvidence = evidence, expectedBoardCalibrationId = "device-layout-v1",
            expectedGameBuild = "jcc-cn-s19-test-build"
        )
        assertTrue(staleFrame.board.isEmpty())
        val wrongBuild = HudAgentObservationAdapter.convert(
            hud, 1280, 576, "board-frame", 1_700_000_000_000L,
            boardEvidence = evidence, expectedBoardCalibrationId = "device-layout-v1",
            expectedGameBuild = "other-build"
        )
        assertTrue(wrongBuild.board.isEmpty())
    }

    @Test fun refusesBoardEvidenceWithoutDeviceVerifiedCalibration() {
        val calibration = BoardLayoutCalibration(
            calibrationId = "synthetic-only",
            gameBuild = "jcc-cn-s19-test-build",
            frameAspectRatio = 1280f / 576f,
            detectionToleranceX = 0.06f,
            detectionToleranceY = 0.05f,
            boardAnchors = listOf(
                BoardLayoutCalibration.BoardAnchor(
                    com.chesscoach.automation.agent.NormalizedPoint(0.30f, 0.42f),
                    com.chesscoach.automation.agent.NormalizedPoint(0.30f, 0.62f)
                )
            ),
            benchAnchors = emptyList(),
            verifiedOnDevice = false
        )
        assertNull(FrameBoardEvidence.fromAnalysis(
            "board-frame", 1280, 576, "jcc-cn-s19-test-build", calibration, emptyList()
        ))
    }
}
