package com.musicflow.app

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class TvSongLookupTest {
    private val request = ChartPlaylistQueue.Lookup("Artist","Track")
    private val song = Track("zaycev:1","Track","Artist",null,"zaycev://track/1",180)

    @Test fun startFromFirstExactAudioWhileBackupIsStillBlocked() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val backup = song.copy(id="mailru:2",stream="https://my.mail.ru/2")
        val lookup = TvSongLookup(this) { _, emit ->
            emit(listOf(song.copy(title="Track Remix")))
            emit(listOf(song))
            gate.await()
            emit(listOf(song,backup))
        }
        try {
            assertEquals(song,withTimeout(500) { lookup.first(request) })
        } finally { gate.complete(Unit) }
        assertEquals(listOf(backup),lookup.remaining(request,setOf(song.stream)))
    }

    @Test fun nextUsesSameRequestAsWarmupAndExpires() = runBlocking {
        var time = 0L
        var calls = 0
        val lookup = TvSongLookup(this,clock = { time }) { _, emit ->
            calls++
            delay(10)
            emit(listOf(song))
        }
        val warm = launch { lookup.first(request) }
        yield()
        assertEquals(song,lookup.first(request))
        warm.join()
        assertEquals(song,lookup.first(request))
        assertEquals(1,calls)
        time += 600_000L
        lookup.first(request)
        assertEquals(2,calls)
    }

    @Test fun slowOrEmptyAudioDoesNotRestartOnRecovery() = runBlocking {
        var calls = 0
        var stopped = false
        val lookup = TvSongLookup(this,waitMs = 80) { _, _ ->
            calls++
            try { awaitCancellation() } finally { stopped = true }
        }
        assertNull(withTimeout(500) { lookup.first(request) })
        yield()
        assertTrue(stopped)
        assertTrue(lookup.remaining(request,emptySet()).isEmpty())
        assertEquals(1,calls)
    }

    @Test fun skippingPendingSearchCancelsOnlyTheAbandonedSong() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val lookup = TvSongLookup(this) { key, emit ->
            if (key.title == "Old") {
                started.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            } else emit(listOf(song))
        }
        val old = launch { lookup.first(request.copy(title="Old")) }
        started.await()
        old.cancelAndJoin()
        assertEquals(song,lookup.first(request))
        withTimeout(500) { stopped.await() }
    }

    @Test fun wrongDurationAndVideoAreNotAudioHits() = runBlocking {
        val lookup = TvSongLookup(this) { _, emit ->
            emit(listOf(song.copy(durationSec=300),song.copy(id="chart:clip",stream="rutubechart://video/other")))
        }
        assertNull(lookup.first(request.copy(durationSec=178)))
    }

    @Test fun onlyConfirmedMissCanBeReusedAndOnlyBriefly() = runBlocking {
        var time = 0L
        var calls = 0
        val lookup = TvSongLookup(this,clock = { time }) { _,_ ->
            if (++calls == 1) throw java.io.IOException()
        }
        assertNull(lookup.first(request))
        assertNull(lookup.first(request))
        assertNull(lookup.first(request))
        assertEquals(2,calls)
        time += 31_000L
        assertNull(lookup.first(request))
        assertEquals(3,calls)
    }
}
