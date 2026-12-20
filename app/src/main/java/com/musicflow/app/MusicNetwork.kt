package com.musicflow.app

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** A hint for a stalled player only. It never vetoes a request or a fallback. */
@Composable
internal fun rememberMusicNetwork(): Boolean? {
    val context = LocalContext.current
    var connected by remember { mutableStateOf<Boolean?>(null) }
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { connected = true }
            override fun onLost(network: Network) {
                connected = runCatching { manager?.activeNetwork != null }.getOrNull()
            }
        }
        if (manager != null) {
            connected = runCatching {
                manager.registerDefaultNetworkCallback(listener)
                manager.activeNetwork != null
            }.getOrNull()
        }
        onDispose { runCatching { manager?.unregisterNetworkCallback(listener) } }
    }
    return connected
}
