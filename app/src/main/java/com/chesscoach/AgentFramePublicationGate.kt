package com.chesscoach

/**
 * Serializes recognition state changes with frame publication.
 *
 * All callbacks execute while the same monitor is held. In particular, disabling
 * recognition closes automation and clears the published frame before pause returns.
 * This class deliberately has no Android dependencies so its ordering contract can
 * be exercised by deterministic JVM tests.
 */
internal class AgentFramePublicationGate<T>(
    private val onStateChanged: (Boolean) -> Unit,
    private val onDisableAutomation: () -> Unit,
    private val onClear: () -> Unit,
    private val onPublish: (T) -> Unit
) {
    private val lock = Any()
    private var enabled = false

    fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            this.enabled = enabled
            onStateChanged(enabled)
            if (!enabled) {
                onDisableAutomation()
                onClear()
            }
        }
    }

    /**
     * [foregroundStatus] is evaluated under the publication lock so foreground
     * validation and pause have a single, well-defined ordering.
     *
     * Returns null on publication, otherwise a stable rejection reason.
     */
    fun publish(
        frame: T?,
        foregroundStatus: () -> String,
        nullFrameReason: () -> String
    ): String? = synchronized(lock) {
        val currentForeground = foregroundStatus()
        val rejectionReason = when {
            !enabled -> "recognition_paused"
            currentForeground != "target_game_foreground" -> currentForeground
            frame == null -> nullFrameReason()
            else -> null
        }
        if (rejectionReason == null && frame != null) {
            onPublish(frame)
        } else {
            onClear()
        }
        rejectionReason
    }
}
