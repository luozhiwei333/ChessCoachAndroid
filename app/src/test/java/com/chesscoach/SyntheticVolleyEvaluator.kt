package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import kotlin.math.abs

/**
 * Offline synthetic benchmark. Stationary simultaneous volleys, no pathing,
 * spells, mana, items, traits or client rules. No default champion attributes.
 * Team-local row 0 faces the centre. Rotate the opposing half by 180 degrees.
 */
internal class SyntheticVolleyEvaluator(
    own: Map<String, Stats>, opponents: List<Opponent>, private val ticks: Int,
    private val rules: Rules = Rules()
) : OfflinePositioningSearch.Evaluator {
    // All alternatives are deliberately invented test rules. The default
    // exactly preserves the previous benchmark, not verified client mechanics.
    enum class TargetPolicy { NEAREST, LOWEST_CURRENT_HP_THEN_NEAREST, FARTHEST_IN_REACH }
    enum class DamagePattern { SINGLE, TARGET_ADJACENT_HALF }
    enum class ReachConvention { INCLUSIVE, EXCLUSIVE }
    enum class FirstVolley { IMMEDIATE, END_OF_FIRST_INTERVAL }
    enum class RowOffset { ODD_RIGHT, EVEN_RIGHT }
    data class Rules(val targeting: TargetPolicy = TargetPolicy.NEAREST,
                     val reach: ReachConvention = ReachConvention.INCLUSIVE,
                     val firstVolley: FirstVolley = FirstVolley.IMMEDIATE,
                     val damagePattern: DamagePattern = DamagePattern.SINGLE,
                     val rowOffset: RowOffset = RowOffset.ODD_RIGHT,
                     val interceptCenters: Boolean = false,
                     val quarterColumnTolerance: Boolean = false) {
        init {
            require(!quarterColumnTolerance || interceptCenters)
        }
    }

    data class Stats(val hp: Int, val damage: Int, val reach: Int, val interval: Int) {
        init {
            require(hp in 1..1000000 && damage in 1..1000000)
            require(reach in 1..14 && interval in 1..64)
        }
    }
    data class Opponent(val board: Scenario, val stats: Map<String, Stats>)
    data class Report(val wins: Int, val losses: Int, val mutual: Int, val unresolved: Int) {
        // Do not drop censored matchups or silently award half a win for them.
        val reward: Double? get() = if (unresolved != 0) null
            else (wins - losses).toDouble() / (wins + losses + mutual)
    }
    private val friendly = own.toMap()
    private val enemies = opponents.map { o ->
        Opponent(o.board.copy(units = o.board.units.sortedBy { it.instanceId }), o.stats.toMap())
    }

    init {
        require(ticks in 1..64 && enemies.size in 1..8)
        require(friendly.size in 1..12 && friendly.keys.none { it.isBlank() })
        require(enemies.all {
            it.stats.size in 1..12 && OfflinePositioningSearch.valid(it.board) &&
                it.board.units.map { u -> u.instanceId }.toSet() == it.stats.keys
        })
    }

    // Both 8x7 projections preserve distance under side exchange.
    private fun axialQ(row: Int, col: Int): Int = when (rules.rowOffset) {
        RowOffset.ODD_RIGHT -> col - row / 2
        RowOffset.EVEN_RIGHT -> col - (row + 1) / 2
    }

    private fun across(a: BoardPosition, b: BoardPosition): Int {
        val ra = 4 + a.row
        val rb = 3 - b.row
        val dq = axialQ(ra, a.column) - axialQ(rb, 6 - b.column)
        val dr = ra - rb
        return (abs(dq) + dr + abs(dq + dr)) / 2
    }

    // Hypothetical splash geometry uses the same invented hex projection as across().
    // Team-local board coordinates are converted to the same global axial convention.
    private fun adjacentOnTeam(a: BoardPosition, b: BoardPosition, left: Boolean): Boolean {
        fun axial(p: BoardPosition): Pair<Int, Int> {
            val row = if (left) 4 + p.row else 3 - p.row
            val col = if (left) p.column else 6 - p.column
            return axialQ(row, col) to row
        }
        val (aq, ar) = axial(a)
        val (bq, br) = axial(b)
        val dq = aq - bq
        val dr = ar - br
        return (abs(dq) + abs(dr) + abs(dq + dr)) / 2 == 1
    }

    // Synthetic ray sampled at each row. Rotate into the attacker's local frame for either side.
    // Only living enemies in rows strictly between source and aim can intercept.
    // At fixed row, axial q differences equal horizontal column differences.
    // A quarter-column tolerance cannot include two distinct cells on one row.
    private fun firstContact(source: BoardPosition, aim: Int, targets: IntRange,
                             hp: IntArray, cell: (Int) -> BoardPosition): Int {
        val row = 4 + source.row
        val q = axialQ(row, source.column)
        val end = cell(aim)
        val span = row - (3 - end.row)
        val dq = axialQ(3 - end.row, 6 - end.column) - q
        var best = span
        var hit = aim
        for (j in targets) {
            if (hp[j] <= 0) continue
            val p = cell(j)
            val step = row - (3 - p.row)
            if (step >= best) continue
            val error = abs((axialQ(3 - p.row, 6 - p.column) - q) * span - dq * step)
            if (error == 0 || (rules.quarterColumnTolerance && 4 * error <= span)) {
                best = step
                hit = j
            }
        }
        return hit
    }

    enum class End { WIN, LOSS, MUTUAL, UNKNOWN }

    private fun fight(left: List<Placement>, enemy: Opponent, reverse: Boolean): End {
        val right = enemy.board.units
        val split = left.size
        val stats = left.map { friendly.getValue(it.instanceId) } +
            right.map { enemy.stats.getValue(it.instanceId) }
        val hp = IntArray(stats.size) { stats[it].hp }
        val incoming = IntArray(stats.size)
        val distance = Array(split) { i ->
            IntArray(right.size) { j -> across(left[i].cell, right[j].cell) }
        }
        // Evaluate both tie orders using the same frozen identities in all placements.
        repeat(ticks) { t ->
            incoming.fill(0)
            for (i in stats.indices) {
                val unit = stats[i]
                val attackTick = when (rules.firstVolley) {
                    FirstVolley.IMMEDIATE -> t % unit.interval == 0
                    FirstVolley.END_OF_FIRST_INTERVAL -> (t + 1) % unit.interval == 0
                }
                if (hp[i] <= 0 || !attackTick) continue
                val targets = if (i < split) split until stats.size else 0 until split
                var target = -1
                var bestDistance = Int.MAX_VALUE
                for (j in targets) {
                    if (hp[j] <= 0) continue
                    val d = if (i < split) distance[i][j - split] else distance[j][i - split]
                    val inReach = when (rules.reach) {
                        ReachConvention.INCLUSIVE -> d <= unit.reach
                        ReachConvention.EXCLUSIVE -> d < unit.reach
                    }
                    if (!inReach) continue
                    val compare = when {
                        target < 0 -> -1
                        rules.targeting == TargetPolicy.LOWEST_CURRENT_HP_THEN_NEAREST &&
                            hp[j] != hp[target] -> hp[j].compareTo(hp[target])
                        rules.targeting == TargetPolicy.FARTHEST_IN_REACH -> bestDistance.compareTo(d)
                        else -> d.compareTo(bestDistance)
                    }
                    if (compare < 0 || (reverse && compare == 0)) {
                        bestDistance = d
                        target = j
                    }
                }
                if (target >= 0) {
                    if (rules.interceptCenters) {
                        fun at(k: Int) = if (k < split) left[k].cell else right[k - split].cell
                        target = firstContact(at(i), target, targets, hp, ::at)
                    }
                    incoming[target] += unit.damage
                    if (rules.damagePattern == DamagePattern.TARGET_ADJACENT_HALF) {
                        val targetLeft = target < split
                        fun cell(index: Int) = if (targetLeft) left[index].cell else right[index - split].cell
                        for (j in targets) {
                            // Synthetic integer half-damage, applied to the living target team's
                            // adjacent cells only. This is not a real spell or combat mechanic.
                            if (j != target && hp[j] > 0 && adjacentOnTeam(cell(target), cell(j), targetLeft))
                                incoming[j] += unit.damage / 2
                        }
                    }
                }
            }
            var aliveLeft = false
            var aliveRight = false
            for (i in hp.indices) {
                if (hp[i] <= 0) continue
                hp[i] -= incoming[i]
                if (hp[i] > 0) {
                    if (i < split) aliveLeft = true else aliveRight = true
                }
            }
            if (!aliveLeft && !aliveRight) return End.MUTUAL
            if (!aliveLeft) return End.LOSS
            if (!aliveRight) return End.WIN
        }
        return End.UNKNOWN
    }

    // Stable enemy order, then forward/reverse. Keep pair identity until after comparison.
    fun outcomes(units: List<Placement>): List<End>? {
        if (!OfflinePositioningSearch.valid(Scenario(units, friendly.size)) ||
            units.map { it.instanceId }.toSet() != friendly.keys) return null
        val sorted = units.sortedBy { it.instanceId }
        return enemies.flatMap { enemy ->
            listOf(fight(sorted, enemy, false), fight(sorted, enemy, true))
        }
    }

    // Audit every fixed target priority per side independently. This does not
    // cover per-attack randomness. Never sample a subset when over budget.
    fun priorityOutcomes(units: List<Placement>): List<End>? {
        if (friendly.size > 4 || enemies.any { it.stats.size > 4 }) return null
        if (!OfflinePositioningSearch.valid(Scenario(units, friendly.size)) ||
            units.map { it.instanceId }.toSet() != friendly.keys) return null

        fun orders(items: List<Placement>): List<List<Placement>> {
            if (items.size <= 1) return listOf(items)
            return items.flatMap { first ->
                orders(items - first).map { rest -> listOf(first) + rest }
            }
        }
        val ownOrders = orders(units.sortedBy { it.instanceId })
        return enemies.flatMap { enemy ->
            val variants = orders(enemy.board.units).map { order ->
                enemy.copy(board = enemy.board.copy(units = order))
            }
            ownOrders.flatMap { left -> variants.map { fight(left, it, false) } }
        }
    }

    // Worst resolved outcome only. Duplicated outcomes are not probabilities.
    fun worstPriorityScore(units: List<Placement>): Double? {
        val outcomes = priorityOutcomes(units) ?: return null
        return when {
            End.UNKNOWN in outcomes -> null
            End.LOSS in outcomes -> -1.0
            End.MUTUAL in outcomes -> 0.0
            else -> 1.0
        }
    }

    fun evaluate(units: List<Placement>): Report? {
        val ordered = outcomes(units) ?: return null
        val counts = IntArray(End.values().size)
        for (end in ordered) counts[end.ordinal]++
        return Report(counts[End.WIN.ordinal], counts[End.LOSS.ordinal],
            counts[End.MUTUAL.ordinal], counts[End.UNKNOWN.ordinal])
    }

    override fun score(units: List<Placement>): Double? = evaluate(units)?.reward
}
