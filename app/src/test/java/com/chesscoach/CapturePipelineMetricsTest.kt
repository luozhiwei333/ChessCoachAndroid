package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePipelineMetricsTest {
    @Test fun snapshotSeparatesIngressAndRecognitionDrops() {
        val metrics = CapturePipelineMetrics()
        metrics.recordImageCallback()
        metrics.recordImageReceived(1000L, 1280, 576)
        metrics.recordPausedDrop()
        metrics.recordImageCallback()
        metrics.recordImageReceived(2000L, 1280, 576)
        metrics.recordLandscapeEligible()
        metrics.recordOcrScheduled()
        metrics.recordOcrSkipped()
        metrics.recordAcquireFailure()
        metrics.recordBitmapFailure()

        val snapshot = metrics.snapshot()
        assertEquals(2L, snapshot.imageCallbacks)
        assertEquals(2L, snapshot.imagesReceived)
        assertEquals(1L, snapshot.pausedDrops)
        assertEquals(1L, snapshot.landscapeEligible)
        assertEquals(1L, snapshot.ocrScheduled)
        assertEquals(1L, snapshot.ocrSkipped)
        assertEquals(1L, snapshot.acquireFailures)
        assertEquals(1L, snapshot.bitmapFailures)
        assertEquals(2000L, snapshot.lastFrameAtEpochMs)
        assertEquals(1280, snapshot.lastWidth)
        assertEquals(576, snapshot.lastHeight)
        assertTrue(snapshot.toLogFields(2500L).contains("lastFrameAgeMs=500"))
    }

    @Test fun callbackWithNullImageIsDistinctFromAcquisitionException() {
        val metrics = CapturePipelineMetrics()
        metrics.recordImageCallback()
        metrics.recordEmptyAcquisition()
        metrics.recordImageCallback()
        metrics.recordAcquireFailure()

        val snapshot = metrics.snapshot()
        assertEquals(2L, snapshot.imageCallbacks)
        assertEquals(1L, snapshot.emptyAcquisitions)
        assertEquals(1L, snapshot.acquireFailures)
        val fields = snapshot.toLogFields(10000L)
        assertTrue(fields.contains("callbacks=2"))
        assertTrue(fields.contains("emptyAcquisitions=1"))
    }

    @Test fun ocrSuccessAndFailureDurationsAreTrackedSeparately() {
        val metrics = CapturePipelineMetrics()
        metrics.recordOcrStarted()
        metrics.recordOcrSucceeded(120L)
        metrics.recordOcrStarted()
        metrics.recordOcrFailed(340L)

        val snapshot = metrics.snapshot()
        assertEquals(2L, snapshot.ocrStarted)
        assertEquals(1L, snapshot.ocrSucceeded)
        assertEquals(1L, snapshot.ocrFailed)
        assertEquals(340L, snapshot.ocrLastDurationMs)
        assertEquals(120L, snapshot.ocrTotalDurationMs)
        val fields = snapshot.toLogFields(10000L)
        assertTrue(fields.contains("ocrSucceeded=1"))
        assertTrue(fields.contains("ocrFailed=1"))
        assertTrue(fields.contains("ocrAvgMs=120"))
    }

    @Test fun bitmapConversionUsesOnlySuccessfulFramesForTiming() {
        val metrics = CapturePipelineMetrics()
        assertEquals(null, metrics.snapshot().bitmapDiagnostic())
        metrics.recordBitmapFailure()
        metrics.recordBitmapConverted(12L, false)
        metrics.recordBitmapConverted(28L, true)
        metrics.recordBitmapConverted(20L, false)
        val snapshot = metrics.snapshot()
        assertEquals(1L, snapshot.bitmapFailures)
        assertEquals(3L, snapshot.bitmapConverted)
        assertEquals(1L, snapshot.bitmapAlphaReadbacks)
        assertEquals(20L, snapshot.bitmapLastDurationMs)
        assertEquals(60L, snapshot.bitmapTotalDurationMs)
        assertEquals(28L, snapshot.bitmapMaxDurationMs)
        assertEquals("capture_bitmap_n3_avg20_max28_a1", snapshot.bitmapDiagnostic())
        assertTrue(snapshot.toLogFields(0L).contains("bitmapAvgMs=20"))
        assertTrue(snapshot.toLogFields(0L).contains("bitmapLastMs=20"))
    }

    @Test fun bitmapDiagnosticIsBoundedAndValidForJournal() {
        val metrics = CapturePipelineMetrics()
        metrics.recordBitmapConverted(-1L, false)
        assertEquals("capture_bitmap_n1_avg0_max0_a0", metrics.snapshot().bitmapDiagnostic())
        repeat(10_000) { metrics.recordBitmapConverted(20_000L, true) }
        val diagnostic = requireNotNull(metrics.snapshot().bitmapDiagnostic())
        assertEquals("capture_bitmap_n9999_avg9999_max9999_a9999", diagnostic)
        assertTrue(diagnostic.matches(Regex("[a-z][a-z0-9_]{0,63}")))
    }

    @Test fun emptySnapshotMarksFrameAgeUnknown() {
        val fields = CapturePipelineMetrics().snapshot().toLogFields(10000L)
        assertTrue(fields.contains("lastFrameAgeMs=-1"))
        assertTrue(fields.contains("lastSize=0x0"))
        assertTrue(fields.contains("ocrAvgMs=-1"))
        assertTrue(fields.contains("bitmapAvgMs=-1"))
        assertTrue(fields.contains("bitmapMaxMs=-1"))
    }
}
