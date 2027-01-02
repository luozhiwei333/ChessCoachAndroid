package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticVolleyEvaluator.End
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import org.junit.Assert.*
import org.junit.Test

class SyntheticPriorityTest {
    private fun p(id: String, row: Int, col: Int, lock: Boolean = false) =
        Placement(id, BoardPosition(row, col), lock)
    private val own = mapOf("a" to Stats(14,2,14,1), "b" to Stats(11,5,14,1))
    private val enemy = Opponent(Scenario(listOf(p("x",0,2),p("y",0,1)),2),
        mapOf("x" to Stats(9,3,14,1), "y" to Stats(9,4,14,1)))
    private fun lineup(r: Int, c: Int) = listOf(p("a",2,5,true), p("b",r,c))
    private val model = SyntheticVolleyEvaluator(own, listOf(enemy), 25)

    @Test fun coupledTieReversalMissesALoss() {
        val units = lineup(1,3)
        assertEquals(listOf(End.WIN,End.WIN), model.outcomes(units))
        assertEquals(listOf(End.WIN,End.WIN,End.LOSS,End.WIN), model.priorityOutcomes(units))
        assertEquals(-1.0, model.worstPriorityScore(units)!!, 0.0)
        assertEquals(model.priorityOutcomes(units), model.priorityOutcomes(units.reversed()))
    }

    @Test fun exactSearchAvoidsTheHiddenLoss() {
        // Independent simultaneous-volley enumeration over 27 x 4 cases.
        val expected = listOf("WWWLLLD","WWWLLLD","WWWWL L","WWWWWWW")
        for (r in 0..3) for (c in 0..6) {
            val score = model.worstPriorityScore(lineup(r,c))
            when (expected[r][c]) {
                'W' -> assertEquals(1.0, score!!, 0.0)
                'D' -> assertEquals(0.0, score!!, 0.0)
                'L' -> assertEquals(-1.0, score!!, 0.0)
                else -> assertNull(score)
            }
        }
        val scorer = OfflinePositioningSearch.Evaluator { model.worstPriorityScore(it) }
        val result = OfflinePositioningBeamSearch.exactSmall(Scenario(lineup(1,3),2),scorer)!!
        assertFalse(result.truncated)
        assertEquals(27, result.evaluations)
        assertEquals(1.0, result.best, 0.0)
        assertTrue(model.priorityOutcomes(result.units)!!.all { it == End.WIN })
    }

    @Test fun completeProductAndNoPartialFallback() {
        val stats = Stats(10,2,14,1)
        fun units(n: Int) = (0 until n).map { p("u$it",0,it) }
        fun team(n: Int) = (0 until n).associate { "u$it" to stats }
        fun opponent(n: Int) = Opponent(Scenario(units(n),n),team(n))
        val multi = SyntheticVolleyEvaluator(team(4),listOf(opponent(4),opponent(2)),1)
        assertEquals(24*(24+2), multi.priorityOutcomes(units(4))!!.size)
        assertNull(multi.worstPriorityScore(units(4)))
        assertNull(SyntheticVolleyEvaluator(team(4),listOf(opponent(2),opponent(5)),1)
            .priorityOutcomes(units(4)))
        assertNull(SyntheticVolleyEvaluator(team(5),listOf(opponent(1)),1)
            .priorityOutcomes(units(5)))
    }

    private fun joint(independent: Boolean, ticks: Int = 25, reverse: Boolean = false,
                      team: Map<String, Stats> = own): SyntheticJointFormation? {
        val profiles = listOf(
            SyntheticMechanicsSensitivity.Profile("near", SyntheticVolleyEvaluator.Rules()),
            SyntheticMechanicsSensitivity.Profile("far", SyntheticVolleyEvaluator.Rules(
                targeting = SyntheticVolleyEvaluator.TargetPolicy.FARTHEST_IN_REACH)))
        val domains = mapOf("x" to setOf(BoardPosition(0,2)),
                            "y" to setOf(BoardPosition(0,0), BoardPosition(0,1)))
        return SyntheticJointFormation.build(team, enemy.stats, domains, ticks,
            setOf("near","far"), if (reverse) profiles.reversed() else profiles,
            independentPriorities = independent)
    }

    @Test fun previouslyDominantMoveLosesOneMixedOrderFight() {
        val start = lineup(0,0)
        val trial = lineup(0,3)
        val coupled = joint(false)!!.against(start)!!.compare(trial)!!
        assertTrue(coupled.dominates)
        assertEquals(2, coupled.improved)
        assertEquals(6, coupled.tied)
        val model = joint(true)!!
        val policy = model.against(start)!!
        val change = policy.compare(trial)!!
        assertEquals(4, change.improved)
        assertEquals(11, change.tied)
        assertEquals(1, change.worsened)
        assertFalse(change.dominates)
        assertEquals(-2.0, policy.score(trial)!!, 0.0)
        assertEquals(2, model.frontier(start, listOf(trial))!!.size)
        assertEquals(change, joint(true, reverse=true)!!.against(start.reversed())!!
            .compare(trial.reversed()))
    }

    @Test fun independentJointAuditAbstainsOnMissingEvidence() {
        val extended = own + listOf("c","d","e").associateWith { own.getValue("a") }
        assertNull(joint(true, team=extended))
        assertNull(joint(true, ticks=1)!!.against(lineup(0,0)))
    }
}
