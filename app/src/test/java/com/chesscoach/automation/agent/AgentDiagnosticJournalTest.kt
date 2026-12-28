package com.chesscoach.automation.agent

import java.io.File
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDiagnosticJournalTest {
    @Test fun rotatesWithinConfiguredBoundAndExportsOldestFirst() {
        val directory = tempDirectory()
        try {
            val journal = AgentDiagnosticJournal(directory, maxBytesPerFile = 128L, backupCount = 2)
            listOf(101L, 202L, 303L).forEach { timestamp ->
                journal.record(
                    AgentDiagnosticEvent(
                        timestampEpochMs = timestamp,
                        category = AgentDiagnosticEvent.Category.CAPTURE,
                        outcome = AgentDiagnosticEvent.Outcome.SUCCEEDED,
                        reasonCode = "frame_ready"
                    )
                )
            }

            val export = journal.exportJsonLines()
            val first = export.indexOf("\"timestampEpochMs\":101")
            val second = export.indexOf("\"timestampEpochMs\":202")
            val third = export.indexOf("\"timestampEpochMs\":303")
            assertTrue(first >= 0)
            assertTrue(second > first)
            assertTrue(third > second)
            assertTrue(File(directory, AgentDiagnosticJournal.FILE_NAME).length() <= 128L)
            assertTrue(journal.hasEvents())
            val boundedExport = journal.exportJsonLines(maxChars = 256)
            assertTrue(boundedExport.length <= 256)
            assertTrue(boundedExport.lines().filter { it.isNotBlank() }.all { it.startsWith("{") && it.endsWith("}") })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun exportContainsOnlyStructuredAllowlistedEventFields() {
        val directory = tempDirectory()
        try {
            val journal = AgentDiagnosticJournal(directory)
            journal.record(
                AgentDiagnosticEvent(
                    timestampEpochMs = 123L,
                    category = AgentDiagnosticEvent.Category.SAFETY,
                    outcome = AgentDiagnosticEvent.Outcome.REJECTED,
                    reasonCode = "stale_frame",
                    frameAgeMs = 1800L,
                    confidencePermille = 850
                )
            )
            val export = journal.exportJsonLines()
            assertTrue(export.contains("\"schemaVersion\":1"))
            assertTrue(export.contains("\"reasonCode\":\"stale_frame\""))
            assertFalse(export.contains("screenshot"))
            assertFalse(export.contains("account"))
            assertFalse(export.contains("frameId"))
            assertFalse(export.contains("user@example.com"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun clearRemovesCurrentAndRotatedFiles() {
        val directory = tempDirectory()
        try {
            val journal = AgentDiagnosticJournal(directory, maxBytesPerFile = 128L, backupCount = 2)
            repeat(3) { timestamp ->
                journal.record(
                    AgentDiagnosticEvent(
                        timestampEpochMs = timestamp.toLong(),
                        category = AgentDiagnosticEvent.Category.NETWORK,
                        outcome = AgentDiagnosticEvent.Outcome.FAILED,
                        reasonCode = "network_unavailable"
                    )
                )
            }
            journal.clear()
            assertFalse(journal.hasEvents())
            assertFalse(File(directory, AgentDiagnosticJournal.FILE_NAME).exists())
            assertFalse(File(directory, AgentDiagnosticJournal.FILE_NAME + ".1").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun tempDirectory(): File =
        File(System.getProperty("java.io.tmpdir"), "agent-diagnostics-${UUID.randomUUID()}").apply {
            check(mkdirs())
        }
}
