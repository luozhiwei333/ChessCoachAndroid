package com.chesscoach

import kotlin.math.abs

/**
 * Temporal filter for screen-wide five-name row hypotheses.
 * Stability reduces one-frame OCR noise, but does NOT prove the row is the shop:
 * board/bench labels can also remain stable. Keep output diagnostic-only.
 */
internal class ShopRowStabilityTracker(
    private val windowSize: Int = 4,
    private val requiredFrames: Int = 3,
    private val xTolerance: Float = 0.025f,
    private val yTolerance: Float = 0.035f
) {
    data class StableCandidate(
        val row: ShopChampionDiagnostics.RowHypothesis,
        val supportingFrames: Int,
        val windowSize: Int
    )

    private val history = ArrayDeque<List<ShopChampionDiagnostics.RowHypothesis>>()

    init {
        require(windowSize >= 1)
        require(requiredFrames in 1..windowSize)
        require(xTolerance > 0f && yTolerance > 0f)
    }

    @Synchronized
    fun observe(rows: List<ShopChampionDiagnostics.RowHypothesis>): StableCandidate? {
        history.addLast(rows.toList())
        while (history.size > windowSize) history.removeFirst()
        if (rows.isEmpty() || history.size < requiredFrames) return null

        return rows.asSequence().mapNotNull { candidate ->
            val support = history.count { frameRows ->
                frameRows.any { previous -> sameGeometry(candidate, previous) }
            }
            if (support >= requiredFrames) StableCandidate(candidate, support, history.size) else null
        }.maxByOrNull { it.supportingFrames }
    }

    @Synchronized
    fun reset() {
        history.clear()
    }

    private fun sameGeometry(
        a: ShopChampionDiagnostics.RowHypothesis,
        b: ShopChampionDiagnostics.RowHypothesis
    ): Boolean {
        if (a.candidates.size != 5 || b.candidates.size != 5) return false
        if (abs(a.normalizedCenterY - b.normalizedCenterY) > yTolerance) return false
        return a.candidates.zip(b.candidates).all { (left, right) ->
            abs(left.normalizedCenterX - right.normalizedCenterX) <= xTolerance
        }
    }
}
