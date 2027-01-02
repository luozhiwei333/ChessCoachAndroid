package com.chesscoach

import com.chesscoach.OfflinePositioningSearch.Placement
import com.chesscoach.OfflinePositioningSearch.Scenario
import com.chesscoach.SyntheticMechanicsSensitivity.Profile
import com.chesscoach.SyntheticVolleyEvaluator.DamagePattern
import com.chesscoach.SyntheticVolleyEvaluator.End
import com.chesscoach.SyntheticVolleyEvaluator.Opponent
import com.chesscoach.SyntheticVolleyEvaluator.RowOffset
import com.chesscoach.SyntheticVolleyEvaluator.Rules
import com.chesscoach.SyntheticVolleyEvaluator.Stats
import org.junit.Assert.*
import org.junit.Test

class SyntheticRowOffsetTest {
    private fun p(id: String, col: Int, row: Int = 0) =
        Placement(id, BoardPosition(row, col), false)
    private val melee = mapOf("a" to Stats(1, 1, 1, 1))
    private val ranged = mapOf("x" to Stats(1, 1, 14, 1))
    private val even = Rules(rowOffset = RowOffset.EVEN_RIGHT)

    @Test fun reachOneMatchesFrontColumnSums() {
        for (j in 0..6) {
            val enemy = Opponent(Scenario(listOf(p("x", j)), 1), ranged)
            for ((rules, sums) in listOf(Rules() to 6..7, even to 5..6)) {
                val model = SyntheticVolleyEvaluator(melee, listOf(enemy), 1, rules)
                for (i in 0..6) {
                    val expected = if (i + j in sums) End.MUTUAL else End.LOSS
                    assertEquals(listOf(expected, expected), model.outcomes(listOf(p("a", i))))
                }
            }
        }
    }

    @Test fun splashUsesTheSameOffsetOnBothTeams() {
        val gun = mapOf("g" to Stats(10, 2, 14, 1))
        val pair = mapOf("a" to Stats(1, 1, 1, 1), "b" to Stats(1, 1, 1, 1))
        val solo = listOf(p("g", 3))
        for (rear in listOf(2, 4)) {
            val units = listOf(p("a", 3), p("b", rear, 1))
            for (base in listOf(Rules(), even)) {
                val rules = base.copy(damagePattern = DamagePattern.TARGET_ADJACENT_HALF)
                val adjacent = (rear == 2) == (base.rowOffset == RowOffset.ODD_RIGHT)
                val attack = SyntheticVolleyEvaluator(gun,
                    listOf(Opponent(Scenario(units, 2), pair)), 1, rules)
                val defend = SyntheticVolleyEvaluator(pair,
                    listOf(Opponent(Scenario(solo, 1), gun)), 1, rules)
                assertEquals(List(2) { if (adjacent) End.WIN else End.UNKNOWN }, attack.outcomes(solo))
                assertEquals(List(2) { if (adjacent) End.LOSS else End.UNKNOWN }, defend.outcomes(units))
            }
        }
    }

    @Test fun crossingTheCenterTradesAnImprovementForARegression() {
        val joint = SyntheticJointFormation.build(melee, ranged,
            mapOf("x" to setOf(BoardPosition(0, 3))), 1, setOf("odd", "even"),
            listOf(Profile("odd", Rules()), Profile("even", even)), independentPriorities = true)!!
        val audit = joint.against(listOf(p("a", 2)))!!.compare(listOf(p("a", 4)))!!
        assertEquals(1, audit.improved)
        assertEquals(1, audit.worsened)
        assertFalse(audit.dominates)
    }
}
