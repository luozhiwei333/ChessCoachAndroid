package com.chesscoach.automation.agent

/**
 * Pure, deterministic lifecycle gate for the future Android agent runtime.
 *
 * This class does not launch capture, cloud requests, or gestures. The Android
 * owner must feed it current platform facts and obey every returned state.
 * It is intentionally fail-closed: losing a prerequisite during an active
 * decision/action cycle latches STOPPED until the owner explicitly resets it.
 */
enum class AgentRuntimeState {
    DISABLED,
    WAITING_FOR_GAME,
    CAPTURING,
    DECISION_PENDING,
    EXECUTING,
    VERIFYING,
    STOPPED
}

data class AgentRuntimeEnvironment(
    val recognitionEnabled: Boolean = false,
    val projectionGranted: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val targetGameForeground: Boolean = false,
    val networkAvailable: Boolean = false,
    val freshFrameAvailable: Boolean = false
) {
    fun isReady(): Boolean =
        recognitionEnabled &&
            projectionGranted &&
            accessibilityConnected &&
            targetGameForeground &&
            networkAvailable &&
            freshFrameAvailable
}

data class AgentRuntimeSnapshot(
    val state: AgentRuntimeState,
    val environment: AgentRuntimeEnvironment,
    val stopReasonCode: String?
)

/**
 * State transitions are synchronized so platform callbacks and the service
 * owner cannot race an action from DECISION_PENDING into EXECUTING.
 */
class AgentRuntimeStateMachine(
    initialEnvironment: AgentRuntimeEnvironment = AgentRuntimeEnvironment()
) {
    private var environment = initialEnvironment
    private var state = deriveIdleState(initialEnvironment)
    private var stopReasonCode: String? = null

    @Synchronized
    fun snapshot(): AgentRuntimeSnapshot = AgentRuntimeSnapshot(state, environment, stopReasonCode)

    /**
     * Updates only facts explicitly supplied by the owner. Any prerequisite
     * loss during an active cycle immediately latches STOPPED.
     */
    @Synchronized
    fun updateEnvironment(
        recognitionEnabled: Boolean? = null,
        projectionGranted: Boolean? = null,
        accessibilityConnected: Boolean? = null,
        targetGameForeground: Boolean? = null,
        networkAvailable: Boolean? = null,
        freshFrameAvailable: Boolean? = null
    ): AgentRuntimeSnapshot {
        val wasActive = state in ACTIVE_STATES
        val previous = environment
        environment = AgentRuntimeEnvironment(
            recognitionEnabled = recognitionEnabled ?: previous.recognitionEnabled,
            projectionGranted = projectionGranted ?: previous.projectionGranted,
            accessibilityConnected = accessibilityConnected ?: previous.accessibilityConnected,
            targetGameForeground = targetGameForeground ?: previous.targetGameForeground,
            networkAvailable = networkAvailable ?: previous.networkAvailable,
            freshFrameAvailable = freshFrameAvailable ?: previous.freshFrameAvailable
        )

        if (!environment.recognitionEnabled) {
            state = AgentRuntimeState.DISABLED
            stopReasonCode = null
        } else if (wasActive && !environment.isReady()) {
            latchStop(reasonForMissingPrerequisite(environment))
        } else if (state != AgentRuntimeState.STOPPED) {
            state = deriveIdleState(environment)
            stopReasonCode = null
        }
        return snapshot()
    }

    @Synchronized
    fun requestDecision(): Boolean {
        if (state != AgentRuntimeState.CAPTURING || !environment.isReady()) return false
        state = AgentRuntimeState.DECISION_PENDING
        return true
    }

    @Synchronized
    fun beginExecution(): Boolean {
        if (state != AgentRuntimeState.DECISION_PENDING) return false
        if (!environment.isReady()) {
            latchStop(reasonForMissingPrerequisite(environment))
            return false
        }
        state = AgentRuntimeState.EXECUTING
        return true
    }

    @Synchronized
    fun beginVerification(): Boolean {
        if (state != AgentRuntimeState.EXECUTING) return false
        if (!environment.isReady()) {
            latchStop(reasonForMissingPrerequisite(environment))
            return false
        }
        state = AgentRuntimeState.VERIFYING
        return true
    }

    @Synchronized
    fun completeVerification(confirmed: Boolean): AgentRuntimeSnapshot {
        if (state != AgentRuntimeState.VERIFYING) return snapshot()
        if (!confirmed) {
            latchStop("action_not_confirmed")
        } else {
            state = deriveIdleState(environment)
            stopReasonCode = null
        }
        return snapshot()
    }

    /** Stops the current pipeline. A later explicit reset is required to resume. */
    @Synchronized
    fun stop(reasonCode: String): AgentRuntimeSnapshot {
        latchStop(normalizeReason(reasonCode))
        return snapshot()
    }

    /** Explicit owner acknowledgement after it has rechecked all platform gates. */
    @Synchronized
    fun reset(): AgentRuntimeSnapshot {
        stopReasonCode = null
        state = deriveIdleState(environment)
        return snapshot()
    }

    private fun latchStop(reason: String) {
        state = AgentRuntimeState.STOPPED
        stopReasonCode = normalizeReason(reason)
    }

    private fun deriveIdleState(value: AgentRuntimeEnvironment): AgentRuntimeState = when {
        !value.recognitionEnabled -> AgentRuntimeState.DISABLED
        value.isReady() -> AgentRuntimeState.CAPTURING
        else -> AgentRuntimeState.WAITING_FOR_GAME
    }

    private fun reasonForMissingPrerequisite(value: AgentRuntimeEnvironment): String = when {
        !value.recognitionEnabled -> "recognition_disabled"
        !value.projectionGranted -> "projection_unavailable"
        !value.accessibilityConnected -> "accessibility_disconnected"
        !value.targetGameForeground -> "game_not_foreground"
        !value.networkAvailable -> "network_unavailable"
        !value.freshFrameAvailable -> "fresh_frame_unavailable"
        else -> "runtime_prerequisite_lost"
    }

    private fun normalizeReason(value: String): String =
        value.lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .take(64)
            .ifEmpty { "runtime_stopped" }

    private companion object {
        val ACTIVE_STATES = setOf(
            AgentRuntimeState.DECISION_PENDING,
            AgentRuntimeState.EXECUTING,
            AgentRuntimeState.VERIFYING
        )
    }
}
