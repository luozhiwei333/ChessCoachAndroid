package com.chesscoach

/**
 * Request-local comparison only. Never supplies a trial sample or a tap location.
 * Price observations must be from screen digits; catalogue cost is only a veto.
 */
internal object ShopProbePair {
    data class Sample(
        val session: String, val profile: String, val build: String,
        val width: Int, val height: Int, val frame: String, val captured: Long,
        val row: List<ShopNameCoverage.Key>, val digits: List<Int?>, val balance: Int,
        val round: String? = null
    ) {
        fun valid(): Boolean = session.isNotBlank() && profile.isNotBlank() && build.isNotBlank() &&
            width >= 1000 && height in 1 until width && frame.isNotBlank() && captured > 0 &&
            (round == null || ShopReadOnlyProbe.isCanonicalRound(round)) &&
            balance in 0..200 && row.size == 5 && digits.size == 5 && digits[0] != null &&
            row.indices.all { i ->
                row[i].championId.isNotBlank() && row[i].cost in 1..7 &&
                    (digits[i] == null || digits[i] == row[i].cost)
            }
    }

    enum class Outcome { INVALID, CONTEXT, TIMING, ROUND_UNKNOWN, ROUND_CHANGED, ROW, BALANCE, PARTIAL, COMPLETE }
    data class Comparison(val outcome: Outcome, val confirmed: Int = 0)

    fun compare(a: Sample, b: Sample, now: Long): Comparison {
        if (!a.valid() || !b.valid()) return Comparison(Outcome.INVALID)
        if (a.session != b.session || a.profile != b.profile || a.build != b.build ||
            a.width != b.width || a.height != b.height) return Comparison(Outcome.CONTEXT)
        if (a.frame == b.frame || b.captured - a.captured !in 1L..1500L ||
            now < b.captured || now - b.captured > 1500L) return Comparison(Outcome.TIMING)
        if (a.round == null || b.round == null) return Comparison(Outcome.ROUND_UNKNOWN)
        if (a.round != b.round) return Comparison(Outcome.ROUND_CHANGED)
        if (a.row != b.row) return Comparison(Outcome.ROW)
        if (a.balance != b.balance) return Comparison(Outcome.BALANCE)
        val count = a.digits.indices.count { a.digits[it] != null && b.digits[it] != null }
        return Comparison(if (count == 5) Outcome.COMPLETE else Outcome.PARTIAL, count)
    }

    // Measured S19 20:9 strip, called only after the profile/layout check. On the
    // user's device the +6/1600 offset rescued the first price twice. Never
    // overwrite a legible digit with an alternative chosen to match catalogue cost.
    fun extraPriceBox(slot: Int, w: Int, h: Int, rightShift: Boolean): ShopReadOnlyProbe.Box {
        require(slot in 1..4 && w in 1000..4096 && h in 1 until w)
        val dx = 257 * slot + if (rightShift) 6 else 0
        return ShopReadOnlyProbe.Box((492+dx)*w/1600, 288*h/720,
            ((519+dx)*w+1599)/1600, (332*h+719)/720)
    }
}
