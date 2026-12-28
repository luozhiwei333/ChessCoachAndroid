package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudObservationParserTest {
    @Test
    fun stageBadgeNearBottomOfLandscapeFrameIsAccepted() {
        val observation = HudObservationParser.parse(
            listOf(OcrLine("1-3", 460, 1020, 500, 1044, 0.97f)),
            imageWidth = 2560,
            imageHeight = 1152,
            nowMs = 100L
        )
        assertEquals("1-3", observation.stage.value)
        assertTrue(observation.isLikelyGameScreen)
    }

    @Test
    fun stageOutsideExpectedHorizontalBandIsRejected() {
        val observation = HudObservationParser.parse(
            listOf(OcrLine("1-3", 10, 1020, 30, 1044, 0.97f)),
            imageWidth = 2560,
            imageHeight = 1152,
            nowMs = 100L
        )
        assertEquals(null, observation.stage.value)
        assertFalse(observation.isLikelyGameScreen)
    }

    @Test
    fun labelledEconomyValuesAreAccepted() {
        val observation = HudObservationParser.parse(
            listOf(
                OcrLine("金币 42", 100, 900, 190, 930, 0.96f),
                OcrLine("血量：78", 200, 900, 290, 930, 0.96f),
                OcrLine("等级 7", 300, 900, 390, 930, 0.96f),
                OcrLine("经验 12", 400, 900, 490, 930, 0.96f),
                OcrLine("1-3", 1200, 1020, 1240, 1044, 0.97f)
            ),
            imageWidth = 2560,
            imageHeight = 1152,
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
                OcrLine("42", 100, 900, 130, 930, 0.99f),
                OcrLine("78", 200, 900, 230, 930, 0.99f),
                OcrLine("7", 300, 900, 320, 930, 0.99f),
                OcrLine("1-3", 1200, 1020, 1240, 1044, 0.97f)
            ),
            imageWidth = 2560,
            imageHeight = 1152,
            nowMs = 100L
        )
        assertEquals(null, observation.gold.value)
        assertEquals(null, observation.health.value)
        assertEquals(null, observation.level.value)
    }
}
