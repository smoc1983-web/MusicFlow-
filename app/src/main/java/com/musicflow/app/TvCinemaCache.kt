package com.musicflow.app

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URI

internal class CinemaHttpStatus(val status: Int) : IllegalStateException("Каталог HTTP $status")

internal suspend fun <T> tvCatalogRequest(request: suspend () -> T): T {
    return try {
        request()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (cause: Exception) {
        val retry = when (cause) {
            is CinemaHttpStatus -> cause.status in listOf(408,500,502,503,504)
            is javax.net.ssl.SSLException -> false
            is IOException -> true
            else -> false
        }
        if (!retry) throw cause
        delay(850)
        request()
    }
}

internal fun tvCatalogError(cause: Exception, cached: Boolean): String {
    val reason = when (cause) {
        is CinemaHttpStatus -> if (cause.status == 403) "Источник отклонил запрос (403)." else "Ошибка HTTP " + cause.status + "."
        is IOException -> "Нет связи с каталогом."
        else -> "Не удалось обновить каталог."
    }
    return reason + if (cached) " Показаны сохранённые данные." else ""
}

internal fun tvCachedMatches(term: String, films: List<CinemaTitle>) =
    films.filter { it.title.contains(term.trim(),true) && !CinemaPromotion.marked(it.title) }
        .distinctBy { it.key }.take(80)

internal data class TvCinemaSnapshot(
    val shelves: List<CinemaRutubeShelf>,
    val pages: Map<String,CinemaRutubePage>
)

/** Only public listing metadata. No search terms, player URLs, user sources
 * or signed image addresses. Playback always resolves a film again. */
internal object TvCinemaCache {
    private const val TTL = 24 * 60 * 60 * 1000L
    private const val MAX_BYTES = 1_500_000
    private fun file(context: Context) = AtomicFile(File(context.cacheDir,"tv-cinema-home.json"))
    private fun image(url: String?) = url?.takeIf {
        CinemaLabSources.isSafeHttps(it) && URI(it).rawQuery == null
    }
    private fun safeShelf(url: String): Boolean {
        if (!CinemaRutubeCatalog.permittedApi(url)) return false
        val params = URI(url).rawQuery ?: return true
        return params.split('&').all { it.substringBefore('=') in
            setOf("page","limit","offset","format","ordering","type","per_page","sort") }
    }

    internal fun encode(shelves: List<CinemaRutubeShelf>, pages: Map<String,CinemaRutubePage>, now: Long): String {
        val list = JSONArray()
        for (shelf in shelves.distinctBy { it.url }.take(150)) {
            if (!safeShelf(shelf.url)) continue
            val rows = JSONArray()
            for (film in pages[shelf.url]?.films.orEmpty().take(50)) {
                if (!film.id.matches(Regex("[a-fA-F0-9]{32}"))) continue
                rows.put(JSONObject().put("id",film.id).put("title",film.title.take(170))
                    .put("series",film.kind == CinemaKind.SERIES).put("year",film.year)
                    .put("poster",image(film.poster)).put("second",image(film.alternatePoster))
                    .put("show",film.tvShowId).put("season",film.seasonNumber).put("episode",film.episodeNumber))
            }
            list.put(JSONObject().put("section",shelf.section).put("title",shelf.title)
                .put("url",shelf.url).put("rows",rows))
        }
        return JSONObject().put("time",now).put("shelves",list).toString()
    }

    internal fun decode(raw: String, source: String, now: Long): TvCinemaSnapshot? = runCatching {
        val root = JSONObject(raw)
        if (now - root.getLong("time") !in 0L..TTL) return null
        val items = root.getJSONArray("shelves")
        val shelves = mutableListOf<CinemaRutubeShelf>()
        val pages = linkedMapOf<String,CinemaRutubePage>()
        for (i in 0 until items.length()) {
            val obj = items.getJSONObject(i)
            val shelf = CinemaRutubeShelf(obj.getString("section"),obj.getString("title"),obj.getString("url"))
            if (!safeShelf(shelf.url)) continue
            shelves.add(shelf)
            val rows = obj.getJSONArray("rows")
            val films = (0 until rows.length()).mapNotNull { index ->
                val row = rows.getJSONObject(index)
                val id = row.getString("id")
                if (!id.matches(Regex("[a-fA-F0-9]{32}"))) return@mapNotNull null
                fun positive(key: String) = row.optInt(key).takeIf { it > 0 }
                CinemaTitle(id,source,row.getString("title"),
                    if (row.optBoolean("series")) CinemaKind.SERIES else CinemaKind.MOVIE,
                    positive("year"),"",image(row.optString("poster")),shelf.title,null,emptyList(),
                    "Каталог",pageUrl = "https://rutube.ru/video/$id/",tvShowId = positive("show"),
                    seasonNumber = positive("season"),episodeNumber = positive("episode"),
                    alternatePoster = image(row.optString("second")))
            }
            if (films.isNotEmpty()) pages[shelf.url] = CinemaRutubePage(films,null)
        }
        if (pages.isEmpty()) null else TvCinemaSnapshot(shelves,pages)
    }.getOrNull()

    suspend fun read(context: Context, source: String) = withContext(Dispatchers.IO) {
        runCatching {
            val store = file(context)
            if (store.baseFile.length() !in 1..MAX_BYTES.toLong()) null
            else decode(store.readFully().toString(Charsets.UTF_8),source,System.currentTimeMillis())
        }.getOrNull()
    }

    suspend fun save(context: Context, value: TvCinemaSnapshot) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val raw = encode(value.shelves,value.pages,now)
        val data = raw.toByteArray()
        if (data.size > MAX_BYTES || decode(raw,"check",now) == null) return@withContext
        val store = file(context)
        try {
            val out = store.startWrite()
            try { out.write(data); store.finishWrite(out) }
            catch (cause: IOException) { store.failWrite(out); throw cause }
        } catch (_: IOException) { AppDiagnostics.warning("TV","Cinema cache unavailable") }
    }
}

/** Load two shelves at a time, showing good pages even when a sibling fails.
 * Keep just the last successful search in RAM, scoped to the source and term. */
internal class TvCinemaDirectory(
    val feed: suspend () -> List<CinemaRutubeShelf> = { CinemaRutubeCatalog.shelves() },
    val page: suspend (CinemaRutubeShelf,String) -> CinemaRutubePage = { shelf, id ->
        CinemaRutubeCatalog.loadShelf(shelf,id)
    },
    val find: suspend (String,String) -> List<CinemaTitle> = { term,id ->
        CinemaRutubeCatalog.searchPages(term,id,CinemaRutubeCatalog::get)
    }
) {
    private var lastKey: Pair<String,String>? = null
    private var lastResults = emptyList<CinemaTitle>()

    fun previous(term: String, source: String): List<CinemaTitle> =
        if (lastKey == (source to term)) lastResults else emptyList()

    suspend fun search(
        term: String, source: String, onEmpty: suspend () -> List<CinemaTitle> = { emptyList() }
    ): List<CinemaTitle> {
        val direct = tvCatalogRequest { find(term,source) }
        currentCoroutineContext().ensureActive()
        val rows = direct.ifEmpty { onEmpty() }
        currentCoroutineContext().ensureActive()
        lastKey = source to term
        lastResults = rows
        return rows
    }

    fun homeShelves(shelves: List<CinemaRutubeShelf>) =
        (shelves.filter { it.section == "Главная" }.take(3) +
            shelves.filter { it.section == "По жанрам" }.take(4)).ifEmpty { shelves.take(3) }

    suspend fun home(source: String, show: (TvCinemaSnapshot) -> Unit): TvCinemaSnapshot {
        val shelves = tvCatalogRequest { feed() }.distinctBy { it.url }
        val wanted = homeShelves(shelves)
        var failure: Exception? = null
        val pages = linkedMapOf<String,CinemaRutubePage>()
        for (pair in wanted.chunked(2)) {
            val results = coroutineScope {
                pair.map { shelf -> async {
                    try { shelf.url to tvCatalogRequest { page(shelf,source) } }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { failure = e; null }
                } }.awaitAll()
            }
            for ((url,page) in results.filterNotNull()) {
                if (page.films.isNotEmpty()) pages[url] = page
            }
            if (pages.isNotEmpty()) show(TvCinemaSnapshot(shelves,pages.toMap()))
        }
        if (pages.isEmpty()) throw failure ?: IllegalStateException("Нет данных")
        return TvCinemaSnapshot(shelves,pages)
    }
}
