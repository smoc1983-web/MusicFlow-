package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class ChartRecordingTest {
    private val shade = TopSong("Шадэ", "By Индия, Xcho, MOT", 1)
    private val movie = TopSong("Last Christmas (из фильма «Рождество на двоих»)", "Wham!", 1)
    private fun track(artist: String, title: String) =
        Track("zaycev:23",title,artist,null,"zaycev://track/23",168)
    private fun match(song: TopSong, artist: String, title: String) =
        ChartPlaylistQueue.build(song, listOf(song), track(artist,title)) != null

    @Test fun sameCreditedArtistAcrossScripts() {
        assertTrue(match(shade, "By Индия, Xcho, МОТ", "Шадэ"))
        assertFalse(match(shade, "Xcho, МОТ", "Шадэ"))
        assertFalse(match(shade, "By Индия, Xcho, MOTEL", "Шадэ"))
    }

    @Test fun soundtrackLabelIsNotPartOfTheTitle() {
        assertTrue(match(movie, "Wham!", "Last Christmas"))
        for (extra in listOf(" (Pudding mix)", " (live)", " (демо)", " (cover)")) {
            assertFalse(match(movie, "Wham!", "Last Christmas$extra"))
        }
        assertFalse(match(movie, "Другой", "Last Christmas"))
        assertFalse(match(TopSong("SWIM (instrumental)", "BTS", 1), "BTS", "SWIM"))
    }

    @Test fun guestCreditMayMoveButMustNotDisappear() {
        val song = TopSong("Seven", "Jung Kook feat. Latto", 1)
        assertTrue(match(song, "Jung Kook", "Seven (feat. Latto)"))
        assertTrue(match(song, "Jung Kook, Latto", "Seven"))
        assertFalse(match(song, "Jung Kook", "Seven"))
        assertFalse(match(song, "Jung Kook", "Seven (feat. Other)"))
        assertFalse(match(song, "Jung Kook", "Seven (remix) (feat. Latto)"))
    }

    @Test fun lookupUsesBothProvidersAndKeepsAlternateAfterVerification() = kotlinx.coroutines.runBlocking {
        val first = kotlinx.coroutines.CompletableDeferred<Unit>()
        val second = kotlinx.coroutines.CompletableDeferred<Unit>()
        val result = lookupChartRecording(shade.artist,shade.title,mapOf(
            "zaycev" to { query ->
                first.complete(Unit)
                second.await()
                if (query == "Шадэ") listOf(track("By Индия, Xcho, МОТ","Шадэ"))
                else listOf(track("Другой","Шадэ"))
            },
            "mailru" to {
                second.complete(Unit)
                first.await()
                listOf(track(shade.artist,shade.title).copy(id="mailru:2",stream="https://my.mail.ru/2"))
            }
        ))
        assertFalse(result.incomplete)
        assertEquals(listOf("zaycev:23","mailru:2"), result.track!!.streams().map { it.id })
    }

    @Test fun lookupDistinguishesUnavailableAndMissingAndStripsFilmCredit() = kotlinx.coroutines.runBlocking {
        val queries = mutableListOf<String>()
        val found = lookupChartRecording(movie.artist,movie.title,mapOf(
            "mailru" to { q -> queries.add(q); listOf(track("Wham!","Last Christmas")) },
            "zaycev" to { throw java.io.IOException() }
        ))
        assertEquals(listOf("Wham! Last Christmas"),queries)
        assertEquals(movie.title,found.track?.title)
        val missing = lookupChartRecording(movie.artist,movie.title,mapOf(
            "mailru" to { listOf(track("Wham!","Last Christmas (mix)")) }
        ))
        assertEquals(ChartResult(null,false),missing)
        val offline = lookupChartRecording(movie.artist,movie.title,mapOf(
            "zaycev" to { throw java.io.IOException() }
        ))
        assertEquals(ChartResult(null,true),offline)
    }

    @Test fun deferredChartEntriesKeepTheirResolverSeparateFromAlbumTracks() {
        val queue = ChartPlaylistQueue.build(shade, listOf(shade,movie), track(shade.artist,shade.title))!!
        val next = ChartPlaylistQueue.parse(queue.tracks.last().stream)!!
        assertTrue(next.top)
        assertEquals(movie.title,next.title)
        val album = ChartPlaylistQueue.uri(movie, 200)
        assertFalse(ChartPlaylistQueue.parse(album)!!.top)
        assertNull(ChartPlaylistQueue.parse("$album&top=1"))
        assertNull(ChartPlaylistQueue.parse(ChartPlaylistQueue.uri(movie) + "&top=0"))
    }

    @Test fun firstMatchStartsBeforeSlowProviderAndLateStreamIsRetained() = kotlinx.coroutines.runBlocking {
        val waiting = kotlinx.coroutines.CompletableDeferred<Unit>()
        var saved = emptyList<Track>()
        kotlinx.coroutines.withTimeout(3_000) {
            val result = startChartLookup(shade.artist,shade.title,mapOf(
                "zaycev" to { waiting.await(); listOf(track(shade.artist,shade.title)) },
                "mailru" to { listOf(track(shade.artist,shade.title).copy(id="mailru:2",stream="https://my.mail.ru/2")) }
            ), this) { saved = it }
            assertEquals("mailru:2",result.track?.id)
            waiting.complete(Unit)
        }
        assertEquals(2,saved.single().streams().size)
    }

    @Test fun keepSecondAudioProviderAheadOfDuplicateResultsAndBeforeVideo() = kotlinx.coroutines.runBlocking {
        val lookup = lookupChartRecording(shade.artist,shade.title,mapOf(
            "zaycev" to { (1..15).map { id ->
                track(shade.artist,shade.title).copy(id="zaycev:$id",stream="zaycev://track/$id")
            } },
            "mailru" to { listOf(track(shade.artist,shade.title).copy(id="mailru:2",stream="https://my.mail.ru/2")) }
        ))
        val streams = lookup.track!!.streams()
        assertEquals(listOf("zaycev","mailru"), streams.take(2).map { it.source })
        assertTrue(streams.size <= 12)
    }
}
