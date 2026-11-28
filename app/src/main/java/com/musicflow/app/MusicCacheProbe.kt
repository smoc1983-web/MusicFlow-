package com.musicflow.app

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import okhttp3.CacheControl
import okhttp3.Headers
import java.util.Locale

/** Metadata-only diagnostic: never reads an audio body or writes to the music cache. */
@OptIn(UnstableApi::class)
internal suspend fun probeMusicCache(source: String, query: String,
    onProgress: (String) -> Unit): String {
    onProgress("Поиск…")
    val tracks = try {
        withTimeoutOrNull(28_000L) {
            withContext(Dispatchers.IO) { searchDiagnosticMusic(source, query) }
        } ?: return "Поиск: таймаут"
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        return "Поиск: " + safeDiagnosticError(error)
    }
    val candidates = tracks.filter { it.stream.isNotBlank() }.distinctBy { it.stream }.take(3)
    if (candidates.isEmpty()) return "Нет аудиопотоков"
    val lines = mutableListOf<String>()
    for ((index, track) in candidates.withIndex()) {
        coroutineContext.ensureActive()
        onProgress("Проверка заголовков ${index + 1}/${candidates.size}…")
        val line = withContext(Dispatchers.IO) { inspectCacheResponse(source, track) }
        lines.add("${index + 1}. $line")
        withContext(Dispatchers.IO) {
            AppDiagnostics.info("CacheCheck", "source=$source candidate=${index + 1} $line")
        }
    }
    return lines.joinToString("\n")
}

@OptIn(UnstableApi::class)
private fun inspectCacheResponse(source: String, track: Track): String {
    val ds = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(10_000).setReadTimeoutMs(10_000).createDataSource()
    try {
        val original = Uri.parse(track.stream)
        val uri = if (original.scheme == "zaycev") ZaycevStreamResolver.resolve(original) else original
        if (uri.scheme != "https") return "Не HTTPS — проверка пропущена"
        val agent = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36"
        val request = when (source) {
            "zaycev" -> mapOf("Referer" to "https://zaycev.net/", "User-Agent" to agent)
            "muzofond" -> mapOf("Referer" to "https://muzofond.fm/", "User-Agent" to agent, "Accept-Language" to "ru-RU,ru;q=0.9")
            "mailru" -> mapOf("Referer" to "https://my.mail.ru/music/", "User-Agent" to agent, "Accept-Language" to "ru-RU,ru;q=0.9")
            else -> return "Неизвестный источник"
        }
        ds.open(DataSpec.Builder().setUri(uri).setHttpRequestHeaders(request).build())
        val actual = ds.uri ?: uri
        val h = Headers.Builder()
        val selected = setOf("cache-control", "content-type", "content-length", "content-range")
        ds.responseHeaders.forEach { (name, values) ->
            if (name.equals("Set-Cookie", true)) h.add("Set-Cookie", "present")
            else if (name.lowercase(Locale.ROOT) in selected)
                values.forEach { value -> h.add(name, value) }
        }
        val headers = h.build()
        val control = CacheControl.parse(headers)
        val status = ds.responseCode
        val reason = if (!MusicHttpCachePolicy.eligible(uri.toString(), request.keys))
            MusicCacheReason.URL_OR_REQUEST
        else MusicHttpCachePolicy.reason(actual.toString(), request.keys, status, headers)
        val length = headers["Content-Length"]?.toLongOrNull() ?: -1L
        return "${reason.description} [${reason.name}] · HTTP $status · " +
            "bytes=$length public=${control.isPublic} max_age=${control.maxAgeSeconds} " +
            "no_store=${control.noStore} no_cache=${control.noCache} private=${control.isPrivate} " +
            "query=${actual.encodedQuery != null} partial=${headers["Content-Range"] != null}"
    } catch (error: Exception) {
        return "Ответ: " + safeDiagnosticError(error)
    } finally {
        runCatching { ds.close() }
    }
}
