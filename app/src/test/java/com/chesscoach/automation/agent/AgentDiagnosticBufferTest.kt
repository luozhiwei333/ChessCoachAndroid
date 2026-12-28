package com.chesscoach.automation.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDiagnosticBufferTest {
    @Test fun bufferIsBoundedAndCountsEvictions() {
        val buffer = AgentDiagnosticBuffer(2)
        repeat(3) { index ->
            buffer.record(AgentDiagnosticEvent(index.toLong(), AgentDiagnosticEvent.Category.CAPTURE,
                AgentDiagnosticEvent.Outcome.SUCCEEDED, reasonCode = "frame_ready"))
        }
        assertEquals(2, buffer.snapshot().size)
        assertEquals(1L, buffer.droppedEvents())
        assertEquals(1L, buffer.snapshot().first().timestampEpochMs)
    }

    @Test fun exportContainsOnlyAllowlistedStructuredFields() {
        val buffer = AgentDiagnosticBuffer()
        buffer.record(AgentDiagnosticEvent(123L, AgentDiagnosticEvent.Category.EXECUTION,
            AgentDiagnosticEvent.Outcome.REJECTED, reasonCode = "stale_frame",
            frameAgeMs = 1800L, confidencePermille = 850,
            actionType = GameActionType.BUY_SHOP_SLOT, durationMs = 12L))
        val jsonl = buffer.exportJsonLines()
        assertTrue(jsonl.contains("\"schemaVersion\":1"))
        assertTrue(jsonl.contains("\"reasonCode\":\"stale_frame\""))
        assertTrue(jsonl.contains("\"confidencePermille\":850"))
        assertFalse(jsonl.contains("screenshot"))
        assertFalse(jsonl.contains("account"))
        assertFalse(jsonl.contains("frameId"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun freeFormReasonTextIsRejected() {
        AgentDiagnosticEvent(1L, AgentDiagnosticEvent.Category.SAFETY,
            AgentDiagnosticEvent.Outcome.REJECTED, reasonCode = "user@example.com")
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidCapacityIsRejected() {
        AgentDiagnosticBuffer(0)
    }

    @Test fun clearResetsEventsAndDropCounter() {
        val buffer = AgentDiagnosticBuffer(1)
        repeat(2) { buffer.record(AgentDiagnosticEvent(it.toLong(),
            AgentDiagnosticEvent.Category.NETWORK, AgentDiagnosticEvent.Outcome.FAILED)) }
        buffer.clear()
        assertTrue(buffer.snapshot().isEmpty())
        assertEquals(0L, buffer.droppedEvents())
    }
}
