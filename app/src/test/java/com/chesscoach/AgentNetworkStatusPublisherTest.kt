package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Test

class AgentNetworkStatusPublisherTest {
    @Test
    fun publishesInitialStateAndOnlyActualTransitions() {
        val received = mutableListOf<Boolean>()
        val publisher = AgentNetworkStatusPublisher { received.add(it) }

        publisher.publish(false)
        publisher.publish(false)
        publisher.publish(true)
        publisher.publish(true)
        publisher.publish(false)

        assertEquals(listOf(false, true, false), received)
    }

    @Test
    fun observerFailureDoesNotPreventLaterTransitions() {
        val received = mutableListOf<Boolean>()
        var shouldThrow = true
        val publisher = AgentNetworkStatusPublisher {
            if (shouldThrow) {
                shouldThrow = false
                throw IllegalStateException("observer failure")
            }
            received.add(it)
        }

        publisher.publish(false)
        publisher.publish(true)

        assertEquals(listOf(true), received)
    }
}
