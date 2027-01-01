package com.chesscoach

/** Scheduling only. Publication and trial eligibility still check the original frame time. */
internal object LiveOcrBudget {
    const val DETECTOR_LONG_EDGE = 1088
    // Reserve 150ms after inference for parser/publication. Existing independent
    // 1500ms maximum still governs frame acceptance.
    const val FULL_FRAME_INFERENCE_LIMIT_MS = 1350L
    fun fullFrameAbortReason(captured: Long, now: Long, contextActive: Boolean): String? = when {
        !contextActive -> "ocr_context_changed"
        captured < 0L || now < captured -> "ocr_clock_invalid"
        now - captured > FULL_FRAME_INFERENCE_LIMIT_MS -> "ocr_budget_exhausted"
        else -> null
    }

    // Reserve 350ms for HUD, shop validation and publication. Never retry on a clock reversal.
    fun mayRetry(captured: Long, started: Long, now: Long): Boolean {
        if (captured < 0L || started < captured || now < started) return false
        val elapsed = now - captured
        if (elapsed > 1150L) return false
        return maxOf(400L, now - started) <= 1150L - elapsed
    }

    fun batchDiagnostic(lines: Int, batches: Int, maxBatch: Int): String =
        "ocr_batch_l${lines.coerceIn(0,999)}_b${batches.coerceIn(0,999)}_m${maxBatch.coerceIn(0,4)}"

    fun abortDiagnostic(checkpoint: String): String {
        val allowed = setOf("before_local_vision","before_board_vision","before_board_detection",
            "before_board_tracking","before_board_scan","before_board_diagnostics",
            "before_bitmap","before_detection","before_detection_inference",
            "before_detection_native","before_detection_output","before_detection_postprocess","after_detection","before_crop_batch",
            "before_crop","before_recognition","before_recognition_inference","before_recognition_native","before_recognition_output","before_recognition_decode",
            "before_upscale","before_mlkit_input","before_mlkit_native","before_mlkit_output","after_mlkit_output",
            "after_recognition","after_all_batches","before_parse")
        return "ocr_abort_" + checkpoint.takeIf { it in allowed }.orEmpty().ifEmpty { "unknown" }
    }

    // On abort, only stages that have already returned contribute to the timing.
    fun partialPhaseDiagnostic(timing: com.paddle.ocr.engine.OcrCompletedTiming): String {
        fun ms(v: Long) = v.coerceIn(0L, 9999L)
        val det = timing.detectionMs?.let { ms(it).toString() } ?: "x"
        return "ocr_partial_d${det}_p${ms(timing.recPreMs)}_i${ms(timing.recInferenceMs)}" +
            "_o${ms(timing.recPostMs)}_b${timing.recBatches.coerceIn(0,999)}"
    }

    // Complete/partial recognition native phases, excluding tensor/result close
    // time and higher-level orchestration. Counts disambiguate unreturned stages.
    fun recognitionOrtDiagnostic(timing: com.paddle.ocr.engine.RecognitionOrtTiming): String? {
        if (timing.inputCalls <= 0) return null
        fun ms(v: Long) = v.coerceIn(0L, 9999L)
        fun count(v: Int) = v.coerceIn(0, 999)
        return "ocr_ort_i${ms(timing.inputMs)}_n${ms(timing.nativeMs)}_o${ms(timing.outputMs)}" +
            "_a${count(timing.inputCalls)}_b${count(timing.nativeCalls)}_c${count(timing.outputCalls)}"
    }

    // Bounded, anonymous timings. No OCR text, prices, screen coordinates or identifiers.
    fun diagnostic(pre: Long, det: Long, rec: Long, age: Long): String {
        fun ms(v: Long) = v.coerceIn(0L, 9999L)
        val other = age - ms(pre) - ms(det) - ms(rec)
        return "ocr_pre_${ms(pre)}_det_${ms(det)}_rec_${ms(rec)}_rest_${ms(other)}"
    }

    fun slots(coverage: ShopNameCoverage.Result): String {
        if (coverage.slots.map { it.index } != (0..4).toList()) return "shop_names_unknown"
        return "shop_names_" + coverage.slots.joinToString("") {
            when (it.state) {
                ShopNameCoverage.State.EXACT -> "e"
                ShopNameCoverage.State.NO_LABEL -> "n"
                ShopNameCoverage.State.WEAK -> "w"
                ShopNameCoverage.State.AMBIGUOUS -> "a"
                ShopNameCoverage.State.UNRENDERED -> "u"
            }
        }
    }
}
