package com.chesscoach

import kotlin.math.abs

/**
 * Temporal filter for screen-wide five-name row hypotheses.
 * Stability reduces one-frame OCR noise, but does NOT prove the row is the shop.
 * Old observations expire so a match cannot be assembled from distant moments.
 */
internal class ShopRowStabilityTracker(
    private val windowSize: Int = 4,
    private val requiredFrames: Int = 3,
    private val xTolerance: Float = 0.025f,
    private val yTolerance: Float = 0.035f,
    private val maxObservationGapMs: Long = 15_000L
) {
    data class StableCandidate(
        val row: ShopChampionDiagnostics.RowHypothesis,
        val supportingFrames: Int,
        val windowSize: Int,
        /** Zero-based slots whose recognized champion identity changed across supporting frames. */
        val changedSlotIndices: List<Int> = emptyList()
    )

    private data class TimedRows(
        val observedAtMs: Long,
        val frameId: String,
        val sessionId: String,
        val rows: List<ShopChampionDiagnostics.RowHypothesis>
    )

    private val history = ArrayDeque<TimedRows>()

    init {
        require(windowSize >= 1)
        require(requiredFrames in 1..windowSize)
        require(xTolerance > 0f && yTolerance > 0f)
        require(maxObservationGapMs > 0L)
    }

    @Synchronized
    fun observe(
        rows: List<ShopChampionDiagnostics.RowHypothesis>,
        observedAtMs: Long,
        frameId: String = "",
        sessionId: String = ""
    ): StableCandidate? {
        val previous = history.lastOrNull()
        if (previous != null && (previous.sessionId != sessionId ||
                previous.frameId.isBlank() != frameId.isBlank() || observedAtMs < previous.observedAtMs ||
                observedAtMs - previous.observedAtMs > maxObservationGapMs)) {
            history.clear()
        }
        if (history.lastOrNull()?.observedAtMs == observedAtMs ||
            (frameId.isNotBlank() && history.any { it.frameId == frameId })) return null
        while (history.isNotEmpty() && observedAtMs - history.first().observedAtMs > maxObservationGapMs) {
            history.removeFirst()
        }
        history.addLast(TimedRows(observedAtMs, frameId, sessionId, rows.toList()))
        while (history.size > windowSize) history.removeFirst()
        if (rows.isEmpty() || history.size < requiredFrames) return null

        return rows.asSequence().mapNotNull { candidate ->
            val support = history.count { frame ->
                frame.rows.any { sameGeometry(candidate, it) }
            }
            if (support >= requiredFrames) {
                // Count support once per frame, but inspect every competing row.
                // An arbitrary first OCR hypothesis must not hide a slot conflict.
                val matchingRows = history.flatMap { frame ->
                    frame.rows.filter { sameGeometry(candidate, it) }
                }
                val changedSlots = (0 until 5).filter { slot ->
                    matchingRows.map { it.candidates[slot].let { c -> c.championId to c.cost } }
                        .distinct().size > 1
                }
                StableCandidate(candidate, support, history.size, changedSlots)
            } else null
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
