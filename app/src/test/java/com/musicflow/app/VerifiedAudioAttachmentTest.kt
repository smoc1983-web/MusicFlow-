package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class VerifiedAudioAttachmentTest {
    private val url = "https://example.org/download/recording"
    private fun info(status: Int = 200, type: String = "audio/mpeg",
        length: Long = 2048, disposition: String? = "attachment; filename=recording.mp3") =
        DirectTransferInfo.fromHeaders(status, length, type, "bytes", null, null, disposition)

    @Test fun authorizedAttachmentProducesActualDownloadPlan() {
        val attachment = requireNotNull(VerifiedAudioAttachment.from(url, info()))
        val plan = MediaDownloadPolicy.planVerifiedAudio(url, "Recording", attachment)
            as DownloadPlanResult.Accepted
        assertEquals("Recording.mp3", plan.value.fileName)
        assertEquals("MusicFlow/Music", plan.value.relativeDirectory)
        assertEquals(url, plan.value.url)
        assertEquals("audio/mpeg", plan.value.mimeType)
    }

    @Test fun rejectsStreamingOrUnknownOrNonAudioResponses() {
        assertNull(VerifiedAudioAttachment.from(url, info(disposition = null)))
        assertNull(VerifiedAudioAttachment.from(url, info(disposition = "inline")))
        assertNull(VerifiedAudioAttachment.from(url, info(type = "text/html")))
        assertNull(VerifiedAudioAttachment.from(url, info(length = -1)))
        assertNull(VerifiedAudioAttachment.from(url, info(type = "application/vnd.apple.mpegurl")))
    }

    @Test fun doesNotBypassHttpDenialsOrRedirects() {
        for (status in listOf(206, 302, 401, 403, 500))
            assertNull(VerifiedAudioAttachment.from(url, info(status = status)))
    }

    @Test fun attachmentIsBoundToOriginalExplicitUrl() {
        val attachment = requireNotNull(VerifiedAudioAttachment.from(url, info()))
        assertTrue(MediaDownloadPolicy.planVerifiedAudio(url + "2", "Test", attachment)
            is DownloadPlanResult.Rejected)
        for (candidate in listOf("http://example.org/download", "zaycev://track/1",
            "https://user:pass@example.org/download", url + "?token=a",
            "https://example.org/master.m3u8"))
            assertFalse(VerifiedAudioAttachment.canProbe(candidate))
    }
}
