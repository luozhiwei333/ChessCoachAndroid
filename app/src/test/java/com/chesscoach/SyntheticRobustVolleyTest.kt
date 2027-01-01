package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import org.junit.Assert.*
import org.junit.Test

class SyntheticRobustVolleyTest {
    private val own = mapOf("tank" to Stats(20, 2, 14, 1), "carry" to Stats(10, 10, 6, 1))
    private val tank = Placement("tank", BoardPosition(0, 0), locked = true)
    private fun lineup(row: Int, col: Int) = listOf(tank, Placement("carry", BoardPosition(row, col)))
    private fun opponent(col: Int) = Opponent(
        Scenario(listOf(Placement("foe", BoardPosition(0, col))), 1),
        mapOf("foe" to Stats(20, 10, 14, 1)))
    private val enemies = (1..3).map { opponent(it) }

    @Test fun robustOrderingAvoidsOneCertainLossAtCostOfMeanReward() {
        val average = SyntheticVolleyEvaluator(own, enemies, 8)
        val robust = SyntheticRobustVolley(own, enemies, 8)
        val input = Scenario(lineup(2, 0), 2)
        val baseline = robust.summarize(input.units)!!
        assertEquals(-1.0, baseline.worst, 0.0)
        assertEquals(1.0 / 3, baseline.mean, 1e-10)
        assertEquals(4, average.evaluate(input.units)!!.wins)
        val meanOracle = OfflinePositioningBeamSearch.exactSmall(input, average)!!
        assertEquals(meanOracle.baseline, meanOracle.best, 0.0)
        val oracle = OfflinePositioningBeamSearch.exactSmall(input, robust)!!
        val beam = OfflinePositioningBeamSearch.beam(input, robust)!!
        assertEquals(27, oracle.evaluations)
        assertFalse(oracle.truncated)
        assertEquals(oracle.best, beam.best, 0.0)
        assertTrue(beam.best > beam.baseline)
        assertTrue(tank in beam.units)
        val result = robust.summarize(beam.units)!!
        assertEquals(0.0, result.worst, 0.0)
        assertEquals(0.0, result.mean, 0.0)
        assertEquals(3, average.evaluate(beam.units)!!.wins)
        assertEquals(3, average.evaluate(beam.units)!!.losses)
    }

    @Test fun frozenOpponentsAndOrderInvariance() {
        val mutable = enemies.toMutableList()
        val first = SyntheticRobustVolley(own, mutable, 8)
        mutable.clear()
        val second = SyntheticRobustVolley(own, enemies.reversed(), 8)
        val units = lineup(1, 0)
        assertEquals(first.summarize(units), second.summarize(units.reversed()))
        assertNull(first.score(listOf(tank)))
    }

    @Test fun oneUnresolvedOpponentInvalidatesTheWholeGroup() {
        val mixed = listOf(opponent(2), opponent(1))
        val units = lineup(2, 0)
        assertNotNull(SyntheticVolleyEvaluator(own, listOf(mixed.first()), 2).score(units))
        assertNull(SyntheticRobustVolley(own, mixed, 2).score(units))
    }

    @Test fun meanOnlyBreaksTies() {
        fun rank(w: Double, m: Double) = SyntheticRobustVolley.Summary(w, m).rank
        assertTrue(rank(-0.5, -0.5) > rank(-1.0, 0.75))
        assertTrue(rank(-0.5, 0.25) > rank(-0.5, 0.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateOpponentDoesNotGetTwoVotes() {
        SyntheticRobustVolley(own, listOf(opponent(1), opponent(1)), 8)
    }
}
