package com.musicflow.app

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class OfficialTrackPageTest {
    @Test fun keepsCatalogTrackPage() {
        assertEquals("https://zaycev.net/pages/123/123456.shtml",
            OfficialTrackPage.zaycev("/pages/123/123456.shtml"))
    }
    @Test fun rejectsExternalAndMalformedPages() {
        for (path in listOf(null, "https://other.example/pages/123/123456.shtml",
            "//other.example/pages/123/123456.shtml", "/pages/123/123456.shtml?token=a",
            "/pages/../123456.shtml")) assertNull(OfficialTrackPage.zaycev(path))
    }
    @Test fun explicitFileOnlyNotPlaybackOrRestrictedLink() {
        val document = Jsoup.parse("""
            <a download href="/audio/sample.mp3">Download</a>
            <a href="/audio/play.mp3">Play</a>
            <a download aria-disabled="true" href="/audio/disabled.mp3">Disabled</a>
            <a download href="https://other.example/track.mp3">External</a>
            <a download href="/audio/song.mp3?token=test">Temporary</a>
            <a download href="/audio/stream.m3u8">Stream</a>
        """.trimIndent(), "https://zaycev.net/pages/123/123456.shtml")
        val choices = OfficialTrackPage.downloadChoices(document)
        assertEquals(listOf("https://zaycev.net/audio/sample.mp3"), choices.map { it.url })
        val info = DirectTransferInfo.fromHeaders(200, 1234, "audio/mpeg", null, null, null, "inline")
        assertFalse(TrackDownloadOfferPolicy.offered(choices.single(), info))
        assertTrue(TrackDownloadOfferPolicy.offered(choices.single(), info, explicitDownload = true))
        assertFalse(TrackDownloadOfferPolicy.offered(choices.single(),
            DirectTransferInfo.fromHeaders(403, 1234, "audio/mpeg", null, null, null), explicitDownload = true))
    }
}
