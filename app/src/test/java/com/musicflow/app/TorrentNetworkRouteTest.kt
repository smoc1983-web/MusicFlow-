package com.musicflow.app
import org.junit.Assert.*
import org.junit.Test
class TorrentNetworkRouteTest {
    @Test fun systemDoesNotConfigureProxy() {
        assertFalse(TorrentNetworkRoute.SYSTEM.usesProxy)
        assertNull(TorrentNetworkRoute.SYSTEM.proxyPort)
    }
    @Test fun localProxyRequiresExplicitPort() {
        assertEquals(1080, TorrentNetworkRoute.localSocks5("1080").proxyPort)
        assertTrue(TorrentNetworkRoute.localSocks5(" 65535 ").usesProxy)
        listOf("", "0", "65536", "127.0.0.1:1080", "-1", "abcd").forEach {
            try { TorrentNetworkRoute.localSocks5(it); fail("accepted " + it) }
            catch (_: IllegalArgumentException) { }
        }
    }
}
