package com.chesscoach

import java.util.Locale

/**
 * Diagnostic-only extraction of numeric OCR tokens and their normalized boxes.
 * It deliberately does not assign tokens to gold/health/level/XP: that requires
 * calibrated HUD regions or icon association from real device frames.
 */
object HudNumericDiagnostics {
    private val numberPattern = Regex("\\d{1,3}(?:[.,]\\d+)?")

    fun summarize(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int, maxEntries: Int = 64): List<String> {
        if (imageWidth <= 0 || imageHeight <= 0 || maxEntries <= 0) return emptyList()
        return lines.asSequence()
            .filter { it.confidence >= 0.35f && numberPattern.containsMatchIn(it.text) }
            // OCR engines do not guarantee reading order. Sort geometrically so
            // top-HUD values are not lost when a frame contains many lower-screen labels.
            .sortedWith(compareBy<OcrLine> { it.top }.thenBy { it.left })
            .take(maxEntries)
            .map { line ->
                val left = line.left.toFloat() / imageWidth
                val top = line.top.toFloat() / imageHeight
                val right = line.right.toFloat() / imageWidth
                val bottom = line.bottom.toFloat() / imageHeight
                val centerX = (line.left + line.right) / 2f / imageWidth
                val centerY = (line.top + line.bottom) / 2f / imageHeight
                val tokens = numberPattern.findAll(line.text).joinToString(",") { it.value }
                "nums=" + tokens +
                    " box=" + String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", left, top, right, bottom) +
                    " center=" + String.format(Locale.US, "%.3f,%.3f", centerX, centerY) +
                    " conf=" + String.format(Locale.US, "%.2f", line.confidence) +
                    " text=" + line.text.take(72)
            }.toList()
    }
}
