package com.chesscoach.automation.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SingleStepAgentCoordinatorTest {
    private fun captured(frameId: String, time: Long, gold: Int): CapturedAgentFrame {
        val frame = FrameDescriptor(1280, 576, 0, time, frameId)
        val observation = GameObservation(
            frame, GameScreenState.IN_GAME, null,
            RecognizedValue(gold, 0.99f, "test", frameId), null, null, null,
            listOf(ShopSlotObservation(0, RecognizedValue("champion_a", 0.99f, "test", frameId), RecognizedValue(1, 0.99f, "test", frameId))),
            emptyList(), emptyList()
        )
        return CapturedAgentFrame(observation, CloudFramePayload(frameId, "image/jpeg", "AA==", 1280, 576))
    }

    @Test fun disallowedCloudActionNeverReachesExecutor() = runBlocking {
        var executeCount = 0
        val before = captured("f1", 10_000L, 10)
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource { before },
            executor = AgentActionExecutor { _, _ -> executeCount++; ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", "f2", "ok") },
            isAutomationEnabled = { true }, currentTimeMs = { 10_100L }, gamePatch = "19.2d"
        )
        val result = coordinator.runOneStep("r1", emptyList(), setOf(GameActionType.NO_OP))
        assertEquals("action_not_allowed", result.stoppedReason)
        assertEquals(0, executeCount)
    }

    @Test fun oneStepExecutesAndVerifiesOnlyOneAction() = runBlocking {
        var captureCount = 0
        var executeCount = 0
        val frames = listOf(captured("f1", 10_000L, 10), captured("f2", 10_200L, 9))
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource { frames.getOrNull(captureCount++) },
            executor = AgentActionExecutor { _, _ ->
                executeCount++
                ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture completed")
            },
            isAutomationEnabled = { true }, currentTimeMs = { 10_100L }, gamePatch = "19.2d"
        )
        val result = coordinator.runOneStep("r1", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(1, executeCount)
        assertEquals(VerificationStatus.CONFIRMED, result.verification?.status)
        assertNull(result.stoppedReason)
    }
}