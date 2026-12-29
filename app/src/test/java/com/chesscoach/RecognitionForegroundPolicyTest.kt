package com.chesscoach

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognitionForegroundPolicyTest {
    @Test
    fun connectedServiceRejectsKnownOtherForegroundApp() {
        assertFalse(RecognitionForegroundPolicy.shouldRunLocalOcr("other_app_foreground"))
    }

    @Test
    fun disconnectedAccessibilityDoesNotBlockUserStartedLocalOcr() {
        assertTrue(RecognitionForegroundPolicy.shouldRunLocalOcr("accessibility_service_disconnected"))
    }

    @Test
    fun unavailableForegroundWindowDoesNotBlockUserStartedLocalOcr() {
        assertTrue(RecognitionForegroundPolicy.shouldRunLocalOcr("foreground_window_unavailable"))
    }

    @Test
    fun verifiedTargetGameAllowsLocalOcr() {
        assertTrue(RecognitionForegroundPolicy.shouldRunLocalOcr("target_game_foreground"))
    }
}
