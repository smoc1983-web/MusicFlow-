package com.musicflow.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

class TvCinemaRecoveryTest {
    private val id = "a".repeat(32)
    private val shelf = CinemaRutubeShelf("Главная","Фильмы","https://rutube.ru/api/tags/video/1/")
    private val film = CinemaTitle(id,"test","Зима",CinemaKind.MOVIE,2026,"Описание",
        "https://pic.example.org/image.jpg","Комедия","https://example.org/a?token=private",
        emptyList(),"Каталог",alternatePoster = "https://example.org/poster?sign=private")

    @Test fun noReopenRequiredOnTimeoutAndNoAutomaticRepeatsOn403() = runBlocking {
        var calls = 0
        val result = tvCatalogRequest {
            if (++calls == 1) throw SocketTimeoutException()
            "ready"
        }
        assertEquals("ready",result)
        calls = 0
        val denied = runCatching { tvCatalogRequest<Unit> { calls++; throw CinemaHttpStatus(403) } }
        assertTrue(denied.exceptionOrNull() is CinemaHttpStatus)
        assertEquals(1,calls)
    }

    @Test fun catalogSnapshotContainsMetadataOnlyAndExpires() {
        val raw = TvCinemaCache.encode(listOf(shelf),mapOf(shelf.url to CinemaRutubePage(listOf(film),null)),1000)
        assertFalse(raw.contains("private"))
        val loaded = TvCinemaCache.decode(raw,"test",1001)!!
        val saved = loaded.pages.getValue(shelf.url).films.single()
        assertEquals(film.title,saved.title)
        assertEquals(film.poster,saved.poster)
        assertNull(saved.streamUrl)
        assertNull(saved.alternatePoster)
        assertNull(TvCinemaCache.decode(raw,"test",1000 + 2 * 86400000L))
        assertNull(TvCinemaCache.decode("broken","test",1001))
    }

    @Test fun noEmptySuccessWhenSearchRequestWasRejected() = runBlocking {
        val result = runCatching {
            CinemaRutubeCatalog.searchPages("Зима","test") { throw CinemaHttpStatus(403) }
        }
        assertTrue(result.exceptionOrNull() is CinemaHttpStatus)
    }

    @Test fun onlyMatchingCachedTitlesOnFailure() {
        assertEquals(listOf(film),tvCachedMatches("зим",listOf(film,film,film.copy(id="other",title="Лето"))))
        assertTrue(tvCachedMatches("другой",listOf(film)).isEmpty())
    }
}
