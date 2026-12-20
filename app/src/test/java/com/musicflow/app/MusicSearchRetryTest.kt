package com.musicflow.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

class MusicSearchRetryTest {
    private val first = Track("zaycev:1","Зима","Север",null,"zaycev://track/1",180)
    private val other = first.copy(id="mailru:2",stream="https://example.org/song")

    @Test fun retryKeepsOriginalAndCallsOnlyTimedOutProvider() = runBlocking {
        var successes = 0
        var attempts = 0
        val providers = mapOf<String,suspend (String) -> List<Track>>(
            "zaycev" to { successes++; listOf(first) },
            "mailru" to {
                if (++attempts == 1) throw SocketTimeoutException()
                listOf(other)
            })
        val failed = mutableSetOf<String>()
        var items = emptyList<Track>()
        suspend fun load(only: Set<String>?) {
            searchMusicProviders(providers,"Зима",only = only) { source,found,error ->
                if (error != null) failed.add(source)
                else items = combineMusicTracks(items,found.orEmpty())
            }
        }
        load(null)
        assertEquals(listOf(first),items)
        assertEquals(setOf("mailru"),failed)
        load(failed)
        assertEquals(1,successes)
        assertEquals(2,attempts)
        assertEquals(first.id,items.single().id)
        assertEquals(listOf(other.stream),items.single().alternatives.map { it.uri })
    }

    @Test fun cancelledOrReplacedQueryCannotDeliverLateRows() = runBlocking {
        var updates = 0
        val result = runCatching {
            searchMusicProviders(mapOf("mailru" to { throw CancellationException() }),"Зима") { _,_,_ -> updates++ }
        }
        assertTrue(result.isSuccess || result.exceptionOrNull() is CancellationException)
        assertEquals(0,updates)
    }
}
