package com.paddle.ocr.preprocess

import kotlin.math.ceil

/** Shared by the real preprocessor and bounded equal-width grouping.
 * Grouping never changes the resized input of any crop. */
internal object RecognitionWidthPlan {
    const val HEIGHT = 48
    private const val MAX_WIDTH = 3200
    private const val MAX_BATCH = 4
    const val MAX_LOOKAHEAD = 16
    private const val MAX_BUFFER_PIXELS = 600_000L

    fun width(w: Int,h: Int): Int {
        require(w > 0 && h > 0)
        return ceil(HEIGHT * (w.toDouble()/h)).toInt().coerceIn(1,MAX_WIDTH)
    }

    // A single oversized line is allowed, as in the original one-line path.
    // Additional crops are bounded; callers must retry a rejected crop in the next chunk.
    fun canBuffer(existing: Long, candidate: Long, count: Int): Boolean =
        existing >= 0L && candidate > 0L && count in 0 until MAX_LOOKAHEAD &&
            (count == 0 && existing == 0L || existing <= MAX_BUFFER_PIXELS && candidate <= MAX_BUFFER_PIXELS-existing)

    fun groups(widths: List<Int>): List<List<Int>> {
        require(widths.size <= MAX_LOOKAHEAD && widths.all { it in 1..MAX_WIDTH })
        return widths.indices.groupBy { widths[it] }.values.flatMap { it.chunked(MAX_BATCH) }
    }
}
