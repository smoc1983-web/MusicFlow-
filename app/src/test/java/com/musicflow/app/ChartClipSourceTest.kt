package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class ChartClipSourceTest {
    private val first = ChartClipSource.candidate("ICEGERGERT, A-THIS 52", "Не виновен")!!
    private val second = ChartClipSource.candidate("VILLIAN, madk1d", "ДИНАСТИЯ")!!
    private val metadata = """{"title":"ICEGERGERT, A-THIS 52 - Не виновен"}"""
    private val publicOptions = """{"video_balancer":{"m3u8":"https://cdn.example.com/clip.m3u8"}}"""

    @Test fun onlyExactCandidates() {
        assertEquals("bcacf683305ed9e0e179f2bbec4808e8", first.id)
        assertEquals("41d24531f3808bba8821566da8af889f", second.id)
        assertNull(ChartClipSource.candidate("ICEGERGERT", "Не виновен"))
        assertNull(ChartClipSource.candidate(first.artist, first.title + " remix"))
        assertNull(ChartClipSource.candidate("Other", first.title))
        assertEquals(first, ChartClipSource.fromUri(first.uri))
        assertNull(ChartClipSource.fromUri(first.uri + "&override=1"))
        assertNull(ChartClipSource.fromUri(first.uri + "#fragment"))
        val generic = ChartClipSource.Candidate("0123456789abcdef0123456789abcdef", "Дуэт & певец", "Новый трек")
        assertEquals(generic, ChartClipSource.fromUri(generic.uri))
        assertTrue(ChartClipSource.matches(generic, "Дуэт & певец - Новый трек"))
        assertFalse(ChartClipSource.matches(generic, "Дуэт & певец - Новый трек (cover)"))
    }

    @Test fun metadataDoesNotAcceptAlternateRecordings() {
        assertTrue(ChartClipSource.matches(first, "ICEGERGERT, A-THIS 52 - Не виновен"))
        assertTrue(ChartClipSource.matches(second, "VILLIAN, madk1d - ДИНАСТИЯ (official music video)"))
        for (suffix in listOf(" cover", " караоке", " remix", " live", " instrumental")) {
            assertFalse(ChartClipSource.matches(first, first.artist + " - " + first.title + suffix))
        }
        assertFalse(ChartClipSource.matches(first, "Other - Не виновен"))
    }

    @Test fun publicManifestIsNotAcceptedWithoutMatchingMetadata() {
        assertEquals("https://cdn.example.com/clip.m3u8",
            ChartClipSource.validatedStream(first, metadata, publicOptions))
        assertNull(ChartClipSource.validatedStream(second, metadata, publicOptions))
        assertNull(ChartClipSource.validatedStream(first, metadata, """{"is_paid":true,"video_balancer":{"m3u8":"https://cdn.example.com/clip.m3u8"}}"""))
        assertNull(ChartClipSource.validatedStream(first, metadata, """{"video_balancer":{"m3u8":"http://localhost/clip.m3u8"}}"""))
        assertNull(ChartClipSource.validatedStream(first, metadata, """{"title":"Other - Не виновен","video_balancer":{"m3u8":"https://cdn.example.com/clip.m3u8"}}"""))
    }
}
