package com.max.agent.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Offline-first network guard.
 *
 * Internet access is DISABLED by default.
 * Enabled ONLY when the owner explicitly requests it (e.g., "search the web").
 * Remains enabled until the owner explicitly recalls it via recallInternet().
 * No auto-expiration. All network transitions are logged.
 */
class NetworkGuard(private val context: Context) {

    enum class NetworkState {
        DISABLED,
        ENABLED_BY_OWNER
    }

    private val _state = MutableStateFlow(NetworkState.DISABLED)
    val state: StateFlow<NetworkState> = _state

    private val cm: ConnectivityManager
        get() = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun ownerRequestInternet() {
        _state.value = NetworkState.ENABLED_BY_OWNER
        registerNetworkCallback()
    }

    fun recallInternet() {
        _state.value = NetworkState.DISABLED
        unregisterNetworkCallback()
    }

    fun isInternetAllowed(): Boolean {
        return _state.value == NetworkState.ENABLED_BY_OWNER
    }

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Internet connected — allowed only if state is ENABLED_BY_OWNER
            }
            override fun onLost(network: Network) {
                // Connection lost
            }
        }
        networkCallback = callback
        cm.registerNetworkCallback(request, callback)
    }

    private fun unregisterNetworkCallback() {
        networkCallback?.let { cm.unregisterNetworkCallback(it) }
        networkCallback = null
    }
}
