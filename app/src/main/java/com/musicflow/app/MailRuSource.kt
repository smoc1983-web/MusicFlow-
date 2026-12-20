package com.musicflow.app

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

private const val MAILRU_API = "https://my.mail.ru/cgi-bin/my/ajax"
private const val MAILRU_WEB = "https://my.mail.ru/music/search/"
private const val MAILRU_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36"

private fun encodedMailParam(value: String): String = URLEncoder.encode(value, "UTF-8")

/**
 * Searches the public My World music catalog without a login or WebView.
 *
 * Verified 2026-11-20 against Mail.ru's music.search AJAX response:
 * MusicData contains File, URL, Author, Name and DurationInSeconds.
 * The MP3 endpoint moosic.my.mail.ru supports HTTP 206 byte-range playback.
 */
internal suspend fun mailRuTracks(query: String): List<Track> = mailRuTracks(query,false)

internal suspend fun mailRuTracks(query: String, tv: Boolean, onPreview: (() -> Unit)? = null): List<Track> = withContext(Dispatchers.IO) {
    val requested = query.trim()
    if (requested.isBlank()) return@withContext emptyList()

    val searchParameters = JSONObject()
        .put("music", JSONObject().put("limit", 50).put("offset", 0))
        .toString()
    val fields = linkedMapOf(
        "xemail" to "",
        "ajax_call" to "1",
        "func_name" to "music.search",
        "mna" to "",
        "mnb" to "",
        "arg_query" to requested,
        "arg_extended" to "1",
        "arg_search_params" to searchParameters,
        "arg_limit" to "50",
        "arg_offset" to "0"
    )
    val queryString = fields.entries.joinToString("&") { (key, value) ->
        encodedMailParam(key) + "=" + encodedMailParam(value)
    }
    val headers = mapOf(
        "User-Agent" to MAILRU_USER_AGENT,
        "Referer" to MAILRU_WEB + encodedMailParam(requested).replace("+", "%20"),
        "X-Requested-With" to "XMLHttpRequest",
        "Accept-Language" to "ru-RU,ru;q=0.9,en;q=0.5",
        "Accept" to "application/json, text/plain, */*"
    )
    val url = "$MAILRU_API?$queryString"
    if (tv) return@withContext parseMailRuSearchJson(TvSongHttp.get(url,headers,1_500_000), onPreview)
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 16_000
        instanceFollowRedirects = true
        headers.forEach { (name,value) -> setRequestProperty(name,value) }
    }
    val text = try {
        val status = connection.responseCode
        if (status != 200) throw ProviderHttpException(status)
        // The API returns a small list. Avoid unbounded reads.
        connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val output = StringBuilder()
            val buffer = CharArray(8192)
            while (output.length < 1_500_000) {
                val count = reader.read(buffer, 0, minOf(buffer.size, 1_500_000 - output.length))
                if (count < 0) break
                if (count > 0) output.append(buffer, 0, count)
            }
            output.toString()
        }
    } finally {
        connection.disconnect()
    }
    parseMailRuSearchJson(text, onPreview)
}

internal fun parseMailRuSearchJson(content: String, onPreview: (() -> Unit)? = null): List<Track> {
    val root = try {
        JSONTokener(content.trimStart('\uFEFF', ' ', '\r', '\n')).nextValue()
    } catch (e: Exception) {
        throw IOException("Mail.ru вернул не JSON. Возможно, требуется авторизация.", e)
    }
    val payload = when (root) {
        is JSONArray -> (0 until root.length()).asSequence()
            .mapNotNull { root.optJSONObject(it) }
            .firstOrNull { it.optJSONArray("MusicData") != null }
        is JSONObject -> root.takeIf { it.optJSONArray("MusicData") != null }
        else -> null
    } ?: throw IOException("Формат ответа музыкального поиска Mail.ru изменился.")

    val items = payload.optJSONArray("MusicData") ?: return emptyList()
    val tracks = ArrayList<Track>(minOf(items.length(), 50))
    for (i in 0 until minOf(items.length(), 50)) {
        val item = items.optJSONObject(i) ?: continue
        if (!musicSourcePlayable(!item.hasMusicFlag("IsRestricted"), item.hasMusicFlag("IsPreview"), onPreview)) continue
        val id = item.optString("File").trim()
        val rawStream = item.optString("URL").trim()
        if (id.isBlank() || rawStream.isBlank()) continue
        val stream = if (rawStream.startsWith("//")) "https:$rawStream" else rawStream
        val uri = Uri.parse(stream)
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            (host != "my.mail.ru" && !host.endsWith(".my.mail.ru"))) {
            // Never pass arbitrary or insecure URLs from a remote JSON payload to Media3.
            continue
        }

        fun field(primary: String, secondary: String): String {
            val value = item.optString(primary).ifBlank { item.optString(secondary) }
            return Jsoup.parse(value).text().trim()
        }
        val title = field("Name", "Name_Text_HTML")
        if (title.isBlank()) continue
        val artist = field("Author", "Author_Text_HTML")
            .ifBlank { "Неизвестный исполнитель" }
        val album = field("Album", "Album_Text_HTML").takeIf { it.isNotBlank() }
        val cover = item.optString("AlbumCoverURL")
            .ifBlank { item.optString("FiledAlbumCover") }
            .takeIf {
                val parsed = Uri.parse(it)
                parsed.scheme.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()
            }
        val seconds = item.optLong("DurationInSeconds", 0L).takeIf { it > 0 }
            ?: item.optString("Duration").split(':')
                .mapNotNull { it.toLongOrNull() }
                .takeIf { it.size in 2..3 }
                ?.fold(0L) { total, part -> total * 60L + part }
            ?: 0L
        tracks.add(
            Track(
                id = "mailru:" + id.take(100),
                title = title.take(180),
                artist = artist.take(180),
                artwork = cover,
                stream = stream,
                durationSec = seconds,
                collectionTitle = album?.take(180)
            )
        )
    }
    return tracks.distinctBy { it.id }
}

private fun JSONObject.hasMusicFlag(name: String): Boolean =
    optBoolean(name, false) || optString(name) == "1"
