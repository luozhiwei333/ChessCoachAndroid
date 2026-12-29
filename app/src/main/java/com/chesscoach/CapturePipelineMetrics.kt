package com.chesscoach

/** Local-only MediaProjection/OCR counters; no pixels or OCR text are retained. */
internal class CapturePipelineMetrics {
    data class Snapshot(
        val imageCallbacks: Long,
        val emptyAcquisitions: Long,
        val imagesReceived: Long,
        val acquireFailures: Long,
        val pausedDrops: Long,
        val portraitDrops: Long,
        val landscapeEligible: Long,
        val ocrScheduled: Long,
        val ocrSkipped: Long,
        val bitmapFailures: Long,
        val ocrStarted: Long,
        val ocrSucceeded: Long,
        val ocrFailed: Long,
        val ocrLastDurationMs: Long,
        val ocrTotalDurationMs: Long,
        val lastFrameAtEpochMs: Long,
        val lastWidth: Int,
        val lastHeight: Int
    ) {
        fun toLogFields(nowEpochMs: Long): String {
            val ageMs = if (lastFrameAtEpochMs > 0L) {
                (nowEpochMs - lastFrameAtEpochMs).coerceAtLeast(0L)
            } else -1L
            val averageOcrMs = if (ocrSucceeded > 0L) ocrTotalDurationMs / ocrSucceeded else -1L
            return "callbacks=$imageCallbacks emptyAcquisitions=$emptyAcquisitions " +
                "received=$imagesReceived acquireFailures=$acquireFailures pausedDrops=$pausedDrops " +
                "portraitDrops=$portraitDrops landscapeEligible=$landscapeEligible ocrScheduled=$ocrScheduled " +
                "ocrSkipped=$ocrSkipped bitmapFailures=$bitmapFailures ocrStarted=$ocrStarted " +
                "ocrSucceeded=$ocrSucceeded ocrFailed=$ocrFailed ocrLastMs=$ocrLastDurationMs " +
                "ocrAvgMs=$averageOcrMs lastFrameAtEpochMs=$lastFrameAtEpochMs " +
                "lastFrameAgeMs=$ageMs lastSize=${lastWidth}x$lastHeight"
        }
    }

    private var imageCallbacks = 0L
    private var emptyAcquisitions = 0L
    private var imagesReceived = 0L
    private var acquireFailures = 0L
    private var pausedDrops = 0L
    private var portraitDrops = 0L
    private var landscapeEligible = 0L
    private var ocrScheduled = 0L
    private var ocrSkipped = 0L
    private var bitmapFailures = 0L
    private var ocrStarted = 0L
    private var ocrSucceeded = 0L
    private var ocrFailed = 0L
    private var ocrLastDurationMs = 0L
    private var ocrTotalDurationMs = 0L
    private var lastFrameAtEpochMs = 0L
    private var lastWidth = 0
    private var lastHeight = 0

    @Synchronized fun recordImageCallback() { imageCallbacks++ }
    @Synchronized fun recordEmptyAcquisition() { emptyAcquisitions++ }
    @Synchronized fun recordImageReceived(atEpochMs: Long, width: Int, height: Int) {
        imagesReceived++
        lastFrameAtEpochMs = atEpochMs
        lastWidth = width
        lastHeight = height
    }
    @Synchronized fun recordAcquireFailure() { acquireFailures++ }
    @Synchronized fun recordPausedDrop() { pausedDrops++ }
    @Synchronized fun recordPortraitDrop() { portraitDrops++ }
    @Synchronized fun recordLandscapeEligible() { landscapeEligible++ }
    @Synchronized fun recordOcrScheduled() { ocrScheduled++ }
    @Synchronized fun recordOcrSkipped() { ocrSkipped++ }
    @Synchronized fun recordBitmapFailure() { bitmapFailures++ }
    @Synchronized fun recordOcrStarted() { ocrStarted++ }
    @Synchronized fun recordOcrSucceeded(durationMs: Long) {
        ocrSucceeded++
        val duration = durationMs.coerceAtLeast(0L)
        ocrLastDurationMs = duration
        ocrTotalDurationMs += duration
    }
    @Synchronized fun recordOcrFailed(durationMs: Long) {
        ocrFailed++
        ocrLastDurationMs = durationMs.coerceAtLeast(0L)
    }

    @Synchronized
    fun snapshot() = Snapshot(
        imageCallbacks, emptyAcquisitions, imagesReceived, acquireFailures, pausedDrops,
        portraitDrops, landscapeEligible, ocrScheduled, ocrSkipped, bitmapFailures,
        ocrStarted, ocrSucceeded, ocrFailed, ocrLastDurationMs, ocrTotalDurationMs,
        lastFrameAtEpochMs, lastWidth, lastHeight
    )
}
