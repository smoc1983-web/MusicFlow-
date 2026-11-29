package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class OfficialWebDownloadPolicyTest {
    @Test fun acceptsExplicitPublicAudioAttachment() {
        assertTrue(OfficialWebDownloadPolicy.attachmentEvent("https://dl.zaycev.net/file.mp3",
            "attachment; filename=track.mp3", "audio/mpeg"))
        assertTrue(OfficialWebDownloadPolicy.attachmentEvent("https://dl.zaycev.net/download",
            "attachment", "audio/mpeg"))
    }
    @Test fun genericBrowserMimeOnlyAdmitsAnExplicitAttachmentForFurtherVerification() {
        val url = "https://dl.zaycev.net/track.mp3"
        assertTrue(OfficialWebDownloadPolicy.attachmentEvent(url, "attachment", "application/octet-stream"))
        assertFalse(OfficialWebDownloadPolicy.attachmentEvent(url, null, "application/octet-stream"))
        val head = DirectTransferInfo.fromHeaders(200, 1234, "text/html", null, null, null, "attachment")
        assertFalse(TrackDownloadOfferPolicy.offered(MusicDownloadChoicePolicy.eligible(url, "Zaycev")!!, head))
    }
    @Test fun sameTrackPageAllowsCanonicalBrowserAddressButNeverAnotherTrack() {
        val expected = "https://zaycev.net/pages/123/123456.shtml"
        assertTrue(OfficialWebDownloadPolicy.sameTrackPage(expected, expected + "?from=search#track"))
        assertTrue(OfficialWebDownloadPolicy.sameTrackPage(expected, "https://www.zaycev.net/pages/123/123456.shtml"))
        assertFalse(OfficialWebDownloadPolicy.sameTrackPage(expected, "https://zaycev.net/pages/123/123457.shtml"))
        assertFalse(OfficialWebDownloadPolicy.sameTrackPage(expected, "https://zaycev.net.other.example/pages/123/123456.shtml"))
        assertFalse(OfficialWebDownloadPolicy.sameTrackPage(expected, null))
    }
    @Test fun rejectsPlaybackAndUnsupportedFiles() {
        val url = "https://dl.zaycev.net/file.mp3"
        assertFalse(OfficialWebDownloadPolicy.attachmentEvent(url, "inline", "audio/mpeg"))
        assertFalse(OfficialWebDownloadPolicy.attachmentEvent(url, null, "audio/mpeg"))
        assertFalse(OfficialWebDownloadPolicy.attachmentEvent(url, "attachment", "text/html"))
        assertFalse(OfficialWebDownloadPolicy.attachmentEvent("https://dl.zaycev.net/a.m3u8", "attachment", "audio/mpeg"))
    }
    @Test fun rejectsOffsiteAuthenticatedAndNonHttpsAddresses() {
        for (url in listOf("http://zaycev.net/a.mp3", "https://zaycev.net.other.example/a.mp3",
            "https://dl.zaycev.net/a.mp3?token=secret", "https://user@zaycev.net/a.mp3",
            "https://zaycev.net:444/a.mp3", "file:///tmp/a.mp3"))
            assertFalse(url, OfficialWebDownloadPolicy.publicAddress(url))
    }
}
