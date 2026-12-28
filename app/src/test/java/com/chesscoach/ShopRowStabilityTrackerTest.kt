package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertNull(tracker.observe(listOf(row())))
        assertNull(tracker.observe(listOf(row(shift = 0.004f))))
        val stable = tracker.observe(listOf(row(shift = -0.003f)))
        assertEquals(3, stable?.supportingFrames)
        assertEquals(4, stable?.windowSize)
    }

    @Test fun doesNotRequireChampionNamesToRemainTheSameAcrossRerolls() {
        val tracker = ShopRowStabilityTracker()
        tracker.observe(listOf(row(suffix = "_a")))
        tracker.observe(listOf(row(suffix = "_b")))
        val stable = tracker.observe(listOf(row(suffix = "_c")))
        assertEquals(3, stable?.supportingFrames)
    }

    @Test fun rejectsUnstableGeometryAndResetsOnEmptyFrame() {
        val tracker = ShopRowStabilityTracker()
        tracker.observe(listOf(row()))
        tracker.observe(listOf(row(shift = 0.10f)))
        assertNull(tracker.observe(listOf(row(shift = 0.20f))))
        tracker.reset()
        assertNull(tracker.observe(listOf(row())))
    }
}
