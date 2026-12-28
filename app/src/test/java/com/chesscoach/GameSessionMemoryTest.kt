package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameSessionMemoryTest {
    @Test
    fun retainsOnlyConfiguredRecentTimelineButKeepsMatchSummary() {
        val memory = GameSessionMemory(maxRecentObservations = 2)
        memory.record(MatchObservation(1, "1-1", 10, 100, 3, 2))
        memory.record(MatchObservation(2, "1-2", 20, 80, 3, 4))
        memory.record(MatchObservation(3, "2-1", 30, 65, 4, 0))

        assertEquals(listOf(2L, 3L), memory.recentObservations().map { it.capturedAtMs })
        val summary = memory.summary()
        assertEquals(3, summary.observationCount)
        assertEquals(listOf("1-1", "1-2", "2-1"), summary.stagesSeen)
        assertEquals(65, summary.lowestHealth)
        assertEquals(1L, summary.firstObservedAtMs)
        assertEquals(3L, summary.lastObservedAtMs)
    }

    @Test
    fun unknownValuesRemainUnknown() {
        val memory = GameSessionMemory()
        memory.record(MatchObservation(10, null, null, null, null, null))

        val latest = memory.summary().latest
        assertNull(latest?.gold)
        assertNull(latest?.health)
        assertNull(latest?.stage)
        assertNull(memory.summary().lowestHealth)
    }

    @Test
    fun clearResetsTheMatchBoundary() {
        val memory = GameSessionMemory()
        memory.record(MatchObservation(1, "1-1", 10, 90, 3, 0))
        memory.clear()

        assertEquals(0, memory.summary().observationCount)
        assertEquals(emptyList<String>(), memory.summary().stagesSeen)
        assertNull(memory.summary().latest)
    }
}
