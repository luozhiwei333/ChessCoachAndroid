package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveOcrBudgetTest {
    @Test fun rejectsAllTwelveExpiredFramesFromDevice() {
        for (age in listOf(3120L,2837L,2873L,2765L,3345L,3118L,3431L,2714L,2302L,2431L,3156L,3294L))
            assertFalse(LiveOcrBudget.mayRetry(1000, 1050, 1000 + age))
    }

    @Test fun accountsForPreprocessingAndFirstPass() {
        assertTrue(LiveOcrBudget.mayRetry(0, 150, 650))
        assertFalse(LiveOcrBudget.mayRetry(0, 150, 651))
        assertTrue(LiveOcrBudget.mayRetry(0, 700, 750))
        assertFalse(LiveOcrBudget.mayRetry(0, 700, 751))
        assertFalse(LiveOcrBudget.mayRetry(1000, 900, 1200))
        assertFalse(LiveOcrBudget.mayRetry(1000, 1200, 1100))
    }

    @Test fun fullFrameWorkUsesMonotonicDeadlineAndActiveContext() {
        assertEquals(null, LiveOcrBudget.fullFrameAbortReason(1000,2350,true))
        assertEquals("ocr_budget_exhausted", LiveOcrBudget.fullFrameAbortReason(1000,2351,true))
        assertEquals("ocr_clock_invalid",LiveOcrBudget.fullFrameAbortReason(1000,999,true))
        assertEquals("ocr_context_changed",LiveOcrBudget.fullFrameAbortReason(1000,1100,false))
    }

    @Test fun timingHasBoundedFields() {
        assertEquals("ocr_pre_100_det_1150_rec_900_rest_152", LiveOcrBudget.diagnostic(100,1150,900,2302))
        assertEquals("ocr_pre_0_det_9999_rec_0_rest_0", LiveOcrBudget.diagnostic(-1,10000,0,20))
    }

    @Test fun reportsBoundedBatchMetricsAndOnlyKnownAbortCheckpoints() {
        assertEquals("ocr_batch_l18_b10_m4",LiveOcrBudget.batchDiagnostic(18,10,4))
        assertEquals("ocr_batch_l999_b0_m4",LiveOcrBudget.batchDiagnostic(2000,-1,17))
        assertEquals("ocr_abort_before_detection_inference",LiveOcrBudget.abortDiagnostic("before_detection_inference"))
        for (checkpoint in listOf("before_local_vision", "before_board_vision", "before_board_detection",
                "before_board_tracking", "before_board_scan", "before_board_diagnostics",
                "before_detection_native","before_detection_output","before_recognition_native","before_recognition_output",
                "before_upscale","before_mlkit_input","before_mlkit_native","before_mlkit_output","after_mlkit_output")) {
            assertEquals("ocr_abort_$checkpoint", LiveOcrBudget.abortDiagnostic(checkpoint))
        }
        assertEquals("ocr_abort_before_detection_postprocess",LiveOcrBudget.abortDiagnostic("before_detection_postprocess"))
        assertEquals("ocr_abort_after_recognition",LiveOcrBudget.abortDiagnostic("after_recognition"))
        assertEquals("ocr_abort_before_recognition_inference",LiveOcrBudget.abortDiagnostic("before_recognition_inference"))
        assertEquals("ocr_abort_before_recognition_decode",LiveOcrBudget.abortDiagnostic("before_recognition_decode"))
        assertEquals("ocr_abort_unknown",LiveOcrBudget.abortDiagnostic("not a checkpoint"))
    }

    @Test fun partialTimingDistinguishesUnstartedDetectionAndBoundsJournalCode() {
        val empty = com.paddle.ocr.engine.OcrCompletedTiming()
        assertEquals("ocr_partial_dx_p0_i0_o0_b0", LiveOcrBudget.partialPhaseDiagnostic(empty))
        val bounded = com.paddle.ocr.engine.OcrCompletedTiming(12345L, -1L, 20000L, 99L, 2000)
        val code = LiveOcrBudget.partialPhaseDiagnostic(bounded)
        assertEquals("ocr_partial_d9999_p0_i9999_o99_b999", code)
        assertTrue(code.matches(Regex("[a-z][a-z0-9_]{0,63}")))
    }

    @Test fun anonymousOrtProfilePreservesIncompleteCountsAndBoundsFields() {
        val empty = com.paddle.ocr.engine.RecognitionOrtTiming()
        assertEquals(null, LiveOcrBudget.recognitionOrtDiagnostic(empty))
        val partial = com.paddle.ocr.engine.RecognitionOrtTiming(2,30,0,2,2,1)
        assertEquals("ocr_ort_i2_n30_o0_a2_b2_c1", LiveOcrBudget.recognitionOrtDiagnostic(partial))
        val bounded = com.paddle.ocr.engine.RecognitionOrtTiming(-1,12345,10000,1200,1000,-5)
        val code = LiveOcrBudget.recognitionOrtDiagnostic(bounded)!!
        assertEquals("ocr_ort_i0_n9999_o9999_a999_b999_c0",code)
        assertTrue(code.matches(Regex("[a-z][a-z0-9_]{0,63}")))
    }

    @Test fun tracksSlotStatesInOrderWithoutLabels() {
        val slots = ShopNameCoverage.State.values().mapIndexed { i, state ->
            ShopNameCoverage.Slot(i, state, null)
        }
        assertEquals("shop_names_enwau", LiveOcrBudget.slots(ShopNameCoverage.Result(slots)))
        assertEquals("shop_names_unknown", LiveOcrBudget.slots(ShopNameCoverage.Result(slots.reversed())))
    }
}
