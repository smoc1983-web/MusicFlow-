package com.musicflow.app

import kotlinx.coroutines.sync.Mutex
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.io.IOException

internal data class GenrePage(val songs: List<HomeSong>, val hasNext: Boolean) {
    companion object {
        fun url(slug: String, number: Int): String {
            require(number > 0 && slug.matches(Regex("[a-z0-9_-]+")))
            val page = if (number == 1) "" else "?page=$number"
            return "${ZaycevGenre.ORIGIN}/genres/$slug/index.html$page"
        }

        fun parse(document: Document, slug: String, number: Int): GenrePage {
            val rows = ZaycevGenre.candidates(document, slug)
            if (rows.isEmpty()) throw IOException("Нет данных выбранного жанра")
            // Follow only the next page of this genre, never a sort link or recommendation.
            val next = url(slug, number + 1)
            val more = document.select("main a[href]").any {
                val href = it.attr("href")
                href == next || href == next.removePrefix(ZaycevGenre.ORIGIN)
            }
            return GenrePage(rows, more || mobileHasNext(document, slug, number))
        }

        // Some mobile layouts expose only the playlist's paging metadata.
        private fun mobileHasNext(document: Document, slug: String, number: Int): Boolean {
            val raw = document.selectFirst("script#__NEXT_DATA__")?.data() ?: return false
            val status = try {
                JSONObject(raw).optJSONObject("props")?.optJSONObject("initialReduxState")
                    ?.optJSONObject("playlist")?.optJSONObject("status")
                    ?.optJSONObject("genres_${slug}-popularity")
            } catch (_: JSONException) {
                null
            } ?: return false
            return status.optInt("page") == number && status.optInt("pagesCount") > number
        }
    }
}

/** One instance per selection. Keep the unverified tail and retry a failed step in place. */
internal class GenrePager(
    private val load: suspend (Int) -> GenrePage,
    private val verify: suspend (List<HomeSong>) -> List<HomeSong>
) {
    private val lock = Mutex()
    private val pending = ArrayDeque<HomeSong>()
    private val seen = HashSet<String>()
    private var nextPage: Int? = 1

    val hasMore: Boolean get() = pending.isNotEmpty() || nextPage != null

    private suspend fun refill() {
        val number = nextPage ?: return
        val page = load(number)
        for (row in page.songs) if (seen.add(row.id)) pending.addLast(row)
        nextPage = if (page.hasNext && pending.isNotEmpty()) number + 1 else null
    }

    suspend fun loadMore(emit: (List<HomeSong>) -> Unit) {
        if (!lock.tryLock()) return
        try {
            var checked = 0
            var accepted = 0
            // Top up sparse genres, but bound network traffic even if every card is rejected.
            while (hasMore && checked < 24 && accepted < 12) {
                if (pending.isEmpty()) refill()
                if (pending.isEmpty()) break
                val group = pending.take(minOf(4, 24 - checked))
                val matches = verify(group)
                if (matches.isNotEmpty()) emit(matches)
                repeat(group.size) { pending.removeFirst() }
                checked += group.size
                accepted += matches.size
            }
        } finally {
            lock.unlock()
        }
    }
}
