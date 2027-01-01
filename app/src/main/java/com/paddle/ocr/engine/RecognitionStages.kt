package com.paddle.ocr.engine

/** Cooperative stage boundaries; native work is never interrupted halfway through. */
internal object RecognitionStages {
    private enum class Kind { DETECTION, RECOGNITION }

    data class Result<P, D>(
        val preprocessed: P,
        val decoded: D,
        val preprocessMs: Long,
        val inferenceMs: Long,
        val postprocessMs: Long,
    )

    fun <P, I, D> run(
        guard: OcrWorkGuard?,
        nowNanos: () -> Long = System::nanoTime,
        prepare: () -> P,
        infer: (P) -> I,
        decode: (I) -> D,
    ): Result<P, D> = runPhases(Kind.RECOGNITION, guard, nowNanos, prepare, infer) { _, value -> decode(value) }

    // Detection postprocessing also needs the original frame geometry from
    // preprocessing, so pass it explicitly instead of retaining mutable state.
    fun <P, I, D> runDetection(
        guard: OcrWorkGuard?,
        nowNanos: () -> Long = System::nanoTime,
        prepare: () -> P,
        infer: (P) -> I,
        postprocess: (P, I) -> D,
    ): Result<P, D> = runPhases(Kind.DETECTION, guard, nowNanos, prepare, infer, postprocess)

    private fun <P, I, D> runPhases(
        kind: Kind,
        guard: OcrWorkGuard?,
        nowNanos: () -> Long,
        prepare: () -> P,
        infer: (P) -> I,
        postprocess: (P, I) -> D,
    ): Result<P, D> {
        fun elapsedMs(start: Long) = (nowNanos() - start).coerceAtLeast(0L) / 1_000_000L
        val detection = kind == Kind.DETECTION

        guard?.check(if (detection) "before_detection" else "before_recognition")
        val preStart = nowNanos()
        val pre = prepare()
        val preMs = elapsedMs(preStart)
        if (detection) guard?.recordDetectionPhase(preMs) else guard?.recordRecognitionPreprocess(preMs)
        // Preprocessing may have spent the remainder of the frame budget.
        // Do not start a native call with already expired context.
        guard?.check(if (detection) "before_detection_inference" else "before_recognition_inference")

        val infStart = nowNanos()
        val inferred = infer(pre)
        val infMs = elapsedMs(infStart)
        if (detection) guard?.recordDetectionPhase(infMs) else guard?.recordRecognitionInference(infMs)
        // Native call returned (and closed its Result). An expired frame must
        // not enter contour extraction or the potentially large CTC scan.
        guard?.check(if (detection) "before_detection_postprocess" else "before_recognition_decode")

        val postStart = nowNanos()
        val decoded = postprocess(pre, inferred)
        val postMs = elapsedMs(postStart)
        if (detection) guard?.recordDetectionPhase(postMs) else guard?.recordRecognitionPostprocess(postMs)
        guard?.check(if (detection) "after_detection" else "after_recognition")
        return Result(pre, decoded, preMs, infMs, postMs)
    }
}
