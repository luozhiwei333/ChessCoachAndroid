package com.chesscoach

import com.chesscoach.automation.agent.ActionExecutionStatus
import com.chesscoach.automation.agent.FrameDescriptor
import com.chesscoach.automation.agent.GameActionType
import com.chesscoach.automation.agent.PlannedGameAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ShopGestureCalibrationAdapterTest {
    private fun profile(verified: Boolean = true, centers: List<Float> = listOf(0.12f, 0.31f, 0.50f, 0.69f, 0.88f)) =
        ShopRegionCalibration(
            calibrationId = "device-shop-calibration",
            gameBuild = "1.15.36",
            screenAspectRatio = 20f / 9f,
            roiLeft = 0.05f,
            roiTop = 0.30f,
            roiRight = 0.95f,
            roiBottom = 0.80f,
            slotCentersX = centers,
            slotCenterY = 0.55f,
            slotHalfWidth = 0.07f,
            slotHalfHeight = 0.12f,
            verifiedOnDevice = verified
        )

    @Test fun verifiedProfileMapsFivePurchaseCentersInOrder() {
        val result = ShopGestureCalibrationAdapter.fromProfile(profile())
        requireNotNull(result)
        assertEquals("device-shop-calibration", result.calibrationId)
        assertEquals("1.15.36", result.gameBuild)
        assertEquals(5, result.slotCenters.size)
        assertEquals(0.12f, result.slotCenters.first().x, 0.0001f)
        assertEquals(0.88f, result.slotCenters.last().x, 0.0001f)
        assertEquals(0.55f, result.slotCenters[2].y, 0.0001f)
    }

    @Test fun verifiedGestureTargetsAreDefensivelyImmutable() {
        val input = mutableListOf(
            com.chesscoach.automation.agent.NormalizedPoint(0.12f, 0.55f),
            com.chesscoach.automation.agent.NormalizedPoint(0.31f, 0.55f),
            com.chesscoach.automation.agent.NormalizedPoint(0.50f, 0.55f),
            com.chesscoach.automation.agent.NormalizedPoint(0.69f, 0.55f),
            com.chesscoach.automation.agent.NormalizedPoint(0.88f, 0.55f)
        )
        val calibration = VerifiedShopGestureCalibration(
            calibrationId = "immutable-gesture-profile",
            gameBuild = "1.15.36",
            frameAspectRatio = 20f / 9f,
            slotCenters = input,
            verifiedOnDevice = true
        )
        input[0] = com.chesscoach.automation.agent.NormalizedPoint(0.99f, 0.99f)
        input.clear()
        assertEquals(5, calibration.slotCenters.size)
        assertEquals(0.12f, calibration.slotCenters.first().x, 0.0001f)
        try {
            (calibration.slotCenters as MutableList<com.chesscoach.automation.agent.NormalizedPoint>).clear()
            fail("gesture target list must be immutable")
        } catch (_: UnsupportedOperationException) {
            // Expected: executor-owned immutable gesture targets.
        }
        assertTrue(calibration.verifiedOnDevice)
    }

    @Test fun unverifiedProfileIsRejected() {
        assertNull(ShopGestureCalibrationAdapter.fromProfile(profile(verified = false)))
    }

    @Test fun malformedCentersAreRejected() {
        assertNull(ShopGestureCalibrationAdapter.fromProfile(profile(centers = listOf(0.1f, 0.3f))))
        assertNull(ShopGestureCalibrationAdapter.fromProfile(profile(centers = listOf(0.1f, 0.3f, Float.NaN, 0.7f, 0.9f))))
    }

    @Test fun missingBlankOrReplacedCaptureSessionStopsBeforeAndroid() = runBlocking {
        val action = PlannedGameAction("a", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f")
        val frame = FrameDescriptor(1280, 576, 0, 10_000L, "f")
        for ((original, active) in listOf("old" to null, "old" to "new", " " to " ")) {
            val executor = CalibratedShopGestureExecutor(
                requireNotNull(ShopGestureCalibrationAdapter.fromProfile(profile())),
                currentGameBuild = { error("stale session must stop before build lookup") },
                currentCaptureSessionId = { active },
                currentTimeMs = { 10_100L }
            )
            val report = executor.execute(action, frame, original)
            assertEquals(ActionExecutionStatus.REJECTED, report.status)
            assertEquals("capture_session_not_current", report.evidence)
        }
    }

    @Test fun restartDuringCalibrationCheckAlsoRejectsBeforeAndroid() = runBlocking {
        var active = "old"
        val executor = CalibratedShopGestureExecutor(
            requireNotNull(ShopGestureCalibrationAdapter.fromProfile(profile())),
            currentGameBuild = { active = "new"; "1.15.36" },
            currentCaptureSessionId = { active },
            currentTimeMs = { 10_100L }
        )
        val report = executor.execute(
            PlannedGameAction("a", GameActionType.BUY_SHOP_SLOT, 0, rationale = "test", basedOnFrameId = "f"),
            FrameDescriptor(1280, 576, 0, 10_000L, "f"), "old"
        )
        assertEquals(ActionExecutionStatus.REJECTED, report.status)
        assertEquals("capture_session_not_current", report.evidence)
    }
}
