package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class CalibratedShopObservationAdapterTest {
    private fun slots() = (0..4).map { index ->
        ShopSlotObservation(index, "champion_$index", 2, 0.95f)
    }

    private fun evidence(
        frameId: String = "frame-1",
        verified: Boolean = true,
        slots: List<ShopSlotObservation> = slots()
    ) = FrameShopEvidence(frameId, "device-calibration-1", "jcc-cn-build", verified, slots)

    @Test fun completeVerifiedSameFrameEvidenceMapsFiveSlots() {
        val result = CalibratedShopObservationAdapter.convert(evidence(), "frame-1", "device-calibration-1", "jcc-cn-build")
        assertEquals(5, result.size)
        assertEquals((0..4).toList(), result.map { it.slot })
        assertTrue(result.all { it.championId?.frameId == "frame-1" && it.cost?.frameId == "frame-1" })
    }

    @Test fun mismatchedFrameIsRejected() {
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(), "frame-2", "device-calibration-1", "jcc-cn-build").isEmpty())
    }

    @Test fun unverifiedCalibrationIsRejected() {
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(verified = false), "frame-1", "device-calibration-1", "jcc-cn-build").isEmpty())
    }

    @Test fun incompleteOrDuplicateSlotsAreRejected() {
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(slots = slots().take(4)), "frame-1", "device-calibration-1", "jcc-cn-build").isEmpty())
        val duplicate = slots().toMutableList().also { it[4] = it[3].copy(slotIndex = 3) }
        assertTrue(CalibratedShopObservationAdapter.convert(evidence(slots = duplicate), "frame-1", "device-calibration-1", "jcc-cn-build").isEmpty())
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
