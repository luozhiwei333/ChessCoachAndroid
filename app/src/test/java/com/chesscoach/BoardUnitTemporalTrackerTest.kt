package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class BoardUnitTemporalTrackerTest {
    private fun unit(x: Float = 0.40f, y: Float = 0.50f) =
        BoardUnitVision.UnitCandidate(
            left = x, top = y, right = x + 0.12f, bottom = y + 0.018f,
            starLevel = null, area = BoardUnitVision.Area.UNKNOWN,
            confidence = 0.62f
        )

    @Test fun requiresRepeatedGeometryBeforeConfirmingUnitCandidate() {
        val tracker = BoardUnitTemporalTracker()
        assertTrue(tracker.observe(listOf(unit()), 1_000L).isEmpty())
        val stable = tracker.observe(listOf(unit(x = 0.405f, y = 0.505f)), 2_000L)
        assertEquals(1, stable.size)
        assertEquals(2, stable.single().supportingFrames)
    }

    @Test fun ignoresSingleFrameNoiseAndDifferentNearbyRows() {
        val tracker = BoardUnitTemporalTracker()
        tracker.observe(listOf(unit()), 1_000L)
        assertTrue(tracker.observe(listOf(unit(y = 0.60f)), 2_000L).isEmpty())
        assertTrue(tracker.observe(emptyList(), 3_000L).isEmpty())
    }

    @Test fun clearsHistoryAfterLongGapOrClockReversal() {
        val tracker = BoardUnitTemporalTracker()
        tracker.observe(listOf(unit()), 5_000L)
        assertTrue(tracker.observe(listOf(unit()), 20_000L).isEmpty())
        tracker.reset()
        tracker.observe(listOf(unit()), 30_000L)
        assertTrue(tracker.observe(listOf(unit()), 29_000L).isEmpty())
    }

    @Test fun resetsTemporalSupportWhenGameBuildChanges() {
        val tracker = BoardUnitTemporalTracker()
        assertTrue(tracker.observe(listOf(unit()), 1_000L, "frame-1", "build-a").isEmpty())
        assertTrue(tracker.observe(listOf(unit()), 2_000L, "frame-2", "build-b").isEmpty())
        val stable = tracker.observe(listOf(unit()), 3_000L, "frame-3", "build-b")
        assertEquals(1, stable.size)
        assertEquals("build-b", stable.single().gameBuild)
    }

    @Test fun doesNotMergeUnitsAtSeparateHorizontalPositions() {
        val tracker = BoardUnitTemporalTracker()
        tracker.observe(listOf(unit(x = 0.20f)), 1_000L)
        val result = tracker.observe(listOf(unit(x = 0.34f)), 2_000L)
        assertFalse(result.isNotEmpty())
    }
}
