package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class ShopRegionCalibrationTest {
    private fun row(): ShopChampionDiagnostics.RowHypothesis {
        val xs = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f)
        val candidates = xs.mapIndexed { index, x ->
            ShopChampionDiagnostics.Candidate(
                championId = "fixture_$index",
                championName = "fixture",
                cost = 2,
                normalizedCenterX = x,
                normalizedCenterY = 0.88f,
                confidence = 0.93f,
                text = "fixture"
            )
        }
        return ShopChampionDiagnostics.RowHypothesis(candidates, 0.88f, "bottom", 0f)
    }

    private fun calibration(verified: Boolean = true) = ShopRegionCalibration(
        calibrationId = "test-fixture-only",
        gameBuild = "test-build",
        screenAspectRatio = 2.0f,
        roiLeft = 0.24f, roiTop = 0.78f, roiRight = 0.76f, roiBottom = 0.98f,
        slotCentersX = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f),
        slotCenterY = 0.88f,
        slotHalfWidth = 0.035f,
        slotHalfHeight = 0.06f,
        verifiedOnDevice = verified
    )

    @Test fun calibrationDefensivelyFreezesInputAndExposedSlotCenters() {
        val input = mutableListOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f)
        val profile = calibration().copy(slotCentersX = input)
        input[0] = 0.99f
        input.clear()
        assertEquals(listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f), profile.slotCentersX)
        try {
            (profile.slotCentersX as MutableList<Float>).add(0.80f)
            fail("exposed slot centers must be immutable")
        } catch (_: UnsupportedOperationException) {
            // Expected: immutable trusted geometry.
        }
        assertEquals(5, profile.slotCentersX.size)
        assertTrue(profile.validate(row(), "test-frame", 2000, 1000, "test-build").accepted)
    }

    @Test fun unverifiedCalibrationNeverPromotesCandidateRow() {
        val result = calibration(false).validate(row(), "test-frame", 2000, 1000, "test-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("真机校准"))
        assertTrue(result.slots.isEmpty())
    }

    @Test fun matchingVerifiedGeometryMapsExactlyFiveSlots() {
        val result = calibration().validate(row(), "test-frame", 2000, 1000, "test-build")
        assertTrue(result.reason, result.accepted)
        assertEquals(5, result.slots.size)
        assertEquals((0..4).toList(), result.slots.map { it.slotIndex })
    }

    @Test fun differentGameBuildIsRejected() {
        val result = calibration().validate(row(), "test-frame", 2000, 1000, "different-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("构建版本"))
    }

    @Test fun aspectRatioMismatchIsRejected() {
        val result = calibration().validate(row(), "test-frame", 2400, 1080, "test-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("宽高比"))
    }

    @Test fun candidateOutsideCalibratedSlotIsRejected() {
        val displaced = row().copy(
            candidates = row().candidates.mapIndexed { index, candidate ->
                if (index == 2) candidate.copy(normalizedCenterX = 0.57f) else candidate
            }
        )
        val result = calibration().validate(displaced, "test-frame", 2000, 1000, "test-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("位置不匹配"))
    }
    @Test fun nonFiniteCalibrationValuesAreRejected() {
        val invalid = calibration().copy(screenAspectRatio = Float.NaN)
        val result = invalid.validate(row(), "test-frame", 2000, 1000, "test-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("宽高比"))
    }

    @Test fun overlappingOrUnorderedSlotCentersAreRejected() {
        val overlapping = calibration().copy(
            slotCentersX = listOf(0.30f, 0.34f, 0.50f, 0.60f, 0.70f)
        )
        val result = overlapping.validate(row(), "test-frame", 2000, 1000, "test-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("校准参数无效"))
    }

    @Test fun slotBoundsMustRemainInsideCalibratedRoi() {
        val outside = calibration().copy(slotHalfHeight = 0.12f)
        val result = outside.validate(row(), "test-frame", 2000, 1000, "test-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("校准参数无效"))
    }

    @Test fun nonFiniteCandidateConfidenceIsRejected() {
        val invalidRow = row().copy(
            candidates = row().candidates.mapIndexed { index, candidate ->
                if (index == 1) candidate.copy(confidence = Float.NaN) else candidate
            }
        )
        val result = calibration().validate(invalidRow, "test-frame", 2000, 1000, "test-build")
        assertFalse(result.accepted)
        assertTrue(result.reason.contains("候选置信度"))
    }


    @Test fun calibrationAcceptsNaturalVerticalVariationAcrossChampionNames() {
        val points = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f).mapIndexed { index, x ->
            com.chesscoach.automation.agent.NormalizedPoint(
                x, listOf(0.48f, 0.50f, 0.51f, 0.54f, 0.55f)[index]
            )
        }
        val result = ShopRegionCalibrationFactory.fromTapPoints(
            points, "test-build", 2000, 1000, "variation-fixture"
        )
        assertNotNull("small per-card name baseline differences should be accepted", result)
        assertTrue(result!!.slotCenterY in 0.50f..0.54f)
        assertTrue(result.slotHalfHeight >= 0.06f)
    }

    @Test fun calibrationRejectsMarksFromDifferentVerticalRows() {
        val points = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f).mapIndexed { index, x ->
            com.chesscoach.automation.agent.NormalizedPoint(
                x, listOf(0.40f, 0.43f, 0.50f, 0.54f, 0.53f)[index]
            )
        }
        val result = ShopRegionCalibrationFactory.fromTapPoints(
            points, "test-build", 2000, 1000, "different-row-fixture"
        )
        assertNull("marks spanning unrelated rows must remain rejected", result)
    }


    @Test fun normalPurchaseCenterMarksAllowNaturalCardCenterVariation() {
        val xs = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f)
        val ys = listOf(0.79f, 0.81f, 0.80f, 0.83f, 0.82f)
        val points = xs.mapIndexed { index, x ->
            com.chesscoach.automation.agent.NormalizedPoint(x, ys[index])
        }
        val result = ShopRegionCalibrationFactory.fromTapPoints(
            points, "test-build", 2000, 1000, "purchase-center-fixture"
        )
        assertNotNull("normal card purchase-center marks should be accepted", result)
        assertEquals(0.81f, result!!.slotCenterY, 0.001f)
        assertTrue(result.slotHalfHeight >= 0.10f)
    }


    @Test fun calibratedUpperMobileShopRowMatchesItsFiveMeasuredSlots() {
        val upperCalibration = ShopRegionCalibration(
            calibrationId = "mobile-upper-shop",
            gameBuild = "test-build",
            screenAspectRatio = 2.0f,
            roiLeft = 0.24f, roiTop = 0.22f, roiRight = 0.76f, roiBottom = 0.52f,
            slotCentersX = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f),
            slotCenterY = 0.38f,
            slotHalfWidth = 0.035f,
            slotHalfHeight = 0.10f,
            verifiedOnDevice = true
        )
        val upperRow = row().copy(
            normalizedCenterY = 0.38f,
            verticalBand = "middle",
            candidates = row().candidates.map { it.copy(normalizedCenterY = 0.38f) }
        )
        assertTrue(upperCalibration.matchesCandidateRowGeometry(upperRow))
    }

    @Test fun calibratedUpperMobileShopRejectsCompetingLowerBoardTextRow() {
        val upperCalibration = ShopRegionCalibration(
            calibrationId = "mobile-upper-shop",
            gameBuild = "test-build",
            screenAspectRatio = 2.0f,
            roiLeft = 0.24f, roiTop = 0.22f, roiRight = 0.76f, roiBottom = 0.52f,
            slotCentersX = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f),
            slotCenterY = 0.38f,
            slotHalfWidth = 0.035f,
            slotHalfHeight = 0.10f,
            verifiedOnDevice = true
        )
        assertFalse(upperCalibration.matchesCandidateRowGeometry(row()))
    }

    @Test fun calibratedShopRejectsRowWithWrongHorizontalSlotCenters() {
        val upperCalibration = ShopRegionCalibration(
            calibrationId = "mobile-upper-shop",
            gameBuild = "test-build",
            screenAspectRatio = 2.0f,
            roiLeft = 0.24f, roiTop = 0.22f, roiRight = 0.76f, roiBottom = 0.52f,
            slotCentersX = listOf(0.30f, 0.40f, 0.50f, 0.60f, 0.70f),
            slotCenterY = 0.38f,
            slotHalfWidth = 0.035f,
            slotHalfHeight = 0.10f,
            verifiedOnDevice = true
        )
        val displaced = row().copy(
            normalizedCenterY = 0.38f,
            candidates = row().candidates.mapIndexed { index, candidate ->
                candidate.copy(
                    normalizedCenterX = if (index == 2) 0.57f else candidate.normalizedCenterX,
                    normalizedCenterY = 0.38f
                )
            }
        )
        assertFalse(upperCalibration.matchesCandidateRowGeometry(displaced))
    }
}
