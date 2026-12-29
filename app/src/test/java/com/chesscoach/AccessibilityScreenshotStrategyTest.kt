package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityScreenshotStrategyTest {
    @Test fun unsupportedBeforeAndroid11() {
        assertEquals(AccessibilityScreenshotPath.UNSUPPORTED, AccessibilityScreenshotStrategy.choose(29, true))
    }
    @Test fun android11To13UsesDisplayCapture() {
        assertEquals(AccessibilityScreenshotPath.DISPLAY, AccessibilityScreenshotStrategy.choose(30, true))
        assertEquals(AccessibilityScreenshotPath.DISPLAY, AccessibilityScreenshotStrategy.choose(33, false))
    }
    @Test fun android14PrefersTargetWindowAndFallsBackToDisplay() {
        assertEquals(AccessibilityScreenshotPath.TARGET_WINDOW, AccessibilityScreenshotStrategy.choose(34, true))
        assertEquals(AccessibilityScreenshotPath.DISPLAY, AccessibilityScreenshotStrategy.choose(34, false))
    }
}
