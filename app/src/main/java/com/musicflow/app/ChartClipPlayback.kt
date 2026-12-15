package com.musicflow.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs

internal data class ChartClipUi(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val checking: Boolean = false,
    val message: String? = null
)

/** Service-owned state, retained when the dialog or Activity is recreated. */
@OptIn(UnstableApi::class)
internal class ChartClipPlayback(
    private val context: Context,
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    // These boundaries allow local synthetic media in instrumentation tests.
    private val discoverOverride: (suspend (String, String) -> ChartClipSource.Candidate?)? = null,
    private val probeOverride: (suspend (ChartClipSource.Candidate) -> Boolean)? = null,
    private val uriFor: (ChartClipSource.Candidate) -> String = { it.uri },
    private val clipMimeType: String = MimeTypes.APPLICATION_M3U8
) : Player.Listener {
    companion object {
        private val mutableUi = MutableStateFlow(ChartClipUi())
        val ui = mutableUi.asStateFlow()
        private var owner: ChartClipPlayback? = null
        fun toggle(enabled: Boolean) { owner?.select(enabled) }
        fun newQueue() { owner?.reset() }
    }

    private var itemKey: Pair<Int, String>? = null
    private var candidate: ChartClipSource.Candidate? = null
    private var lookup: Job? = null
    private var switching: Job? = null
    private var original: MediaItem? = null
    private var restorePosition = 0L
    private var clipReady = false
    private var generation = 0L

    fun attach() {
        owner = this
        player.addListener(this)
        refresh()
    }

    fun detach() {
        reset()
        player.removeListener(this)
        if (owner === this) owner = null
    }

    private fun reset() {
        itemKey = null
        generation++
        lookup?.cancel()
        switching?.cancel()
        candidate = null
        original = null
        clipReady = false
        if (owner === this) mutableUi.value = ChartClipUi()
    }

    private fun currentIsClip(): Boolean = candidate?.let {
        player.currentMediaItem?.localConfiguration?.uri?.toString() == uriFor(it)
    } == true

    private fun chartIdentity(): Pair<String, String>? {
        val metadata = player.currentMediaItem?.mediaMetadata ?: return null
        if (metadata.extras?.getBoolean(MUSIC_CHART_PLAYLIST) != true) return null
        return metadata.artist?.toString().orEmpty() to metadata.title?.toString().orEmpty()
    }

    private fun acceptActiveClip() {
        val (artist, title) = chartIdentity() ?: return
        val active = ChartClipSource.fromUri(player.currentMediaItem?.localConfiguration?.uri.toString())
            ?: return
        if (ChartClipSource.sameRecording(active, artist, title) && candidate != active) {
            lookup?.cancel()
            candidate = active
        }
    }

    private fun refresh() {
        val item = player.currentMediaItem
        val key = item?.let { player.currentMediaItemIndex to it.mediaId }
        if (key == itemKey) {
            acceptActiveClip()
            return
        }
        reset()
        itemKey = key
        val (artist, title) = chartIdentity() ?: return
        acceptActiveClip()
        if (currentIsClip()) {
            updateCurrentTracks()
            return
        }
        val token = generation
        // Verify a candidate without touching the ongoing audio. The temporary
        // verifier is always paused and muted and never owns a MediaSession.
        lookup = scope.launch {
            val found = if (discoverOverride == null) {
                ChartClipSource.discover(artist, title, ::probeSafely)
            } else {
                val proposed = discoverOverride.invoke(artist, title)
                if (proposed != null && probeSafely(proposed)) proposed else null
            }
            if (token == generation && !currentIsClip()) {
                candidate = found
                mutableUi.value = ChartClipUi(available = found != null)
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { refresh() }

    override fun onEvents(player: Player, events: Player.Events) {
        refresh()
        if (events.contains(Player.EVENT_TRACKS_CHANGED) ||
            events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) updateCurrentTracks()
    }

    private fun updateCurrentTracks() {
        if (!currentIsClip() || player.playbackState != Player.STATE_READY) return
        val hasVideo = player.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO)
        val hasAudio = player.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
        if (hasVideo && hasAudio) {
            clipReady = true
            mutableUi.value = mutableUi.value.copy(available = true, checking = false)
        } else if (original != null) restoreAudio()
        else mutableUi.value = ChartClipUi(message = "Клип недоступен")
    }

    private suspend fun probeSafely(clip: ChartClipSource.Candidate): Boolean = try {
        probeOverride?.invoke(clip) ?: probe(clip)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        false
    }

    private suspend fun probe(clip: ChartClipSource.Candidate): Boolean {
        val stream = ChartClipSource.resolve(clip, refresh = true) ?: return false
        // The same public page Referer used in CinemaNativeInlinePlayer.
        val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(
            mapOf("Referer" to "https://rutube.ru/video/${clip.id}/"))
        val verifier = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
        return try {
            verifier.volume = 0f
            verifier.playWhenReady = false
            val result = withTimeoutOrNull(12_000L) {
                suspendCancellableCoroutine<Boolean> { continuation ->
                    val listener = object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_READY && continuation.isActive) {
                                val audioDuration = player.duration
                                val videoDuration = verifier.duration
                                val durationMatches = audioDuration <= 0L || videoDuration <= 0L ||
                                    abs(audioDuration - videoDuration) <= 8_000L
                                continuation.resume(durationMatches &&
                                    verifier.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO) &&
                                    verifier.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO))
                            }
                        }
                        override fun onPlayerError(error: PlaybackException) {
                            if (continuation.isActive) continuation.resume(false)
                        }
                    }
                    verifier.addListener(listener)
                    verifier.setMediaItem(MediaItem.Builder().setUri(stream)
                        .setMimeType(MimeTypes.APPLICATION_M3U8).build())
                    verifier.prepare()
                }
            }
            result == true
        } finally {
            verifier.release()
        }
    }

    private fun select(enabled: Boolean) {
        val state = mutableUi.value
        if (!enabled) {
            mutableUi.value = state.copy(enabled = false)
            return
        }
        if (!state.available || state.checking) return
        val clip = candidate ?: return
        if (currentIsClip()) {
            mutableUi.value = state.copy(enabled = true, message = null)
            return
        }
        val token = generation
        mutableUi.value = state.copy(checking = true, message = null)
        switching = scope.launch {
            // A previously available clip may have expired. Keep the primary
            // audio playing until a fresh, paused/muted verification succeeds.
            val verified = probeSafely(clip)
            if (token != generation) return@launch
            if (!verified) {
                mutableUi.value = ChartClipUi(message = "Клип недоступен")
                return@launch
            }
            val item = player.currentMediaItem ?: return@launch
            original = item
            restorePosition = player.currentPosition.coerceAtLeast(0L)
            clipReady = false
            val index = player.currentMediaItemIndex
            val playing = player.playWhenReady
            mutableUi.value = state.copy(enabled = true, checking = true, message = null)
            try {
                player.replaceMediaItem(index, item.buildUpon().setUri(uriFor(clip))
                    .setMimeType(clipMimeType).build())
                player.seekTo(index, restorePosition)
                player.prepare()
                player.playWhenReady = playing
            } catch (_: Exception) {
                restoreAudio()
                return@launch
            }
            delay(15_000L)
            if (token == generation && currentIsClip() && !clipReady) restoreAudio()
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        if (currentIsClip()) restoreAudio()
    }

    private fun restoreAudio() {
        val previous = original
        original = null
        mutableUi.value = ChartClipUi(message = "Клип недоступен")
        if (previous == null) return
        val index = player.currentMediaItemIndex
        // A newly failed timeline can report position zero. Once the clip
        // reached READY, respect the actual position (including backward seeks).
        val position = if (clipReady) player.currentPosition.coerceAtLeast(0L) else restorePosition
        val playing = player.playWhenReady
        val token = generation
        clipReady = false
        scope.launch {
            if (generation != token || player.currentMediaItemIndex != index) return@launch
            player.replaceMediaItem(index, previous)
            player.seekTo(index, position)
            player.prepare()
            player.playWhenReady = playing
        }
    }
}
