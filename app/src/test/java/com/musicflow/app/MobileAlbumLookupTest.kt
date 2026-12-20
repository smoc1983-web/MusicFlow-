package com.musicflow.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MobileAlbumLookupTest {
    private val artist = "Артист"
    private val title = "Трек"
    private val song = Track("zaycev:1",title,artist,null,"zaycev://track/1",180)

    @Test fun videoFromPreviousChartIsNotAnAlbumAudioSource() = runBlocking {
        val clip = song.copy(id = "chart:rutube:1", stream = "rutubechart://video/1")
        val lookup = TvSongLookup(this) { _, emit -> emit(listOf(song)) }
        assertEquals(song,resolvePlayableAlbumTrack(artist,title,listOf(clip),180,lookup = lookup))
    }

    @Test fun directAudioWinsAndDeferredAlbumEntryUsesOnlyOneLookup() = runBlocking {
        var requests = 0
        val lookup = TvSongLookup(this) { key, emit ->
            requests++
            assertEquals(ChartPlaylistQueue.Lookup(artist,title,180),key)
            emit(listOf(song.copy(title = "Трек (Demo)"),song.copy(durationSec = 20),song))
        }
        val fromSearch = resolvePlayableAlbumTrack(artist,title,listOf(song),180, lookup = lookup)
        assertEquals(song,fromSearch)
        assertEquals(0,requests)
        val deferred = song.copy(id = "chart:album:1", stream = "chart://track")
        repeat(2) {
            assertEquals(song, resolvePlayableAlbumTrack(artist,title,listOf(deferred),180, lookup = lookup))
        }
        assertEquals(1,requests)
    }
}
