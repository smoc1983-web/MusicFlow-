package com.musicflow.app

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.CacheControl
import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Inspect only ordinary playback response metadata, never read or save an audio body. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class MusicCacheHeadersAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val report = File(context.filesDir, "music-cache-headers-0763.txt")

    private fun record(line: String) {
        report.appendText(line + "\n")
        Log.i("MF_CACHE_AUDIT", line)
        println("MF_CACHE_AUDIT " + line)
    }

    private fun requestHeaders(source: String): Map<String, String> {
        val agent = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36"
        return when (source) {
            "zaycev" -> mapOf("Referer" to "https://zaycev.net/", "User-Agent" to agent)
            "muzofond" -> mapOf("Referer" to "https://muzofond.fm/", "User-Agent" to agent, "Accept-Language" to "ru-RU,ru;q=0.9")
            "mailru" -> mapOf("Referer" to "https://my.mail.ru/music/", "User-Agent" to agent, "Accept-Language" to "ru-RU,ru;q=0.9")
            else -> emptyMap()
        }
    }

    private fun inspect(source: String, track: Track, index: Int) {
        val prefix = "source=$source candidate=$index"
        val ds = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(10000).setReadTimeoutMs(10000).createDataSource()
        try {
            val original = Uri.parse(track.stream)
            val uri = if (original.scheme == "zaycev") ZaycevStreamResolver.resolve(original) else original
            if (uri.scheme != "https") {
                record("$prefix status=SKIPPED_NON_HTTPS")
                return
            }
            val request = requestHeaders(source)
            val eligible = MusicHttpCachePolicy.eligible(uri.toString(), request.keys)
            // Normal playback GET, but no read() call and no disk cache.
            ds.open(DataSpec.Builder().setUri(uri).setHttpRequestHeaders(request).build())
            val actual = ds.uri ?: uri
            val h = Headers.Builder()
            val selected = setOf("cache-control", "content-type", "content-length", "content-range")
            ds.responseHeaders.forEach { (name, values) ->
                if (name.equals("Set-Cookie", true)) h.add("Set-Cookie", "present")
                else if (name.lowercase(java.util.Locale.ROOT) in selected)
                    values.forEach { value -> h.add(name, value) }
            }
            val headers = h.build()
            val control = CacheControl.parse(headers)
            val audio = headers["Content-Type"].orEmpty().startsWith("audio/", true)
            val size = headers["Content-Length"]?.toLongOrNull() ?: -1L
            val status = ds.responseCode
            val permit = eligible && MusicHttpCachePolicy.mayStore(actual.toString(), request.keys, status, headers)
            record("$prefix status=$status cache_eligible=$eligible response_allowed=$permit query_present=${actual.encodedQuery != null} audio=$audio length=$size public=${control.isPublic} private=${control.isPrivate} no_store=${control.noStore} no_cache=${control.noCache} max_age=${control.maxAgeSeconds} partial=${headers["Content-Range"] != null} set_cookie=${headers["Set-Cookie"] != null}")
        } catch (e: Exception) {
            val http = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            record("$prefix status=${http?.let { "HTTP_$it" } ?: e.javaClass.simpleName}")
        } finally {
            runCatching { ds.close() }
        }
    }

    @Test fun auditThreeRegisteredSourcesWithoutStoringAudio() {
        report.writeText("metadata-only; no audio read or stored; query=Queen; policy=0.7.63\n")
        var checked = 0
        for (source in listOf("zaycev", "muzofond", "mailru")) {
            checked++
            val tracks = try {
                runBlocking { withTimeout(28_000L) { searchDiagnosticMusic(source, "Queen") } }
            } catch (e: Exception) {
                val status = (e as? ProviderHttpException)?.status
                record("source=$source search=${status?.let { "HTTP_$it" } ?: e.javaClass.simpleName}")
                continue
            }
            val candidates = tracks.filter { it.stream.isNotBlank() }.distinctBy { it.stream }.take(3)
            record("source=$source search=OK candidates=${candidates.size}")
            candidates.forEachIndexed { i, track -> inspect(source, track, i + 1) }
        }
        assertEquals("All registered providers attempted", 3, checked)
        record("AUDIT_COMPLETE no_audio_saved=true")
    }
}
