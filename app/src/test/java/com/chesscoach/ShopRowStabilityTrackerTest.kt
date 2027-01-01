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

    @Test fun upperShopRequiresIndependentCapturesInOneSession() {
        // 18m23-18m30 frames 02..04. Manual text and approximate name centers, not OCR results.
        val names = listOf("贾克斯", "奇亚娜", "佛耶戈", "巴德", "阿萝拉")
        val xs = listOf(326, 584, 840, 1086, 1356)
        val costs = listOf(2, 2, 3, 3, 4)
        val candidates = names.mapIndexed { i, name ->
            ShopChampionDiagnostics.Candidate("test-$i", name, costs[i], xs[i] / 1600f,
                310f / 720f, 0.98f, name)
        }
        val rows = ShopChampionDiagnostics.keepRowsInCandidateBands(
            ShopChampionDiagnostics.findFiveCardRowHypotheses(candidates)
        )
        assertTrue(rows.isNotEmpty())
        val tracker = ShopRowStabilityTracker()
        assertNull(tracker.observe(rows, 500L, "old", "first"))
        assertNull(tracker.observe(rows, 1000L, "02", "second"))
        assertNull(tracker.observe(rows, 1100L, "02", "second"))
        assertNull(tracker.observe(rows, 1500L, "03", "second"))
        assertNull(tracker.observe(rows, 1500L, "duplicate-time", "second"))
        val stable = requireNotNull(tracker.observe(rows, 2000L, "04", "second"))
        assertEquals(3, stable.supportingFrames)
        assertEquals(names, stable.row.candidates.map { it.championName })
    }

    @Test fun rollingGapsCannotKeepExpiredShopEvidenceAlive() {
        val tracker = ShopRowStabilityTracker(maxObservationGapMs = 1000L)
        assertNull(tracker.observe(listOf(row()), 100L))
        assertNull(tracker.observe(listOf(row()), 800L))
        assertNull(tracker.observe(listOf(row()), 1500L))
    }

    @Test fun alternativeHypothesisCannotHideASlotConflictOrInflateSupport() {
        val base = row()
        for (alternate in listOf(base.candidates[2].copy(cost = 3),
            base.candidates[2].copy(championId = "other"))) {
            val changed = base.copy(candidates = base.candidates.mapIndexed { i, c ->
                if (i == 2) alternate else c
            })
            for (options in listOf(listOf(base, changed), listOf(changed, base))) {
                val tracker = ShopRowStabilityTracker()
                assertNull(tracker.observe(options, 1000L))
                assertNull(tracker.observe(listOf(base), 2000L))
                val stable = requireNotNull(tracker.observe(listOf(base), 3000L))
                assertEquals(3, stable.supportingFrames)
                assertEquals(listOf(2), stable.changedSlotIndices)
            }
        }
    }
}
