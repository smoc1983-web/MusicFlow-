package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class RenderedDownloadDiscoveryTest {
    @Test fun acceptsOnlyPublicDirectOrVerifiableAudioCandidates() {
        val raw = """["https://dl.zaycev.net/a.mp3","https://dl.zaycev.net/download","https://dl.zaycev.net/a.mp3","https://dl.zaycev.net/a.m3u8","https://dl.zaycev.net/a.mp3?token=secret","https://other.example/a.mp3","https://dl.zaycev.net:444/a.mp3","blob:example","https://zaycev.net/index.html"]"""
        assertEquals(listOf("https://dl.zaycev.net/a.mp3", "https://dl.zaycev.net/download"),
            RenderedDownloadDiscovery.parse(raw))
    }
    @Test fun malformedOrOversizedBrowserOutputIsIgnored() {
        assertTrue(RenderedDownloadDiscovery.parse(null).isEmpty())
        assertTrue(RenderedDownloadDiscovery.parse("bad").isEmpty())
        assertTrue(RenderedDownloadDiscovery.parse("x".repeat(31_000)).isEmpty())
    }
}
