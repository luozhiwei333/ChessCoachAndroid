package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopRowStabilityTrackerTest {
    private fun row(y: Float = 0.82f, shift: Float = 0f, suffix: String = "") =
        ShopChampionDiagnostics.RowHypothesis(
            candidates = (0..4).map { i ->
                ShopChampionDiagnostics.Candidate(
                    championId = "unit_${i}${suffix}",
                    championName = "弈子$i",
                    cost = 2,
                    normalizedCenterX = 0.08f + i * 0.21f + shift,
                    normalizedCenterY = y,
                    confidence = 0.95f,
                    text = "弈子$i"
                )
            },
            normalizedCenterY = y,
            verticalBand = if (y < 0.5f) "top" else "bottom",
            spacingCoefficientOfVariation = 0.01f
        )

    @Test fun requiresThreeGeometricallyConsistentFramesWithinFour() {
        val tracker = ShopRowStabilityTracker()
        assertNull(tracker.observe(listOf(row()), 1_000L))
        assertNull(tracker.observe(listOf(row(shift = 0.004f)), 2_000L))
        val stable = tracker.observe(listOf(row(shift = -0.003f)), 3_000L)
        assertEquals(3, stable?.supportingFrames)
        assertEquals(3, stable?.windowSize)
        assertTrue(stable?.changedSlotIndices.isNullOrEmpty())
    }

    @Test fun doesNotRequireChampionNamesToRemainTheSameAcrossRerolls() {
        val tracker = ShopRowStabilityTracker()
        tracker.observe(listOf(row(suffix = "_a")), 1_000L)
        tracker.observe(listOf(row(suffix = "_b")), 2_000L)
        val stable = tracker.observe(listOf(row(suffix = "_c")), 3_000L)
        assertEquals(3, stable?.supportingFrames)
        assertEquals(listOf(0, 1, 2, 3, 4), stable?.changedSlotIndices)
    }

    @Test fun rejectsUnstableGeometryAndResetsOnEmptyFrame() {
        val tracker = ShopRowStabilityTracker()
        tracker.observe(listOf(row()), 1_000L)
        tracker.observe(listOf(row(shift = 0.10f)), 2_000L)
        assertNull(tracker.observe(listOf(row(shift = 0.20f)), 3_000L))
        tracker.reset()
        assertNull(tracker.observe(listOf(row()), 4_000L))
    }

    @Test fun clearsHistoryWhenObservationsAreTooFarApart() {
        val tracker = ShopRowStabilityTracker(maxObservationGapMs = 5_000L)
        tracker.observe(listOf(row()), 1_000L)
        tracker.observe(listOf(row()), 2_000L)
        assertNull(tracker.observe(listOf(row()), 10_000L))
    }
}
