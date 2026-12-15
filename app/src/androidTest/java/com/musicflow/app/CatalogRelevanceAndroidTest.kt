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
    @Test fun publicCatalogProbe() = runBlocking {
        for (genre in listOf("metal","jazz")) {
            try {
                val page = getZaycevPage("https://zaycev.net/genres/$genre/index.html")
                val rows = ZaycevGenre.candidates(page,genre).take(4)
                val verifier = ZaycevGenre { getZaycevPage(ZaycevGenre.ORIGIN + it, true) }
                val accepted = verifier.matching(rows,genre)
                Log.i("MF_CATALOG","genre=$genre sampled=${rows.size} accepted=${accepted.size}")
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
    }
}
