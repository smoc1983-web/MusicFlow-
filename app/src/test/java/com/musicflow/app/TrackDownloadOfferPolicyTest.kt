package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TrackDownloadOfferPolicyTest {
    private fun track(id: String, url: String, title: String = "Song", duration: Long = 120) =
        Track(id, title, "Artist", null, url, duration)
    private val direct = "https://example.org/song.mp3"
    private val choice = MusicDownloadChoicePolicy.eligible(direct, "Example")!!
    private fun response(status: Int = 200, type: String = "audio/mpeg", length: Long = 1234,
        disposition: String? = "attachment") =
        DirectTransferInfo.fromHeaders(status, length, type, null, null, null, disposition)

    @Test fun exactRecordingAndDirectFilesOnly() {
        val result = TrackDownloadOfferPolicy.candidates("Artist", "Song", 120, listOf(
            track("custom:1", direct),
            track("custom:2", "https://example.org/other.mp3", "Other"),
            track("custom:3", "https://example.org/long.mp3", duration = 200),
            track("custom:4", "https://example.org/song.m3u8"),
            track("custom:5", "https://example.org/song.mp3?token=a")
        ))
        assertEquals(listOf(direct), result.map { it.url })
    }
    @Test fun successfulExplicitAudioAttachmentAccepted() {
        assertTrue(TrackDownloadOfferPolicy.offered(choice, response()))
    }
    @Test fun playbackAndDenialAreNotDownloadOffers() {
        assertFalse(TrackDownloadOfferPolicy.offered(choice, response(disposition = "inline")))
        assertFalse(TrackDownloadOfferPolicy.offered(choice, response(disposition = null)))
        assertFalse(TrackDownloadOfferPolicy.offered(choice, response(status = 403)))
        assertFalse(TrackDownloadOfferPolicy.offered(choice, response(type = "text/html")))
        assertFalse(TrackDownloadOfferPolicy.offered(choice, response(length = -1)))
    }
}
