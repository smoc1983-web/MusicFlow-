package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class CinemaEpisodeVariantsPolicyTest {
    private fun item(id: String, title: String, season: Int? = null, number: Int? = null) =
        CinemaTitle(id, "source", title, CinemaKind.SERIES, null, "", null, "",
            null, emptyList(), "Каталог", seasonNumber = season, episodeNumber = number)

    @Test fun screenshotNumberingDoesNotUseSeasonAsEpisode() {
        val two = item("a", "Джентльмены Сезон 1 серия 2 (сериал 2024)")
        val three = item("b", "Джентльмены Сезон 1 серия 3 (сериал 2024)")
        assertEquals(2, CinemaSeriesSearch.enrich(two).episodeNumber)
        assertEquals(3, CinemaSeriesSearch.enrich(three).episodeNumber)
        assertEquals(2, CinemaSeriesSearch.enrich(item("c", "Джентльмены 1 сезон 2 серия")).episodeNumber)
    }

    @Test fun distinctUploadsStaySelectableAndWatchedCountIsPerEpisode() {
        val first = item("a", "Сериал 1 сезон 1 серия")
        val alternate = item("b", "Сериал 1 сезон 1 серия другая озвучка")
        val second = item("c", "Сериал Сезон 1 серия 2")
        val otherSeason = item("d", "Сериал 2 сезон 1 серия")
        val groups = CinemaEpisodeVariantsPolicy.group(listOf(first, alternate, second, otherSeason), 1)
        assertEquals(listOf(1, 2), groups.map { it.number })
        assertEquals(setOf("a", "b"), groups.first().variants.map { it.id }.toSet())
        assertEquals(1, CinemaEpisodeVariantsPolicy.countWatched(groups, setOf(first.key, alternate.key)))
        assertFalse(groups.last().watched(setOf(first.key)))
        val rows = CinemaEpisodeVariantsPolicy.rows(listOf(first, alternate, second), 1, listOf(1, 3))
        assertEquals(listOf(1, 2, 3), rows.map { it.number })
        assertTrue(rows.last().variants.isEmpty())
    }

    @Test fun unknownEpisodesAreNotMergedAndSubtitleUsesPlayingEpisode() {
        val a = item("a", "Неизвестная серия")
        val b = item("b", "Другая запись")
        assertEquals(2, CinemaEpisodeVariantsPolicy.group(listOf(a, b), 1).size)
        assertEquals("1 сезон • 3 серия", CinemaEpisodeVariantsPolicy.playerSubtitle(
            item("c", "Джентльмены Сезон 1 серия 3")))
    }
}
