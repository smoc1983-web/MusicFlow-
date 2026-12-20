package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class MusicPlaybackHintsTest {
    @Test fun bookmarkOnlyTargetsTheSameRecordingAndNeverSendsItsAddress() {
        val key = musicBookmarkKey("mailru:123", "Артист", "Зима")
        assertNotNull(key)
        assertFalse(key!!.contains("Артист"))
        assertNotEquals(key, musicBookmarkKey("mailru:123", "Артист", "Лето"))
        assertNotEquals(key, musicBookmarkKey("zaycev:123", "Артист", "Зима"))
        assertNull(musicBookmarkKey("", "Артист", "Зима"))
        assertNull(musicBookmarkKey("radio:23", "Артист", "Зима"))
        assertNull(musicBookmarkKey("ruvideo:23", "Артист", "Зима"))
        assertEquals(12345L, validBookmark(12345, 60000))
        assertEquals(0L, validBookmark(0, 60000))
        assertNull(validBookmark(-1, 60000))
        assertNull(validBookmark(12345, 10000))
        assertNull(validBookmark(12345, 0))
    }

    @Test fun offlineHintIsOnlyForAnOnlineItemWaitingForBytes() {
        assertEquals("Ожидание сети…", musicLoadingHint(false, false, 11000))
        assertEquals("Буферизация…", musicLoadingHint(true, false, 11000))
        assertEquals("Подключение…", musicLoadingHint(false, null, 0))
        assertEquals("Буферизация…", musicLoadingHint(false, true, 11000))
    }

    @Test fun previewIsExcludedBySourceFlagOnly() {
        assertFalse(musicSourcePlayable(enabled = true, preview = true))
        assertFalse(musicSourcePlayable(enabled = false, preview = false))
        assertTrue(musicSourcePlayable(enabled = true, preview = false))
    }
}
