package com.chesscoach

/** Monotonic-clock freshness policy for captured calibration frames. */
object CaptureFrameFreshness {
    fun isFresh(capturedAtElapsedMs: Long, nowElapsedMs: Long, maxAgeMs: Long): Boolean {
        if (capturedAtElapsedMs <= 0L || nowElapsedMs < 0L || maxAgeMs <= 0L) return false
        val age = nowElapsedMs - capturedAtElapsedMs
        return age in 0L..maxAgeMs
    }
}
