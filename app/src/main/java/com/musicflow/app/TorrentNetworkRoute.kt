package com.musicflow.app

/** Optional loopback SOCKS5 endpoint, configured only for libtorrent. */
internal data class TorrentNetworkRoute private constructor(val proxyPort: Int?) {
    val usesProxy: Boolean get() = proxyPort != null
    val label: String get() = if (usesProxy) "SOCKS5" else "Системная сеть"
    companion object {
        val SYSTEM = TorrentNetworkRoute(null)
        fun localSocks5(port: String): TorrentNetworkRoute {
            val value = port.trim()
            require(value.matches(Regex("[0-9]{1,5}"))) { "Укажите порт локального SOCKS5" }
            val number = value.toInt()
            require(number in 1..65535) { "Порт должен быть от 1 до 65535" }
            return TorrentNetworkRoute(number)
        }
    }
}
