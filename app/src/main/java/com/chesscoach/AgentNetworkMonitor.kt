package com.chesscoach

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reports whether Android currently has a validated internet route.
 * This is a transport prerequisite only; it does not prove that the configured
 * cloud gateway or model provider is reachable.
 *
 * The optional callback reports validated-route transitions only. It is invoked
 * on the caller/platform callback thread and must remain lightweight.
 */
class AgentNetworkMonitor(
    context: Context,
    onAvailabilityChanged: (Boolean) -> Unit = {}
) : Closeable {
    private val connectivity = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val available = AtomicBoolean(false)
    private val routeTracker = AgentNetworkRouteTracker()
    private val statusPublisher = AgentNetworkStatusPublisher(onAvailabilityChanged)
    @Volatile private var activeNetwork: Network? = null
    @Volatile private var closed = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            // Wait for this network's capabilities. Android can deliver onAvailable
            // before onCapabilitiesChanged; publishing false here causes a false
            // unavailable/available flap during otherwise healthy handovers.
            activeNetwork = network
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (network == activeNetwork) {
                val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                routeTracker.onCapabilitiesChanged(network, validated)?.let(::publishAvailability)
            }
        }

        override fun onLost(network: Network) {
            if (network == activeNetwork) {
                activeNetwork = null
                routeTracker.onLost(network)?.let(::publishAvailability)
            }
        }

        override fun onUnavailable() {
            activeNetwork = null
            routeTracker.onUnavailable()?.let(::publishAvailability)
        }
    }

    init {
        val current = connectivity.activeNetwork
        if (current != null) {
            val caps = connectivity.getNetworkCapabilities(current)
            if (caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            ) {
                activeNetwork = current
                available.set(routeTracker.seed(current, true))
            }
        }
        if (current == null) routeTracker.seed(null, false)
        try {
            connectivity.registerDefaultNetworkCallback(callback)
        } catch (e: Exception) {
            available.set(false)
            throw e
        }
        statusPublisher.publish(available.get())
    }

    fun isInternetValidated(): Boolean = !closed && available.get()

    private fun publishAvailability(value: Boolean) {
        if (closed) return
        if (available.getAndSet(value) != value) statusPublisher.publish(value)
    }

    override fun close() {
        if (closed) return
        closed = true
        available.set(false)
        activeNetwork = null
        routeTracker.onUnavailable()
        statusPublisher.publish(false)
        try {
            connectivity.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
            // Already unregistered by the platform.
        }
    }
}
