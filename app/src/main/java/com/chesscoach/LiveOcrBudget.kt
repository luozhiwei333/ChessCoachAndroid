package com.chesscoach

/** Scheduling only. Publication and trial eligibility still check the original frame time. */
internal object LiveOcrBudget {
    const val DETECTOR_LONG_EDGE = 1088

    // Reserve 350ms for HUD, shop validation and publication. Never retry on a clock reversal.
    fun mayRetry(captured: Long, started: Long, now: Long): Boolean {
        if (captured < 0L || started < captured || now < started) return false
        val elapsed = now - captured
        if (elapsed > 1150L) return false
        return maxOf(400L, now - started) <= 1150L - elapsed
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
