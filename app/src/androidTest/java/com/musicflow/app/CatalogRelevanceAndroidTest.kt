package com.musicflow.app

import android.util.Log
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URLEncoder

class CatalogRelevanceAndroidTest {
    @Test fun promoFilteringAlsoAppliesToEpisodesOnDevice() {
        val raw = """{"results":[
            {"id":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","title":"Север. Русский трейлер","episode":1},
            {"id":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","title":"Север | Teaser","episode":1},
            {"id":"cccccccccccccccccccccccccccccccc","title":"Север, 1 серия","episode":1,"duration":170}
        ]}"""
        val expected = listOf("Север, 1 серия")
        assertEquals(expected, CinemaRutubeCatalog.parseVideos(raw,"source","Драмы").films.map { it.title })
        assertEquals(expected, CinemaRutubeSeries.parseEpisodes(raw,"source").map { it.title })
    }

    /** Separate availability from deterministic checks. Log counts only, never raw provider data. */
    @Test fun publicCatalogProbe() = runBlocking<Unit> {
        for (genre in listOf("metal","jazz")) {
            try {
                val page = getZaycevPage("https://zaycev.net/genres/$genre/index.html")
                val first = GenrePage.parse(page,genre,1)
                val rows = first.songs.take(12)
                val verifier = ZaycevGenre { getZaycevPage(ZaycevGenre.ORIGIN + it, true) }
                val accepted = rows.chunked(4).flatMap { verifier.matching(it,genre) }
                Log.i("MF_CATALOG","genre=$genre sampled=${rows.size} accepted=${accepted.size}")
                if (first.hasNext) {
                    val next = GenrePage.parse(getZaycevPage(GenrePage.url(genre,2)),genre,2)
                    val ids = first.songs.map { it.id }.toSet()
                    val added = next.songs.count { it.id !in ids }
                    Log.i("MF_CATALOG","genre=$genre page=2 new=$added")
                    assertTrue(added > 0)
                }
                if (rows.size == 12) assertTrue("No verified primary genre in $genre", accepted.isNotEmpty())
            } catch (e: java.io.IOException) {
                Log.i("MF_CATALOG","genre=$genre unavailable=${e.javaClass.simpleName}")
            }
        }
        listOf("Дюна", "Интерстеллар", "Аватар").forEachIndexed { index, query ->
            val url = "https://rutube.ru/api/search/video/?query=" +
                URLEncoder.encode(query,"UTF-8") + "&page=1&limit=50"
            val raw = try {
                CinemaRutubeCatalog.get(url)
            } catch (e: Exception) {
                Log.i("MF_CATALOG","cinema=$index unavailable=${e.javaClass.simpleName}")
                return@forEachIndexed
            }
            val items = JSONObject(raw).optJSONArray("results") ?: JSONArray()
            val promos = (0 until items.length()).count {
                items.optJSONObject(it)?.let(CinemaPromotion::isPromo) == true
            }
            val rows = CinemaRutubeCatalog.parseVideos(raw,"source","Поиск RUTUBE").films
            assertFalse(rows.any { CinemaPromotion.marked(it.title) })
            Log.i("MF_CATALOG","cinema=$index sampled=${items.length()} promo=$promos accepted=${rows.size}")
        }
        try {
            val shelf = CinemaRutubeCatalog.shelves().first { it.section == "По жанрам" }
            val rows = CinemaRutubeCatalog.loadShelf(shelf,"source").films
            val movie = rows.firstOrNull { it.title.length in 2..90 }
            if (movie != null) {
                val found = CinemaRutubeCatalog.search(movie.title,"source",listOf(shelf))
                Log.i("MF_CATALOG","shelf=${rows.size} found=${found.size} exact=${found.any { it.id == movie.id }}")
                assertFalse(found.any { CinemaPromotion.marked(it.title) })
            } else Log.i("MF_CATALOG","shelf=empty")
        } catch (e: Exception) {
            Log.i("MF_CATALOG","shelf=unavailable error=${e.javaClass.simpleName}")
        }
    }
}
