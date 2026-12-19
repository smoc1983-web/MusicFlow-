package com.musicflow.app

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.*

internal class TvLiveSession(
    val channel: TvChannel,
    private val playlist: List<TvChannel>,
    val change: (TvChannel) -> Unit,
    val close: () -> Unit,
    val builtIn: Boolean = false,
    private val refresh: suspend () -> List<TvChannel>
) {
    var status by mutableStateOf("")
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    val officialPage = tvBroadcasterPage(channel.title,builtIn)
    private var current = channel
    private var replaceRequired = channel.isExpired
    val needsRenewal get() = replaceRequired || current.isExpired
    private val attempted = mutableSetOf(channel.streamUrl)
    private var plan = TvRetryPlan()
    private var refreshed = false
    private val alternatives = mutableListOf<TvChannel>()
    private var retry: Job? = null

    init { add(playlist) }

    fun step(direction: Int) {
        val index = playlist.indexOfFirst { it.id == channel.id }
        if (index >= 0 && playlist.size > 1)
            change(playlist[(index + direction + playlist.size) % playlist.size])
    }
    val canStep get() = playlist.size > 1
    fun item(): MediaItem {
        val path = Uri.parse(current.streamUrl).path.orEmpty().lowercase()
        return MediaItem.Builder().setMediaId("ruvideo:" + channel.id).setUri(current.streamUrl)
            .apply {
                when {
                    path.endsWith(".m3u8") -> setMimeType(MimeTypes.APPLICATION_M3U8)
                    path.endsWith(".ism") -> setMimeType(MimeTypes.APPLICATION_SS)
                    path.endsWith(".mpd") -> setMimeType(MimeTypes.APPLICATION_MPD)
                }
            }.setMediaMetadata(MediaMetadata.Builder().setTitle(channel.title)
                .setArtist("IPTV").setArtworkUri(channel.logo?.let(Uri::parse)).build()).build()
    }

    private fun add(channels: List<TvChannel>) {
        val known = alternatives.mapTo(attempted.toMutableSet()) { it.streamUrl }
        alternatives += channels.filter {
            tvSameChannel(channel.title, channel.epgId, it.title, it.epgId) &&
                !it.isExpired && known.add(it.streamUrl)
        }
    }

    private fun start(player: Player) {
        failure = null
        player.setMediaItem(item())
        player.prepare()
        player.play()
    }

    fun repeat(player: Player, scope: CoroutineScope) {
        retry?.cancel()
        reset()
        if (needsRenewal) renew(player,scope) else start(player)
    }

    private fun renew(player: Player, scope: CoroutineScope) {
        replaceRequired = true
        recover(player,scope,false,"Источник пока не выдал свежую ссылку на эфир",renewing = true)
    }

    private fun reset() {
        plan = TvRetryPlan()
        refreshed = false
        attempted.clear()
        attempted.add(current.streamUrl)
        alternatives.clear()
        add(playlist)
        status = ""
    }

    fun switch(player: Player, scope: CoroutineScope) {
        retry?.cancel()
        reset()
        recover(player, scope, false, "Нет другого потока", manual = true)
    }

    private fun recover(player: Player, scope: CoroutineScope, temporary: Boolean, reason: String,
                        manual: Boolean = false, renewing: Boolean = false) {
        if (!manual && !renewing && (failure != null || !player.playWhenReady || retry?.isActive == true)) return
        failure = null
        player.stop()
        retry = scope.launch {
            val wait = plan.delayMs(temporary)
            if (wait != null) {
                status = "Переподключение…"
                delay(wait)
            } else {
                if (alternatives.isEmpty() && !refreshed) {
                    refreshed = true
                    status = "Обновление источника…"
                    try {
                        withTimeoutOrNull(15_000) { add(refresh()) }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { AppDiagnostics.warning("TV", "Playlist refresh failed") }
                }
                ensureActive()
                val next = alternatives.firstOrNull { !it.isExpired }
                if (next == null || !plan.nextSource()) {
                    status = ""
                    failure = reason
                    player.pause()
                    if (manual) close()
                    return@launch
                }
                alternatives.remove(next)
                current = next
                replaceRequired = false
                attempted.add(next.streamUrl)
                status = "Переход на резервный поток…"
            }
            if (manual || renewing || player.playWhenReady) start(player)
            else status = ""
        }
    }

    suspend fun watch(player: Player) = coroutineScope {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) status = ""
            }
        }
        player.addListener(listener)
        try {
            if (needsRenewal) renew(player,this)
            monitor(player, this)
        } finally {
            player.removeListener(listener)
        }
    }

    private suspend fun monitor(player: Player, scope: CoroutineScope) {
        var lastPosition = player.currentPosition
        var state = player.playbackState
        var changed = SystemClock.elapsedRealtime()
        var healthySince = 0L
        while (scope.isActive) {
            delay(500)
            val now = SystemClock.elapsedRealtime()
            val position = player.currentPosition
            if (state != player.playbackState || retry?.isActive == true || !player.playWhenReady) {
                state = player.playbackState
                changed = now
                healthySince = 0
            }
            if (retry?.isActive == true || !player.playWhenReady || failure != null) continue
            val error = player.playerError
            when {
                error != null -> {
                    val http = generateSequence<Throwable>(error) { it.cause }
                        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                    AppDiagnostics.warning("TV", "Live " + error.errorCodeName + " HTTP " + (http ?: "-"))
                    if (http == 404 || http == 410 || current.isExpired) replaceRequired = true
                    if (needsRenewal) {
                        renew(player,scope)
                        continue
                    }
                    val temporary = TvStreamRetryPolicy.retryError(error.errorCode, http) ||
                        error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                    recover(player, scope, temporary, when (http) {
                        401,403 -> "Источник ограничил доступ"
                        else -> if (temporary) "Нет связи с источником" else "Источник недоступен или формат не поддерживается"
                    })
                }
                state == Player.STATE_ENDED -> recover(player, scope, true, "Эфир завершён")
                state == Player.STATE_BUFFERING && now - changed > TvStreamRetryPolicy.BUFFERING_TIMEOUT_MS ->
                    recover(player, scope, true, "Не удалось заполнить буфер")
                player.isPlaying && position != lastPosition -> {
                    status = ""
                    changed = now
                    if (healthySince == 0L) healthySince = now
                    if (now - healthySince >= 120_000L) { reset(); healthySince = now }
                }
                state == Player.STATE_READY && now - changed > TvStreamRetryPolicy.STALL_TIMEOUT_MS ->
                    recover(player, scope, true, "Эфир прервался")
            }
            lastPosition = position
        }
    }
}

/** Let the session own the retry budget. Media3's progressive loader would
 * otherwise retry even an HTTP 404 before notifying the player listener. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class TvLiveLoadPolicy : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(
        loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
    ): Long = C.TIME_UNSET
}
