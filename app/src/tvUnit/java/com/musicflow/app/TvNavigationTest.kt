package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TvNavigationTest {
    @Test fun noSeekingLiveAudioOrPastEdges() {
        assertNull(tvSeek(1_000,0,1))
        assertEquals(0L,tvSeek(4_000,60_000,-1))
        assertEquals(25_000L,tvSeek(15_000,60_000,1))
        assertEquals(60_000L,tvSeek(56_000,60_000,1))
    }

    @Test fun backReturnsToSource() {
        assertEquals(TvPage.Chart,TvPage.Queue.backTo(TvPage.Chart))
        assertEquals(TvPage.Settings,TvPage.History.backTo(TvPage.Home))
        assertEquals(TvPage.Home,TvPage.Search.backTo(TvPage.Favorites))
        assertEquals(TvPage.Music,TvPage.Genres.backTo(TvPage.Music))
    }
}
