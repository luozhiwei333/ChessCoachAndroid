package com.chesscoach

import android.graphics.Bitmap
import android.util.Base64
import com.chesscoach.automation.agent.AgentObservationSource
import com.chesscoach.automation.agent.CapturedAgentFrame
import com.chesscoach.automation.agent.CloudFramePayload
import com.chesscoach.automation.agent.FrameDescriptor
import com.chesscoach.automation.agent.GameActionType
import com.chesscoach.automation.agent.GameObservation
import com.chesscoach.automation.agent.GameScreenState
import com.chesscoach.automation.agent.RecognizedValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Converts the existing conservative HUD parser output into the cloud-agent contract. */
object HudAgentObservationAdapter {
    fun convert(hud: HudObservation, width: Int, height: Int, frameId: String, capturedAtEpochMs: Long): GameObservation {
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
            shop = emptyList(),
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

/** JPEG encoder for a captured game frame; no network call is performed here. */
object AgentFrameEncoder {
    fun encode(bitmap: Bitmap, hud: HudObservation): CapturedAgentFrame? {
        if (!hud.isLikelyGameScreen) return null
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)) return null
        val bytes = output.toByteArray()
        if (bytes.isEmpty() || bytes.size > 8_000_000) return null
        val frameId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val observation = HudAgentObservationAdapter.convert(hud, bitmap.width, bitmap.height, frameId, now)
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