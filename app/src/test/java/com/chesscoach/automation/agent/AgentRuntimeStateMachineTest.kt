package com.chesscoach.automation.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentRuntimeStateMachineTest {
    private fun readyEnvironment() = AgentRuntimeEnvironment(
        recognitionEnabled = true,
        projectionGranted = true,
        accessibilityConnected = true,
        targetGameForeground = true,
        networkAvailable = true,
        freshFrameAvailable = true
    )

    @Test
    fun waitsUntilEveryPrerequisiteIsPresent() {
        val machine = AgentRuntimeStateMachine()
        assertEquals(AgentRuntimeState.DISABLED, machine.snapshot().state)

        machine.updateEnvironment(recognitionEnabled = true)
        assertEquals(AgentRuntimeState.WAITING_FOR_GAME, machine.snapshot().state)

        machine.updateEnvironment(
            projectionGranted = true,
            targetGameForeground = true,
            networkAvailable = true
        )
        assertEquals(AgentRuntimeState.WAITING_FOR_GAME, machine.snapshot().state)

        machine.updateEnvironment(freshFrameAvailable = true)
        assertEquals(AgentRuntimeState.WAITING_FOR_GAME, machine.snapshot().state)
        machine.updateEnvironment(accessibilityConnected = true)
        assertEquals(AgentRuntimeState.CAPTURING, machine.snapshot().state)
    }

    @Test
    fun followsOneDecisionExecutionVerificationCycle() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())

        assertTrue(machine.requestDecision())
        assertEquals(AgentRuntimeState.DECISION_PENDING, machine.snapshot().state)

        assertTrue(machine.beginExecution())
        assertEquals(AgentRuntimeState.EXECUTING, machine.snapshot().state)

        assertTrue(machine.beginVerification())
        assertEquals(AgentRuntimeState.VERIFYING, machine.snapshot().state)

        val completed = machine.completeVerification(confirmed = true)
        assertEquals(AgentRuntimeState.CAPTURING, completed.state)
        assertNull(completed.stopReasonCode)
    }

    @Test
    fun networkLossDuringDecisionLatchesStopUntilExplicitReset() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())
        assertTrue(machine.requestDecision())

        val stopped = machine.updateEnvironment(networkAvailable = false)
        assertEquals(AgentRuntimeState.STOPPED, stopped.state)
        assertEquals("network_unavailable", stopped.stopReasonCode)
        assertFalse(machine.beginExecution())

        machine.updateEnvironment(networkAvailable = true)
        assertEquals(AgentRuntimeState.STOPPED, machine.snapshot().state)

        assertEquals(AgentRuntimeState.CAPTURING, machine.reset().state)
    }

    @Test
    fun accessibilityDisconnectDuringDecisionLatchesStopUntilExplicitReset() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())
        assertTrue(machine.requestDecision())

        val stopped = machine.updateEnvironment(accessibilityConnected = false)
        assertEquals(AgentRuntimeState.STOPPED, stopped.state)
        assertEquals("accessibility_disconnected", stopped.stopReasonCode)
        assertFalse(machine.beginExecution())

        machine.updateEnvironment(accessibilityConnected = true)
        assertEquals(AgentRuntimeState.STOPPED, machine.snapshot().state)
        assertEquals(AgentRuntimeState.CAPTURING, machine.reset().state)
    }

    @Test
    fun staleFrameAtExecutionBoundaryPreventsDispatch() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())
        assertTrue(machine.requestDecision())

        machine.updateEnvironment(freshFrameAvailable = false)
        assertEquals(AgentRuntimeState.STOPPED, machine.snapshot().state)
        assertEquals("fresh_frame_unavailable", machine.snapshot().stopReasonCode)
        assertFalse(machine.beginExecution())
    }

    @Test
    fun unconfirmedActionStopsInsteadOfReturningToCapture() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())
        assertTrue(machine.requestDecision())
        assertTrue(machine.beginExecution())
        assertTrue(machine.beginVerification())

        val result = machine.completeVerification(confirmed = false)
        assertEquals(AgentRuntimeState.STOPPED, result.state)
        assertEquals("action_not_confirmed", result.stopReasonCode)
    }

    @Test
    fun recognitionPauseDisablesAndClearsLatchedStop() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())
        assertTrue(machine.requestDecision())
        machine.stop("test_failure:details")

        val paused = machine.updateEnvironment(recognitionEnabled = false)
        assertEquals(AgentRuntimeState.DISABLED, paused.state)
        assertNull(paused.stopReasonCode)

        assertEquals(AgentRuntimeState.DISABLED, machine.reset().state)
    }

    @Test
    fun rejectsOutOfOrderTransitions() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())

        assertFalse(machine.beginExecution())
        assertFalse(machine.beginVerification())
        assertEquals(AgentRuntimeState.CAPTURING, machine.snapshot().state)
    }

    @Test
    fun stopReasonIsNormalizedAndBounded() {
        val machine = AgentRuntimeStateMachine(readyEnvironment())
        val result = machine.stop("Network unavailable: provider detail")

        assertEquals("network_unavailable_provider_detail", result.stopReasonCode)
        assertTrue(result.stopReasonCode!!.length <= 64)
    }
}
