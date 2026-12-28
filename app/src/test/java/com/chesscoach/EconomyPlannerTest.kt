package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EconomyPlannerTest {
    private fun verifiedRules() = EconomyPlanner.Rules(
        gameSetId = "19", gamePatch = "19.2d", locale = "zh_CN", region = "CN",
        sourceRef = "unit-test-fixture", verifiedForTarget = true
    )

    @Test fun unverifiedDefaultsFailClosed() {
        val actions = EconomyPlanner.plan(EconomyPlanner.State("4-1", 6, 40, 28), rules = verifiedRules())
        assertTrue(actions.isEmpty())
    }

    @Test
    fun lowHealthPrioritizesStabilizationAndSuppressesSaving() {
        val actions = EconomyPlanner.plan(EconomyPlanner.State("4-1", 6, 40, 28), rules = verifiedRules())
        assertTrue(actions.any { it.type == EconomyPlanner.ActionType.STABILIZE })
        assertTrue(actions.any { it.type == EconomyPlanner.ActionType.LEVEL })
        assertFalse(actions.any { it.type == EconomyPlanner.ActionType.SAVE })
    }

    @Test
    fun safeEconomyCalculatesInterestCap() {
        val actions = EconomyPlanner.plan(EconomyPlanner.State("4-5", 8, 58, 70), rules = verifiedRules())
        val save = actions.single { it.type == EconomyPlanner.ActionType.SAVE }
        assertTrue(save.explanation.contains("+5"))
    }

    @Test
    fun buyAndRollRequireReliableCompositionContext() {
        val state = EconomyPlanner.State("4-1", 7, 50, 70)
        val unknown = EconomyPlanner.plan(state, rules = verifiedRules())
        assertFalse(unknown.any { it.type == EconomyPlanner.ActionType.BUY })
        assertFalse(unknown.any { it.type == EconomyPlanner.ActionType.ROLL })
        val context = EconomyPlanner.CompositionContext(
            namedRatio = 1f, missingCore = listOf("核心甲"),
            shopHits = listOf("核心甲", "补充乙"), coreUnits = setOf("核心甲")
        )
        val actions = EconomyPlanner.plan(state, context, verifiedRules())
        assertEquals(1, actions.count { it.type == EconomyPlanner.ActionType.BUY && it.target == "核心甲" })
        assertTrue(actions.any { it.type == EconomyPlanner.ActionType.ROLL })
    }

    @Test
    fun lowNamedRatioBlocksCompositionDependentActions() {
        val context = EconomyPlanner.CompositionContext(
            namedRatio = 0.2f, missingCore = listOf("核心甲"),
            shopHits = listOf("核心甲"), coreUnits = setOf("核心甲")
        )
        val actions = EconomyPlanner.plan(EconomyPlanner.State("4-1", 7, 50, 70), context, verifiedRules())
        assertFalse(actions.any { it.type == EconomyPlanner.ActionType.BUY })
        assertFalse(actions.any { it.type == EconomyPlanner.ActionType.ROLL })
    }
}
