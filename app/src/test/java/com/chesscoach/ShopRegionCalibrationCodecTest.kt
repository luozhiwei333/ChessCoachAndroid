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

    @Test fun userMarkedShopCentersValidateAgainstTheSameDeviceFrame() {
        val calibration = ShopRegionCalibrationFactory.fromTapPoints(
            points(), "1.15.36", 1280, 576, "test-calibration"
        )!!
        val candidates = points().mapIndexed { index, point ->
            ShopChampionDiagnostics.Candidate(
                championId = "shop_unit_$index",
                championName = "测试弈子",
                cost = 2,
                normalizedCenterX = point.x,
                normalizedCenterY = point.y,
                confidence = 0.94f,
                text = "测试弈子"
            )
        }
        val row = ShopChampionDiagnostics.RowHypothesis(candidates, 0.38f, "top", 0f)
        val validation = calibration.validate(row, "frame-1", 1280, 576, "1.15.36")
        assertTrue(validation.reason, validation.accepted)
        assertEquals((0..4).toList(), validation.slots.map { it.slotIndex })
    }

    @Test fun decodedProfileIsNotTrustedWithoutExplicitLocalApproval() {
        val calibration = ShopRegionCalibrationFactory.fromTapPoints(
            points(), "1.15.36", 1280, 576, "test-calibration"
        )!!
        val decoded = ShopRegionCalibrationCodec.decode(ShopRegionCalibrationCodec.encode(calibration))
        assertNotNull(decoded)
        assertFalse(decoded!!.verifiedOnDevice)
        val forged = org.json.JSONObject(ShopRegionCalibrationCodec.encode(calibration))
            .put("verifiedOnDevice", true).toString()
        assertFalse(ShopRegionCalibrationCodec.decode(forged)!!.verifiedOnDevice)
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
