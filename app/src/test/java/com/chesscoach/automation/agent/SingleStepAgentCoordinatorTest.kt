package com.chesscoach.automation.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SingleStepAgentCoordinatorTest {
    private fun captured(frameId: String, time: Long, gold: Int, sessionId: String = "session-1"): CapturedAgentFrame {
        val frame = FrameDescriptor(1280, 576, 0, time, frameId)
        val observation = GameObservation(
            frame, GameScreenState.IN_GAME, RecognizedValue("2-1",0.99f,"test",frameId),
            RecognizedValue(gold, 0.99f, "test", frameId), null, null, null,
            listOf(ShopSlotObservation(0, RecognizedValue("champion_a", 0.99f, "test", frameId), RecognizedValue(1, 0.99f, "test", frameId))),
            (if (frameId == "f2") listOf("owned", "champion_a") else listOf("owned")).map { id ->
                BoardUnitObservation(
                    championId = RecognizedValue(id, 0.99f, "test", frameId),
                    starLevel = null,
                    boardPosition = null
                )
            },
            emptyList(),
            true
        )
        return CapturedAgentFrame(observation, CloudFramePayload(frameId, "image/jpeg", "AA==", 1280, 576), sessionId)
    }

    @Test fun disallowedCloudActionNeverReachesExecutor() = runBlocking {
        var executeCount = 0
        val before = captured("f1", 10_000L, 10)
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource { before },
            executor = AgentActionExecutor { _, _, _ -> executeCount++; ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", "f2", "ok") },
            currentCaptureSessionId = { "session-1" }, isAutomationEnabled = { true }, currentTimeMs = { 10_100L }, gamePatch = "19.2d", isNetworkAvailable = { true }
        )
        val result = coordinator.runOneStep("r1", emptyList(), setOf(GameActionType.NO_OP))
        assertEquals("action_not_allowed", result.stoppedReason)
        assertEquals(0, executeCount)
    }

    @Test fun oneStepExecutesAndVerifiesOnlyOneAction() = runBlocking {
        var captureCount = 0
        var executeCount = 0
        val diagnostics = mutableListOf<AgentDiagnosticEvent>()
        val frames = listOf(captured("f1", 10_000L, 10), captured("f2", 10_200L, 9))
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource { frames.getOrNull(captureCount++) },
            executor = AgentActionExecutor { _, _, _ ->
                executeCount++
                ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture completed")
            },
            currentCaptureSessionId = { "session-1" },
            isAutomationEnabled = { true }, currentTimeMs = { if (captureCount > 1) 10_300L else 10_100L }, gamePatch = "19.2d", isNetworkAvailable = { true },
            recordDiagnostic = { diagnostics.add(it) }
        )
        val result = coordinator.runOneStep("r1", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(1, executeCount)
        assertEquals(VerificationStatus.CONFIRMED, result.verification?.status)
        assertNull(result.stoppedReason)
        assertEquals(
            listOf("decision_accepted", "executor_completed", "action_confirmed"),
            diagnostics.map { it.reasonCode }
        )
    }

    @Test fun coordinatorBindsFreshPostActionFrameWhenExecutorCannotKnowItsId() = runBlocking {
        var captureCount = 0
        val frames = listOf(captured("f1", 10_000L, 10), captured("f2", 10_200L, 9))
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource { frames.getOrNull(captureCount++) },
            executor = AgentActionExecutor { _, _, _ ->
                ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", null, "gesture completed")
            },
            currentCaptureSessionId = { "session-1" },
            isAutomationEnabled = { true }, currentTimeMs = { if (captureCount > 1) 10_300L else 10_100L }, gamePatch = "19.2d", isNetworkAvailable = { true }
        )
        val result = coordinator.runOneStep("r2", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(VerificationStatus.CONFIRMED, result.verification?.status)
        assertNull(result.stoppedReason)
    }

    @Test fun postActionCaptureExceptionReturnsInconclusiveInsteadOfEscaping() = runBlocking {
        var captureCount = 0
        var executeCount = 0
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource {
                if (captureCount++ == 0) captured("f1", 10_000L, 10)
                else throw IllegalStateException("capture failed")
            },
            executor = AgentActionExecutor { _, _, _ ->
                executeCount++
                ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", null, "gesture completed")
            },
            currentCaptureSessionId = { "session-1" },
            isAutomationEnabled = { true },
            currentTimeMs = { 10_100L },
            gamePatch = "19.2d",
            isNetworkAvailable = { true }
        )
        val result = coordinator.runOneStep("post-capture-error", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(1, executeCount)
        assertEquals(VerificationStatus.INCONCLUSIVE, result.verification?.status)
        assertEquals("missing_after_frame", result.verification?.reason)
        assertEquals("action_not_confirmed:missing_after_frame", result.stoppedReason)
    }

    @Test fun sessionChangeDuringCloudDecisionBlocksExecution() = runBlocking {
        var currentSession = "session-1"
        var executeCount = 0
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider {
                currentSession = "session-2"
                CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false)
            },
            observations = AgentObservationSource { captured("f1", 10_000L, 10) },
            executor = AgentActionExecutor { _, _, _ -> executeCount++; ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", "f2", "gesture") },
            currentCaptureSessionId = { currentSession },
            isAutomationEnabled = { true },
            currentTimeMs = { 10_100L },
            gamePatch = "19.2d",
            isNetworkAvailable = { true }
        )
        val result = coordinator.runOneStep("session-change", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals("capture_session_changed_during_decision", result.stoppedReason)
        assertEquals(0, executeCount)
    }

    @Test fun sessionChangeDuringExecutionIsInconclusiveAndSkipsVerificationCapture() = runBlocking {
        var currentSession = "session-1"
        var captureCount = 0
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource {
                captureCount++
                captured("f1", 10_000L, 10)
            },
            executor = AgentActionExecutor { _, _, _ ->
                currentSession = "session-2"
                ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", null, "gesture")
            },
            currentCaptureSessionId = { currentSession },
            isAutomationEnabled = { true },
            currentTimeMs = { 10_100L },
            gamePatch = "19.2d",
            isNetworkAvailable = { true }
        )
        val result = coordinator.runOneStep("session-change-exec", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(VerificationStatus.INCONCLUSIVE, result.verification?.status)
        assertEquals("capture_session_changed_during_execution", result.verification?.reason)
        assertEquals(1, captureCount)
    }

    @Test fun offlineNetworkBlocksBeforeScreenCapture() = runBlocking {
        var captureCount = 0
        var cloudCount = 0
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { cloudCount++; CloudDecisionResponse(it.requestId, PlannedGameAction("noop", GameActionType.NO_OP, rationale = "test", basedOnFrameId = "f1"), "wait", emptyList(), false) },
            observations = AgentObservationSource { captureCount++; captured("f1", 10_000L, 10) },
            executor = AgentActionExecutor { _, _, _ -> throw AssertionError("must not execute") },
            currentCaptureSessionId = { "session-1" },
            isAutomationEnabled = { true },
            currentTimeMs = { 10_100L },
            gamePatch = "19.2d",
            isNetworkAvailable = { false }
        )
        val result = coordinator.runOneStep("offline", emptyList(), setOf(GameActionType.NO_OP))
        assertEquals("network_unavailable_before_capture", result.stoppedReason)
        assertEquals(0, captureCount)
        assertEquals(0, cloudCount)
    }

    @Test fun networkLossAfterCloudDecisionBlocksActionExecution() = runBlocking {
        var networkChecks = 0
        var executeCount = 0
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource { captured("f1", 10_000L, 10) },
            executor = AgentActionExecutor { _, _, _ -> executeCount++; throw AssertionError("must not execute") },
            currentCaptureSessionId = { "session-1" },
            isAutomationEnabled = { true },
            currentTimeMs = { 10_100L },
            gamePatch = "19.2d",
            isNetworkAvailable = { ++networkChecks == 1 }
        )
        val result = coordinator.runOneStep("drop", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals("network_lost_before_execution", result.stoppedReason)
        assertEquals(0, executeCount)
    }

    @Test fun verificationCannotUseAnotherSessionsFrameEvenWithSameActiveSession() = runBlocking {
        val action = PlannedGameAction("a1", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f1")
        val frames = listOf(captured("f1", 10_000L, 10), captured("f2", 10_200L, 9, "old")).iterator()
        val coordinator = SingleStepAgentCoordinator(
            cloud = CloudDecisionProvider { CloudDecisionResponse(it.requestId, action, "buy", emptyList(), false) },
            observations = AgentObservationSource { frames.next() },
            executor = AgentActionExecutor { _, _, session ->
                assertEquals("session-1", session)
                ActionExecutionReport("a1", ActionExecutionStatus.EXECUTED, "f1", null, "gesture")
            },
            currentCaptureSessionId = { "session-1" }, isAutomationEnabled = { true },
            currentTimeMs = { 10_100L }, gamePatch = "19.2d", isNetworkAvailable = { true }
        )
        val result = coordinator.runOneStep("verify-session", emptyList(), setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(VerificationStatus.INCONCLUSIVE, result.verification?.status)
        assertEquals("capture_session_changed_during_verification", result.stoppedReason)
    }

    @Test fun postGestureVerificationRejectsPreCompletionCaptureEvenWithPlausibleGoldAndUnitDelta() = runBlocking {
        var captures=0
        var now=10_100L
        val action=PlannedGameAction("a1",GameActionType.BUY_SHOP_SLOT,0,rationale="test",basedOnFrameId="f1")
        val coordinator=SingleStepAgentCoordinator(
            cloud=CloudDecisionProvider{CloudDecisionResponse(it.requestId,action,"buy",emptyList(),false)},
            observations=AgentObservationSource {
                if (captures++ == 0) captured("f1",10_000L,10)
                else { now=10_300L; captured("f2",10_150L,9) }
            },
            executor=AgentActionExecutor { _,_,_ ->
                now=10_200L
                ActionExecutionReport("a1",ActionExecutionStatus.EXECUTED,"f1","f2","gesture")
            },currentCaptureSessionId={"session-1"},isAutomationEnabled={true},currentTimeMs={now},
            gamePatch="19.2d",isNetworkAvailable={true})
        val result=coordinator.runOneStep("pre-completion",emptyList(),setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(VerificationStatus.INCONCLUSIVE,result.verification?.status)
        assertEquals("after_frame_not_post_execution_or_stale",result.stoppedReason)
    }

    @Test fun pauseDuringExecutionCannotBeTreatedAsSuccessfulCycle() = runBlocking {
        var enabled=true
        var captures=0
        val action=PlannedGameAction("a1",GameActionType.BUY_SHOP_SLOT,0,rationale="test",basedOnFrameId="f1")
        val coordinator=SingleStepAgentCoordinator(
            cloud=CloudDecisionProvider{CloudDecisionResponse(it.requestId,action,"buy",emptyList(),false)},
            observations=AgentObservationSource { captures++; captured("f1",10_000L,10) },
            executor=AgentActionExecutor { _,_,_ ->
                enabled=false
                ActionExecutionReport("a1",ActionExecutionStatus.EXECUTED,"f1",null,"gesture")
            },currentCaptureSessionId={"session-1"},isAutomationEnabled={enabled},currentTimeMs={10_100L},
            gamePatch="19.2d",isNetworkAvailable={true})
        val result=coordinator.runOneStep("pause-execute",emptyList(),setOf(GameActionType.BUY_SHOP_SLOT))
        assertEquals(VerificationStatus.INCONCLUSIVE,result.verification?.status)
        assertEquals("permission_or_network_lost_during_execution",result.stoppedReason)
        assertEquals(1,captures)
    }
}
