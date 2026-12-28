package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class CoachDecisionEngineTest {
    private fun snapshot(
        capturedAt: Long = 10_000L,
        stage: String? = "3-2",
        level: Int? = 5,
        gold: Int? = 42,
        hp: Int? = 72
    ) = GameSnapshot(
        capturedAtMs = capturedAt,
        stage = ObservedValue(stage, if (stage == null) 0f else .96f, ObservationSource.OCR, capturedAt),
        playerLevel = ObservedValue(level, if (level == null) 0f else .96f, ObservationSource.OCR, capturedAt),
        experience = ObservedValue(0, .90f, ObservationSource.OCR, capturedAt),
        gold = ObservedValue(gold, if (gold == null) 0f else .96f, ObservationSource.OCR, capturedAt),
        health = ObservedValue(hp, if (hp == null) 0f else .96f, ObservationSource.OCR, capturedAt),
        shop = emptyList(),
        boardUnits = emptyList(),
        benchUnits = emptyList(),
        inventoryItemIds = emptyList(),
        augmentIds = emptyList(),
        activeTraitIds = emptyList(),
        isCombat = ObservedValue(null, 0f, ObservationSource.OCR, capturedAt)
    )

    @Test fun connectsEconomyPlannerToValidatedCoachActions() {
        val result = CoachDecisionEngine.evaluate(snapshot(), nowMs = 10_500L)
        assertTrue(result.validationIssues.toString(), result.safeToShow)
        assertTrue(result.plan.actions.isNotEmpty())
        assertTrue(result.plan.actions.all {
            it.type in setOf(CoachActionType.LEVEL_UP, CoachActionType.HOLD_GOLD, CoachActionType.NO_ACTION)
        })
        assertTrue(result.plan.rationale.contains("未识别"))
    }

    @Test fun refusesToCreateActionsWhenGoldIsUnknown() {
        val result = CoachDecisionEngine.evaluate(snapshot(gold = null), nowMs = 10_500L)
        assertTrue(result.plan.actions.isEmpty())
        assertFalse(result.safeToShow)
        assertTrue(result.validationIssues.any { it.contains("金币") })
    }

    @Test fun refusesStaleSnapshot() {
        val result = CoachDecisionEngine.evaluate(snapshot(capturedAt = 1_000L), nowMs = 10_000L)
        assertFalse(result.safeToShow)
        assertTrue(result.validationIssues.any { it.contains("过期") })
    }

    @Test fun doesNotEmitUnitSpecificActionsWithoutShopOrBoardEvidence() {
        val result = CoachDecisionEngine.evaluate(snapshot(), nowMs = 10_500L)
        assertFalse(result.plan.actions.any {
            it.type in setOf(CoachActionType.BUY_UNIT, CoachActionType.SELL_UNIT, CoachActionType.EQUIP_ITEM, CoachActionType.MOVE_UNIT)
        })
    }
}
