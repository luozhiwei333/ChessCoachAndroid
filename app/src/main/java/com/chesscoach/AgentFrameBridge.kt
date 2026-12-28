package com.chesscoach

import android.graphics.Bitmap
import android.util.Base64
import com.chesscoach.automation.agent.AgentObservationSource
import com.chesscoach.automation.agent.CapturedAgentFrame
import com.chesscoach.automation.agent.CloudFramePayload
import com.chesscoach.automation.agent.FrameDescriptor
import com.chesscoach.automation.agent.GameObservation
import com.chesscoach.automation.agent.GameScreenState
import com.chesscoach.automation.agent.RecognizedValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/** Converts the existing conservative HUD parser output into the cloud-agent contract. */
object HudAgentObservationAdapter {
    fun convert(
        hud: HudObservation,
        width: Int,
        height: Int,
        frameId: String,
        capturedAtEpochMs: Long,
        shopEvidence: FrameShopEvidence? = null,
        expectedCalibrationId: String? = null,
        expectedGameBuild: String? = null
    ): GameObservation {
        val frame = FrameDescriptor(width, height, 0, capturedAtEpochMs, frameId)
        fun <T> value(observed: ObservedValue<T>) = RecognizedValue(
            observed.value, observed.confidence, observed.source.name, frameId
        )
        return GameObservation(
            frame = frame,
            screenState = if (hud.isLikelyGameScreen) GameScreenState.IN_GAME else GameScreenState.UNKNOWN,
            stage = value(hud.stage),
            gold = value(hud.gold),
            health = value(hud.health),
            level = value(hud.level),
            experience = value(hud.experience),
            shop = if (expectedCalibrationId != null && expectedGameBuild != null) {
                CalibratedShopObservationAdapter.convert(
                    shopEvidence, frameId, expectedCalibrationId, expectedGameBuild
                )
            } else emptyList(),
            board = emptyList(),
            augmentChoices = emptyList()
        )
    }
}

/**
 * Keeps only the latest compressed frame. A caller must request a new frame ID
 * after each action; stale frames are not returned as fresh observations.
 */
object LatestAgentFrameStore {
    @Volatile private var latest: CapturedAgentFrame? = null

    fun publish(frame: CapturedAgentFrame) { latest = frame }
    fun clear() { latest = null }

    suspend fun awaitNext(afterFrameId: String?, timeoutMs: Long = 6_000L): CapturedAgentFrame? =
        withTimeoutOrNull(timeoutMs) {
            while (true) {
                val current = latest
                if (current != null && current.observation.frame.frameId != afterFrameId) {
                    val age = System.currentTimeMillis() - current.observation.frame.capturedAtEpochMs
                    if (age in 0..1_500L) return@withTimeoutOrNull current
                }
                delay(100L)
            }
            null
        }
}

class CaptureServiceAgentObservationSource : AgentObservationSource {
    @Volatile private var lastFrameId: String? = null

    override suspend fun capture(): CapturedAgentFrame? {
        val frame = LatestAgentFrameStore.awaitNext(lastFrameId) ?: return null
        lastFrameId = frame.observation.frame.frameId
        return frame
    }
}

/**
 * Provenance wrapper for calibrated shop observations. Evidence is accepted only
 * when it belongs to the exact captured frame and carries an explicit device
 * calibration identity. This does not create or imply a real device calibration.
 */
class FrameShopEvidence private constructor(
    val frameId: String,
    val calibrationId: String,
    val gameBuild: String,
    val verifiedOnDevice: Boolean,
    val slots: List<com.chesscoach.ShopSlotObservation>
) {
    companion object {
        fun fromValidation(
            frameId: String,
            calibration: ShopRegionCalibration,
            validation: ShopRegionCalibration.Validation
        ): FrameShopEvidence? {
            if (frameId.isBlank() || !calibration.verifiedOnDevice ||
                calibration.calibrationId.isBlank() || calibration.gameBuild.isBlank() ||
                !validation.accepted ||
                validation.frameId != frameId ||
                validation.calibrationId != calibration.calibrationId ||
                validation.gameBuild != calibration.gameBuild ||
                validation.slots.size != 5 ||
                validation.slots.map { it.slotIndex }.sorted() != (0..4).toList()
            ) return null
            return FrameShopEvidence(
                frameId, calibration.calibrationId, calibration.gameBuild,
                true, validation.slots.toList()
            )
        }
    }
}

object CalibratedShopObservationAdapter {
    fun convert(
        evidence: FrameShopEvidence?,
        expectedFrameId: String,
        expectedCalibrationId: String,
        expectedGameBuild: String
    ): List<com.chesscoach.automation.agent.ShopSlotObservation> {
        if (evidence == null || !evidence.verifiedOnDevice ||
            evidence.frameId != expectedFrameId ||
            expectedCalibrationId.isBlank() || expectedGameBuild.isBlank() ||
            evidence.calibrationId != expectedCalibrationId ||
            evidence.gameBuild != expectedGameBuild ||
            evidence.slots.size != 5 ||
            evidence.slots.map { it.slotIndex }.sorted() != (0..4).toList()
        ) return emptyList()

        return evidence.slots.sortedBy { it.slotIndex }.map { slot ->
            val confidence = slot.confidence
            if (!confidence.isFinite() || confidence !in 0.85f..1f ||
                slot.unitId.isNullOrBlank() || slot.cost == null || slot.cost !in 1..7
            ) return emptyList()
            com.chesscoach.automation.agent.ShopSlotObservation(
                slot = slot.slotIndex,
                championId = RecognizedValue(
                    slot.unitId, confidence, "CALIBRATED_SHOP_OCR", expectedFrameId
                ),
                cost = RecognizedValue(
                    slot.cost, confidence, "CALIBRATED_SHOP_OCR", expectedFrameId
                )
            )
        }
    }
}

/** JPEG encoder for a captured game frame; no network call is performed here. */
object AgentFrameEncoder {
    fun encode(
        bitmap: Bitmap,
        hud: HudObservation,
        frameId: String,
        capturedAtEpochMs: Long,
        shopEvidence: FrameShopEvidence? = null,
        expectedCalibrationId: String? = null,
        expectedGameBuild: String? = null
    ): CapturedAgentFrame? {
        if (frameId.isBlank()) return null
        if (!hud.isLikelyGameScreen) return null
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)) return null
        val bytes = output.toByteArray()
        if (bytes.isEmpty() || bytes.size > 8_000_000) return null
        if (capturedAtEpochMs <= 0L || capturedAtEpochMs > System.currentTimeMillis()) return null
        val observation = HudAgentObservationAdapter.convert(
            hud, bitmap.width, bitmap.height, frameId, capturedAtEpochMs, shopEvidence,
            expectedCalibrationId, expectedGameBuild
        )
        val payload = CloudFramePayload(
            frameId = frameId,
            mimeType = "image/jpeg",
            base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP),
            width = bitmap.width,
            height = bitmap.height
        )
        return CapturedAgentFrame(observation, payload)
    }
}