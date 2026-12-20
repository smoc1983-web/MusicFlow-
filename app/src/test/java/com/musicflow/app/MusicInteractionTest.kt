package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class MusicInteractionTest {
    @Test fun remoteInteractionBeatsLateNetworkResponse() {
        val focus = TvRowFocus("b")
        assertNull(focus.initial(emptyList()))
        focus.interacted()
        assertNull(focus.initial(listOf("a", "b")))
    }

    @Test fun restoreIdentityAcrossReorderOrFallbackToFirstOnce() {
        val focus = TvRowFocus("b")
        assertEquals(2, focus.initial(listOf("a", "c", "b")))
        assertNull(focus.initial(listOf("b", "a")))
        assertEquals(0, TvRowFocus("gone").initial(listOf("a", "b")))
    }

    @Test fun burstUsesLastCommandInsteadOfStaleControllerPosition() {
        val steps = MusicSeekSteps()
        repeat(10) { assertEquals(1000L + (it+1) * 10000L, steps.step(1000, 130000, 1, it*40L)) }
        assertEquals(91000L, steps.step(50000, 130000, -1, 415))
        steps.clear()
        assertEquals(25000L, steps.step(15000, 130000, 1, 460))
        assertEquals(15000L, steps.step(5000, 130000, 1, 2500))
        assertEquals(0L, steps.step(2000, 130000, -1, 5000))
        assertNull(steps.step(2000, -1, 1, 5100))
    }

    @Test fun onlyNumericCatalogIdsCanProduceAnAlbumLink() {
        assertEquals("https://music.apple.com/album/42", albumPublicPage("itunes:42"))
        assertEquals("https://www.deezer.com/album/901", albumPublicPage("deezer:901"))
        for (invalid in listOf("local:9", "itunes:0", "itunes:42?secret", "deezer:../raw", "file:///x", "42")) {
            assertNull(albumPublicPage(invalid))
        }
    }
}
