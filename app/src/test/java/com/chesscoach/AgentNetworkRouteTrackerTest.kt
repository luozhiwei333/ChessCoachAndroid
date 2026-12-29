package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgentNetworkRouteTrackerTest {
    @Test fun newRouteDoesNotPublishFalseBeforeCapabilitiesArrive() {
        val tracker = AgentNetworkRouteTracker()
        val first = Any()
        val replacement = Any()
        assertEquals(true, tracker.seed(first, true))
        tracker.onAvailable(replacement)
        assertNull(tracker.onCapabilitiesChanged(first, false))
        assertNull(tracker.onCapabilitiesChanged(replacement, true))
        assertNull(tracker.onLost(first))
        assertEquals(false, tracker.onLost(replacement))
    }

    @Test fun unvalidatedReplacementPublishesOnlyAfterCapabilitiesArrive() {
        val tracker = AgentNetworkRouteTracker()
        val first = Any()
        val replacement = Any()
        tracker.seed(first, true)
        tracker.onAvailable(replacement)
        assertEquals(false, tracker.onCapabilitiesChanged(replacement, false))
    }

    @Test fun unavailableAndDuplicateLossAreDeduplicated() {
        val tracker = AgentNetworkRouteTracker()
        val network = Any()
        tracker.seed(network, true)
        assertEquals(false, tracker.onUnavailable())
        assertNull(tracker.onUnavailable())
        assertNull(tracker.onLost(network))
    }
    @Test fun equalNetworkHandlesAreMatchedByValueNotObjectIdentity() {
        data class Route(val id: Int)
        val tracker = AgentNetworkRouteTracker()
        val original = Route(7)
        tracker.seed(original, true)
        tracker.onAvailable(Route(7))
        assertEquals(false, tracker.onLost(Route(7)))
    }

}
