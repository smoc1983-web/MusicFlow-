package com.musicflow.app

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class CatalogRelevanceTest {
    private fun parse(vararg rows: JSONObject): List<String> {
        val videos = JSONArray()
        rows.forEachIndexed { i, row -> videos.put(row.put("id", i.toString().padStart(32, '0'))) }
        val raw = JSONObject().put("results", videos).toString()
        return CinemaRutubeCatalog.parseVideos(raw, "rutube", "Поиск RUTUBE").films.map { it.title }
    }

    private fun video(title: String) = JSONObject().put("title", title)

    @Test fun removePromoCardsBeforeDeduplicationAndBeforeTitleTruncation() {
        val found = parse(video("Дюна | Официальный ТРЕЙЛЕР №2"),
            video("Дюна. Тизер"), video("Dune – Official Trailer 2"), video("Dune #Teaser"),
            video("Дюна: анонс серии"), video("Дюна").put("is_trailer", true),
            video("Дюна").put("category", JSONObject().put("name","Трейлеры")),
            video("Дюна").put("video_type","teaser"), video("Дюна " + "м".repeat(170) + " трейлер"),
            video("Дюна (2021)").put("duration", 9300))
        assertEquals(listOf("Дюна (2021)"), found)
    }

    @Test fun descriptionCanIdentifyPreviewButMentionDoesNotRemoveMovie() {
        val found = parse(
            video("Север 2025").put("description","<p>Официальный трейлер фильма Север</p>").put("duration",120),
            video("Север").put("description","Трейлер на канале. Здесь весь фильм.").put("duration",5400),
            video("Трейлерный парк"), video("Север 1 серия").put("duration",100))
        assertEquals(listOf("Север", "Трейлерный парк", "Север 1 серия"), found)
    }

    private fun song(id: Int) = HomeSong("/pages/10/$id.shtml", "Song $id", "Artist", null, 30)
    private fun track(id: Int, path: String) = Jsoup.parse("""
        <link rel="canonical" href="https://zaycev.net/pages/10/$id.shtml">
        <main><article><div>Жанр: <a href="/genres/$path/index.html">Жанр</a></div></article>
        <aside><a href="/genres/metal/index.html">Метал</a></aside></main>""")

    @Test fun trustOnlyPrimaryGenreOfSameRecordingAndKeepSubgenres() = runBlocking {
        val songs = (1..5).map(::song)
        val pages = listOf(track(1,"metal/heavymetal"),track(2,"pop"),track(3,"metal"),
            track(9,"metal"),Jsoup.parse("<main>Популярные</main>"))
        val genre = ZaycevGenre { id -> pages[songs.indexOfFirst { it.id == id }] }
        assertEquals(listOf(song(1),song(3)),genre.matching(songs,"metal"))
    }

    @Test fun brokenCardDoesNotHideOthersAndSuccessfulMetadataIsReused() = runBlocking {
        val songs = listOf(song(1),song(2))
        var calls = 0
        val genre = ZaycevGenre { id ->
            if (id == song(1).id) throw java.io.IOException()
            calls++
            track(2,"jazz")
        }
        assertEquals(listOf(song(2)),genre.matching(songs,"jazz"))
        assertTrue(genre.matching(songs,"rock").isEmpty())
        assertEquals(1,calls)
    }

    @Test fun searchContinuesPastTrailerPageAndStopsAtLastPage() = runBlocking {
        var requests = 0
        val films = CinemaRutubeCatalog.searchPages("Север", "rutube") { url ->
            requests++
            assertTrue(url.endsWith("&page=$requests&limit=50"))
            val row = video(if (requests == 1) "Север – трейлер" else "Север")
            val page = JSONObject().put("results", JSONArray().put(row.put("id","a".repeat(32))))
            if (requests == 1) page.put("next","https://rutube.ru/api/search/video/?page=2")
            page.toString()
        }
        assertEquals(2, requests)
        assertEquals(listOf("Север"), films.map { it.title })
    }

    @Test fun recommendationsCannotBecomeGenreResults() {
        fun block(id: Int) = """<section><article itemtype="MusicRecording">
            <link itemprop="url" href="/pages/10/$id.shtml">
            <meta itemprop="name" content="Track">
            <span itemprop="byArtist"><meta itemprop="name" content="Artist"></span>
            </article></section>"""
        val page = Jsoup.parse("""<link rel="canonical" href="https://zaycev.net/genres/rock/index.html">
            <main>${block(1)}<h2>Треки в жанре</h2><nav></nav>${block(2)}${block(3)}</main>""")
        assertEquals(listOf(song(2).id), ZaycevGenre.candidates(page,"rock").map { it.id })
        assertTrue(ZaycevGenre.candidates(page,"metal").isEmpty())
    }

    @Test fun activeGenreNeverDisplaysMixedOrGlobalResults() {
        val shelf = CinemaRutubeShelf("По жанрам","Драмы","https://rutube.ru/api/tags/video/2550/")
        val film = CinemaTitle("x", "source", "Север", CinemaKind.MOVIE, null,
            "", null, "Драмы", null, emptyList(), "")
        val other = film.copy(id = "y", genre = "Комедии", title = "Северный отпуск")
        val filter = CinemaCatalogFilter("Жанры", shelf, true, "север")
        assertFalse(filter.globalSearch)
        assertTrue(filter.results(listOf(other),emptyList(),listOf(other),emptySet()).isEmpty())
        assertEquals(listOf(film), filter.results(listOf(other),listOf(film),listOf(other),emptySet()))
        assertTrue(filter.copy(shelf = null, term = "").results(listOf(other),emptyList(),emptyList(),emptySet()).isEmpty())
        assertEquals(listOf(other), filter.copy(shelf = null).results(listOf(film),emptyList(),listOf(other),emptySet()))
    }

    @Test fun mobileMetadataMustMatchTrackAndFirstGenreOnly() = runBlocking {
        fun page(id: Int, infoId: Int, first: String) = Jsoup.parse("""
            <link rel="canonical" href="https://zaycev.net/pages/10/$id.shtml">
            <script id="__NEXT_DATA__" type="application/json">
            {"props":{"initialReduxState":{"track":{"info":{"id":"$infoId",
                "genres":[$first,{"url":"metal"}]}}}}}
            </script>""")
        val pages = listOf(page(1,1,"""{"mainUrl":"metal","url":"heavymetal"}"""),
            page(2,2,"""{"url":"pop"}"""),page(3,3,"""{"mainUrl":null,"url":"metal"}"""),
            page(4,5,"""{"url":"metal"}"""))
        val songs = (1..4).map(::song)
        val genre = ZaycevGenre { id -> pages[songs.indexOfFirst { it.id == id }] }
        assertEquals(listOf(song(1),song(3)),genre.matching(songs,"metal"))
    }
}
