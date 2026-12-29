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


/**
 * Tracks the active default route without treating onAvailable as proof that the
 * route is unvalidated. Android delivers capabilities asynchronously after
 * onAvailable; retain the last known state until that authoritative callback.
 */
internal class AgentNetworkRouteTracker(
    initialAvailable: Boolean = false
) {
    private var activeNetwork: Any? = null
    private var available = initialAvailable

    @Synchronized
    fun seed(network: Any?, validated: Boolean): Boolean {
        activeNetwork = network
        available = validated && network != null
        return available
    }

    @Synchronized
    fun onAvailable(network: Any) {
        activeNetwork = network
        // Deliberately retain availability until capabilities arrive.
    }

    @Synchronized
    fun onCapabilitiesChanged(network: Any, validated: Boolean): Boolean? {
        if (network !== activeNetwork || available == validated) return null
        available = validated
        return available
    }

    @Synchronized
    fun onLost(network: Any): Boolean? {
        if (network !== activeNetwork || !available) {
            if (network === activeNetwork) activeNetwork = null
            return null
        }
        activeNetwork = null
        available = false
        return false
    }

    @Synchronized
    fun onUnavailable(): Boolean? {
        activeNetwork = null
        if (!available) return null
        available = false
        return false
    }
}
