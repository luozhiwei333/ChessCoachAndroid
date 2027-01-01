package com.paddle.ocr.engine

/** Timing of completed stages only; partial work never contains recognized text. */
internal data class OcrCompletedTiming(
    val detectionMs: Long? = null,
    val recPreMs: Long = 0,
    val recInferenceMs: Long = 0,
    val recPostMs: Long = 0,
    val recBatches: Int = 0
)

/** Cooperative only: never interrupts an in-progress native inference. */
internal class OcrWorkAborted(
    val reasonCode: String,
    val checkpoint: String,
    val timing: OcrCompletedTiming? = null
) : RuntimeException(reasonCode)

internal class OcrWorkGuard(private val abortReason: () -> String?) {
    private var detectionMs: Long? = null
    private var recPreMs = 0L
    private var recInferenceMs = 0L
    private var recPostMs = 0L
    private var recBatches = 0

    // Called immediately after a stage has returned, including after a native
    // call that just exceeded its deadline. No text/result references are retained.
    fun recordDetection(durationMs: Long) {
        detectionMs = durationMs.coerceAtLeast(0L)
    }

    fun recordRecognition(preMs: Long, inferenceMs: Long, postMs: Long) {
        recPreMs += preMs.coerceAtLeast(0L)
        recInferenceMs += inferenceMs.coerceAtLeast(0L)
        recPostMs += postMs.coerceAtLeast(0L)
        recBatches++
    }

    fun check(checkpoint: String) {
        abortReason()?.let {
            throw OcrWorkAborted(it, checkpoint,
                OcrCompletedTiming(detectionMs, recPreMs, recInferenceMs, recPostMs, recBatches))
        }
    }
}
