package com.chesscoach

import com.chesscoach.automation.agent.NormalizedPoint
import org.junit.Assert.*
import org.junit.Test

class ShopRegionCalibrationCodecTest {
    private fun points() = listOf(0.22f, 0.36f, 0.50f, 0.64f, 0.78f).map {
        NormalizedPoint(it, 0.38f)
    }

    @Test fun fiveUserMarkedPointsCreateAndRoundTripVerifiedCalibration() {
        val calibration = ShopRegionCalibrationFactory.fromTapPoints(
            points(), "1.15.36", 1280, 576, "test-calibration"
        )
        assertNotNull(calibration)
        val encoded = ShopRegionCalibrationCodec.encode(calibration!!)
        val decoded = ShopRegionCalibrationCodec.decode(encoded, allowVerifiedProfile = true)
        assertNotNull(decoded)
        assertTrue(decoded!!.verifiedOnDevice)
        assertEquals("1.15.36", decoded.gameBuild)
        assertEquals(calibration.slotCentersX, decoded.slotCentersX)
    }

    @Test fun decodedProfileIsNotTrustedWithoutExplicitLocalApproval() {
        val calibration = ShopRegionCalibrationFactory.fromTapPoints(
            points(), "1.15.36", 1280, 576, "test-calibration"
        )!!
        val decoded = ShopRegionCalibrationCodec.decode(
            ShopRegionCalibrationCodec.encode(calibration), allowVerifiedProfile = false
        )
        assertNotNull(decoded)
        assertFalse(decoded!!.verifiedOnDevice)
    }

    @Test fun rejectsWrongPointCountAndUnstableRows() {
        assertNull(ShopRegionCalibrationFactory.fromTapPoints(points().take(4), "1.15.36", 1280, 576, "id"))
        val unstable = points().mapIndexed { index, point ->
            if (index == 4) point.copy(y = 0.50f) else point
        }
        assertNull(ShopRegionCalibrationFactory.fromTapPoints(unstable, "1.15.36", 1280, 576, "id"))
    }

    @Test fun rejectsPortraitFramesAndOverlappingPoints() {
        assertNull(ShopRegionCalibrationFactory.fromTapPoints(points(), "1.15.36", 576, 1280, "id"))
        val overlap = listOf(0.2f, 0.22f, 0.5f, 0.65f, 0.8f).map { NormalizedPoint(it, 0.38f) }
        assertNull(ShopRegionCalibrationFactory.fromTapPoints(overlap, "1.15.36", 1280, 576, "id"))
    }
}
