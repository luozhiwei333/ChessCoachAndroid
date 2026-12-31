package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ShopNameCoverageTest {
    private val xs = listOf(.12f, .30f, .48f, .66f, .84f)
    private val cal = ShopRegionCalibration("cal", "build", 2f, .04f, .2f, .94f, .5f,
        xs, .35f, .05f, .06f, true)
    private val labels = xs.mapIndexed { i, x ->
        ShopChampionDiagnostics.Candidate("unit$i", "弈子$i", 2, x, .35f, .95f, "弈子$i")
    }
    private fun quality(unrendered: Int? = null) = ShopSlotVisualQuality.Result(
        xs.indices.map { ShopSlotVisualQuality.Slot(it, 50f, 0f, 100, it == unrendered) },
        unrendered == null, "fixture")
    private fun inspect(labels: List<ShopChampionDiagnostics.Candidate>, q: ShopSlotVisualQuality.Result = quality()) =
        ShopNameCoverage.inspect(labels, cal, 1200, 600, "build", q)!!

    @Test fun incompleteCoverageDoesNotPretendMissingLabelIsAnEmptySlot() {
        val before = inspect(labels).exactQuote()!!
        val after = inspect(labels.drop(1))
        assertEquals(null, after.exactQuote())
        assertEquals(ShopNameCoverage.State.NO_LABEL, after.slots.first().state)
        assertEquals(4, after.slots.count { it.state == ShopNameCoverage.State.EXACT })
        assertEquals(ShopNameCoverage.FirstLabelChange.ABSENT_WITH_OTHERS_UNCHANGED,
            after.compareFirstAfter(before))
        assertEquals(ShopNameCoverage.FirstLabelChange.UNCHANGED, inspect(labels).compareFirstAfter(before))
    }

    @Test fun conflictsAndWeakLabelsRemainUntrusted() {
        val candidate = labels[0]
        val conflicting = labels + candidate.copy(championId = "other", confidence = .79f)
        assertEquals(ShopNameCoverage.State.AMBIGUOUS, inspect(conflicting).slots.first().state)
        assertEquals(ShopNameCoverage.State.WEAK, inspect(listOf(candidate.copy(
            matchMethod = "contained_alias", confidence = .79f))).slots.first().state)
        assertEquals(null, inspect(conflicting).exactQuote())
    }

    @Test fun changedOtherSlotOrUnrenderedTargetMakesComparisonInconclusive() {
        val before = inspect(labels).exactQuote()!!
        assertEquals(ShopNameCoverage.FirstLabelChange.INCONCLUSIVE,
            inspect(labels.drop(1).mapIndexed { i, c -> if (i == 0) c.copy(championId = "other") else c })
                .compareFirstAfter(before))
        assertEquals(ShopNameCoverage.State.UNRENDERED, inspect(labels, quality(0)).slots.first().state)
        assertEquals(ShopNameCoverage.FirstLabelChange.INCONCLUSIVE,
            inspect(labels.drop(1), quality(0)).compareFirstAfter(before))
    }

    @Test fun rejectsWrongBuildAspectOrUnverifiedCalibration() {
        assertNull(ShopNameCoverage.inspect(labels, cal, 1200, 600, "other", quality()))
        assertNull(ShopNameCoverage.inspect(labels, cal, 1000, 600, "build", quality()))
        assertNull(ShopNameCoverage.inspect(labels, cal.copy(verifiedOnDevice = false), 1200, 600, "build", quality()))
    }
}
