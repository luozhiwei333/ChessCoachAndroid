package com.chesscoach

import kotlin.math.abs
import java.util.Collections

/**
 * Pure, offline formation-search foundation. No capture, coordinates, gesture,
 * game-state publication or automated move API. The scorer must be supplied by
 * the caller from an independently verified model; no S19 mechanics assumed.
 * Rows are abstract 0..3; caller must map orientation before any use.
 */
internal object OfflinePositioningSearch {
    data class Placement(val instanceId: String, val cell: BoardPosition, val locked: Boolean = false)
    data class Scenario(val units: List<Placement>, val capacity: Int)
    fun interface Evaluator { fun score(units: List<Placement>): Double? }

    data class Result(
        val baseline: Double, val score: Double, val units: List<Placement>,
        val evaluations: Int, val improvedSteps: Int, val limitReached: Boolean,
        val unknownCandidates: Int
    ) {
        val improved: Boolean get() = score > baseline
    }

    private fun validCell(p: BoardPosition) = p.row in 0..3 && p.column in 0..6
    private val cells = (0..3).flatMap { r -> (0..6).map { c -> BoardPosition(r,c) } }

    // Odd-row offset hex topology only, not verified game range/targeting rules.
    fun distance(a: BoardPosition, b: BoardPosition): Int {
        require(validCell(a) && validCell(b))
        fun q(p: BoardPosition) = p.column - (p.row-(p.row and 1))/2
        val dq = q(a)-q(b)
        val dr = a.row-b.row
        return (abs(dq)+abs(dr)+abs(dq+dr))/2
    }

    fun neighbors(p: BoardPosition): List<BoardPosition> =
        cells.filter { distance(p,it)==1 }

    internal fun valid(input: Scenario): Boolean =
        input.capacity in 1..28 && input.units.size in 1..input.capacity &&
            input.units.all { it.instanceId.isNotBlank() && validCell(it.cell) } &&
            input.units.map { it.instanceId }.distinct().size==input.units.size &&
            input.units.map { it.cell }.distinct().size==input.units.size

    // Generate identical legal neighborhoods for the greedy and beam baselines.
    internal fun alternatives(units: List<Placement>): Sequence<List<Placement>> = sequence {
        val occupied=units.map { it.cell }.toSet()
        val empty=cells.filterNot { it in occupied }
        for (i in units.indices) {
            if (units[i].locked) continue
            for (cell in empty) yield(units.toMutableList().apply { set(i,get(i).copy(cell=cell)) })
            for (j in i+1 until units.size) {
                if (units[j].locked) continue
                yield(units.toMutableList().apply {
                    set(i,units[i].copy(cell=units[j].cell))
                    set(j,units[j].copy(cell=units[i].cell))
                })
            }
        }
    }

    internal fun allCells(): List<BoardPosition> = cells.toList()

    /**
     * Bounded greedy local search over single moves and swaps. The objective is
     * arbitrary and may be uncertain (null); no inferred score or global-optimality
     * claim. Partial search outcomes stay diagnostic, not an action sequence.
     */
    fun search(input: Scenario, evaluator: Evaluator, maxEvaluations: Int = 600,
               maxSteps: Int = 3): Result? {
        if (!valid(input) || maxEvaluations !in 1..1200 || maxSteps !in 1..3) return null
        fun frozen(values: List<Placement>): List<Placement> = Collections.unmodifiableList(ArrayList(values))
        var current = frozen(input.units.sortedBy { it.instanceId })
        val baseline = evaluator.score(current)?.takeIf { it.isFinite() } ?: return null
        var currentScore=baseline
        var evaluations=1
        var improvedSteps=0
        var unknown=0
        var limit=false
        repeat(maxSteps) {
            var best=current
            var bestScore=currentScore
            fun consider(candidate: List<Placement>): Boolean {
                if (evaluations>=maxEvaluations) { limit=true; return false }
                evaluations++
                val immutableCandidate=frozen(candidate)
                val value=evaluator.score(immutableCandidate)?.takeIf { it.isFinite() }
                if (value==null) { unknown++; return true }
                if (value>bestScore) { best=immutableCandidate; bestScore=value }
                return true
            }
            for (candidate in alternatives(current)) if (!consider(candidate)) break
            if (bestScore>currentScore) { current=best; currentScore=bestScore; improvedSteps++ }
            else return Result(baseline,currentScore,current.toList(),evaluations,improvedSteps,limit,unknown)
            if (limit) return Result(baseline,currentScore,current.toList(),evaluations,improvedSteps,true,unknown)
        }
        return Result(baseline,currentScore,current.toList(),evaluations,improvedSteps,true,unknown)
    }
}
