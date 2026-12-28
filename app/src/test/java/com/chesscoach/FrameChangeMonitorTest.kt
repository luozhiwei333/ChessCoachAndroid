package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameChangeMonitorTest {

    @Test fun sameFrameRegionSnapshotIsUsedForShopBandEvidence() {
        val upper = setOf("shop_upper_candidate")
        val lower = setOf("shop_lower_candidate")
        assertTrue(shopBandHasVisualChange("top", upper))
        assertFalse(shopBandHasVisualChange("bottom", upper))
        assertTrue(shopBandHasVisualChange("bottom", lower))
        assertFalse(shopBandHasVisualChange("middle", upper))
        // A later frame's changed regions are a separate immutable snapshot.
        val laterFrame = setOf("center_popup")
        assertFalse(shopBandHasVisualChange("top", laterFrame))
    }

    @Test fun mapsCandidateRowsToTheirCorrespondingVisualBands() {
        assertEquals("shop_upper_candidate", shopCandidateRegionForBand("top"))
        assertEquals("shop_lower_candidate", shopCandidateRegionForBand("bottom"))
        assertEquals(null, shopCandidateRegionForBand("middle"))
    }

    @Test fun monitorsBothUpperAndLowerShopCandidateBands() {
        val shops = FRAME_MONITOR_REGIONS.filter { it.name.contains("shop_") }
        assertEquals(setOf("shop_upper_candidate", "shop_lower_candidate"), shops.map { it.name }.toSet())
        assertTrue(shops.any { it.y < 0.5f })
        assertTrue(shops.any { it.y + it.h > 0.5f })
    }

    @Test fun shopCandidateBandsCoverMostHorizontalCardRow() {
        val shops = FRAME_MONITOR_REGIONS.filter { it.name.contains("shop_") }
        assertTrue(shops.all { it.x <= 0.05f && it.x + it.w >= 0.95f })
        assertTrue(shops.all { it.h >= 0.18f })
    }

    @Test fun carryZoneDoesNotBecomeAnIndependentDecisionTrigger() {
        assertEquals(1, FRAME_MONITOR_REGIONS.count { it.name == "carry_zone" })
        assertEquals(22, FRAME_MONITOR_REGIONS.single { it.name == "carry_zone" }.threshold)
    }
}
