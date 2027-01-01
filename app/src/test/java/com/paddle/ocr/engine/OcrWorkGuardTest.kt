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
    @Test fun invalidContextStopsBeforeAnyInference() {
        val guard = OcrWorkGuard { "ocr_context_changed" }
        try { guard.check("before_detection"); fail("Expected abort") } catch (aborted: OcrWorkAborted) {
            assertEquals("ocr_context_changed", aborted.reasonCode)
            assertEquals("before_detection", aborted.checkpoint)
        }
    }
}
