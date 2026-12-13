package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TorrentVideoPolicyTest {
    @Test fun startupDoesNotGuessOrConvertProgressToPlayback() {
        assertEquals("Подготовка видео", TorrentVideoPolicy.waiting(false, null, 0))
        assertEquals("Ищем источники", TorrentVideoPolicy.waiting(false, 0, 0))
        assertEquals("Готовим видео", TorrentVideoPolicy.waiting(false, 2, 0))
        assertEquals("Готовим видео", TorrentVideoPolicy.waiting(false, 0, 64000))
        assertEquals("Буферизация", TorrentVideoPolicy.waiting(true, 0, 64000))
    }

    @Test fun preferKnownTitleAndActualEpisodeOverRawFilename() {
        val file = "North.S02E07.1080p.mkv"
        assertEquals("Север", TorrentVideoPolicy.title("Север", "North", file, true))
        assertEquals("Сезон 2 · Серия 7", TorrentVideoPolicy.episode(file, 0, 4))
        assertEquals("Серия 3 из 4", TorrentVideoPolicy.episode("Край.mp4", 2, 4))
        assertNull(TorrentVideoPolicy.episode("2024.mp4", 0, 1))
        assertEquals("Путешествие", TorrentVideoPolicy.title(null, "Путешествие.mp4", "Путешествие.mp4", false))
    }

    @Test fun duplicateNamesInDifferentFoldersStayDistinct() {
        val paths = listOf("Show/A/1.mp4", "Show/B/1.mp4", "Show/C.mp4")
        assertEquals(listOf("Show/A", "Show/B"), TorrentVideoPolicy.folders(paths,"Show"))
        assertEquals(listOf("Show"), TorrentVideoPolicy.folders(paths,""))
        assertEquals(listOf(""), listOf(TorrentVideoPolicy.parent("clip.mp4")))
        assertEquals("Show/A", TorrentVideoPolicy.parent(paths[0]))
    }
}
