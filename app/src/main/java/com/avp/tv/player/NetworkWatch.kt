package com.avp.tv.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log

/** Knows whether the device has a network, and calls [onBack] (on a system thread) when it returns. */
internal class NetworkWatch(context: Context, private val onBack: () -> Unit) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    @Volatile
    var online: Boolean = true
        private set

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasOffline = !online
            online = true
            if (wasOffline) onBack()
        }

        override fun onLost(network: Network) { online = false }
    }

    private val registered = runCatching {
        online = manager?.activeNetwork != null
        manager?.registerDefaultNetworkCallback(callback)
        manager != null
    }.onFailure {
        online = true // unknown: behave as if connected
        Log.w("AVP_NETWORK", "cannot watch the network", it)
    }.getOrDefault(false)

    fun close() {
        if (registered) runCatching { manager?.unregisterNetworkCallback(callback) }
    }
}
