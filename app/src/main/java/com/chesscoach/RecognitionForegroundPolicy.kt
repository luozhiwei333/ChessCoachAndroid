package com.chesscoach

/**
 * Local OCR is user-opt-in through the floating recognition switch. Accessibility
 * foreground detection is an optional additional guard, not an OCR prerequisite.
 * Unknown/disconnected status permits local OCR only; publication remains fail-closed.
 */
internal object RecognitionForegroundPolicy {
    fun shouldRunLocalOcr(foregroundStatus: String): Boolean =
        foregroundStatus != "other_app_foreground"
}
