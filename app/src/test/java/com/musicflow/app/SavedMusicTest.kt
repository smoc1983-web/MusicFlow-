package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class SavedMusicTest {
    @Test fun currentTrackSurvivesLargeAndFilteredQueues() {
        for (size in listOf(1, 120, 121, 200, 2000)) {
            for (index in listOf(0, size / 2, size - 1)) {
                val range = queueSnapshotRange(size, index)
                assertTrue(range.count() <= 120)
                val ids = range.filter { it == index || it % 2 == 0 }.map { "local:$it" }
                val restored = restoredQueueIndex(ids, "local:$index", index - range.first)
                assertEquals("local:$index", ids[restored])
            }
        }
        assertTrue(queueSnapshotRange(0, 0).isEmpty())
        assertEquals(1, restoredQueueIndex(listOf("a", "b"), null, 1))
    }

    @Test fun favoritesPreserveLocalAndChartItemsButRejectWrongUri() {
        val uri = "content://media/external/audio/media/101"
        assertTrue(validSavedTrack("local:$uri", uri))
        assertFalse(validSavedTrack("local:$uri", uri + "2"))
        assertTrue(validSavedTrack("chart:1", "chart://track?artist=Queen&title=One"))
        assertFalse(validSavedTrack("chart:1", "chart://track?artist=Queen"))
        assertFalse(validSavedTrack("mailru:1", "https://my.mail.ru.invalid/a"))
        assertTrue(validSavedTrack("mailru:1", "zaycev://track/123"))
    }
}

class AlbumQueueTest {
    @Test fun preservesOrderAndDurationAndRejectsWrongRecording() {
        val songs = listOf("Первый", "Второй", "Третий").mapIndexed { i, title ->
            AlbumSong(i + 1, title, "Группа", 180_000L)
        }
        val album = AlbumListing("Диск", "Группа", "itunes:1234", songs)
        val selected = Track("zaycev:123", "Второй", "Группа", null, "zaycev://track/123", 180L)
        val wrong = selected.copy(title = "Первый", artist = "Другая группа")
        val queue = albumQueue(album, 1, selected, listOf(wrong))
        assertEquals(1, queue.selectedIndex)
        assertEquals(songs.map { it.title }, queue.tracks.map { it.title })
        assertEquals(selected.stream, queue.tracks[1].stream)
        assertEquals(ChartPlaylistQueue.Lookup("Группа", "Первый", 180L),
            ChartPlaylistQueue.parse(queue.tracks.first().stream))
        assertEquals("Диск", queue.tracks.last().collectionTitle)
    }
}
