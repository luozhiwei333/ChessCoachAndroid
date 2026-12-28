package com.chesscoach

import java.util.Locale

/**
 * Diagnostic-only extraction of numeric OCR tokens and their normalized boxes.
 * It deliberately does not assign tokens to gold/health/level/XP: that requires
 * calibrated HUD regions or icon association from real device frames.
 */
object HudNumericDiagnostics {
    private val numberPattern = Regex("\\d{1,3}(?:[.,]\\d+)?")

    fun summarize(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int, maxEntries: Int = 32): List<String> {
        if (imageWidth <= 0 || imageHeight <= 0 || maxEntries <= 0) return emptyList()
        return lines.asSequence()
            .filter { it.confidence >= 0.35f && numberPattern.containsMatchIn(it.text) }
            .take(maxEntries)
            .map { line ->
                val left = line.left.toFloat() / imageWidth
                val top = line.top.toFloat() / imageHeight
                val right = line.right.toFloat() / imageWidth
                val bottom = line.bottom.toFloat() / imageHeight
                val tokens = numberPattern.findAll(line.text).joinToString(",") { it.value }
                "nums=" + tokens + " box=" + String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", left, top, right, bottom) +
                    " conf=" + String.format(Locale.US, "%.2f", line.confidence) + " text=" + line.text.take(72)
            }.toList()
    }
}
