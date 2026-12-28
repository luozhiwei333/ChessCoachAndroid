package com.chesscoach

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reports whether Android currently has a validated internet route.
 * This is a transport prerequisite only; it does not prove that the configured
 * cloud gateway or model provider is reachable.
 */
class AgentNetworkMonitor(context: Context) : Closeable {
    private val connectivity = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val available = AtomicBoolean(false)
    @Volatile private var activeNetwork: Network? = null
    @Volatile private var closed = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            activeNetwork = network
            available.set(false)
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (network == activeNetwork) {
                available.set(
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                )
            }
        }

        override fun onLost(network: Network) {
            if (network == activeNetwork) {
                activeNetwork = null
                available.set(false)
            }
        }

        override fun onUnavailable() {
            activeNetwork = null
            available.set(false)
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
                available.set(true)
            }
        }
        try {
            connectivity.registerDefaultNetworkCallback(callback)
        } catch (e: Exception) {
            available.set(false)
            throw e
        }
    }

    fun isInternetValidated(): Boolean = !closed && available.get()

    override fun close() {
        if (closed) return
        closed = true
        available.set(false)
        activeNetwork = null
        try {
            connectivity.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
            // Already unregistered by the platform.
        }
    }
}
