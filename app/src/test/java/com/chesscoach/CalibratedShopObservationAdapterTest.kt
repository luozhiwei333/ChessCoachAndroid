package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class CalibratedShopObservationAdapterTest {
    private fun calibration(verified: Boolean = true) = ShopRegionCalibration(
        calibrationId = "device-calibration-1",
        gameBuild = "jcc-cn-build",
        screenAspectRatio = 2.0f,
        roiLeft = 0.24f, roiTop = 0.78f, roiRight = 0.76f, roiBottom = 0.98f,
        slotCentersX = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f),
        slotCenterY = 0.88f,
        slotHalfWidth = 0.035f,
        slotHalfHeight = 0.06f,
        verifiedOnDevice = verified
    )

    private fun row() = ShopChampionDiagnostics.RowHypothesis(
        candidates = (0..4).map { index ->
            ShopChampionDiagnostics.Candidate(
                championId = "champion_$index",
                championName = "Champion $index",
                cost = 2,
                normalizedCenterX = 0.30f + index * 0.10f,
                normalizedCenterY = 0.88f,
                confidence = 0.95f,
                text = "Champion $index"
            )
        },
        normalizedCenterY = 0.88f,
        verticalBand = "bottom",
        spacingCoefficientOfVariation = 0f
    )

    private fun evidence(
        frameId: String = "frame-1",
        verified: Boolean = true,
        slots: List<ShopSlotObservation>? = null
    ): FrameShopEvidence? {
        val calibration = calibration(verified)
        val validation = calibration.validate(row(), "frame-1", 2000, 1000, "jcc-cn-build")
        val adjusted = if (slots == null) validation else validation.copy(slots = slots)
        return FrameShopEvidence.fromValidation(frameId, calibration, adjusted)
    }

    private fun slots() = (0..4).map { index ->
        ShopSlotObservation(index, "champion_$index", 2, 0.95f)
    }

    @Test fun completeVerifiedSameFrameEvidenceMapsFiveSlots() {
        val result = CalibratedShopObservationAdapter.convert(evidence(), "frame-1", "device-calibration-1", "jcc-cn-build")
        assertEquals(5, result.size)
        assertEquals((0..4).toList(), result.map { it.slot })
        assertTrue(result.all { it.championId?.frameId == "frame-1" && it.cost?.frameId == "frame-1" })
    }

    @Test fun validationCannotBeRelabeledAsAnotherFrame() {
        val calibration = calibration()
        val validation = calibration.validate(row(), "frame-1", 2000, 1000, "jcc-cn-build")
        assertNull(FrameShopEvidence.fromValidation("frame-2", calibration, validation))
    }

    @Test fun mismatchedFrameIsRejected() {
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(), "frame-2", "device-calibration-1", "jcc-cn-build").isEmpty())
    }

    @Test fun unverifiedCalibrationCannotCreateEvidence() {
        assertNull(evidence(verified = false))
    }

    @Test fun validationCannotBeReusedWithDifferentCalibrationIdentity() {
        val original = calibration()
        val validation = original.validate(row(), "frame-1", 2000, 1000, "jcc-cn-build")
        val substituted = original.copy(calibrationId = "different-calibration")
        assertNull(FrameShopEvidence.fromValidation("frame-1", substituted, validation))
    }

    @Test fun incompleteOrDuplicateSlotsAreRejected() {
        assertNull(evidence(slots = slots().take(4)))
        val duplicate = slots().toMutableList().also { it[4] = it[3].copy(slotIndex = 3) }
        assertNull(evidence(slots = duplicate))
    }

    @Test fun mismatchedCalibrationOrGameBuildIsRejected() {
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(), "frame-1", "other-calibration", "jcc-cn-build").isEmpty())
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(), "frame-1", "device-calibration-1", "other-build").isEmpty())
    }

    @Test fun lowConfidenceOrUnknownSlotIsRejected() {
        val low = slots().toMutableList().also { it[2] = it[2].copy(confidence = 0.70f) }
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(slots = low), "frame-1", "device-calibration-1", "jcc-cn-build").isEmpty())
        val unknown = slots().toMutableList().also { it[2] = it[2].copy(unitId = null) }
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(slots = unknown), "frame-1", "device-calibration-1", "jcc-cn-build").isEmpty())
    }
}
