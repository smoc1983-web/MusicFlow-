package com.musicflow.app

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GenrePagerTest {
    private fun song(id: Int) = HomeSong("/pages/10/$id.shtml", "Song $id", "Artist", null, 30)
    private fun songs(range: IntRange) = range.map(::song)

    @Test fun eightMatchesFromFirstTwelveAreToppedUpWithoutDroppingTheGenreFilter() = runBlocking {
        val pager = GenrePager({ GenrePage(songs(1..50),false) }) { group ->
            assertTrue(group.size <= 4)
            group.filterNot { it in songs(5..8) }
        }
        val visible = mutableListOf<HomeSong>()
        pager.loadMore { visible.addAll(it) }
        assertEquals(songs(1..4) + songs(9..16), visible)
        assertTrue(pager.hasMore)
    }

    @Test fun appendPastFiftyKeepsOrderAndDropsOverlap() = runBlocking {
        val requests = mutableListOf<Int>()
        val pager = GenrePager({ page ->
            requests += page
            if (page == 1) GenrePage(songs(1..50),true) else GenrePage(songs(50..66),false)
        }) { it }
        val visible = mutableListOf<HomeSong>()
        repeat(8) { pager.loadMore { visible.addAll(it) } }
        assertEquals(songs(1..66),visible)
        assertEquals(listOf(1,2),requests)
        assertFalse(pager.hasMore)
    }

    @Test fun playlistCanStartFromAnyNewPage() {
        val section = songs(1..247)
        for (index in listOf(0,49,50,151,246)) {
            val queue = requireNotNull(buildHomePlaylistQueue(section[index], section, null))
            assertEquals("zaycev:${index+1}", queue.tracks[queue.selectedIndex].id)
            if (index < section.lastIndex)
                assertEquals("zaycev:${index+2}",queue.tracks[queue.selectedIndex+1].id)
        }
    }

    @Test fun retryDoesNotLosePreviousMatchesOrAdvancePastFailedPage() = runBlocking {
        val visible = mutableListOf<HomeSong>()
        var fail = true
        val pager = GenrePager({ page ->
            if (page == 1) GenrePage(songs(1..4),true)
            else if (fail) throw IOException() else GenrePage(songs(5..9),false)
        }) { it }
        try {
            pager.loadMore { visible.addAll(it) }
            fail("Expected a transient connection failure")
        } catch (_: IOException) { fail = false }
        assertEquals(songs(1..4),visible)
        pager.loadMore { visible.addAll(it) }
        assertEquals(songs(1..9),visible)
        assertFalse(pager.hasMore)
    }

    @Test fun repeatedPageStopsAndUnmatchedBatchIsBounded() = runBlocking {
        var requests = 0
        var checks = 0
        val pager = GenrePager({ requests++; GenrePage(songs(1..50),true) }) {
            checks += it.size
            emptyList()
        }
        pager.loadMore { fail() }
        assertTrue(checks in 12..24)
        assertTrue(pager.hasMore)
        repeat(4) { pager.loadMore { fail() } }
        assertEquals(2,requests)
        assertFalse(pager.hasMore)
    }

    @Test fun onlyExactNextLinkForThisGenreCounts() {
        val html = """<link rel="canonical" href="https://zaycev.net/genres/rock/index.html">
            <main><h2>Треки в жанре</h2><section><article itemtype="MusicRecording">
            <link itemprop="url" href="/pages/10/1.shtml">
            <meta itemprop="name" content="Track">
            <span itemprop="byArtist"><meta itemprop="name" content="Artist"></span>
            </article></section><a href="/genres/pop/index.html?page=2">2</a>
            <a href="/genres/rock/index.html?page=2&amp;genres-sort=new">Новинки</a>"""
        val page = org.jsoup.Jsoup.parse(html)
        assertFalse(GenrePage.parse(page,"rock",1).hasNext)
        val mobile = org.jsoup.Jsoup.parse(html + """<script id="__NEXT_DATA__" type="application/json">
            {"props":{"initialReduxState":{"playlist":{"status":{"genres_rock-popularity":{"page":1,"pagesCount":3}}}}}}
            </script>""")
        assertTrue(GenrePage.parse(mobile,"rock",1).hasNext)
        assertFalse(GenrePage.parse(mobile,"rock",2).hasNext)
        page.body().selectFirst("main")!!.append("""<a href="/genres/rock/index.html?page=2">2</a>""")
        assertTrue(GenrePage.parse(page,"rock",1).hasNext)
        assertFalse(GenrePage.parse(page,"rock",2).hasNext)
        assertEquals("https://zaycev.net/genres/rock/index.html?page=2",GenrePage.url("rock",2))
    }

    @Test fun offlineCardBatchIsRetriedWithoutLosingItsSongs() = runBlocking {
        var online = false
        val verifier = ZaycevGenre { path ->
            if (!online) throw IOException()
            org.jsoup.Jsoup.parse("""<link rel="canonical" href="https://zaycev.net$path">
                <main><article><div>Жанр: <a href="/genres/rock/index.html">Рок</a></div></article></main>""")
        }
        val pager = GenrePager({ GenrePage(songs(1..4),false) }) { verifier.matching(it,"rock") }
        val visible = mutableListOf<HomeSong>()
        try {
            pager.loadMore { fail() }
            fail("Expected retry")
        } catch (_: IOException) { online = true }
        assertTrue(pager.hasMore)
        pager.loadMore { visible.addAll(it) }
        assertEquals(songs(1..4),visible)
    }

    @Test fun simultaneousButtonAndAutoLoadConsumeOneBatch() = runBlocking {
        var calls = 0
        val visible = mutableListOf<HomeSong>()
        lateinit var pager: GenrePager
        pager = GenrePager({
            calls++
            pager.loadMore { fail("unexpected concurrent callback") }
            GenrePage(songs(1..20),false)
        }) { it }
        pager.loadMore { visible.addAll(it) }
        assertEquals(1,calls)
        assertEquals(songs(1..12),visible)
    }
}
