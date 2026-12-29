package com.chesscoach

/** Chooses the safest supported screenshot path without requiring Android framework classes in tests. */
internal enum class AccessibilityScreenshotPath { UNSUPPORTED, DISPLAY, TARGET_WINDOW }

internal object AccessibilityScreenshotStrategy {
    fun choose(apiLevel: Int, targetGameWindowAvailable: Boolean): AccessibilityScreenshotPath = when {
        apiLevel < 30 -> AccessibilityScreenshotPath.UNSUPPORTED
        apiLevel >= 34 && targetGameWindowAvailable -> AccessibilityScreenshotPath.TARGET_WINDOW
        else -> AccessibilityScreenshotPath.DISPLAY
    }
}
