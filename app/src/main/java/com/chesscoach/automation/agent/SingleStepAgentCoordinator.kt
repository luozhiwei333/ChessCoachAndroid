package com.chesscoach.automation.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CapturedAgentFrame(
    val observation: GameObservation,
    val image: CloudFramePayload,
    val captureSessionId: String
) {
    init {
        require(observation.frame.frameId == image.frameId)
        require(observation.frame.width == image.width && observation.frame.height == image.height)
        require(captureSessionId.isNotBlank())
    }
}

fun interface AgentObservationSource {
    suspend fun capture(): CapturedAgentFrame?
}

fun interface AgentActionExecutor {
    suspend fun execute(
        action: PlannedGameAction,
        frame: FrameDescriptor,
        captureSessionId: String
    ): ActionExecutionReport
}

data class AgentCycleResult(
    val action: PlannedGameAction?,
    val strategicSummary: String,
    val verification: ActionVerification?,
    val stoppedReason: String?
)

/**
 * Executes exactly one cloud-planned action per call. It never runs a background
 * loop: callers must explicitly request the next cycle after inspecting the result.
 * Concrete Android capture and AccessibilityService adapters are intentionally
 * injected, keeping this coordinator testable and fail-closed.
 */
class SingleStepAgentCoordinator(
    private val cloud: CloudDecisionProvider,
    private val observations: AgentObservationSource,
    private val executor: AgentActionExecutor,
    private val currentCaptureSessionId: () -> String?,
    private val isAutomationEnabled: () -> Boolean,
    private val currentTimeMs: () -> Long,
    private val gamePatch: String,
    private val isNetworkAvailable: () -> Boolean,
    private val recordDiagnostic: (AgentDiagnosticEvent) -> Unit = {}
) {
    private val cycleMutex = Mutex()

    suspend fun runOneStep(
        requestId: String,
        recentMemory: List<MatchMemoryEntry>,
        allowedActions: Set<GameActionType>
    ): AgentCycleResult = cycleMutex.withLock {
        if (!isAutomationEnabled()) return@withLock stopped("automation_disabled")
        if (!isNetworkAvailable()) return@withLock stopped("network_unavailable_before_capture")
        if (allowedActions.isEmpty()) return@withLock stopped("no_allowed_actions")
        val captured = observations.capture() ?: return@withLock stopped("initial_capture_unavailable")
        val before = captured.observation
        val captureSessionId = captured.captureSessionId
        if (currentCaptureSessionId() != captureSessionId) {
            return@withLock stopped("capture_session_changed_after_capture")
        }
        if (before.screenState != GameScreenState.IN_GAME) return@withLock stopped("not_in_game")
        val request = try {
            CloudDecisionRequest(
                requestId = requestId,
                gamePatch = gamePatch,
                frame = before.frame,
                frameImage = captured.image,
                screenState = before.screenState,
                recentMemory = recentMemory.takeLast(30),
                observation = before,
                allowedActions = allowedActions
            )
        } catch (e: IllegalArgumentException) {
            return@withLock stopped("request_rejected:${e.message ?: "invalid_request"}")
        }
        val decision = try { cloud.decide(request) } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock stopped("cloud_decision_failed:${e.message ?: "unknown"}")
        }
        if (currentCaptureSessionId() != captureSessionId) {
            return@withLock stopped("capture_session_changed_during_decision")
        }
        if (decision.requestId != requestId) return@withLock stopped("cloud_request_id_mismatch")
        if (decision.requiresFreshObservation) return@withLock stopped("cloud_requires_fresh_observation")
        if (decision.action.type !in allowedActions) return@withLock stopped("action_not_allowed")
        if (!isNetworkAvailable()) return@withLock stopped("network_lost_before_execution")
        if (!isAutomationEnabled()) return@withLock stopped("automation_disabled_before_execution")
        when (val gate = ActionPreconditionGate.validate(before, decision.action, currentTimeMs())) {
            is ActionGateResult.Rejected -> return@withLock stopped("precondition:${gate.reason}")
            ActionGateResult.Allowed -> Unit
        }
        if (currentCaptureSessionId() != captureSessionId) {
            return@withLock stopped("capture_session_changed_before_execution", decision.action, decision.strategicSummary)
        }
        recordDiagnosticSafely(AgentDiagnosticEvent.Category.DECISION, AgentDiagnosticEvent.Outcome.SUCCEEDED, "decision_accepted", decision.action.type)
        if (decision.action.type == GameActionType.NO_OP) {
            return@withLock AgentCycleResult(decision.action, decision.strategicSummary, ActionVerification(VerificationStatus.CONFIRMED, "no_op"), null)
        }
        val report = try { executor.execute(decision.action, before.frame, captureSessionId) } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock stopped("executor_failed:${e.message ?: "unknown"}", decision.action, decision.strategicSummary)
        }
        val completedAtEpochMs = currentTimeMs()
        if (currentCaptureSessionId() != captureSessionId) {
            return@withLock AgentCycleResult(
                decision.action,
                decision.strategicSummary,
                ActionVerification(VerificationStatus.INCONCLUSIVE, "capture_session_changed_during_execution"),
                "capture_session_changed_during_execution"
            )
        }
        recordDiagnosticSafely(
            AgentDiagnosticEvent.Category.EXECUTION,
            when (report.status) {
                ActionExecutionStatus.REJECTED -> AgentDiagnosticEvent.Outcome.REJECTED
                ActionExecutionStatus.FAILED -> AgentDiagnosticEvent.Outcome.FAILED
                ActionExecutionStatus.UNKNOWN -> AgentDiagnosticEvent.Outcome.UNKNOWN
                ActionExecutionStatus.EXECUTED -> AgentDiagnosticEvent.Outcome.SUCCEEDED
            },
            when (report.status) {
                ActionExecutionStatus.REJECTED -> "executor_rejected"
                ActionExecutionStatus.FAILED -> "executor_failed"
                ActionExecutionStatus.UNKNOWN -> "executor_outcome_unknown"
                ActionExecutionStatus.EXECUTED -> "executor_completed"
            },
            decision.action.type
        )
        if (report.actionId != decision.action.actionId || report.beforeFrameId != before.frame.frameId) {
            return@withLock AgentCycleResult(decision.action, decision.strategicSummary, ActionVerification(VerificationStatus.INCONCLUSIVE, "execution_report_mismatch"), "execution_report_mismatch")
        }
        if (report.status == ActionExecutionStatus.REJECTED || report.status == ActionExecutionStatus.FAILED) {
            return@withLock AgentCycleResult(decision.action, decision.strategicSummary, ActionVerification(VerificationStatus.NOT_CONFIRMED, "executor_did_not_complete"), "executor_did_not_complete")
        }
        fun inconclusive(reason: String) = AgentCycleResult(decision.action,
            decision.strategicSummary, ActionVerification(VerificationStatus.INCONCLUSIVE, reason), reason)
        if (report.status == ActionExecutionStatus.UNKNOWN) {
            return@withLock inconclusive("executor_outcome_unknown")
        }
        if (!isAutomationEnabled() || !isNetworkAvailable()) {
            return@withLock inconclusive("permission_or_network_lost_during_execution")
        }
        if (completedAtEpochMs < before.frame.capturedAtEpochMs) {
            return@withLock inconclusive("clock_changed_during_execution")
        }
        val after = try {
            observations.capture()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The gesture may already have reached the game. A failed verification
            // capture must never escape as an apparent success or trigger a retry.
            null
        }
        // The coordinator owns the post-action capture, so it must bind that exact
        // fresh frame to the execution report when the executor cannot know its ID.
        // Preserve any executor-supplied ID so mismatches remain fail-closed.
        if (after != null &&
            (after.captureSessionId != captureSessionId || currentCaptureSessionId() != captureSessionId)
        ) {
            return@withLock AgentCycleResult(
                decision.action,
                decision.strategicSummary,
                ActionVerification(VerificationStatus.INCONCLUSIVE, "capture_session_changed_during_verification"),
                "capture_session_changed_during_verification"
            )
        }
        if (!isAutomationEnabled() || !isNetworkAvailable()) {
            return@withLock inconclusive("permission_or_network_lost_during_verification")
        }
        if (after != null) {
            val capturedAt = after.observation.frame.capturedAtEpochMs
            val now = currentTimeMs()
            // A different frame ID alone could be a screenshot captured during
            // cloud deliberation or the gesture, not a post-execution observation.
            if (capturedAt <= completedAtEpochMs || now-capturedAt !in 0L..1_500L) {
                return@withLock inconclusive("after_frame_not_post_execution_or_stale")
            }
        }
        val reportWithObservedAfterFrame = if (report.afterFrameId == null && after != null) {
            report.copy(afterFrameId = after.observation.frame.frameId)
        } else report
        val verification = ActionResultVerifier.verify(
            decision.action, reportWithObservedAfterFrame, before, after?.observation
        )
        recordDiagnosticSafely(
            AgentDiagnosticEvent.Category.VERIFICATION,
            if (verification.status == VerificationStatus.CONFIRMED) AgentDiagnosticEvent.Outcome.SUCCEEDED else AgentDiagnosticEvent.Outcome.UNKNOWN,
            if (verification.status == VerificationStatus.CONFIRMED) "action_confirmed" else "action_not_confirmed",
            decision.action.type
        )
        val stopReason = if (verification.status == VerificationStatus.CONFIRMED) null else "action_not_confirmed:${verification.reason}"
        AgentCycleResult(decision.action, decision.strategicSummary, verification, stopReason)
    }

    private fun stopped(
        reason: String,
        action: PlannedGameAction? = null,
        summary: String = "未执行操作"
    ): AgentCycleResult {
        val reasonCode = reason.substringBefore(':')
            .lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .take(64)
            .ifEmpty { "agent_stopped" }
        recordDiagnosticSafely(
            AgentDiagnosticEvent.Category.SAFETY,
            AgentDiagnosticEvent.Outcome.STOPPED,
            reasonCode,
            action?.type
        )
        return AgentCycleResult(action, summary, null, reason)
    }

    private fun recordDiagnosticSafely(
        category: AgentDiagnosticEvent.Category,
        outcome: AgentDiagnosticEvent.Outcome,
        reasonCode: String,
        actionType: GameActionType? = null
    ) {
        try {
            recordDiagnostic(
                AgentDiagnosticEvent(
                    timestampEpochMs = System.currentTimeMillis(),
                    category = category,
                    outcome = outcome,
                    reasonCode = reasonCode,
                    actionType = actionType
                )
            )
        } catch (_: Exception) {
            // Diagnostic failures must never change the safety or execution result.
        }
    }
}