package com.chesscoach

import java.util.Collections

/**
 * Research-only beam search and tiny-board exact oracle. Same legal moves as the
 * greedy baseline, allowing temporarily neutral or worse moves. Pure logical
 * grid; no screen/gesture, live observation, or game-specific scoring.
 */
internal object OfflinePositioningBeamSearch {
    private val search=OfflinePositioningSearch
    private data class Node(val units: List<OfflinePositioningSearch.Placement>,val value: Double,val depth: Int)
    data class Result(val baseline: Double,val best: Double,
        val units: List<OfflinePositioningSearch.Placement>,val evaluations: Int,
        val unknown: Int,val depthReached: Int,val truncated: Boolean)

    private fun freeze(units: List<OfflinePositioningSearch.Placement>) =
        Collections.unmodifiableList(ArrayList(units))
    private fun key(units: List<OfflinePositioningSearch.Placement>) =
        units.map { it.cell.row*7+it.cell.column }
    private fun orderKey(units: List<OfflinePositioningSearch.Placement>) =
        key(units).joinToString(",") { it.toString().padStart(2,'0') }

    private fun ranking(initial: List<OfflinePositioningSearch.Placement>) =
        compareByDescending<Node> { it.value }
            .thenBy { node -> node.units.indices.count { node.units[it].cell!=initial[it].cell } }
            .thenBy { it.depth }
            .thenBy { orderKey(it.units) }

    fun beam(input: OfflinePositioningSearch.Scenario, evaluator: OfflinePositioningSearch.Evaluator,
             width: Int=4, depth: Int=3, maxEvaluations: Int=600): Result? {
        if (!search.valid(input) || width !in 1..8 || depth !in 1..3 || maxEvaluations !in 1..1200) return null
        val initial=freeze(input.units.sortedBy { it.instanceId })
        val baseline=evaluator.score(initial)?.takeIf { it.isFinite() } ?: return null
        val comparator=ranking(initial)
        var best=Node(initial,baseline,0)
        var layer=listOf(best)
        val visited=mutableSetOf(key(initial))
        var evaluations=1
        var unknown=0
        var depthReached=0
        var truncated=false
        loop@ for (step in 1..depth) {
            val next=mutableListOf<Node>()
            for (node in layer) for (units in search.alternatives(node.units)) {
                val id=key(units)
                if (id in visited) continue
                if (evaluations>=maxEvaluations) { truncated=true;break@loop }
                visited.add(id)
                evaluations++
                depthReached=step
                val candidate=freeze(units)
                val value=evaluator.score(candidate)?.takeIf { it.isFinite() }
                if (value==null) { unknown++;continue }
                val n=Node(candidate,value,step)
                if (comparator.compare(n,best)<0) best=n
                next.add(n)
                next.sortWith(comparator)
                if (next.size>width) { next.removeAt(next.lastIndex); truncated=true }
            }
            if (next.isEmpty()) break
            layer=next
            // Pruning/depth limits mean this is not a proof of global optimality.
            if (step==depth) truncated=true
        }
        return Result(baseline,best.value,best.units,evaluations,unknown,depthReached,truncated)
    }

    /**
     * Exhaustive legal oracle on at most two units, for fixture comparison only.
     * 28*27 placements fit under the default bound. Unknown scores make the
     * oracle incomplete. Locked units stay at their original cells.
     */
    fun exactSmall(input: OfflinePositioningSearch.Scenario,evaluator: OfflinePositioningSearch.Evaluator,
                   maxEvaluations: Int=1200): Result? {
        if (!search.valid(input) || input.units.size>2 || maxEvaluations !in 1..1200) return null
        val initial=freeze(input.units.sortedBy { it.instanceId })
        val baseline=evaluator.score(initial)?.takeIf { it.isFinite() } ?: return null
        val comparator=ranking(initial)
        var best=Node(initial,baseline,0)
        var evaluations=1
        var unknown=0
        var truncated=false
        val cells=search.allCells()
        val a=if(initial[0].locked) listOf(initial[0].cell) else cells
        val b=if(initial.size==1) listOf<BoardPosition?>(null)
              else if(initial[1].locked) listOf(initial[1].cell) else cells
        enumerate@ for (left in a) for (right in b) {
            if (left==right) continue
            val next=freeze(listOf(initial[0].copy(cell=left))+
                if (right==null) emptyList() else listOf(initial[1].copy(cell=right)))
            if (next==initial) continue
            if (evaluations>=maxEvaluations) {truncated=true;break@enumerate}
            evaluations++
            val value=evaluator.score(next)?.takeIf { it.isFinite() }
            if(value==null) {unknown++;continue}
            val node=Node(next,value,0)
            if(comparator.compare(node,best)<0) best=node
        }
        return Result(baseline,best.value,best.units,evaluations,unknown,0,truncated||unknown>0)
    }
}
