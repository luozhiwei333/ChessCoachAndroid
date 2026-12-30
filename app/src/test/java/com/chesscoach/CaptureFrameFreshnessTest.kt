package com.chesscoach

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureFrameFreshnessTest {
    @Test fun acceptsFrameWithinCalibrationWindow() {
        assertTrue(CaptureFrameFreshness.isFresh(10_000L, 14_999L, 5_000L))
        assertTrue(CaptureFrameFreshness.isFresh(10_000L, 15_000L, 5_000L))
    }

    @Test fun rejectsExpiredOrFutureFrame() {
        assertFalse(CaptureFrameFreshness.isFresh(10_000L, 15_001L, 5_000L))
        assertFalse(CaptureFrameFreshness.isFresh(10_001L, 10_000L, 5_000L))
    }

    @Test fun rejectsInvalidClockAndWindowValues() {
        assertFalse(CaptureFrameFreshness.isFresh(0L, 100L, 5_000L))
        assertFalse(CaptureFrameFreshness.isFresh(100L, -1L, 5_000L))
        assertFalse(CaptureFrameFreshness.isFresh(100L, 100L, 0L))
    }
}


class CaptureSessionPolicyTest {
    @Test fun acceptsOnlyTheCurrentNonBlankCaptureSession() {
        org.junit.Assert.assertTrue(CaptureSessionPolicy.isCurrent("session-a", "session-a"))
        org.junit.Assert.assertFalse(CaptureSessionPolicy.isCurrent("session-a", "session-b"))
        org.junit.Assert.assertFalse(CaptureSessionPolicy.isCurrent("", "session-a"))
        org.junit.Assert.assertFalse(CaptureSessionPolicy.isCurrent("session-a", null))
    }
}
