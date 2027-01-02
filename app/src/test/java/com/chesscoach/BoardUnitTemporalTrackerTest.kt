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

    @Test fun replayedFramesAndDuplicateCaptureTimesCannotAddSupport() {
        val tracker = BoardUnitTemporalTracker()
        val units = listOf(unit())
        assertTrue(tracker.observe(units, 1000L, "a", "cn").isEmpty())
        assertTrue(tracker.observe(units, 1000L, "b", "cn").isEmpty())
        assertTrue(tracker.observe(units, 1100L, "a", "cn").isEmpty())
        val stable = tracker.observe(units, 1200L, "b", "cn").single()
        assertEquals(2, stable.supportingFrames)
        assertTrue(tracker.observe(units, 1300L, "a", "cn").isEmpty())
    }

    @Test fun newCaptureSessionMustBuildIndependentSupport() {
        val tracker = BoardUnitTemporalTracker()
        val units = listOf(unit())
        tracker.observe(units, 1000L, "a", "cn", "old")
        assertTrue(tracker.observe(units, 1100L, "b", "cn", "new").isEmpty())
        assertEquals(1, tracker.observe(units, 1200L, "c", "cn", "new").size)
    }

    @Test fun interveningEmptyFrameCannotExtendExpiredSupport() {
        val tracker = BoardUnitTemporalTracker(maxObservationGapMs = 1000)
        tracker.observe(listOf(unit()), 1000L)
        tracker.observe(emptyList(), 1800L)
        assertTrue(tracker.observe(listOf(unit()), 2400L).isEmpty())
    }

    @Test fun oneToManyAndManyToOneMatchesAreAmbiguousInEitherOrder() {
        val neighbors = listOf(unit(0.37f), unit(0.43f))
        for (pair in listOf(neighbors, neighbors.reversed())) {
            val tracker = BoardUnitTemporalTracker()
            tracker.observe(listOf(unit()), 1000L)
            assertTrue(tracker.observe(pair, 1100L).isEmpty())
            tracker.reset()
            tracker.observe(pair, 1000L)
            assertTrue(tracker.observe(listOf(unit()), 1100L).isEmpty())
        }
    }

    @Test fun duplicateBarsDoNotSuppressAnIndependentNeighbor() {
        val tracker = BoardUnitTemporalTracker()
        val neighbor = unit(0.62f)
        tracker.observe(listOf(unit(), neighbor), 1000L)
        val stable = tracker.observe(listOf(unit(), unit(), neighbor), 1100L)
        assertEquals(neighbor, stable.single().candidate)
    }

    @Test fun malformedPriorGeometryOrConfidenceCannotConfirmValidCurrentBar() {
        val good = unit()
        val invalid = listOf(
            good.copy(left = good.right, right = good.left),
            good.copy(top = good.bottom, bottom = good.top),
            good.copy(left = -0.001f, right = 0.921f), // same center, out of bounds
            good.copy(confidence = Float.NaN),
            good.copy(confidence = Float.POSITIVE_INFINITY),
            good.copy(confidence = -0.001f),
            good.copy(confidence = 1.001f),
            good.copy(left = Float.NaN)
        )
        for (bad in invalid) {
            val tracker = BoardUnitTemporalTracker()
            assertTrue(tracker.observe(listOf(bad), 1000L, "bad", "cn", "session").isEmpty())
            assertTrue(tracker.observe(listOf(good), 1100L, "first", "cn", "session").isEmpty())
            assertEquals(2, tracker.observe(listOf(good), 1200L, "second", "cn", "session")
                .single().supportingFrames)
        }
    }

    @Test fun malformedMixedObservationInvalidatesExistingTemporalSupport() {
        val tracker = BoardUnitTemporalTracker()
        val good = unit()
        val bad = unit(0.62f).copy(confidence = Float.NaN)
        tracker.observe(listOf(good), 1000L, "before", "cn", "session")
        assertTrue(tracker.observe(listOf(good, bad), 1100L, "mixed", "cn", "session").isEmpty())
        assertTrue(tracker.observe(listOf(good), 1200L, "after", "cn", "session").isEmpty())
        assertEquals(1, tracker.observe(listOf(good), 1300L, "fresh", "cn", "session").size)
    }

    @Test fun invalidElapsedClockCannotProvideSupportOrOverflowGap() {
        val good = unit()
        for (invalid in listOf(-1L, Long.MIN_VALUE)) {
            val tracker = BoardUnitTemporalTracker()
            assertTrue(tracker.observe(listOf(good), invalid, "bad", "cn", "session").isEmpty())
            assertTrue(tracker.observe(listOf(good), 0L, "first", "cn", "session").isEmpty())
            assertEquals(2, tracker.observe(listOf(good), 100L, "second", "cn", "session")
                .single().supportingFrames)
        }
    }
}
