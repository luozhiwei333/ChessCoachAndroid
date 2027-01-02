package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.SyntheticMechanicsSensitivity.Profile
import com.chesscoach.SyntheticVolleyEvaluator.End
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Stats

/**
 * Test-only complete enemy board x invented rules x tie order comparison.
 * Each coordinate describes the same fight in both candidate and baseline.
 * A better average or better worst case cannot hide a regression elsewhere.
 */
internal class SyntheticJointFormation private constructor(
    private val models: List<SyntheticMechanicsSensitivity>,
    private val count: Int,
    private val independentPriorities: Boolean
) : OfflinePositioningSearch.Evaluator {
    data class Audit(val before: Double, val after: Double,
                     val improved: Int, val tied: Int, val worsened: Int) {
        val dominates: Boolean get() = improved > 0 && worsened == 0
    }

    private fun grades(units: List<Placement>): List<Int>? {
        val result = ArrayList<Int>(count)
        for (model in models) {
            val outcomes = model.ordered(units, independentPriorities) ?: return null
            for (end in outcomes) result.add(when (end) {
                End.WIN -> 1
                End.MUTUAL -> 0
                End.LOSS -> -1
                End.UNKNOWN -> return null
            })
        }
        return result.takeIf { it.size == count }
    }

    private fun rank(v: List<Int>) = v.minOrNull()!! + v.average() / 8.0
    override fun score(units: List<Placement>): Double? = grades(units)?.let(::rank)

    class Against internal constructor(private val audit: (List<Placement>) -> Audit?) :
        OfflinePositioningSearch.Evaluator {
        fun compare(candidate: List<Placement>) = audit(candidate)
        override fun score(units: List<Placement>): Double? {
            val change = audit(units) ?: return null
            // A fully evaluated regression is known, not censored. Rank below [-1.125,1.125].
            return if (change.worsened == 0) change.after else -2.0
        }
    }

    fun against(baseline: List<Placement>): Against? {
        val initial = grades(baseline) ?: return null
        val locked = baseline.filter { it.locked }.toSet()
        return Against { candidate ->
            if (candidate.filter { it.locked }.toSet() != locked) return@Against null
            val trial = grades(candidate) ?: return@Against null
            val up = initial.indices.count { trial[it] > initial[it] }
            val down = initial.indices.count { trial[it] < initial[it] }
            Audit(rank(initial), rank(trial), up, count-up-down, down)
        }
    }

    /**
     * Non-dominated positions among a supplied small set, including the baseline.
     * Keep distinct boards with identical outcomes. Never drop an unknown fight.
     * The caller must enumerate all legal placements to claim a global frontier.
     */
    fun frontier(baseline: List<Placement>, alternatives: List<List<Placement>>):
        List<List<Placement>>? {
        if (alternatives.size > 63) return null
        val locked = baseline.filter { it.locked }.toSet()
        val positions = (listOf(baseline) + alternatives)
            .map { it.sortedBy { unit -> unit.instanceId } }.distinct()
        val vectors = positions.map { position ->
            if (position.filter { it.locked }.toSet() != locked) return null
            grades(position) ?: return null
        }
        return positions.filterIndexed { i, _ ->
            val current = vectors[i]
            vectors.none { other ->
                other != current && current.indices.all { k -> other[k] >= current[k] }
            }
        }
    }

    companion object {
        fun build(own: Map<String, Stats>, enemy: Map<String, Stats>,
                  domains: Map<String, Set<BoardPosition>>, ticks: Int,
                  required: Set<String>, profiles: List<Profile>,
                  independentPriorities: Boolean = false): SyntheticJointFormation? {
            if (domains.keys != enemy.keys) return null
            val boards = SyntheticFormationCompletions.enumerate(domains) ?: return null
            // Never silently fall back to the coupled two-order benchmark.
            val orders = if (independentPriorities) {
                if (own.size !in 1..4 || enemy.size !in 1..4) return null
                val factorial = intArrayOf(1, 1, 2, 6, 24)
                factorial[own.size] * factorial[enemy.size]
            } else 2
            val models = boards.map {
                SyntheticMechanicsSensitivity.build(own, Opponent(it, enemy), ticks, required, profiles)
                    ?: return null
            }
            return SyntheticJointFormation(models, boards.size * profiles.size * orders, independentPriorities)
        }
    }
}
