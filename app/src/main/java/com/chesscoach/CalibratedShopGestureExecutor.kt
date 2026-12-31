package com.chesscoach

import com.chesscoach.automation.agent.ActionExecutionReport
import com.chesscoach.automation.agent.ActionExecutionStatus
import com.chesscoach.automation.agent.AgentActionExecutor
import com.chesscoach.automation.agent.FrameDescriptor
import com.chesscoach.automation.agent.GameActionType
import com.chesscoach.automation.agent.PlannedGameAction
import java.util.Collections
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Narrow Android gesture adapter for a shop purchase.
 *
 * It intentionally requires an explicitly device-verified five-slot calibration.
 * Coordinates are normalized to the active display and are never guessed from a
 * generic aspect ratio. The coordinator remains responsible for fresh-frame
 * observation and post-gesture game-state verification.
 */
object ShopGestureCalibrationAdapter {
    /** Converts a saved device calibration into the exact normalized purchase tap targets. */
    fun fromProfile(profile: ShopRegionCalibration?): VerifiedShopGestureCalibration? {
        if (profile == null || !profile.verifiedOnDevice || profile.slotCentersX.size != 5 ||
            profile.gameBuild.isBlank() || profile.calibrationId.isBlank() ||
            !profile.screenAspectRatio.isFinite() || profile.screenAspectRatio <= 1f ||
            !profile.slotCenterY.isFinite() || profile.slotCentersX.any { !it.isFinite() || it !in 0f..1f }
        ) return null
        return VerifiedShopGestureCalibration(
            calibrationId = profile.calibrationId,
            gameBuild = profile.gameBuild,
            frameAspectRatio = profile.screenAspectRatio,
            slotCenters = profile.slotCentersX.map { x ->
                com.chesscoach.automation.agent.NormalizedPoint(x, profile.slotCenterY)
            },
            verifiedOnDevice = true
        )
    }
}

class VerifiedShopGestureCalibration(
    val calibrationId: String,
    val gameBuild: String,
    val frameAspectRatio: Float,
    slotCenters: List<com.chesscoach.automation.agent.NormalizedPoint>,
    val verifiedOnDevice: Boolean
) {
    /** Freeze gesture targets so an executor cannot observe caller mutations after validation. */
    val slotCenters: List<com.chesscoach.automation.agent.NormalizedPoint> =
        Collections.unmodifiableList(slotCenters.toList())

    init {
        require(calibrationId.isNotBlank())
        require(gameBuild.isNotBlank())
        require(frameAspectRatio.isFinite() && frameAspectRatio > 1f)
        require(this.slotCenters.size == 5)
    }

    fun copy(
        calibrationId: String = this.calibrationId,
        gameBuild: String = this.gameBuild,
        frameAspectRatio: Float = this.frameAspectRatio,
        slotCenters: List<com.chesscoach.automation.agent.NormalizedPoint> = this.slotCenters,
        verifiedOnDevice: Boolean = this.verifiedOnDevice
    ) = VerifiedShopGestureCalibration(
        calibrationId, gameBuild, frameAspectRatio, slotCenters, verifiedOnDevice
    )

    operator fun component1() = calibrationId
    operator fun component2() = gameBuild
    operator fun component3() = frameAspectRatio
    operator fun component4() = slotCenters
    operator fun component5() = verifiedOnDevice

    override fun equals(other: Any?): Boolean = other is VerifiedShopGestureCalibration &&
        calibrationId == other.calibrationId && gameBuild == other.gameBuild &&
        frameAspectRatio == other.frameAspectRatio && slotCenters == other.slotCenters &&
        verifiedOnDevice == other.verifiedOnDevice

    override fun hashCode(): Int {
        var result = calibrationId.hashCode()
        result = 31 * result + gameBuild.hashCode()
        result = 31 * result + frameAspectRatio.hashCode()
        result = 31 * result + slotCenters.hashCode()
        result = 31 * result + verifiedOnDevice.hashCode()
        return result
    }

    override fun toString(): String =
        "VerifiedShopGestureCalibration(calibrationId=$calibrationId, gameBuild=$gameBuild, frameAspectRatio=$frameAspectRatio, slotCenters=$slotCenters, verifiedOnDevice=$verifiedOnDevice)"
}

class CalibratedShopGestureExecutor(
    private val calibration: VerifiedShopGestureCalibration,
    private val currentGameBuild: () -> String,
    private val currentCaptureSessionId: () -> String?,
    private val currentTimeMs: () -> Long = System::currentTimeMillis,
    private val maxFrameAgeMs: Long = 1_500L
) : AgentActionExecutor {

    override suspend fun execute(
        action: PlannedGameAction,
        frame: FrameDescriptor,
        captureSessionId: String
    ): ActionExecutionReport {
        fun report(status: ActionExecutionStatus, evidence: String) = ActionExecutionReport(
            actionId = action.actionId,
            status = status,
            beforeFrameId = frame.frameId,
            afterFrameId = null,
            evidence = evidence
        )

        fun sessionIsCurrent() = CaptureSessionPolicy.isCurrent(captureSessionId, currentCaptureSessionId())
        if (!sessionIsCurrent()) {
            return report(ActionExecutionStatus.REJECTED, "capture_session_not_current")
        }
        if (action.type != GameActionType.BUY_SHOP_SLOT) {
            return report(ActionExecutionStatus.REJECTED, "unsupported_action")
        }
        if (!calibration.verifiedOnDevice) {
            return report(ActionExecutionStatus.REJECTED, "shop_calibration_not_device_verified")
        }
        val activeGameBuild = currentGameBuild()
        if (activeGameBuild.isBlank() || activeGameBuild != calibration.gameBuild) {
            return report(ActionExecutionStatus.REJECTED, "shop_calibration_game_build_mismatch")
        }
        if (frame.frameId != action.basedOnFrameId) {
            return report(ActionExecutionStatus.REJECTED, "frame_provenance_mismatch")
        }
        val age = currentTimeMs() - frame.capturedAtEpochMs
        if (age < 0L || age > maxFrameAgeMs) {
            return report(ActionExecutionStatus.REJECTED, "stale_frame_before_dispatch")
        }
        val slot = action.targetIndex
            ?: return report(ActionExecutionStatus.REJECTED, "missing_shop_slot")
        val point = calibration.slotCenters.getOrNull(slot)
            ?: return report(ActionExecutionStatus.REJECTED, "invalid_shop_slot")
        if (kotlin.math.abs(frame.width.toFloat() / frame.height - calibration.frameAspectRatio) > 0.04f) {
            return report(ActionExecutionStatus.REJECTED, "shop_calibration_aspect_mismatch")
        }
        if (!sessionIsCurrent()) {
            return report(ActionExecutionStatus.REJECTED, "capture_session_not_current")
        }
        if (!ChessCoachAccessibilityService.isAutomationEnabled() ||
            !ChessCoachAccessibilityService.isTargetGameForeground()
        ) {
            return report(ActionExecutionStatus.REJECTED, "automation_or_foreground_gate_closed")
        }
        if (currentTimeMs() - frame.capturedAtEpochMs !in 0L..maxFrameAgeMs) {
            return report(ActionExecutionStatus.REJECTED, "stale_frame_at_dispatch")
        }

        val result = withTimeoutOrNull<GestureDispatchResult>(2_500L) {
            suspendCancellableCoroutine<GestureDispatchResult> { continuation ->
                // Android queues the tap on its main thread. Recheck the original
                // session, timeout/cancellation and frame age inside that queue.
                ChessCoachAccessibilityService.tap(point.x, point.y, canDispatch = {
                    continuation.isActive && sessionIsCurrent() &&
                        currentTimeMs() - frame.capturedAtEpochMs in 0L..maxFrameAgeMs
                }) { gesture ->
                    if (continuation.isActive) continuation.resume(gesture)
                }
            }
        } ?: return report(ActionExecutionStatus.UNKNOWN, "gesture_callback_timeout_effect_unknown_do_not_retry")
        return if (result.acceptedByAndroid && result.completedByAndroid) {
            report(ActionExecutionStatus.EXECUTED, "android_gesture_completed_game_effect_unverified")
        } else {
            report(ActionExecutionStatus.REJECTED, "android_gesture_rejected")
        }
    }
}
