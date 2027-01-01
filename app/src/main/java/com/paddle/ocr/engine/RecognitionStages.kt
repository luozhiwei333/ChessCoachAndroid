package com.paddle.ocr.engine

/** Cooperative stage boundaries; native work is never interrupted halfway through. */
internal object RecognitionStages {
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
    ): Result<P, D> {
        fun elapsedMs(start: Long) = (nowNanos() - start).coerceAtLeast(0L) / 1_000_000L

        guard?.check("before_recognition")
        val preStart = nowNanos()
        val pre = prepare()
        val preMs = elapsedMs(preStart)
        guard?.recordRecognitionPreprocess(preMs)
        // Preprocessing may have spent the remainder of the frame budget.
        // Do not start a native call with already expired context.
        guard?.check("before_recognition_inference")

        val infStart = nowNanos()
        val inferred = infer(pre)
        val infMs = elapsedMs(infStart)
        guard?.recordRecognitionInference(infMs)
        // Native call returned (and closed its Result). An expired frame must
        // not enter the potentially large CTC decoding scan.
        guard?.check("before_recognition_decode")

        val postStart = nowNanos()
        val decoded = decode(inferred)
        val postMs = elapsedMs(postStart)
        guard?.recordRecognitionPostprocess(postMs)
        guard?.check("after_recognition")
        return Result(pre, decoded, preMs, infMs, postMs)
    }
}
