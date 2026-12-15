package com.musicflow.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import mfengine.Mfengine

class MusicFlowApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        TorrentTunnel.initialize(this)
    }
}

/** Process-wide gate for the torrent engine only. No process binding or VPN service. */
internal object TorrentTunnel {
    private lateinit var app: Application
    private val prefs get() = app.getSharedPreferences("torrent_route", 0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val current = MutableStateFlow("off")
    val status = current.asStateFlow()
    val systemVpn = MutableStateFlow(false)
    private var monitor: Job? = null
    private var generation = 0L
    val address get() = prefs.getString("address", "").orEmpty()
    val login get() = prefs.getString("login", "").orEmpty()
    val fingerprint get() = prefs.getString("pin", "").orEmpty()

    fun initialize(application: Application) {
        app = application
        // Before any activity or background service may access the engine.
        if (prefs.getBoolean("enabled", false)) {
            Mfengine.setTunnelEnabled(true)
            current.value = "setup"
        }
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var last: Network? = null
            override fun onAvailable(network: Network) {
                if (last != null && last != network) networkChanged()
                last = network
            }
            override fun onLost(network: Network) {
                if (last == network) {
                    last = null
                    systemVpn.value = false
                    networkChanged()
                }
            }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (last == network) systemVpn.value = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
        }
        // Keepalives and SSH socket closure also cover missed callbacks.
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    @Synchronized private fun networkChanged() {
        if (current.value in setOf("connected", "connecting")) {
            val id = generation
            scope.launch {
                synchronized(this@TorrentTunnel) {
                    if (generation == id) Mfengine.tunnelNetworkLost()
                }
            }
        }
    }

    fun requireReady() {
        check(current.value == "connected" || current.value == "off") {
            "Торрент-сеть остановлена. Проверьте VPN в настройках торрентов"
        }
    }

    @Synchronized fun change(enabled: Boolean, endpoint: String = address, user: String = login,
        password: String = "", pin: String = fingerprint) {
        if (current.value == "switching") return
        current.value = "switching"
        val id = ++generation
        monitor?.cancel()
        TorrentDownloads.cancel()
        TorrentAudioPlayback.stop(app)
        monitor = scope.launch {
            // Close old sockets before saving or opening any replacement route.
            Mfengine.setTunnelEnabled(true)
            val saved = prefs.edit().putBoolean("enabled", enabled)
                .putString("address", endpoint.trim()).putString("login", user.trim())
                .putString("pin", pin.trim()).commit()
            if (!saved) {
                current.value = "storage"
                return@launch
            }
            if (!enabled) Mfengine.setTunnelEnabled(false)
            else if (password.isNotEmpty()) Mfengine.connectTunnel(endpoint.trim(), user.trim(), password, pin.trim())
            observe(id)
        }
    }

    private suspend fun observe(id: Long) {
        while (currentCoroutineContext().isActive) {
            val state = Mfengine.tunnelState()
            synchronized(this) {
                if (generation != id) return
                current.value = state
            }
            if (state != "connecting" && state != "connected") return
            delay(500)
        }
    }
}

internal fun routeReason(state: String): String? = when (state) {
    "off", "switching", "connecting", "connected" -> null
    "key" -> "Отпечаток ключа сервера не совпал. Проверьте его у владельца сервера."
    "server" -> "SSH-сервер недоступен. Проверьте IP и порт."
    "auth" -> "Не удалось войти. Проверьте логин и пароль SSH."
    "forward" -> "Сервер запретил пересылку TCP."
    "network" -> "Сеть изменилась или недоступна. Подключитесь снова."
    "lost" -> "Связь с SSH-сервером потеряна. Подключитесь снова."
    "storage" -> "Не удалось сохранить режим. Освободите место и повторите."
    else -> "Укажите IP с портом, логин и отпечаток ключа. Введите пароль для подключения."
}
