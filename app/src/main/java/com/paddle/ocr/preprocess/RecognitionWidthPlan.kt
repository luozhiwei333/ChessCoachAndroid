package com.paddle.ocr.preprocess

import kotlin.math.ceil

/** Shared by the real preprocessor and bounded equal-width grouping.
 * Grouping never changes the resized input of any crop. */
internal object RecognitionWidthPlan {
    const val HEIGHT = 48
    private const val MAX_WIDTH = 3200
    private const val MAX_BATCH = 4

    fun width(w: Int,h: Int): Int {
        require(w > 0 && h > 0)
        return ceil(HEIGHT * (w.toDouble()/h)).toInt().coerceIn(1,MAX_WIDTH)
    }

    fun groups(widths: List<Int>): List<List<Int>> {
        require(widths.size <= 8 && widths.all { it in 1..MAX_WIDTH })
        return widths.indices.groupBy { widths[it] }.values.flatMap { it.chunked(MAX_BATCH) }
    }
}
