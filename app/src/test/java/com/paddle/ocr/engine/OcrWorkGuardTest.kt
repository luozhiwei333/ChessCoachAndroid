package com.paddle.ocr.engine
import org.junit.Assert.*
import org.junit.Test
class OcrWorkGuardTest {
    @Test fun abortAfterNativeCallDoesNotContinueToAnotherBatch() {
        var reason: String? = null
        val guard = OcrWorkGuard { reason }
        var nextBatchStarted = false
        guard.check("before_recognition")
        reason = "ocr_budget_exhausted"
        try { guard.check("after_recognition"); nextBatchStarted = true } catch (aborted: OcrWorkAborted) {
            assertEquals("ocr_budget_exhausted", aborted.reasonCode)
            assertEquals("after_recognition", aborted.checkpoint)
        }
        assertFalse(nextBatchStarted)
    }
    @Test fun abortCapturesCompletedNativeBatchTimingsWithoutContinuing() {
        var reason: String? = null
        val guard = OcrWorkGuard { reason }
        guard.recordDetection(90L)
        guard.recordRecognition(10L, 100L, 12L)
        guard.check("before_recognition")
        guard.recordRecognition(20L, 200L, 24L)
        reason = "ocr_budget_exhausted"
        try {
            guard.check("after_recognition")
            fail("Expected abort")
        } catch (aborted: OcrWorkAborted) {
            assertEquals(OcrCompletedTiming(90L, 30L, 300L, 36L, 2), aborted.timing)
        }
    }

    @Test fun externalAbortDoesNotInventPhaseTiming() {
        assertNull(OcrWorkAborted("ocr_budget_exhausted", "before_parse").timing)
    }

    @Test fun invalidContextStopsBeforeAnyInference() {
        val guard = OcrWorkGuard { "ocr_context_changed" }
        try { guard.check("before_detection"); fail("Expected abort") } catch (aborted: OcrWorkAborted) {
            assertEquals("ocr_context_changed", aborted.reasonCode)
            assertEquals("before_detection", aborted.checkpoint)
            assertEquals(OcrCompletedTiming(), aborted.timing)
        }
    }
}
