package com.chesscoach

import java.util.Locale

/** Diagnostic-only numeric OCR extraction. It never assigns numbers to HUD fields. */
object HudNumericDiagnostics {
    private val numberPattern = Regex("\\d{1,3}(?:[.,]\\d+)?")

    fun summarize(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int, maxEntries: Int = 64): List<String> {
        if (imageWidth <= 0 || imageHeight <= 0 || maxEntries <= 0) return emptyList()
        return lines.asSequence()
            .filter { it.confidence >= 0.35f && numberPattern.containsMatchIn(it.text) }
            .sortedWith(compareBy<OcrLine> { it.top }.thenBy { it.left })
            .take(maxEntries)
            .map { line ->
                val left = line.left.toFloat() / imageWidth
                val top = line.top.toFloat() / imageHeight
                val right = line.right.toFloat() / imageWidth
                val bottom = line.bottom.toFloat() / imageHeight
                val centerX = (line.left + line.right) / 2f / imageWidth
                val centerY = (line.top + line.bottom) / 2f / imageHeight
                val xRegion = when {
                    centerX < 0.333f -> "left"
                    centerX < 0.667f -> "center"
                    else -> "right"
                }
                val yRegion = when {
                    centerY < 0.20f -> "top"
                    centerY < 0.65f -> "middle"
                    else -> "bottom"
                }
                val tokens = numberPattern.findAll(line.text).joinToString(",") { it.value }
                "nums=" + tokens +
                    " region=" + yRegion + "-" + xRegion +
                    " box=" + String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", left, top, right, bottom) +
                    " center=" + String.format(Locale.US, "%.3f,%.3f", centerX, centerY) +
                    " conf=" + String.format(Locale.US, "%.2f", line.confidence) +
                    " text=" + line.text.take(72)
            }.toList()
    }
}
