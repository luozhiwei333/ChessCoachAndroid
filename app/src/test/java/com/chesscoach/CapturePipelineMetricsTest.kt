package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePipelineMetricsTest {
    @Test fun snapshotSeparatesIngressAndRecognitionDrops() {
        val metrics=CapturePipelineMetrics()
        metrics.recordImageReceived(1000L,1280,576); metrics.recordPausedDrop()
        metrics.recordImageReceived(2000L,1280,576); metrics.recordLandscapeEligible()
        metrics.recordOcrScheduled(); metrics.recordOcrSkipped(); metrics.recordAcquireFailure(); metrics.recordBitmapFailure()
        val s=metrics.snapshot()
        assertEquals(2L,s.imagesReceived); assertEquals(1L,s.pausedDrops)
        assertEquals(1L,s.landscapeEligible); assertEquals(1L,s.ocrScheduled); assertEquals(1L,s.ocrSkipped)
        assertEquals(1L,s.acquireFailures); assertEquals(1L,s.bitmapFailures)
        assertEquals(2000L,s.lastFrameAtEpochMs); assertEquals(1280,s.lastWidth); assertEquals(576,s.lastHeight)
        assertTrue(s.toLogFields(2500L).contains("lastFrameAgeMs=500"))
    }
    @Test fun emptySnapshotMarksFrameAgeUnknown() {
        val fields=CapturePipelineMetrics().snapshot().toLogFields(10000L)
        assertTrue(fields.contains("lastFrameAgeMs=-1")); assertTrue(fields.contains("lastSize=0x0"))
    }
}
