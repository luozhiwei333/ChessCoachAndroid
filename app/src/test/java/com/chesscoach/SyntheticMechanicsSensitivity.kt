package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Report
import com.chesscoach.SyntheticVolleyEvaluator.Rules
import com.chesscoach.SyntheticVolleyEvaluator.Stats

/**
 * Test-only sensitivity across an explicitly enumerated set of invented combat
 * rule profiles on ONE fixed opposing board. No real mechanics are assumed.
 * An incomplete profile set or any censored fight invalidates the score.
 */
internal class SyntheticMechanicsSensitivity private constructor(
    private val models: Map<String, SyntheticVolleyEvaluator>
) : OfflinePositioningSearch.Evaluator {
    data class Profile(val name: String, val rules: Rules)

    data class Summary(val byProfile: Map<String, Report>) {
        val worst: Int get() = byProfile.values.minOf(::worstOutcome)
        val mean: Double get() {
            val wins = byProfile.values.sumOf { it.wins }
            val losses = byProfile.values.sumOf { it.losses }
            val total = byProfile.values.sumOf { it.wins + it.losses + it.mutual }
            return (wins - losses).toDouble() / total
        }
        // A bounded tie-break, never a win probability or learned objective.
        val rank: Double get() = worst + mean / 8.0
    }

    enum class Comparison { NONWORSENING_IMPROVEMENT, CONFLICT, NO_IMPROVEMENT, UNKNOWN }

    /** Preserve each rule's two tie orders. Models are frozen in sorted profile order. */
    fun ordered(units: List<Placement>, independentPriorities: Boolean = false): List<SyntheticVolleyEvaluator.End>? {
        val result = mutableListOf<SyntheticVolleyEvaluator.End>()
        for (model in models.values) {
            val outcomes = if (independentPriorities) model.priorityOutcomes(units)
                           else model.outcomes(units)
            result.addAll(outcomes ?: return null)
        }
        return result
    }

    fun summarize(units: List<Placement>): Summary? {
        val summaries = linkedMapOf<String, Report>()
        for ((id, evaluator) in models) {
            val result = evaluator.evaluate(units) ?: return null
            if (result.unresolved != 0) return null
            summaries[id] = result
        }
        return Summary(summaries.toMap())
    }

    override fun score(units: List<Placement>): Double? = summarize(units)?.rank

    /**
     * Robust rank is only one synthetic ordering. Explicitly report profile
     * conflict instead of claiming a uniform improvement if rankings diverge.
     */
    fun compare(baseline: List<Placement>, candidate: List<Placement>): Comparison {
        val a = summarize(baseline) ?: return Comparison.UNKNOWN
        val b = summarize(candidate) ?: return Comparison.UNKNOWN
        val changes = a.byProfile.keys.map { name ->
            profileRank(b.byProfile.getValue(name)).compareTo(profileRank(a.byProfile.getValue(name)))
        }
        val improved = changes.any { it > 0 }
        val worsened = changes.any { it < 0 }
        return when {
            improved && worsened -> Comparison.CONFLICT
            improved -> Comparison.NONWORSENING_IMPROVEMENT
            else -> Comparison.NO_IMPROVEMENT
        }
    }

    companion object {
        private fun worstOutcome(report: Report): Int = when {
            report.losses > 0 -> -1
            report.mutual > 0 -> 0
            else -> 1
        }
        private fun profileRank(report: Report) = worstOutcome(report) + report.reward!! / 8.0

        fun build(own: Map<String, Stats>, enemy: Opponent, ticks: Int,
                  required: Set<String>, profiles: List<Profile>): SyntheticMechanicsSensitivity? {
            if (required.size !in 2..8 || required.any { it.isBlank() }
                || profiles.size != required.size || profiles.map { it.name }.toSet() != required
                || profiles.map { it.rules }.distinct().size != profiles.size
                || own.size !in 1..12 || own.keys.any { it.isBlank() }
                || ticks !in 1..64 || enemy.stats.size !in 1..12
                || !OfflinePositioningSearch.valid(enemy.board)
                || enemy.board.units.map { it.instanceId }.toSet() != enemy.stats.keys) return null
            val models = profiles.sortedBy { it.name }.associate { profile ->
                profile.name to SyntheticVolleyEvaluator(own, listOf(enemy), ticks, profile.rules)
            }
            return SyntheticMechanicsSensitivity(models)
        }
    }
}
