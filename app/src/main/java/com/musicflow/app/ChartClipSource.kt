package com.musicflow.app

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Explicit starting candidates plus bounded public search for other chart entries. */
internal object ChartClipSource {
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun validTerm(value: String, limit: Int) =
        value.length in 2..limit && value == value.trim() && value.none { it.code < 32 }

    data class Candidate(val id: String, val artist: String, val title: String) {
        // Persist identity, never a short-lived CDN URL. Resolution checks metadata again.
        val uri: String get() = "rutubechart://video/$id?artist=" +
            encode(artist) + "&title=" + encode(title)
    }

    private val known = listOf(
        Candidate("bcacf683305ed9e0e179f2bbec4808e8", "ICEGERGERT, A-THIS 52", "Не виновен"),
        Candidate("41d24531f3808bba8821566da8af889f", "VILLIAN, madk1d", "ДИНАСТИЯ")
    )

    fun candidate(artist: String, title: String): Candidate? = known.firstOrNull {
        sameRecording(it, artist, title)
    }

    fun sameRecording(candidate: Candidate, artist: String, title: String): Boolean =
        musicKey(candidate.artist) == musicKey(artist) && musicKey(candidate.title) == musicKey(title)

    fun fromUri(raw: String): Candidate? = runCatching {
        if (raw.length > 2400) return@runCatching null
        val parsed = URI(raw)
        if (parsed.scheme != "rutubechart" || parsed.host != "video" ||
            parsed.userInfo != null || parsed.port != -1 || parsed.fragment != null) return@runCatching null
        val id = parsed.path.orEmpty().removePrefix("/")
        if (!id.matches(Regex("[a-f0-9]{32}"))) return@runCatching null
        val pairs = parsed.rawQuery.orEmpty().split('&')
        if (pairs.size != 2 || pairs.any { '=' !in it }) return@runCatching null
        val values = pairs.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        if (values.keys != setOf("artist", "title")) return@runCatching null
        val artist = values.getValue("artist")
        val title = values.getValue("title")
        if (!validTerm(artist, 200) || !validTerm(title, 240)) return@runCatching null
        Candidate(id, artist, title).takeIf { it.uri == raw }
    }.getOrNull()

    // Only the exact artist/title combination and an explicit music-video suffix.
    // Do not accept fuzzy titles, alternate versions, remixes, or unrelated uploads.
    fun matches(candidate: Candidate, rawTitle: String): Boolean {
        val normalized = musicKey(rawTitle)
        val expected = musicKey(candidate.artist + " " + candidate.title)
        return normalized == expected || normalized == expected + " official music video"
    }

    internal fun validatedStream(candidate: Candidate, metadata: String, options: String): String? {
        val meta = JSONObject(metadata)
        if (!matches(candidate, meta.optString("title")) ||
            meta.optBoolean("is_hidden") || meta.optBoolean("is_paid") ||
            meta.optJSONObject("acl_access")?.optBoolean("is_forbidden") == true) return null
        val play = JSONObject(options)
        val name = play.optString("title")
        if (name.isNotBlank() && !matches(candidate, name) &&
            musicKey(name) != musicKey(candidate.title)) return null
        val original = CinemaTitle(candidate.id, "rutube-chart", candidate.title,
            CinemaKind.MOVIE, null, "", null, "Музыка", null, emptyList(), "RUTUBE")
        return CinemaRutubeSource.fromPlayOptions(original, options).streamUrl
    }

    private data class Recent(val stream: String, val time: Long)
    private val recent = object : LinkedHashMap<Candidate, Recent>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Candidate, Recent>?) = size > 32
    }

    suspend fun resolve(candidate: Candidate, refresh: Boolean = false, tv: Boolean = false): String? = withContext(Dispatchers.IO) {
        val now = System.nanoTime()
        if (!refresh) {
            val cached = synchronized(recent) { recent[candidate] }
            if (cached != null && now - cached.time < TimeUnit.SECONDS.toNanos(20)) {
                return@withContext cached.stream
            }
        }
        try {
            suspend fun load(url: String) = if (tv) TvSongHttp.clip(url) else CinemaRutubeCatalog.get(url)
            val meta = load("https://rutube.ru/api/video/${candidate.id}/?format=json")
            if (!matches(candidate,JSONObject(meta).optString("title"))) return@withContext null
            val options = load(CinemaRutubeSource.apiUrl(candidate.id))
            val stream = validatedStream(candidate, meta, options)
            synchronized(recent) {
                if (stream == null) recent.remove(candidate)
                else recent[candidate] = Recent(stream, System.nanoTime())
            }
            stream
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            synchronized(recent) { recent.remove(candidate) }
            null
        }
    }

    /** Test one explicitly supplied candidate first, then at most three exact public search hits. */
    suspend fun discover(artist: String, title: String, tv: Boolean = false, accept: suspend (Candidate) -> Boolean): Candidate? {
        if (!validTerm(artist, 200) || !validTerm(title, 240) ||
            musicKey(artist).isBlank() || musicKey(title).isBlank()) return null
        val preferred = candidate(artist, title)
        if (preferred != null && accept(preferred)) return preferred
        val search = CinemaRutubeCatalog.searchEpisodesPages("$artist - $title", "rutube-chart", 1, tvClip = tv)
        for (result in search.asSequence()
            .map { Candidate(it.id, artist, title) to it.title }
            .filter { (clip, name) -> clip.id != preferred?.id && matches(clip, name) }
            .map { it.first }.distinctBy { it.id }.take(3)) {
            if (accept(result)) return result
        }
        return null
    }

    suspend fun tvClip(context: Context, artist: String, title: String, durationMs: Long = 0): Candidate? {
        val start = android.os.SystemClock.elapsedRealtime()
        val result = withTimeoutOrNull(9_000L) {
            discover(artist,title,tv = true) { ChartClipVerifier.ready(context,it,durationMs) }
        }
        AppDiagnostics.info("TV Music","clip ready=" + (result != null) +
            " ms=" + (android.os.SystemClock.elapsedRealtime() - start))
        return result
    }

    suspend fun fallback(context: Context, artist: String, title: String): Track? {
        val candidate = (if (context.isMusicFlowTv) tvClip(context,artist,title)
            else discover(artist, title) { ChartClipVerifier.ready(context, it) }) ?: return null
        // Require a prepared audio + video stream, not just an API result.
        return Track("chart:rutube:" + candidate.id, title, artist, null,
            candidate.uri, 0L, "ТОП песен")
    }
}
