package com.musicflow.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaDownloadPolicyTest {
    @Test fun acceptsDirectMovieAndUsesVideoDirectory() {
        val result = MediaDownloadPolicy.plan(
            "https://cdn.example.org/video/film.mp4?quality=1080",
            "Фильм: 1",
            DownloadMediaKind.VIDEO
        )
        assertTrue(result is DownloadPlanResult.Accepted)
        val plan = (result as DownloadPlanResult.Accepted).value
        assertEquals("video/mp4", plan.mimeType)
        assertEquals("Фильм_ 1.mp4", plan.fileName)
        assertEquals("MusicFlow/Movies", plan.relativeDirectory)
    }

    @Test fun rejectsHlsDashAndProtectedOrIndirectLinks() {
        val rejected = listOf(
            "https://cdn.example.org/master.m3u8",
            "https://cdn.example.org/manifest.mpd",
            "zaycev://track/123",
            "https://example.org/watch?id=1",
            "file:///sdcard/private.mp3",
            "https://name:password@example.org/a.mp3",
            "javascript:alert(1)"
        )
        for (uri in rejected) {
            assertTrue("$uri must be rejected", MediaDownloadPolicy.plan(
                uri, "Movie", DownloadMediaKind.VIDEO
            ) is DownloadPlanResult.Rejected)
        }
    }

    @Test fun audioFilesAreRejected() {
        for (ext in listOf("mp3", "flac", "ogg", "m4a", "wav", "aac", "opus")) {
            assertTrue(MediaDownloadPolicy.plan("https://example.org/song.$ext", "Song", DownloadMediaKind.VIDEO) is DownloadPlanResult.Rejected)
        }
    }
    @Test fun noInsecureOrBlankRequestsAccepted() {
        assertTrue(MediaDownloadPolicy.plan(
            "http://example.org/song.mp3", "Song", DownloadMediaKind.VIDEO
        ) is DownloadPlanResult.Rejected)
        assertTrue(MediaDownloadPolicy.plan(
            "", "Song", DownloadMediaKind.VIDEO
        ) is DownloadPlanResult.Rejected)
    }
}
