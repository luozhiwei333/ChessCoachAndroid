package com.chesscoach.automation.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class ActionResultVerifierTest {
    private fun obs(frame: String, gold: Int, shopIds: List<String?> = listOf("a", "b", "c", "d", "e")) = GameObservation(
        FrameDescriptor(1280, 576, 0, if (frame == "f1") 1000L else 2000L, frame), GameScreenState.IN_GAME, null,
        RecognizedValue(gold, 0.99f, "test", frame), null, null, null,
        shopIds.mapIndexed { index, id -> ShopSlotObservation(index, id?.let { RecognizedValue(it, 0.99f, "test", frame) }, RecognizedValue(1, 0.99f, "test", frame)) },
        emptyList(), emptyList()
    )

    @Test fun purchaseRequiresObservedGoldDecrease() {
        val before = obs("f1", 10)
        val after = obs("f2", 9)
        val action = PlannedGameAction("buy-1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "buy", basedOnFrameId = "f1")
        val report = ActionExecutionReport("buy-1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture accepted")
        assertEquals(VerificationStatus.CONFIRMED, ActionResultVerifier.verify(action, report, before, after).status)
    }

    @Test fun unchangedGoldDoesNotConfirmPurchase() {
        val before = obs("f1", 10)
        val after = obs("f2", 10)
        val action = PlannedGameAction("buy-1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "buy", basedOnFrameId = "f1")
        val report = ActionExecutionReport("buy-1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture accepted")
        assertEquals(VerificationStatus.NOT_CONFIRMED, ActionResultVerifier.verify(action, report, before, after).status)
    }

    @Test fun lowConfidencePurchaseEvidenceCannotConfirmAction() {
        val reliableBefore = obs("f1", 10)
        val lowConfidenceGold = reliableBefore.copy(
            gold = RecognizedValue(10, 0.60f, "test", "f1")
        )
        val lowConfidenceCost = reliableBefore.copy(
            shop = reliableBefore.shop.map { slot ->
                if (slot.slot == 0) slot.copy(
                    cost = RecognizedValue(1, 0.60f, "test", "f1")
                ) else slot
            }
        )
        val after = obs("f2", 9)
        val action = PlannedGameAction("buy-1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "buy", basedOnFrameId = "f1")
        val report = ActionExecutionReport("buy-1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture accepted")
        assertEquals(
            VerificationStatus.INCONCLUSIVE,
            ActionResultVerifier.verify(action, report, lowConfidenceGold, after).status
        )
        assertEquals(
            VerificationStatus.INCONCLUSIVE,
            ActionResultVerifier.verify(action, report, lowConfidenceCost, after).status
        )
    }

    @Test fun mismatchedBeforeFrameProvenanceCannotConfirmPurchase() {
        val before = obs("f1", 10)
        val after = obs("f2", 9)
        val action = PlannedGameAction("buy-1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "buy", basedOnFrameId = "other-frame")
        val report = ActionExecutionReport("buy-1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture accepted")
        assertEquals(
            VerificationStatus.INCONCLUSIVE,
            ActionResultVerifier.verify(action, report, before, after).status
        )
        val mismatchedReport = report.copy(beforeFrameId = "other-frame")
        val validAction = action.copy(basedOnFrameId = "f1")
        assertEquals(
            VerificationStatus.INCONCLUSIVE,
            ActionResultVerifier.verify(validAction, mismatchedReport, before, after).status
        )
    }

    @Test fun postActionFrameMustBeChronologicallyNewer() {
        val before = obs("f1", 10)
        val after = obs("f2", 9).copy(
            frame = FrameDescriptor(1280, 576, 0, 1000L, "f2")
        )
        val action = PlannedGameAction("buy-1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "buy", basedOnFrameId = "f1")
        val report = ActionExecutionReport("buy-1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture accepted")
        assertEquals(
            VerificationStatus.INCONCLUSIVE,
            ActionResultVerifier.verify(action, report, before, after).status
        )
    }

    @Test fun xpPurchaseNeedsGoldAndExperienceOrLevelEvidence() {
        val before = obs("f1", 10).copy(
            experience = RecognizedValue(2, 0.99f, "test", "f1"),
            level = RecognizedValue(5, 0.99f, "test", "f1")
        )
        val goldOnlyAfter = obs("f2", 8).copy(
            experience = RecognizedValue(2, 0.99f, "test", "f2"),
            level = RecognizedValue(5, 0.99f, "test", "f2")
        )
        val xpAfter = goldOnlyAfter.copy(experience = RecognizedValue(6, 0.99f, "test", "f2"))
        val action = PlannedGameAction("xp-1", GameActionType.BUY_XP, rationale = "buy xp", basedOnFrameId = "f1")
        val report = ActionExecutionReport("xp-1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture accepted")
        assertEquals(
            VerificationStatus.INCONCLUSIVE,
            ActionResultVerifier.verify(action, report, before, goldOnlyAfter).status
        )
        assertEquals(
            VerificationStatus.CONFIRMED,
            ActionResultVerifier.verify(action, report, before, xpAfter).status
        )
    }

    @Test fun refreshCannotBeConfirmedFromUncertainShopNames() {
        val before = obs("f1", 10)
        val after = obs("f2", 10, listOf("x", "y", "z", "u", "v")).copy(
            shop = obs("f2", 10, listOf("x", "y", "z", "u", "v")).shop.map { slot ->
                if (slot.slot == 2) slot.copy(
                    championId = RecognizedValue("z", 0.55f, "test", "f2")
                ) else slot
            }
        )
        val action = PlannedGameAction("refresh-1", GameActionType.REFRESH_SHOP, rationale = "refresh", basedOnFrameId = "f1")
        val report = ActionExecutionReport("refresh-1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture accepted")
        assertEquals(
            VerificationStatus.INCONCLUSIVE,
            ActionResultVerifier.verify(action, report, before, after).status
        )
    }

    @Test fun providerMustBeS19MainlandChina() {
        try {
            CloudDecisionRequest("r1", productId = "tft_cn", gamePatch = "19.2d", frame = FrameDescriptor(1, 1, 0, 1, "f"), frameImage = CloudFramePayload("f", "image/jpeg", "AA==", 1, 1), screenState = GameScreenState.IN_GAME, recentMemory = emptyList(), observation = obs("f", 1), allowedActions = setOf(GameActionType.NO_OP))
            throw AssertionError("Expected product admission rejection")
        } catch (_: IllegalArgumentException) { }
    }
}