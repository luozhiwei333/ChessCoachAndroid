package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudObservationParserTest {
    @Test
    fun stageBadgeAtTopOfNativeLandscapeFrameIsAccepted() {
        // Matches the user's OCR log: 3-5 at x=459..494, y=1..24 in 1280x576.
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("3-5", 459, 1, 494, 24, 0.999f),
                OcrLine("商店", 500, 500, 550, 530, 0.96f)
            ),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals("3-5", observation.stage.value)
        assertTrue(observation.isLikelyGameScreen)
    }

    @Test
    fun stageBadgeAtTopOfDoubledFrameIsAccepted() {
        // Same normalized position after the 2x retry (2560x1152).
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("3-6", 961, 12, 1015, 49, 0.999f),
                OcrLine("刷新", 1000, 1000, 1080, 1060, 0.96f)
            ),
            imageWidth = 2560,
            imageHeight = 1152,
            nowMs = 100L
        )
        assertEquals("3-6", observation.stage.value)
        assertTrue(observation.isLikelyGameScreen)
    }

    @Test
    fun stageOutsideExpectedHorizontalBandIsRejected() {
        val observation = HudObservationParser.parse(
            listOf(OcrLine("1-3", 10, 1, 30, 24, 0.97f)),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(null, observation.stage.value)
        assertFalse(observation.isLikelyGameScreen)
    }

    @Test
    fun stageNearBottomIsRejectedAsItIsNotTheObservedHudLocation() {
        val observation = HudObservationParser.parse(
            listOf(OcrLine("1-3", 460, 520, 500, 544, 0.97f)),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(null, observation.stage.value)
    }

    @Test
    fun labelledEconomyValuesAreAccepted() {
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("金币 42", 100, 400, 190, 430, 0.96f),
                OcrLine("血量：78", 200, 400, 290, 430, 0.96f),
                OcrLine("等级 7", 300, 400, 390, 430, 0.96f),
                OcrLine("经验 12", 400, 400, 490, 430, 0.96f),
                OcrLine("1-3", 600, 1, 640, 24, 0.97f)
            ),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(42, observation.gold.value)
        assertEquals(78, observation.health.value)
        assertEquals(7, observation.level.value)
        assertEquals(12, observation.experience.value)
    }

    @Test
    fun arbitraryUnlabelledNumbersAreNotGuessedAsHudValues() {
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("42", 100, 400, 130, 430, 0.99f),
                OcrLine("78", 200, 400, 230, 430, 0.99f),
                OcrLine("7", 300, 400, 320, 430, 0.99f),
                OcrLine("1-3", 600, 1, 640, 24, 0.97f)
            ),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(null, observation.gold.value)
        assertEquals(null, observation.health.value)
        assertEquals(null, observation.level.value)
    }

    @Test
    fun stageBadgeAloneDoesNotConfirmAnInGameScreen() {
        val observation = HudObservationParser.parse(
            listOf(OcrLine("3-5", 459, 1, 494, 24, 0.99f)),
            imageWidth = 1280, imageHeight = 576, nowMs = 100L
        )
        assertEquals("3-5", observation.stage.value)
        assertFalse(observation.isLikelyGameScreen)
    }

    @Test
    fun stageConfidencePreservesOcrEngineConfidence() {
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("3-5", 459, 1, 494, 24, 0.87f),
                OcrLine("商店", 500, 500, 550, 530, 0.96f)
            ),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(0.87f, observation.stage.confidence, 0.0001f)
    }

    @Test
    fun nonFiniteStageConfidenceIsRejected() {
        val observation = HudObservationParser.parse(
            listOf(OcrLine("3-5", 459, 1, 494, 24, Float.NaN)),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(null, observation.stage.value)
    }

    @Test
    fun lowConfidenceStageIsRejected() {
        // ML Kit fallback is capped at 0.70 and must not pass the 0.85 gate.
        val observation = HudObservationParser.parse(
            listOf(OcrLine("3-5", 459, 1, 494, 24, 0.70f)),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(null, observation.stage.value)
    }

    @Test
    fun normalizedStagePositionWorksAtDifferentCaptureResolution() {
        // Same relative top-center badge location at a different capture size.
        val observation = HudObservationParser.parse(
            listOf(OcrLine("4-2", 940, 2, 990, 44, 0.99f)),
            imageWidth = 1920,
            imageHeight = 1080,
            nowMs = 100L
        )
        assertEquals("4-2", observation.stage.value)
    }

    @Test
    fun nonFiniteEconomyConfidenceIsRejected() {
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("金币 42", 100, 400, 190, 430, Float.NaN),
                OcrLine("血量 78", 200, 400, 290, 430, Float.POSITIVE_INFINITY),
                OcrLine("1-3", 600, 1, 640, 24, 0.97f)
            ),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(null, observation.gold.value)
        assertEquals(null, observation.health.value)
    }

    @Test
    fun lowConfidenceLabelledEconomyValueIsRejected() {
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("金币 42", 100, 400, 190, 430, 0.70f),
                OcrLine("1-3", 600, 1, 640, 24, 0.97f)
            ),
            imageWidth = 1280,
            imageHeight = 576,
            nowMs = 100L
        )
        assertEquals(null, observation.gold.value)
    }

}
