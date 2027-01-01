package com.paddle.ocr.engine

import org.junit.Assert.*
import org.junit.Test

class RecognitionStagesTest {
    @Test fun expiryDuringPreprocessNeverStartsInferenceOrDecode() {
        var reason: String? = null
        var time = 0L
        var inferred = false
        var decoded = false
        val guard = OcrWorkGuard { reason }
        val abort = assertThrows(OcrWorkAborted::class.java) {
            RecognitionStages.run(guard, nowNanos = { time },
                prepare = { time += 60_000_000L; reason = "ocr_budget_exhausted"; 1 },
                infer = { inferred = true; it + 1 },
                decode = { decoded = true; it.toString() })
        }
        assertEquals("before_recognition_inference", abort.checkpoint)
        assertEquals(OcrCompletedTiming(null, 60L, 0L, 0L, 0), abort.timing)
        assertFalse(inferred)
        assertFalse(decoded)
    }

    @Test fun contextChangeDuringNativeCallSkipsCtcDecode() {
        var reason: String? = null
        var time = 0L
        var decoded = false
        val guard = OcrWorkGuard { reason }
        val abort = assertThrows(OcrWorkAborted::class.java) {
            RecognitionStages.run(guard, nowNanos = { time },
                prepare = { time += 12_000_000L; 1 },
                infer = { time += 900_000_000L; reason = "ocr_context_changed"; it + 1 },
                decode = { decoded = true; it.toString() })
        }
        assertEquals("before_recognition_decode", abort.checkpoint)
        assertEquals(OcrCompletedTiming(null, 12L, 900L, 0L, 0), abort.timing)
        assertFalse(decoded)
    }

    @Test fun expiryAfterDecodeRejectsResultButRecordsCompletedBatch() {
        var reason: String? = null
        var time = 0L
        val guard = OcrWorkGuard { reason }
        val abort = assertThrows(OcrWorkAborted::class.java) {
            RecognitionStages.run(guard, nowNanos = { time },
                prepare = { time += 1_000_000L; 1 },
                infer = { time += 2_000_000L; it + 1 },
                decode = { time += 3_000_000L; reason = "ocr_budget_exhausted"; it.toString() })
        }
        assertEquals("after_recognition", abort.checkpoint)
        assertEquals(OcrCompletedTiming(null, 1L, 2L, 3L, 1), abort.timing)
    }

    @Test fun completedGuardedAndLocalStagesReturnSameResultExactlyOnce() {
        val events = mutableListOf<String>()
        var time = 0L
        var reason: String? = null
        val guard = OcrWorkGuard { reason }
        fun run(g: OcrWorkGuard?) = RecognitionStages.run(g, nowNanos = { time },
            prepare = { events += "prepare"; time += 1_000_000L; 10 },
            infer = { events += "inference"; time += 2_000_000L; it + 5 },
            decode = { events += "decode"; time += 3_000_000L; it.toString() })
        val a = run(guard)
        val b = run(null)
        assertEquals(a, b)
        assertEquals(10, a.preprocessed)
        assertEquals("15", a.decoded)
        assertEquals(listOf("prepare","inference","decode","prepare","inference","decode"), events)
        reason = "ocr_budget_exhausted"
        val abort = assertThrows(OcrWorkAborted::class.java) { guard.check("after_all_batches") }
        assertEquals(OcrCompletedTiming(null, 1L, 2L, 3L, 1), abort.timing)
    }
}
