package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Stats

/** Test-only ordering over a fixed, equally weighted set of synthetic opponents. */
internal class SyntheticRobustVolley(
    own: Map<String, Stats>, opponents: List<Opponent>, ticks: Int
) : OfflinePositioningSearch.Evaluator {
    private val models: List<SyntheticVolleyEvaluator>

    init {
        require(opponents.size in 1..8)
        // Avoid accidental reweighting by exact duplicates or reordered copies.
        require(opponents.distinctBy { enemy ->
            enemy.board.units.sortedBy { it.instanceId } to enemy.stats
        }.size == opponents.size)
        models = opponents.map { SyntheticVolleyEvaluator(own, listOf(it), ticks) }
    }

    data class Summary(val worst: Double, val mean: Double) {
        // With two tie orders per opponent, the smallest worst-score step is
        // 0.5. The mean term can change by at most 0.25, so it only breaks ties.
        // The resulting scalar is a ranking key, never a win probability.
        val rank: Double get() = worst + mean / 8.0
    }

    fun summarize(units: List<Placement>): Summary? {
        val rewards = models.map { it.score(units) ?: return null }
        return Summary(rewards.minOrNull() ?: return null, rewards.average())
    }

    override fun score(units: List<Placement>): Double? = summarize(units)?.rank
}
