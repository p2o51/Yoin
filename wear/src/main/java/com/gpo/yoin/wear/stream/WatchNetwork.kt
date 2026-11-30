package com.gpo.yoin.wear.stream

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The watch's network for streaming (docs/wear.md, P2). [online] says whether anything carries traffic now —
 * Wi‑Fi, LTE or the phone's Bluetooth proxy. While the watch plays, [HighBandwidth] asks Wear OS for Wi‑Fi or
 * LTE and binds the app to it once granted (the Bluetooth proxy is slow and shared); without one the default
 * network carries on, at the transcoded 128 kbps the proxy can take. Released when playback stops.
 */
object WatchNetwork {

    fun online(context: Context): Flow<Boolean> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        if (connectivity == null) {
            send(true)
            awaitClose {}
            return@callbackFlow
        }
        fun now(): Boolean = connectivity.activeNetwork
            ?.let(connectivity::getNetworkCapabilities)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            // The default network's callback: lost = no default network now (a new one comes as onAvailable).
            override fun onLost(network: Network) {
                trySend(false)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }
        send(now())
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
        awaitClose { runCatching { connectivity.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()

    /** A held request for Wi‑Fi / LTE; [release] gives it back (and the app's default network with it). */
    class HighBandwidth(context: Context) {
        private val connectivity = context.getSystemService(ConnectivityManager::class.java)
        private var callback: ConnectivityManager.NetworkCallback? = null

        val held: Boolean get() = callback != null

        fun acquire() {
            val connectivity = connectivity ?: return
            if (callback != null) return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    connectivity.bindProcessToNetwork(network)
                }

                override fun onLost(network: Network) {
                    if (connectivity.boundNetworkForProcess == network) connectivity.bindProcessToNetwork(null)
                }
            }
            try {
                connectivity.requestNetwork(request, cb)
                callback = cb
            } catch (error: RuntimeException) {
                // SecurityException / too many requests: stream over the default network.
                Log.i(TAG, "No high-bandwidth network: ${error.message}")
            }
        }

        fun release() {
            val connectivity = connectivity ?: return
            val cb = callback ?: return
            callback = null
            connectivity.bindProcessToNetwork(null)
            runCatching { connectivity.unregisterNetworkCallback(cb) }
        }
    }

    private const val TAG = "WatchNetwork"
}
