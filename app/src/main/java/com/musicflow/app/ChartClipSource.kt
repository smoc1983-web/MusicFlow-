package com.musicflow.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Explicit candidates, not an unrestricted video search or proof of availability. */
internal object ChartClipSource {
    data class Candidate(val id: String, val artist: String, val title: String) {
        val uri: String get() = "rutubechart://video/$id"
    }

    private val candidates = listOf(
        Candidate("bcacf683305ed9e0e179f2bbec4808e8", "ICEGERGERT, A-THIS 52", "Не виновен"),
        Candidate("41d24531f3808bba8821566da8af889f", "VILLIAN, madk1d", "ДИНАСТИЯ")
    )

    fun candidate(artist: String, title: String): Candidate? = candidates.firstOrNull {
        musicKey(it.artist) == musicKey(artist) && musicKey(it.title) == musicKey(title)
    }

    fun fromUri(uri: String): Candidate? = candidates.firstOrNull { it.uri == uri }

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

    suspend fun resolve(candidate: Candidate): String? = withContext(Dispatchers.IO) {
        try {
            val meta = CinemaRutubeCatalog.get("https://rutube.ru/api/video/${candidate.id}/?format=json")
            val options = CinemaRutubeCatalog.get(CinemaRutubeSource.apiUrl(candidate.id))
            validatedStream(candidate, meta, options)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fallback(artist: String, title: String): Track? {
        val candidate = candidate(artist, title) ?: return null
        if (resolve(candidate) == null) return null
        // Keep the stable identifier, not the expiring CDN URL. Actual playback
        // is verified by Media3; an API response alone is not a successful play.
        return Track("chart:rutube:" + candidate.id, title, artist, null,
            candidate.uri, 0L, "ТОП песен")
    }
}
