package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticVolleyEvaluator.End
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.RowOffset
import com.chesscoach.SyntheticVolleyEvaluator.Rules
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import com.chesscoach.SyntheticVolleyEvaluator.TargetPolicy
import org.junit.Assert.assertEquals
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
}
