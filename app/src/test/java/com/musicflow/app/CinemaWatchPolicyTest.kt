package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class CinemaWatchPolicyTest {
    @Test fun completionRequiresKnownDurationAndActualPosition() {
        assertFalse(CinemaWatchPolicy.isComplete(0, 100_000, false))
        assertFalse(CinemaWatchPolicy.isComplete(95_000, -9223372036854775807L, false))
        assertFalse(CinemaWatchPolicy.isComplete(89_999, 100_000, false))
        assertTrue(CinemaWatchPolicy.isComplete(90_000, 100_000, false))
        assertTrue(CinemaWatchPolicy.isComplete(100_000, 100_000, true))
        assertFalse(CinemaWatchPolicy.isComplete(0, 100_000, true))
    }

    @Test fun oneEpisodeDoesNotMarkOtherEpisodesOrMovies() {
        val watched = CinemaWatchPolicy.update(emptySet(), "source:episode-1", true)
        assertTrue("source:episode-1" in watched)
        assertFalse("source:episode-2" in watched)
        assertFalse("source:movie" in watched)
        assertEquals(1, CinemaWatchPolicy.countWatched(
            listOf("source:episode-1", "source:episode-1", "source:episode-2"), watched
        ))
    }

    @Test fun completionIsIdempotentAndManualResetDoesNotEraseOtherMarks() {
        val watched = setOf("source:movie", "source:episode-1")
        assertEquals(watched, CinemaWatchPolicy.update(watched, "source:movie", true))
        assertEquals(setOf("source:episode-1"),
            CinemaWatchPolicy.update(watched, "source:movie", false))
        assertEquals(watched, CinemaWatchPolicy.update(watched, "", true))
    }
}
