package com.musicflow.app

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MobileCinemaSearchTest {
    private val movie = CinemaTitle("1","source","Ёлки — Новая глава",CinemaKind.MOVIE,
        2025,"",null,"Комедия",null,emptyList(),"Каталог")
    private val shelves = (1..18).map { CinemaRutubeShelf("По жанрам","Жанр $it","https://rutube.ru/api/$it/") }
    private val home = TvCinemaSnapshot(shelves,mapOf(shelves.first().url to
        CinemaRutubePage(listOf(movie.copy(id="2",title="Зима",description=movie.title)),null)))

    @Test fun searchesOutsideHomeWithoutReloadingVisiblePages() = runBlocking {
        val visited = mutableListOf<String>()
        val search = MobileCinemaSearch(TvCinemaDirectory(find = { _,_ -> emptyList() }, page = { shelf,_ ->
            visited.add(shelf.url)
            CinemaRutubePage(listOf(movie,movie.copy(id="3",title="Ёлки. Новая глава. Трейлер")),null)
        }))
        assertEquals(listOf(movie),search.search(" елки  новая глава ","source") { home })
        assertFalse(shelves.first().url in visited)
        assertTrue(visited.size in 1..2)
        val count = visited.size
        assertEquals(listOf(movie),search.search("новая гл","source") { home })
        assertEquals(count,visited.size)
    }

    @Test fun directHitSkipsShelvesAndSurvivesEmptyRefresh() = runBlocking {
        var calls = 0
        val directory = TvCinemaDirectory(find = { _,_ -> if (++calls == 1) listOf(movie) else emptyList() },
            page = { _,_ -> error("page not needed") })
        val search = MobileCinemaSearch(directory)
        assertEquals(listOf(movie),search.search("Ёлки","source") { error("snapshot not needed") })
        assertEquals(listOf(movie),search.search("Ёлки","source") { home })
        assertTrue(directory.previous("Ёлки","other").isEmpty())
    }

    @Test fun emptyResponseIsDifferentFromRefusal() = runBlocking {
        for (code in listOf(401,403,429)) {
            var calls = 0
            val search = MobileCinemaSearch(TvCinemaDirectory(find = { _,_ -> calls++; throw CinemaHttpStatus(code) }))
            val cause = runCatching { search.search("Ёлки","source") { error("no scan") } }.exceptionOrNull()
            assertEquals(code,(cause as CinemaHttpStatus).status)
            assertEquals(1,calls)
        }
    }

    @Test fun pageFailurePreservesSiblingButDenialStopsFurtherRequests() = runBlocking {
        for (available in listOf(true,false)) {
            var calls = 0
            val search = MobileCinemaSearch(TvCinemaDirectory(find = { _,_ -> emptyList() },page = { shelf,_ ->
                calls++
                if (shelf == shelves[1]) throw CinemaHttpStatus(403)
                CinemaRutubePage(if (available) listOf(movie) else emptyList(),null)
            }))
            val result = runCatching { search.search("ёлки","source") { home } }
            if (available) assertEquals(listOf(movie),result.getOrThrow())
            else assertEquals(403,(result.exceptionOrNull() as CinemaHttpStatus).status)
            assertEquals(2,calls)
        }
    }

    @Test fun cancelledSearchCannotOverwritePreviousSuccess() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val directory = TvCinemaDirectory(find = { text,_ -> if (text == "Ёлки") listOf(movie) else emptyList() },
            page = { _,_ -> calls++; started.complete(Unit); awaitCancellation() })
        val search = MobileCinemaSearch(directory)
        search.search("Ёлки","source") { home }
        val job = launch { search.search("Лето","source") { home } }
        started.await()
        job.cancelAndJoin()
        assertTrue(calls in 1..2)
        assertEquals(listOf(movie),directory.previous("Ёлки","source"))
    }

    @Test fun parallelismAndBudgetAreBoundedAndOtherSourcesAreIgnored() = runBlocking {
        var active = 0
        var peak = 0
        val visited = mutableListOf<String>()
        val search = MobileCinemaSearch(TvCinemaDirectory(find = { _,_ -> emptyList() },page = { shelf,_ ->
            visited.add(shelf.url)
            peak = maxOf(peak,++active)
            yield()
            active--
            CinemaRutubePage(listOf(movie.copy(sourceId="other")),null)
        }))
        assertTrue(search.search("ёлки","source") { home.copy(shelves=shelves.flatMap { listOf(it,it) }) }.isEmpty())
        assertEquals(2,peak)
        assertEquals(8,visited.size)
        assertEquals(8,visited.distinct().size)
        assertTrue(search.search("новая","source") { home }.isEmpty())
        assertEquals(8,visited.size)
    }

    @Test fun matchesOnlyTitlesAtWordBoundaries() {
        val rows = listOf(movie,movie,movie.copy(id="2",title="Метёлки"),
            movie.copy(id="3",title="Лето",description=movie.title),movie.copy(id="4",title="Ёлки Teaser"))
        assertEquals(listOf(movie),mobileTitleMatches("Елки","source",rows))
        assertTrue(mobileTitleMatches("...","source",rows).isEmpty())
    }
}
