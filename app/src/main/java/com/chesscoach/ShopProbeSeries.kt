package com.chesscoach

/** Explicit read-only request, never an execution permission. Single mode
 * preserves existing behavior; bounded series stops on first non-complete pair. */
internal data class ShopProbeSeries private constructor(
    val started: Long, val maxPairs: Int, val pairNumber: Int
) {
    companion object {
        private const val PAIR_MS = 6000L
        fun start(now: Long, continuous: Boolean): ShopProbeSeries {
            require(now >= 0L)
            return ShopProbeSeries(now, if (continuous) 3 else 1, 1)
        }
    }
    fun remainingForPair(pairStarted: Long, now: Long): Long {
        if (pairStarted < started || now < pairStarted) return 0L
        val totalRemaining = maxPairs * PAIR_MS - (now - started)
        return minOf(PAIR_MS - (now - pairStarted),totalRemaining).coerceAtLeast(0L)
    }
    fun next(outcome: ShopProbePair.Outcome, now: Long): ShopProbeSeries? {
        if (outcome != ShopProbePair.Outcome.COMPLETE || pairNumber >= maxPairs ||
            now < started || now - started >= maxPairs * PAIR_MS) return null
        return copy(pairNumber = pairNumber + 1)
    }
}
