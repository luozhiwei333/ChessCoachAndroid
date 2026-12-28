package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
}
