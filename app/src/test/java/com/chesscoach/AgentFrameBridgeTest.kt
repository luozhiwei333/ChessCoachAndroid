package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class AgentFrameBridgeTest {
    private fun fullCalibration(verified: Boolean = true) = BoardLayoutCalibration(
        calibrationId = "device-layout-v1",
        gameBuild = "jcc-cn-s19-test-build",
        frameAspectRatio = 1280f / 576f,
        detectionToleranceX = 0.035f,
        detectionToleranceY = 0.035f,
        boardAnchors = (0 until 28).map { index ->
            val x = 0.08f + (index % 7) * 0.12f
            val y = 0.30f + (index / 7) * 0.075f
            BoardLayoutCalibration.BoardAnchor(
                NormalizedPoint(x, y),
                NormalizedPoint(x, y + 0.20f)
            )
        },
        benchAnchors = (0 until 9).map { index ->
            BoardLayoutCalibration.BenchAnchor(
                NormalizedPoint(0.10f + index * 0.10f, 0.84f), index
            )
        },
        verifiedOnDevice = verified
    )

    @Test fun observationKeepsOriginalScreenCaptureTimestamp() {
        val capturedAt = 1_700_000_000_000L
        fun <T> observed(value: T) = ObservedValue(value, 0.99f, ObservationSource.OCR, capturedAt)
        val hud = HudObservation(
            stage = observed("2-1"), gold = observed(20), health = observed(100),
            level = observed(3), experience = observed(0),
            isLikelyGameScreen = true, recognizedLineCount = 5
        )
        val observation = HudAgentObservationAdapter.convert(
            hud = hud, width = 1280, height = 576,
            frameId = "capture-frame", capturedAtEpochMs = capturedAt
        )
        assertEquals(capturedAt, observation.frame.capturedAtEpochMs)
        assertEquals("capture-frame", observation.frame.frameId)
        assertTrue(observation.gold?.frameId == "capture-frame")
    }

    @Test fun verifiedShopEvidenceCanConfirmGameScreenWithoutHudStageText() {
        val points = listOf(0.22f, 0.36f, 0.50f, 0.64f, 0.78f).map {
            NormalizedPoint(it, 0.38f)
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
            normalizedCenterY = 0.38f, verticalBand = "top",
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
            isLikelyGameScreen = false, recognizedLineCount = 5
        )
        val observation = HudAgentObservationAdapter.convert(
            unknownHud, 1280, 576, "shop-frame", 1_700_000_000_000L,
            shopEvidence = evidence, expectedCalibrationId = "shop-test",
            expectedGameBuild = "1.15.36"
        )
        assertEquals(com.chesscoach.automation.agent.GameScreenState.IN_GAME, observation.screenState)
        assertEquals(5, observation.shop.size)

        for ((frame, id, build) in listOf(
            Triple("later-frame", "shop-test", "1.15.36"),
            Triple("shop-frame", "wrong-profile", "1.15.36"),
            Triple("shop-frame", "shop-test", "other-build"),
            Triple("shop-frame", null, "1.15.36")
        )) {
            val rejected = HudAgentObservationAdapter.convert(
                unknownHud, 1280, 576, frame, 1_700_000_000_000L,
                shopEvidence = evidence, expectedCalibrationId = id, expectedGameBuild = build
            )
            assertTrue(rejected.shop.isEmpty())
            assertEquals(com.chesscoach.automation.agent.GameScreenState.UNKNOWN, rejected.screenState)
        }
    }

    @Test fun calibratedBoardEvidenceIsBoundToExactFrameAndBuild() {
        val calibration = fullCalibration()
        val geometry = BoardUnitVision.UnitCandidate(
            0.06f, 0.29f, 0.10f, 0.31f, null,
            BoardUnitVision.Area.UNKNOWN, 0.82f
        )
        val candidate = ChampionPortraitMatcher.Candidate("unit-a", "测试弈子", null, 0.97f)
        val recognition = BoardVisionAnalyzer.UnitRecognition(
            geometry, ChampionPortraitMatcher.Result(listOf(candidate), true, null), emptyList()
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
            isLikelyGameScreen = true, recognizedLineCount = 5
        )
        val observation = HudAgentObservationAdapter.convert(
            hud, 1280, 576, "board-frame", 1_700_000_000_000L,
            boardEvidence = evidence, expectedBoardCalibrationId = "device-layout-v1",
            expectedGameBuild = "jcc-cn-s19-test-build"
        )
        assertEquals(1, observation.board.size)
        assertEquals("unit-a", observation.board.single().championId?.value)
        assertEquals("board-frame", observation.board.single().championId?.frameId)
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
        assertNull(FrameBoardEvidence.fromAnalysis(
            "board-frame", 1280, 576, "jcc-cn-s19-test-build",
            fullCalibration(false), emptyList()
        ))
    }
}
