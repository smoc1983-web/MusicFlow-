package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class SearchHistoryTest {
    @Test fun recentFirstAndRepeatedQueriesMoveToTop() {
        val first = SearchHistory.record(emptyList(), "  Кино  Группа   крови  ")
        val second = SearchHistory.record(first, "Blue Monday")
        assertEquals(listOf("Blue Monday", "Кино  Группа   крови"), second)
        assertEquals(listOf("кино группа крови", "Blue Monday"),
            SearchHistory.record(second, "кино группа крови"))
    }

    @Test fun keepTwentyWithoutCombiningDifferentSongs() {
        val queries = (1..25).fold(emptyList<String>()) { rows, index ->
            SearchHistory.record(rows, "Song #$index")
        }
        assertEquals((25 downTo 6).map { "Song #$it" }, queries)
    }

    @Test fun noEmptyOrPrivateLinks() {
        val saved = listOf("Океан")
        for (invalid in listOf("", " \t ", "file:///data/music", "video HTTPS://example.org/a?sig=1",
            "magnet:?xt=a", "content://media/1", "x".repeat(513))) {
            assertEquals(saved, SearchHistory.record(saved, invalid))
        }
    }

    @Test fun preservePunctuationAndCaseOfLastRequest() {
        var rows = SearchHistory.record(emptyList(), "AC/DC")
        rows = SearchHistory.record(rows, "AC DC")
        rows = SearchHistory.record(rows, "ac/dc")
        assertEquals(listOf("ac/dc", "AC DC"), rows)
    }
}
