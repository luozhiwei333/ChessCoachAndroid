package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import org.junit.Assert.*
import org.junit.Test

class SyntheticVolleyEvaluatorTest {
    private fun p(id: String, row: Int = 0, col: Int = 3) = Placement(id, BoardPosition(row, col))
    private fun opponent(stats: Stats, cell: Placement = p("e")) =
        Opponent(Scenario(listOf(cell), 1), mapOf(cell.instanceId to stats))
    private val center = listOf(p("a"))
    private val melee = Stats(10, 10, 1, 1)
    private val ranged = Stats(10, 5, 14, 1)

    @Test fun simultaneousLethalAndIsolatedRuns() {
        val e = SyntheticVolleyEvaluator(mapOf("a" to melee), listOf(opponent(melee)), 1)
        assertEquals(2, e.evaluate(center)!!.mutual)
        assertEquals(0.0, e.score(center)!!, 0.0)
        assertEquals(e.evaluate(center), e.evaluate(center))
    }

    @Test fun rangeAndVolleyCadenceRespectHorizon() {
        val far = listOf(p("a", 3))
        fun result(ticks: Int) = SyntheticVolleyEvaluator(
            mapOf("a" to ranged.copy(interval = 2)), listOf(opponent(melee)), ticks)
        assertNull(result(2).score(far))
        assertEquals(2, result(3).evaluate(far)!!.wins)
        assertEquals(2, result(3).evaluate(center)!!.losses)
    }

    @Test fun unresolvedOpponentCannotBeDroppedFromAverage() {
        val e = SyntheticVolleyEvaluator(mapOf("a" to melee),
            listOf(opponent(ranged), opponent(melee, p("e", 3))), 4)
        assertEquals(2, e.evaluate(center)!!.wins)
        assertEquals(2, e.evaluate(center)!!.unresolved)
        assertNull(e.score(center))
        assertNull(e.evaluate(listOf(p("other"))))
        assertNull(OfflinePositioningBeamSearch.beam(Scenario(center, 1), e))
    }

    @Test fun opposingHalfRotatesAndSearchMatchesOracle() {
        val e = SyntheticVolleyEvaluator(mapOf("a" to melee),
            listOf(opponent(ranged, p("e", 0, 0))), 3)
        assertEquals(1.0, e.score(listOf(p("a", 0, 6)))!!, 0.0)
        val input = Scenario(center, 1)
        val beam = OfflinePositioningBeamSearch.beam(input, e)!!
        val oracle = OfflinePositioningBeamSearch.exactSmall(input, e)!!
        assertEquals(-1.0, beam.baseline, 0.0)
        assertEquals(1.0, beam.best, 0.0)
        assertEquals(oracle.best, beam.best, 0.0)
        assertEquals(28, oracle.evaluations)
    }

    @Test fun tieSensitivityAndOrderInvariance() {
        // Enemy at global (3,3) is adjacent to both (4,3) and (4,4).
        val units = listOf(p("a"), p("b", 0, 4))
        val stats = mutableMapOf("a" to ranged, "b" to Stats(10, 1, 1, 1))
        val e = SyntheticVolleyEvaluator(stats, listOf(opponent(melee)), 2)
        stats.clear()
        val report = e.evaluate(units)!!
        assertEquals(report, e.evaluate(units.reversed()))
        assertEquals(1, report.mutual)
        assertEquals(1, report.losses)
        assertEquals(-0.5, report.reward!!, 0.0)
        assertNull(e.evaluate(listOf(p("a"), p("b"))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidIntervalRejected() {
        Stats(1, 1, 1, 0)
    }
}
