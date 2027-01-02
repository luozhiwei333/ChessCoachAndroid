package com.chesscoach

/** Service-lifetime counters only. No OCR text, selected IDs, frames or balances. */
internal class TrialQuoteMetrics {
    private var extra = 0L
    private var quotes = 0L
    private var hints = 0L
    private var remainingMs = 0L
    private var lastQuote = 0L
    private var lastHint = 0L

    @Synchronized fun extraStart() { extra++ }

    @Synchronized fun quote(captured: Long) {
        if (captured <= lastQuote) return
        lastQuote = captured
        quotes++
    }

    /** First eligible hint for a capture, before rendering. Redraws are not new evidence. */
    @Synchronized fun hint(captured: Long, now: Long) {
        val age = now - captured
        if (captured <= lastHint || age !in 0L..1500L) return
        lastHint = captured
        hints++
        remainingMs += 1500L - age
    }

    @Synchronized fun diagnostic(): String? {
        if (extra == 0L && quotes == 0L && hints == 0L) return null
        fun limited(n: Long) = n.coerceAtMost(999999L)
        val average = if (hints == 0L) 0L else remainingMs / hints
        return "shop_live_e${limited(extra)}_q${limited(quotes)}_h${limited(hints)}_ms$average"
    }
}
