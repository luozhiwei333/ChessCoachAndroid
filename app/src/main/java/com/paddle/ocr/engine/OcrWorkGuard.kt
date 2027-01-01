package com.paddle.ocr.engine

/** Timing of completed stages only; partial work never contains recognized text. */
internal data class OcrCompletedTiming(
    val detectionMs: Long? = null,
    val recPreMs: Long = 0,
    val recInferenceMs: Long = 0,
    val recPostMs: Long = 0,
    val recBatches: Int = 0,
    val recOrtTiming: RecognitionOrtTiming = RecognitionOrtTiming()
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
    private var ortInputNanos = 0L
    private var ortNativeNanos = 0L
    private var ortOutputNanos = 0L
    private var ortInputCalls = 0
    private var ortNativeCalls = 0
    private var ortOutputCalls = 0

    // Accumulate sub-millisecond samples before rounding; no per-call journal writes.
    fun recordOrtInput(nanos: Long) { ortInputNanos += nanos.coerceAtLeast(0L); ortInputCalls++ }
    fun recordOrtNative(nanos: Long) { ortNativeNanos += nanos.coerceAtLeast(0L); ortNativeCalls++ }
    fun recordOrtOutput(nanos: Long) { ortOutputNanos += nanos.coerceAtLeast(0L); ortOutputCalls++ }

    fun recognitionOrtTiming(): RecognitionOrtTiming =
        RecognitionOrtTiming(ortInputNanos/1_000_000L, ortNativeNanos/1_000_000L,
            ortOutputNanos/1_000_000L, ortInputCalls, ortNativeCalls, ortOutputCalls)


    // Called immediately after a stage has returned, including after a native
    // call that just exceeded its deadline. No text/result references are retained.
    fun recordDetection(durationMs: Long) {
        detectionMs = durationMs.coerceAtLeast(0L)
    }

    // On a detector-stage abort retain only the time of work that has
    // returned so far. The checkpoint distinguishes incomplete detection.
    fun recordDetectionPhase(durationMs: Long) {
        detectionMs = (detectionMs ?: 0L) + durationMs.coerceAtLeast(0L)
    }

    fun recordRecognitionPreprocess(durationMs: Long) {
        recPreMs += durationMs.coerceAtLeast(0L)
    }

    fun recordRecognitionInference(durationMs: Long) {
        recInferenceMs += durationMs.coerceAtLeast(0L)
    }

    fun recordRecognitionPostprocess(durationMs: Long) {
        recPostMs += durationMs.coerceAtLeast(0L)
        recBatches++
    }

    fun recordRecognition(preMs: Long, inferenceMs: Long, postMs: Long) {
        recordRecognitionPreprocess(preMs)
        recordRecognitionInference(inferenceMs)
        recordRecognitionPostprocess(postMs)
    }

    // On native-return abort, count elapsed work through the native call once.
    // Successful calls are still measured by the enclosing stage runner, which
    // includes native-result extraction, so this adds nothing on success.
    fun checkAfterNative(detection: Boolean, elapsedMs: Long) {
        val reason = abortReason() ?: return
        if (detection) recordDetectionPhase(elapsedMs) else recordRecognitionInference(elapsedMs)
        abort(reason, if (detection) "before_detection_output" else "before_recognition_output")
    }

    fun check(checkpoint: String) {
        abortReason()?.let { abort(it, checkpoint) }
    }

    private fun abort(reason: String, checkpoint: String): Nothing =
        throw OcrWorkAborted(reason, checkpoint,
            OcrCompletedTiming(detectionMs, recPreMs, recInferenceMs, recPostMs, recBatches, recognitionOrtTiming()))
}
