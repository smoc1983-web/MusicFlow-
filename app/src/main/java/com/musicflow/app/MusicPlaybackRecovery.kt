package com.musicflow.app

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@OptIn(UnstableApi::class)
internal class MusicPlaybackRecovery(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val context: Context? = null,
    private val songs: TvSongLookup? = null,
    private val clipMode: () -> ChartClipPolicy = { context?.chartClipMode() ?: ChartClipPolicy.AUTO },
    private val fallback: suspend (Context,String,String) -> Track? = ChartClipSource::fallback
) : Player.Listener {
    companion object {
        private val recoveryStatus = MutableStateFlow<String?>(null)
        val message = recoveryStatus.asStateFlow()
    }

    fun cancelRecovery() {
        pending?.cancel()
        startupJob?.cancel()
        recoveryStatus.value = null
    }

    private val attempted = mutableSetOf<String>()
    private val blockedSources = mutableSetOf<String>()
    private var retriedCurrent = false
    private var searchedAgain = false
    // Carry a token in the MediaItem itself. Media3 may recreate item instances
    // while changing the URI, so reference identity is not a reliable guard.
    private val recoveryTokenKey = "com.musicflow.recovery_transition"
    private var nextRecoveryToken = 0
    private var pendingRecoveryToken: Int? = null
    private var playlistGeneration = 0
    private var pending: Job? = null
    private var startupJob: Job? = null
    private var startupRetried = false

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val token = mediaItem?.mediaMetadata?.extras?.getInt(recoveryTokenKey, 0) ?: 0
        if (pendingRecoveryToken != null && token == pendingRecoveryToken) {
            // This transition belongs to our own fallback. Keep failed URLs
            // and blocked providers so the next failure cannot loop to them.
            pendingRecoveryToken = null
            startupJob?.cancel()
            startupRetried = false
            return
        }
        pendingRecoveryToken = null
        playlistGeneration++
        startupRetried = false
        cancelRecovery()
        attempted.clear()
        blockedSources.clear()
        retriedCurrent = false
        searchedAgain = false
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
            recoveryStatus.value = null
        }
        if (playbackState != Player.STATE_BUFFERING) {
            startupJob?.cancel()
            startupJob = null
            return
        }
        armStartupWatchdog()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) armStartupWatchdog()
        else cancelRecovery()
    }

    private fun armStartupWatchdog() {
        // play() is issued just after prepare(); listening only to BUFFERING
        // can miss the moment when playWhenReady first becomes true.
        if (startupJob?.isActive == true || player.playbackState != Player.STATE_BUFFERING ||
            startupRetried || !player.playWhenReady || player.currentPosition > 1_000L ||
            player.playerError != null) return
        val item = player.currentMediaItem ?: return
        // IPTV has different buffering semantics and must never be restarted here.
        val uri = item.localConfiguration?.uri ?: return
        if (!isSupportedMusicId(item.mediaId) || uri.scheme == "chart") return
        val generation = playlistGeneration
        startupJob = scope.launch {
            delay(12_000L)
            if (startupRetried || generation != playlistGeneration ||
                player.playbackState != Player.STATE_BUFFERING ||
                !player.playWhenReady || player.playerError != null ||
                player.currentPosition > 1_000L ||
                player.currentMediaItem?.mediaId != item.mediaId ||
                player.currentMediaItem?.localConfiguration?.uri != uri) return@launch
            startupRetried = true
            if (uri.scheme == "zaycev") ZaycevStreamResolver.invalidate(uri)
            AppDiagnostics.warning("Recovery", "music startup buffering; one automatic retry")
            // prepare() only opens a new loader from IDLE. stop() retains the
            // queue, play intent and position, unlike resetting the media items.
            recoveryStatus.value = "Повторное подключение…"
            player.stop()
            player.prepare()
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        startupJob?.cancel()
        val failed = player.currentMediaItem ?: return
        if (failed.mediaId.startsWith("local:")) return
        val extras = failed.mediaMetadata.extras ?: return
        val streams = decodeStreams(extras.getString(MUSIC_STREAMS))
        val uri = failed.localConfiguration?.uri ?: return
        if (uri.scheme == "rutubechart") {
            recoveryStatus.value = null
            return
        }
        val active = streams.firstOrNull { it.uri == uri.toString() } ?: return
        // Media3 can create a fresh MediaItem wrapper during a retry. Compare
        // the logical queue generation and track identity, not object identity.
        val generation = playlistGeneration
        if (!player.playWhenReady) return
        fun stillCurrent() = player.playWhenReady && playlistGeneration == generation &&
            player.currentMediaItem?.mediaId == failed.mediaId &&
            player.currentMediaItem?.localConfiguration?.uri == uri
        val causes = generateSequence<Throwable>(error) { it.cause }.take(12).toList()
        val status = causes.firstNotNullOfOrNull {
            when (it) {
                is HttpDataSource.InvalidResponseCodeException -> it.responseCode
                is ProviderHttpException -> it.status
                else -> null
            }
        }
        val temporary = status == 408 || status == 429 || (status != null && status in 500..599) ||
            error.errorCode in setOf(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            ) || causes.any { it is SocketTimeoutException || it is UnknownHostException }
        val refreshZaycev = uri.scheme == "zaycev" && status in setOf(403, 404, 410) &&
            causes.any { it is HttpDataSource.InvalidResponseCodeException }
        AppDiagnostics.info("Recovery",
            "source=${active.source} code=${error.errorCodeName} http=${status ?: 0}")
        attempted.add(active.uri)
        pending?.cancel()
        recoveryStatus.value = "Поиск доступного потока…"
        pending = scope.launch {
            val noAudio = causes.any { it is TvNoAudio }
            if (!noAudio && !retriedCurrent && (temporary || refreshZaycev)) {
                retriedCurrent = true
                recoveryStatus.value = "Повторное подключение…"
                delay(850)
                if (!stillCurrent()) return@launch
                if (refreshZaycev) ZaycevStreamResolver.invalidate(uri)
                AppDiagnostics.info("Recovery", "retry source=${active.source}")
                player.prepare()
                return@launch
            }
            var available = streams
            val blocked = status in setOf(401, 451) ||
                error.errorCodeName.startsWith("ERROR_CODE_DRM")
            if (blocked) blockedSources.add(active.source)
            var candidate = available.firstOrNull { it.uri !in attempted && it.source !in blockedSources }
            if (candidate == null && !searchedAgain) {
                searchedAgain = true
                val artist = failed.mediaMetadata.artist?.toString().orEmpty()
                val title = failed.mediaMetadata.title?.toString().orEmpty()
                val seconds = extras.getLong(MUSIC_DURATION_SECONDS)
                val cached = AlbumAlternatives.matching(artist, title, seconds)
                    .filter { it.stream !in attempted && it.id.substringBefore(':') !in blockedSources }
                val matches = when {
                    noAudio -> emptyList()
                    songs == null -> cached.ifEmpty { findRecording(artist, title, seconds) }
                    uri.scheme == "chart" -> {
                        // The loader already tried the first hit for this placeholder.
                        val lookup = ChartPlaylistQueue.parse(uri.toString())
                        if (lookup == null) emptyList() else songs.afterPrimary(lookup)
                    }
                    cached.isNotEmpty() -> cached
                    else -> {
                        val key = ChartPlaylistQueue.Lookup(artist,title,
                            if (extras.getBoolean(MUSIC_CHART_PLAYLIST)) 0 else seconds)
                        songs.first(key)
                        songs.remaining(key,attempted)
                    }
                }
                val refreshed = matches.flatMap { it.streams() }
                    .filter { it.source !in blockedSources }
                available = (streams + refreshed).distinctBy { it.uri }
                candidate = refreshed.firstOrNull { it.uri !in attempted }
            }
            if (!stillCurrent()) return@launch
            if (candidate == null && context != null && extras.getBoolean(MUSIC_CHART_PLAYLIST, false) && clipMode().automatic) {
                recoveryStatus.value = "Аудио недоступно. Проверка клипа…"
                val clip = fallback(context,
                    failed.mediaMetadata.artist?.toString().orEmpty(),
                    failed.mediaMetadata.title?.toString().orEmpty())
                if (!stillCurrent()) return@launch
                if (clip != null && clipMode().automatic) {
                    val index = player.currentMediaItemIndex
                    val position = player.currentPosition.coerceAtLeast(0L)
                    val updated = failed.buildUpon().setUri(clip.stream)
                        .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8).build()
                    player.replaceMediaItem(index, updated)
                    player.seekTo(index, position)
                    player.prepare()
                    return@launch
                }
            }
            if (candidate == null || attempted.size >= 6) {
                recoveryStatus.value = null
                AppDiagnostics.warning("Recovery", "no matching playable stream remains")
                // An unavailable item must not stop the entire Zaycev collection.
                // Keep this limited to an actual next item: never wrap endlessly.
                val nextIndex = player.currentMediaItemIndex + 1
                if ((extras.getBoolean(MUSIC_HOME_PLAYLIST, false) ||
                        extras.getBoolean(MUSIC_CHART_PLAYLIST, false)) &&
                    nextIndex in 1 until player.mediaItemCount) {
                    AppDiagnostics.warning("Recovery", "skipping unavailable collection entry")
                    player.seekTo(nextIndex, 0L)
                    player.prepare()
                }
                return@launch
            }

            val selected = candidate
            val index = player.currentMediaItemIndex
            val resumePositionMs = player.currentPosition.coerceAtLeast(0L)
            val transitionToken = ++nextRecoveryToken
            val updated = failed.buildUpon().setUri(selected.uri)
                .setMediaMetadata(failed.mediaMetadata.buildUpon().setExtras(Bundle(extras).apply {
                    putString(MUSIC_STREAMS, encodeStreams(
                        (listOf(selected) + available).distinctBy { it.uri }.take(12)
                    ))
                    putString(MUSIC_SOURCE, selected.source)
                    putInt(recoveryTokenKey, transitionToken)
                }).build()).build()
            recoveryStatus.value = "Смена источника…"
            pendingRecoveryToken = transitionToken
            retriedCurrent = false
            try {
                player.replaceMediaItem(index, updated)
                player.seekTo(index, resumePositionMs)
                player.prepare()
                AppDiagnostics.info("Recovery", "switched source=${selected.source}")
            } catch (failure: Exception) {
                pendingRecoveryToken = null
                recoveryStatus.value = null
                AppDiagnostics.failure("Recovery", "fallback playlist update", failure)
            }
        }
    }
}
