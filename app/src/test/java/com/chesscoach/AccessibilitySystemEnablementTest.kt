package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityConnectionStateTest {
    @Test fun disconnectedAndSystemDisabledAreDifferentStates() {
        assertEquals("system_disabled", accessibilityConnectionStatus(false, false))
        assertEquals("enabled_but_disconnected", accessibilityConnectionStatus(true, false))
        assertEquals("connected", accessibilityConnectionStatus(true, true))
    }
}
