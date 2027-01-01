package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Stats

/**
 * Test-only exact completion of a manually specified synthetic enemy roster.
 * Each identity has an explicit set of possible cells; singleton domains are
 * fixed evidence in this synthetic fixture, not live or inferred game state.
 * No probabilities, game data, action API or partial enumerations.
 */
internal object SyntheticFormationCompletions {
    fun enumerate(domains: Map<String, Set<BoardPosition>>, maxHypotheses: Int = 8,
                  maxNodes: Int = 4096): List<Scenario>? {
        if (domains.size !in 1..12 || maxHypotheses !in 1..32 || maxNodes !in 1..8192 ||
            domains.any { (id, cells) -> id.isBlank() || cells.isEmpty() ||
                cells.any { it.row !in 0..3 || it.column !in 0..6 } }) return null
        // Freeze domains, order by most constrained identity, then lexical ID.
        val ordered = domains.entries.map { (id, cells) ->
            id to cells.sortedWith(compareBy<BoardPosition> { it.row }.thenBy { it.column })
        }.sortedWith(compareBy<Pair<String, List<BoardPosition>>> { it.second.size }.thenBy { it.first })
        val selected = mutableListOf<Placement>()
        val occupied = mutableSetOf<BoardPosition>()
        val solutions = mutableListOf<Scenario>()
        var nodes = 0

        fun visit(index: Int): Boolean {
            if (++nodes > maxNodes) return false
            if (index == ordered.size) {
                if (solutions.size == maxHypotheses) return false
                solutions.add(Scenario(selected.sortedBy { it.instanceId }, ordered.size))
                return true
            }
            val (id, options) = ordered[index]
            for (cell in options) {
                if (!occupied.add(cell)) continue
                selected.add(Placement(id, cell, locked = options.size == 1))
                val complete = visit(index + 1)
                selected.removeAt(selected.lastIndex)
                occupied.remove(cell)
                if (!complete) return false
            }
            return true
        }
        return solutions.takeIf { visit(0) && it.isNotEmpty() }?.toList()
    }
}

/**
 * Scores every legal whole-board completion AND both synthetic tie orders.
 * Worst individual outcome is primary; the unweighted descriptive mean only
 * breaks ties. Neither term estimates actual probabilities. Any unresolved
 * fight invalidates the candidate, even if every other completion wins.
 */
internal class SyntheticUncertainFormation private constructor(
    private val models: List<SyntheticVolleyEvaluator>
) : OfflinePositioningSearch.Evaluator {
    val hypothesisCount: Int get() = models.size

    data class Summary(val wins: Int, val losses: Int, val mutual: Int) {
        val worst: Int get() = when {
            losses > 0 -> -1
            mutual > 0 -> 0
            else -> 1
        }
        val mean: Double get() = (wins - losses).toDouble() / (wins + losses + mutual)
        val rank: Double get() = worst + mean / 8.0
    }

    fun summarize(units: List<Placement>): Summary? {
        var wins = 0
        var losses = 0
        var mutual = 0
        for (model in models) {
            val report = model.evaluate(units) ?: return null
            if (report.unresolved != 0) return null
            wins += report.wins
            losses += report.losses
            mutual += report.mutual
        }
        return Summary(wins, losses, mutual)
    }

    override fun score(units: List<Placement>): Double? = summarize(units)?.rank

    companion object {
        fun build(own: Map<String, Stats>, enemy: Map<String, Stats>,
                  domains: Map<String, Set<BoardPosition>>, ticks: Int,
                  maxHypotheses: Int = 8, maxNodes: Int = 4096): SyntheticUncertainFormation? {
            if (own.size !in 1..12 || own.keys.any { it.isBlank() } ||
                enemy.keys != domains.keys || ticks !in 1..64) return null
            val completions = SyntheticFormationCompletions.enumerate(domains, maxHypotheses, maxNodes)
                ?: return null
            val models = completions.map { board ->
                SyntheticVolleyEvaluator(own, listOf(Opponent(board, enemy)), ticks)
            }
            return SyntheticUncertainFormation(models)
        }
    }
}
