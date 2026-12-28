package com.chesscoach

/**
 * Deduplicates network availability transitions and isolates observer failures.
 * Kept Android-free so transition behavior can be unit-tested deterministically.
 */
internal class AgentNetworkStatusPublisher(
    private val onAvailabilityChanged: (Boolean) -> Unit
) {
    private var lastPublished: Boolean? = null

    @Synchronized
    fun publish(available: Boolean) {
        if (lastPublished == available) return
        lastPublished = available
        try {
            onAvailabilityChanged(available)
        } catch (_: Exception) {
            // Observability must never affect network state or automation safety.
        }
    }
}
