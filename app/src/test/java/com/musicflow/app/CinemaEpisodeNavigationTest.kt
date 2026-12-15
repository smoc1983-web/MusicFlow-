package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class CinemaEpisodeNavigationTest {
    private fun episode(n: Int, id: String = "upload$n") = CinemaTitle(
        id, "source", "Series", CinemaKind.SERIES, null, "", null, "",
        null, emptyList(), "", pageUrl = "https://example.org/$id",
        tvShowId = 42, seasonNumber = 3, episodeNumber = n
    )

    @Test fun previousAndNextUseEpisodeNumbersNotListOrderOrAlternateUploads() {
        val current = episode(5)
        val rows = listOf(episode(6), episode(5, "other"), current, episode(4), episode(3))
        val targets = CinemaEpisodeNavigation.neighbors(current, rows)
        assertEquals(episode(4), targets.previous)
        assertEquals(episode(6), targets.next)
    }

    @Test fun noWrapOrSilentGapSkip() {
        val rows = listOf(episode(1), episode(2), episode(4))
        assertNull(CinemaEpisodeNavigation.neighbors(episode(1), rows).previous)
        assertNull(CinemaEpisodeNavigation.neighbors(episode(2), rows).next)
        assertNull(CinemaEpisodeNavigation.neighbors(episode(4), rows).next)
        assertNull(CinemaEpisodeNavigation.neighbors(episode(4), rows).previous)
    }

    @Test fun ignoreAnotherSeasonShowProviderAndUnavailableUpload() {
        val rows = listOf(episode(6).copy(seasonNumber = 4), episode(6).copy(tvShowId = 5),
            episode(6).copy(sourceId = "other"), episode(6).copy(pageUrl = null))
        assertNull(CinemaEpisodeNavigation.neighbors(episode(5), rows).next)
        assertNull(CinemaEpisodeNavigation.neighbors(episode(5).copy(episodeNumber = null), listOf(episode(6))).next)
        assertEquals(episode(6), CinemaEpisodeNavigation.neighbors(episode(5), rows + episode(6)).next)
    }

    @Test fun preferKnownStreamAndKeepRequestedIdentityAfterResolution() {
        val ready = episode(6, "ready").copy(streamUrl = "https://example.org/6.mp4")
        assertEquals(ready, CinemaEpisodeNavigation.neighbors(episode(5), listOf(episode(6), ready)).next)
        assertNull(CinemaEpisodeNavigation.verified(ready, ready.copy(episodeNumber = 8)))
        assertNull(CinemaEpisodeNavigation.verified(ready, ready.copy(tvShowId = 7)))
        assertEquals(ready, CinemaEpisodeNavigation.verified(ready,
            ready.copy(episodeNumber = null, seasonNumber = null, tvShowId = null)))
    }
}
