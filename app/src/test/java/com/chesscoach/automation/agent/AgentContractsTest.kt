package com.chesscoach.automation.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentContractsTest {
    private fun observation(
        screen: GameScreenState = GameScreenState.IN_GAME,
        frameId: String = "f1",
        gold: RecognizedValue<Int>? = RecognizedValue(10, 0.99f, "test", frameId),
        shop: List<ShopSlotObservation> = listOf(
            ShopSlotObservation(0, RecognizedValue("champion_a", 0.99f, "test", frameId), RecognizedValue(1, 0.99f, "test", frameId))
        )
    ) = GameObservation(
        FrameDescriptor(1280, 576, 0, 10_000L, frameId), screen, RecognizedValue("2-1",.99f,"test",frameId), gold, null, null, null, shop, emptyList(), emptyList()
    )

    @Test fun normalizedPointUsesActualFrameDimensions() {
        assertEquals(PixelPoint(640, 288), NormalizedPoint(0.5f, 0.5f).toPixel(FrameDescriptor(1280, 576, 0, 1L, "f")))
    }

    @Test fun rejectsShopBuyWhenGoldIsUnknown() {
        val obs = observation(gold = null)
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        assertEquals(ActionGateResult.Rejected("unknown_gold"), ActionPreconditionGate.validate(obs, action, 10_100L))
    }

    @Test fun rejectsActionBasedOnOldFrame() {
        val obs = observation()
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "old")
        assertEquals(ActionGateResult.Rejected("frame_mismatch"), ActionPreconditionGate.validate(obs, action, 10_100L))
    }

    @Test fun rejectsShopBuyWithImpossibleCost() {
        val obs = observation(shop = listOf(
            ShopSlotObservation(0, RecognizedValue("champion_a", 0.99f, "test", "f1"), RecognizedValue(0, 0.99f, "test", "f1"))
        ))
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        assertEquals(
            ActionGateResult.Rejected("invalid_shop_cost"),
            ActionPreconditionGate.validate(obs, action, 10_100L)
        )
    }

    @Test fun allowsGroundedShopBuy() {
        val obs = observation()
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        assertTrue(ActionPreconditionGate.validate(obs, action, 10_100L) is ActionGateResult.Allowed)
    }

    @Test fun rejectsStaleFrame() {
        val obs = observation()
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        assertEquals(ActionGateResult.Rejected("stale_frame"), ActionPreconditionGate.validate(obs, action, 12_000L))
    }

    @Test fun rejectsObservationValuesFromAnotherFrame() {
        val obs = observation(gold = RecognizedValue(10, 0.99f, "test", "old-frame"))
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        assertEquals(ActionGateResult.Rejected("stale_gold_observation"), ActionPreconditionGate.validate(obs, action, 10_100L))
    }

    @Test fun rejectsMalformedCloudImagePayload() {
        try {
            CloudFramePayload("f1", "image/jpeg", "not-base64!", 1280, 576)
            throw AssertionError("Expected malformed payload rejection")
        } catch (_: IllegalArgumentException) { }
    }


    @Test fun blocksUnimplementedActionPreconditions() {
        val obs = observation()
        val action = PlannedGameAction("xp", GameActionType.BUY_XP, rationale = "test", basedOnFrameId = "f1")
        assertEquals(ActionGateResult.Rejected("action_preconditions_not_implemented"), ActionPreconditionGate.validate(obs, action, 10_100L))
    }


    @Test fun purchaseRequiresSameFrameReliableStage() {
        val action=PlannedGameAction("buy",GameActionType.BUY_SHOP_SLOT,0,rationale="test",basedOnFrameId="f1")
        assertEquals(ActionGateResult.Rejected("purchase_stage_unverified"),
            ActionPreconditionGate.validate(observation().copy(stage=null),action,10_100L))
        assertEquals(ActionGateResult.Rejected("purchase_stage_unverified"),
            ActionPreconditionGate.validate(observation().copy(stage=RecognizedValue("2-1",.99f,"test","old")),action,10_100L))
    }
}