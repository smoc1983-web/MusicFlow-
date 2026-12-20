package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class ChartPlaylistQueueTest {
    private val songs = listOf(
        TopSong("Первый", "Исполнитель", 100L),
        TopSong("Тест & музыка", "Дуэт / певец", 80L),
        TopSong("Последний", "Другой", 60L)
    )

    @Test fun nextSkipsDuplicateWithoutWrappingOrJumpingToUnrelatedSong() {
        val rows = listOf(songs[0], songs[0], songs[1])
        assertEquals(songs[1], ChartPlaylistQueue.next(songs[0], rows))
        assertNull(ChartPlaylistQueue.next(songs[1], rows))
        assertNull(ChartPlaylistQueue.next(songs[2], rows))
    }

    @Test fun chartQueueKeepsOrderAndStartsSelectedIndex() {
        val playable = Track(
            "zaycev:456", "Тест & музыка", "Дуэт / певец", null,
            "zaycev://track/456", 150L
        )
        val queue = ChartPlaylistQueue.build(songs[1], songs, playable)!!
        assertEquals(3, queue.tracks.size)
        assertEquals(1, queue.selectedIndex)
        assertEquals("Тест & музыка", queue.tracks[1].title)
        assertEquals("zaycev://track/456", queue.tracks[1].stream)
        assertEquals("chart", java.net.URI(queue.tracks[0].stream).scheme)
        assertEquals("chart", java.net.URI(queue.tracks[2].stream).scheme)
    }

    @Test fun chartPlaceholdersEncodeRussianCharactersAndEscapeUrlParameters() {
        val query = ChartPlaylistQueue.uri(songs[1])
        assertEquals(ChartPlaylistQueue.Lookup("Дуэт / певец", "Тест & музыка"),
            ChartPlaylistQueue.parse(query))
        assertNull(ChartPlaylistQueue.parse("chart://evil?artist=X&title=Y"))
        assertNull(ChartPlaylistQueue.parse("https://track?artist=X&title=Y"))
        assertNull(ChartPlaylistQueue.parse("chart://track?artist=X"))
        assertNull(ChartPlaylistQueue.parse("chart://track?artist=X&title=Y&redirect=Z"))
    }

    @Test fun chartSelectionMustMatchActualTrack() {
        val wrong = Track("zaycev:123", "Посторонняя", "Другой", null,
            "zaycev://track/123", 0L)
        assertNull(ChartPlaylistQueue.build(songs[1], songs, wrong))
        assertNull(ChartPlaylistQueue.build(songs[1], songs, null))
    }

    @Test fun chartDeduplicatesOnlyExactRecordingAndPreservesNeighbors() {
        val dup = songs + songs[1] + songs[0]
        val playable = Track("zaycev:456", "Тест & музыка", "Дуэт / певец",
            null, "zaycev://track/456", 0L)
        val queue = ChartPlaylistQueue.build(songs[1], dup, playable)!!
        assertEquals(3, queue.tracks.size)
        assertEquals(1, queue.selectedIndex)
    }

    @Test fun longChartKeepsSelectedTrackAndAdjacentSongsWithinBoundedQueue() {
        val chart = (1..150).map { TopSong("Song $it", "Artist", 1L) }
        fun queue(index: Int): HomePlaylistQueue {
            val song = chart[index]
            return ChartPlaylistQueue.build(song, chart, Track("zaycev:1", song.title,
                song.artist, null, "zaycev://track/1", 0L))!!
        }
        val middle = queue(119)
        assertEquals(100, middle.tracks.size)
        assertEquals("Song 120", middle.tracks[middle.selectedIndex].title)
        assertEquals("Song 119", middle.tracks[middle.selectedIndex - 1].title)
        assertEquals("Song 121", middle.tracks[middle.selectedIndex + 1].title)
        assertEquals("Song 101", queue(99).let { it.tracks[it.selectedIndex + 1].title })
        val last = queue(149)
        assertEquals(99, last.selectedIndex)
        assertEquals("Song 149", last.tracks[last.selectedIndex - 1].title)
        assertEquals("Song 150", last.tracks[last.selectedIndex].title)
        assertEquals(5, queue(5).selectedIndex)
        assertEquals("Song 1", queue(5).tracks.first().title)
    }

    @Test fun chartParserRejectsAmbiguousOrMalformedQueries() {
        for (invalid in listOf(
            "chart://track?artist=A&artist=B&title=C",
            "chart://track?artist=A&title=B&junk",
            "chart://user@track:9?artist=A&title=B",
            "chart://track?artist=A&title=B&duration=0",
            "chart://track?artist=A&title=B&duration=1&duration=2"
        )) assertNull(invalid, ChartPlaylistQueue.parse(invalid))
        assertEquals(ChartPlaylistQueue.Lookup("Дуэт / певец", "Тест & музыка", 123L),
            ChartPlaylistQueue.parse(ChartPlaylistQueue.uri(songs[1], 123L)))
    }
}
