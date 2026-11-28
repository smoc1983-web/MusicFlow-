package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class AudioAttachmentClipboardTest {
    @Test fun manualMusicPasteAcceptsAnUnverifiedCandidateButDoesNotAuthorizeIt() {
        val url = "https://example.org/download/recording"
        assertNull(ClipboardDownloadUrl.extract(url))
        assertEquals(url, ClipboardDownloadUrl.extract(url, allowAudioAttachment = true))
        assertNull(ClipboardDownloadUrl.extract(url + "?token=x", allowAudioAttachment = true))
    }
}
