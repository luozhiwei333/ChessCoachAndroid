package com.chesscoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopSlotVisualQualityTest {
    private fun calibration() = ShopRegionCalibration(
        calibrationId = "fixture",
        gameBuild = "test",
        screenAspectRatio = 2f,
        roiLeft = 0.24f,
        roiTop = 0.78f,
        roiRight = 0.76f,
        roiBottom = 0.98f,
        slotCentersX = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f),
        slotCenterY = 0.88f,
        slotHalfWidth = 0.035f,
        slotHalfHeight = 0.06f,
        verifiedOnDevice = true
    )

    @Test fun detectsLastTwoCompletelyBlackShopSlotsWithoutRejectingOtherSlots() {
        val result = ShopSlotVisualQuality.inspect(1000, 500, calibration()) { x, _ ->
            if (x >= 580) 0xff000000.toInt() else 0xff777777.toInt()
        }
        assertFalse(result.allSlotsRendered)
        assertEquals("unrendered_slots_4_5", result.reason)
        assertEquals(listOf(false, false, false, true, true), result.slots.map { it.appearsUnrendered })
    }

    @Test fun acceptsRenderedDarkCardArtwork() {
        val result = ShopSlotVisualQuality.inspect(1000, 500, calibration()) { _, _ ->
            0xff101010.toInt()
        }
        assertTrue(result.allSlotsRendered)
        assertEquals("all_slots_have_visible_pixels", result.reason)
    }

    @Test fun detectsEntireFrameBlackout() {
        val result = ShopSlotVisualQuality.inspect(1000, 500, calibration()) { _, _ -> 0xff000000.toInt() }
        assertFalse(result.allSlotsRendered)
        assertEquals(5, result.slots.count { it.appearsUnrendered })
    }

    @Test fun invalidFrameNeverPassesAsRendered() {
        val result = ShopSlotVisualQuality.inspect(0, 500, calibration()) { _, _ -> 0xffffffff.toInt() }
        assertFalse(result.allSlotsRendered)
        assertEquals("invalid_frame_or_calibration", result.reason)
    }
}
