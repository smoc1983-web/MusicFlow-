package com.musicflow.app

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** A list may include songs tagged with many unrelated secondary genres.
 * Use the primary, public genre link on the recording itself. */
internal class ZaycevGenre(private val load: suspend (String) -> Document) {
    private val cache = ConcurrentHashMap<String, String>()

    private suspend fun primary(path: String): String? {
        cache[path]?.let { return it }
        if (!trackPath.matches(path)) return null
        val page = load(path)
        if (page.selectFirst("link[rel=canonical]")?.attr("href") != ORIGIN + path) return null
        val link = page.select("main article a[href^=/genres/]").firstOrNull {
            it.parent()?.ownText()?.trim()?.trimEnd(':')?.equals("Жанр", true) == true
        }
        val slug = if (link != null) {
            genrePath.matchEntire(link.attr("href"))?.groupValues?.get(1)
        } else {
            mobileGenre(page, path.substringAfterLast('/').substringBefore('.'))
        } ?: return null
        cache[path] = slug
        return slug
    }

    /** Mobile markup often omits the genre label. Match the same recording and
     * only its first genre, which corresponds to the desktop label. */
    private fun mobileGenre(page: Document, id: String): String? {
        val raw = page.selectFirst("script#__NEXT_DATA__")?.data() ?: return null
        val info = try {
            JSONObject(raw).optJSONObject("props")?.optJSONObject("initialReduxState")
                ?.optJSONObject("track")?.optJSONObject("info")
        } catch (_: JSONException) {
            null
        } ?: return null
        if (info.optString("id") != id) return null
        val first = info.optJSONArray("genres")?.optJSONObject(0) ?: return null
        return first.optString("mainUrl").takeUnless { first.isNull("mainUrl") || it.isBlank() }
            ?: first.optString("url").takeIf { it.isNotBlank() && !first.isNull("url") }
    }

    /** Caller passes one small batch so selection changes can cancel remaining work. */
    suspend fun matching(rows: List<HomeSong>, genre: String): List<HomeSong> = coroutineScope {
        val checked = rows.map { row ->
            async {
                try {
                    row to primary(row.id)
                } catch (_: IOException) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
        if (rows.isNotEmpty() && checked.isEmpty()) throw IOException("Нет связи с каталогом")
        checked.mapNotNull { (row, primary) -> row.takeIf { primary == genre } }
    }

    companion object {
        const val ORIGIN = "https://zaycev.net"
        private val trackPath = Regex("""/pages/[0-9]{1,16}/[0-9]{1,16}\.shtml""")
        private val genrePath = Regex("""/genres/([a-z0-9_-]+)/(?:[a-z0-9_-]+/)?index\.html""")

        fun candidates(page: Document, slug: String): List<HomeSong> {
            if (page.selectFirst("link[rel=canonical]")?.attr("href") != "$ORIGIN/genres/$slug/index.html")
                return emptyList()
            val heading = page.select("main h2").firstOrNull { it.text().equals("Треки в жанре", true) }
                ?: return emptyList()
            val section = heading.nextElementSiblings().firstOrNull { it.tagName() == "section" }
                ?: return emptyList()
            return parseHomeSongs(section).filter { trackPath.matches(it.id) }
        }
    }
}
