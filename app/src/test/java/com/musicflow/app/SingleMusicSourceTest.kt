package com.musicflow.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SingleMusicSourceTest {
    @Test fun exactlyTwoRegisteredProvidersAndNoObsoleteStreams() {
        assertEquals(listOf("zaycev", "mailru"), diagnosticMusicSources)
        assertTrue(isSupportedMusicId("zaycev:123"))
        assertTrue(isSupportedMusicId("mailru:123"))
        assertTrue(isSupportedMusicId("chart:123"))
        assertFalse(isSupportedMusicId("retired:123"))
        val track = Track("retired:1", "Song", "Artist", null,
            "https://retired.example/song.mp3", 120, alternatives = listOf(
                MusicStream("mailru:1", "https://my.mail.ru/song.mp3"),
                MusicStream("retired:2", "https://retired.example/other.mp3")))
        assertEquals(listOf("mailru:1"), track.streams().map { it.id })
    }

    @Test fun selectedSourceIsTheOnlyProviderCalled() = runBlocking {
        val calls = mutableListOf<String>()
        val registry = mapOf<String, suspend (String) -> List<String>>(
            "a" to { query -> calls += "a:$query"; listOf("first") },
            "b" to { query -> calls += "b:$query"; listOf("second") }
        )
        assertEquals(listOf("second"), searchOneProvider("b", "Queen", registry))
        assertEquals(listOf("b:Queen"), calls)
    }

    @Test fun missingProviderNeverFallsBack() = runBlocking {
        var called = false
        val registry = mapOf<String, suspend (String) -> List<String>>(
            "a" to { called = true; listOf("first") }
        )
        try {
            searchOneProvider("unknown", "Queen", registry)
            fail("Unknown provider must be rejected")
        } catch (_: IllegalArgumentException) {}
        assertFalse(called)
    }
}
