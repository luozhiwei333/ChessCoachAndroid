package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticMechanicsSensitivity.Profile
import com.chesscoach.SyntheticVolleyEvaluator.Rules
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import com.chesscoach.SyntheticVolleyEvaluator.TargetPolicy
import org.junit.Assert.*
import org.junit.Test

class SyntheticJointFormationTest {
    private val own = mapOf("a" to Stats(10,6,8,1), "b" to Stats(10,4,8,1))
    private val enemy = mapOf("x" to Stats(20,2,14,1), "y" to Stats(18,4,5,1))
    private val domains = mapOf("x" to setOf(BoardPosition(1,3)),
        "y" to setOf(BoardPosition(1,4), BoardPosition(1,5)))
    private val profiles = listOf(Profile("near",Rules()),
        Profile("low",Rules(targeting=TargetPolicy.LOWEST_CURRENT_HP_THEN_NEAREST)))
    private fun lineup(row: Int, col: Int) = listOf(Placement("a",BoardPosition(0,0),true),
        Placement("b",BoardPosition(row,col)))
    private fun model(ticks: Int = 14, rules: List<Profile> = profiles,
                      cells: Map<String, Set<BoardPosition>> = domains) =
        SyntheticJointFormation.build(own,enemy,cells,ticks,setOf("near","low"),rules)

    @Test fun improvingWorstCaseCanSacrificeThreeIndividualFights() {
        val base = lineup(0,1)
        val candidate = lineup(1,6)
        val joint = model()!!
        val policy = joint.against(base)!!
        val change = policy.compare(candidate)!!
        assertEquals(-0.90625,change.before,0.0)
        assertEquals(0.0625,change.after,0.0)
        assertEquals(1,change.improved)
        assertEquals(4,change.tied)
        assertEquals(3,change.worsened)
        assertFalse(change.dominates)
        assertEquals(-2.0,policy.score(candidate)!!,0.0)
        val input = Scenario(base,2)
        val unconstrained = OfflinePositioningBeamSearch.exactSmall(input,joint)!!
        val checked = OfflinePositioningBeamSearch.exactSmall(input,policy)!!
        assertEquals(0.0625,unconstrained.best,0.0)
        assertEquals(base,checked.units)
        assertEquals(27,checked.evaluations)
        assertFalse(checked.truncated)
    }

    @Test fun allowsVerifiedImprovementsAndMatchesSmallOracle() {
        val base = lineup(2,0)
        val input = Scenario(base,2)
        val policy = model()!!.against(base)!!
        val oracle = OfflinePositioningBeamSearch.exactSmall(input,policy)!!
        val beam = OfflinePositioningBeamSearch.beam(input,policy)!!
        val greedy = OfflinePositioningSearch.search(input,policy)!!
        assertEquals(27,oracle.evaluations)
        assertFalse(oracle.truncated)
        assertEquals(0.0625,oracle.best,0.0)
        for (units in listOf(oracle.units, beam.units, greedy.units)) {
            val change = policy.compare(units)!!
            assertTrue(change.dominates)
            assertEquals(4,change.improved)
            assertEquals(4,change.tied)
            assertEquals(oracle.best,change.after,0.0)
        }
    }

    @Test fun orderAndBaselineSnapshotAreStable() {
        val before = lineup(0,1).toMutableList()
        val a = model()!!.against(before)!!
        val b = model(rules=profiles.reversed(),cells=domains.toList().reversed().toMap())!!
            .against(before.reversed())!!
        before.clear()
        assertEquals(a.compare(lineup(1,6)),b.compare(lineup(1,6).reversed()))
        assertFalse(a.compare(lineup(0,1))!!.dominates)
        assertNull(a.score(lineup(1,6).map { it.copy(locked=false) }))
        assertNull(a.score(lineup(0,0)))
    }

    @Test fun censoredOrIncompleteProductsHaveNoRanking() {
        assertNull(model(ticks=1)!!.against(lineup(0,1)))
        assertNull(model(rules=profiles.take(1)))
        assertNull(model(cells=domains-"y"))
        assertNull(model(cells=domains + ("y" to (0..2).flatMap { r ->
            (0..6).map { c -> BoardPosition(r,c) }
        }.toSet())))
    }
}
