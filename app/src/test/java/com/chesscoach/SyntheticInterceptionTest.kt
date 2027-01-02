package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticVolleyEvaluator.End
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.RowOffset
import com.chesscoach.SyntheticVolleyEvaluator.Rules
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import com.chesscoach.SyntheticVolleyEvaluator.TargetPolicy
import org.junit.Assert.*
import com.chesscoach.SyntheticMechanicsSensitivity.Profile
import org.junit.Test

class SyntheticInterceptionTest {
    private val direct = Rules(targeting = TargetPolicy.FARTHEST_IN_REACH)
    private val ray = direct.copy(interceptCenters = true)

    private fun fight(rules: Rules, column: Int, swap: Boolean = false) : List<End>? {
        val rear = if (rules.rowOffset == RowOffset.ODD_RIGHT) 2 else 4
        val gun = Opponent(Scenario(listOf(Placement("a", BoardPosition(0, column), false)), 1),
            mapOf("a" to Stats(5, 2, 14, 1)))
        val pair = Opponent(Scenario(listOf(Placement("x", BoardPosition(0, 3), false),
            Placement("y", BoardPosition(1, rear), false)), 2),
            mapOf("x" to Stats(1, 1, 14, 64), "y" to Stats(2, 2, 14, 1)))
        val own = if (swap) pair else gun
        val enemy = if (swap) gun else pair
        return SyntheticVolleyEvaluator(own.stats, listOf(enemy), 2, rules).outcomes(own.board.units)
    }

    @Test fun deadBlockerDoesNotStopSecondVolley() {
        // Tick zero costs the gun 3 HP. Surviving rear deals 2 on tick one.
        assertEquals(List(2) { End.WIN }, fight(direct, 3))
        assertEquals(List(2) { End.MUTUAL }, fight(ray, 3))
    }

    @Test fun lateralStepClearsRayForBothOffsets() {
        for (offset in RowOffset.values()) {
            val model = ray.copy(rowOffset = offset)
            assertEquals(List(2) { End.MUTUAL }, fight(model, 3))
            assertEquals(List(2) { End.WIN }, fight(model, if (offset == RowOffset.ODD_RIGHT) 2 else 4))
        }
    }

    @Test fun enemyShooterUsesRotatedFrame() {
        assertEquals(List(2) { End.MUTUAL }, fight(ray, 3, true))
        assertEquals(List(2) { End.LOSS }, fight(ray, 2, true))
    }

    private fun lineup(row: Int, col: Int) =
        listOf(Placement("a", BoardPosition(row, col), false))

    private fun joint(includeRay: Boolean): SyntheticJointFormation {
        val profiles = RowOffset.values().flatMap { offset ->
            val base = direct.copy(rowOffset = offset)
            val straight = Profile("direct-" + offset.name, base)
            if (includeRay) listOf(straight, Profile("ray-" + offset.name,
                base.copy(interceptCenters = true))) else listOf(straight)
        }
        return SyntheticJointFormation.build(
            mapOf("a" to Stats(5, 2, 14, 1)),
            mapOf("x" to Stats(1, 1, 14, 64), "y" to Stats(2, 2, 14, 1)),
            mapOf("x" to setOf(BoardPosition(0, 0)),
                  "y" to setOf(BoardPosition(1, 0), BoardPosition(1, 1))),
            2, profiles.map { it.name }.toSet(), profiles, independentPriorities = true)!!
    }

    @Test fun higherAggregateCanHideTwoInterceptionRegressions() {
        val start = lineup(0, 0)
        val move = lineup(0, 5)
        val straight = joint(false).against(start)!!.compare(move)!!
        assertTrue(straight.dominates)
        assertEquals(2, straight.improved)
        assertEquals(6, straight.tied)
        val guard = joint(true).against(start)!!
        val audit = guard.compare(move)!!
        assertTrue(audit.after > audit.before)
        assertEquals(4, audit.improved)
        assertEquals(10, audit.tied)
        assertEquals(2, audit.worsened)
        assertFalse(audit.dominates)
        assertEquals(-2.0, guard.score(move)!!, 0.0)
    }

    @Test fun guardedSearchAgreesWithIndependentDoubledCoordinateEnumeration() {
        val start = lineup(0, 0)
        val guard = joint(true).against(start)!!
        // Wins out of 16; -1 denotes any regression. Others are mutual deaths.
        val oracle = listOf(
            listOf(8, 8, 8, 8, 8, -1, -1),
            listOf(8, 8, 8, 8, 10, -1, 16),
            listOf(8, 8, 8, 8, -1, 16, 16),
            listOf(8, 8, 8, 10, -1, 16, 16))
        for (row in 0..3) for (col in 0..6) {
            val wins = oracle[row][col]
            val expected = when (wins) {
                -1 -> -2.0
                16 -> 1.125
                else -> wins / 128.0
            }
            assertEquals(expected, guard.score(lineup(row, col))!!, 0.0)
        }
        val result = OfflinePositioningBeamSearch.exactSmall(Scenario(start, 1), guard)!!
        assertFalse(result.truncated)
        assertEquals(28, result.evaluations)
        assertEquals(1.125, result.best, 0.0)
        val chosen = guard.compare(result.units)!!
        assertTrue(chosen.dominates)
        assertEquals(8, chosen.improved)
    }
}
