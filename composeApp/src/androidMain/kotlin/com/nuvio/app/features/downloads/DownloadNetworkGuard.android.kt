package com.nuvio.app.features.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class DefaultNetworkStateTracker<K : Any> {
    var activeNetwork: K? = null
        private set
    var isUnmetered: Boolean = false
        private set

    fun onAvailable(network: K) {
        activeNetwork = network
        // Do not assume the network is unmetered until its capabilities arrive.
        isUnmetered = false
    }

    fun onCapabilitiesChanged(network: K, isUnmetered: Boolean) {
        if (network != activeNetwork) return
        this.isUnmetered = isUnmetered
    }

    fun onLost(network: K) {
        if (network != activeNetwork) return
        activeNetwork = null
        isUnmetered = false
    }
}

actual object DownloadNetworkGuard {
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallbackRegistered = false
    private val networkState = DefaultNetworkStateTracker<Network>()
    private val _transportState = MutableStateFlow(false)
    actual val transportState = _transportState.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            networkState.onAvailable(network)
            _transportState.value = networkState.isUnmetered
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            networkState.onCapabilitiesChanged(network, capabilities.isUnmetered())
            _transportState.value = networkState.isUnmetered
        }

        override fun onLost(network: Network) {
            networkState.onLost(network)
            _transportState.value = networkState.isUnmetered
        }
    }

    fun initialize(context: Context) {
        val manager = connectivityManager ?: context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        connectivityManager = manager
        if (networkCallbackRegistered) return

        _transportState.value = isOnWifi()
        networkCallbackRegistered = runCatching {
            manager.registerDefaultNetworkCallback(networkCallback)
        }.isSuccess
    }

    /** True on an unmetered network, the same rule as the download job's NETWORK_TYPE_UNMETERED. */
    actual fun isOnWifi(): Boolean {
        val manager = connectivityManager ?: return false
        val capabilities = manager.activeNetwork?.let(manager::getNetworkCapabilities) ?: return false
        return capabilities.isUnmetered()
    }

    private fun NetworkCapabilities.isUnmetered(): Boolean =
        hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}
