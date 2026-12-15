package com.musicflow.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineScope
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import java.util.Locale
import kotlinx.coroutines.runBlocking

/** One playback resolver for the main service and independent diagnostic player. */
@OptIn(UnstableApi::class)
internal fun musicPlaybackSourceFactory(
    context: Context,
    owner: CoroutineScope? = null
): DefaultMediaSourceFactory {
    val http = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(TvPlaybackTuning.CONNECT_TIMEOUT_MS)
        .setReadTimeoutMs(TvPlaybackTuning.READ_TIMEOUT_MS)
    val upstream = DefaultDataSource.Factory(context, http)
    val resolvedDataSource = ResolvingDataSource.Factory(upstream) { spec ->
        val host = spec.uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (spec.uri.scheme == "rutubechart") {
            val candidate = ChartClipSource.fromUri(spec.uri.toString())
                ?: throw java.io.IOException("Invalid RUTUBE chart clip")
            val stream = try {
                runBlocking { ChartClipSource.resolve(candidate) }
            } catch (_: InterruptedException) {
                throw java.io.InterruptedIOException("RUTUBE clip lookup cancelled")
            } ?: throw java.io.IOException("Unavailable RUTUBE chart clip")
            spec.withUri(android.net.Uri.parse(stream)).withAdditionalHeaders(
                mapOf("Referer" to "https://rutube.ru/video/${candidate.id}/"))
        } else if (spec.uri.scheme == "chart") {
            // The playback loader (not Compose UI) requests exactly one
            // deferred chart entry when Next/Previous or autoplay reaches it.
            val request = ChartPlaylistQueue.parse(spec.uri.toString())
                ?: throw java.io.IOException("Invalid chart track")
            val track = try {
                runBlocking {
                    if (request.top) {
                        val result = findChartRecording(request.artist, request.title, owner)
                        if (result.track == null && !result.incomplete) throw MissingChartRecording()
                        result.track
                    } else resolvePlayableAlbumTrack(request.artist, request.title,
                        AlbumAlternatives.matching(request.artist, request.title, request.durationSec),
                        request.durationSec, owner)
                }
            } catch (interrupted: InterruptedException) {
                throw java.io.InterruptedIOException("Music lookup cancelled")
            } ?: throw java.io.IOException("Unavailable chart audio")
            val chosen = android.net.Uri.parse(track.stream)
            val playbackUri = when (chosen.scheme) {
                "zaycev" -> {
                    if (!Regex("""zaycev://track/\d{1,16}""").matches(track.stream))
                        throw java.io.IOException("Invalid Zaycev chart stream")
                    ZaycevStreamResolver.resolve(chosen)
                }
                "https", "http" -> {
                    if (!RussianRadioDirectory.isPublicStream(track.stream))
                        throw java.io.IOException("Nonpublic chart audio host")
                    chosen
                }
                else -> throw java.io.IOException("Unsupported chart stream")
            }
            val headers = when (track.id.substringBefore(':')) {
                "zaycev" -> mapOf("Referer" to "https://zaycev.net/",
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Mobile) Chrome/130.0")
                "mailru" -> mapOf("Referer" to "https://my.mail.ru/music/",
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Mobile) Chrome/130.0",
                    "Accept-Language" to "ru-RU,ru;q=0.9")
                else -> emptyMap()
            }
            spec.withUri(playbackUri).withAdditionalHeaders(headers)
        } else if (spec.uri.scheme == "zaycev") {
            val real = ZaycevStreamResolver.resolve(spec.uri)
            spec.withUri(real).withAdditionalHeaders(
                mapOf(
                    "Referer" to "https://zaycev.net/",
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36"
                )
            )
        } else if (host == "rutube.ru" || host.endsWith(".rutube.ru") ||
            host == "rtbcdn.ru" || host.endsWith(".rtbcdn.ru")) {
            spec.withAdditionalHeaders(mapOf("Referer" to "https://rutube.ru/"))
        } else if (host == "zaycev.net" || host.endsWith(".zaycev.net")) {
            spec.withAdditionalHeaders(
                mapOf("Referer" to "https://zaycev.net/")
            )
        } else if (host == "moosic.my.mail.ru" || host.endsWith(".moosic.my.mail.ru")) {
            spec.withAdditionalHeaders(
                mapOf(
                    "Referer" to "https://my.mail.ru/music/",
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36",
                    "Accept-Language" to "ru-RU,ru;q=0.9"
                )
            )
        } else spec
    }
    return DefaultMediaSourceFactory(resolvedDataSource)
}
