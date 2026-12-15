package com.musicflow.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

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
    private val scope: CoroutineScope
) : Player.Listener {
    companion object {
        private val mutableUi = MutableStateFlow(ChartClipUi())
        val ui = mutableUi.asStateFlow()
        private var owner: ChartClipPlayback? = null
        fun toggle(enabled: Boolean) { owner?.select(enabled) }
    }

    private var itemKey: Pair<Int, String>? = null
    private var candidate: ChartClipSource.Candidate? = null
    private var lookup: Job? = null
    private var original: MediaItem? = null
    private var restorePosition = 0L
    private var generation = 0L

    fun attach() {
        owner = this
        player.addListener(this)
        refresh()
    }

    fun detach() {
        lookup?.cancel()
        player.removeListener(this)
        if (owner === this) {
            owner = null
            mutableUi.value = ChartClipUi()
        }
    }

    private fun currentCandidate(item: MediaItem?): ChartClipSource.Candidate? {
        val metadata = item?.mediaMetadata ?: return null
        if (metadata.extras?.getBoolean(MUSIC_CHART_PLAYLIST) != true) return null
        return ChartClipSource.candidate(metadata.artist?.toString().orEmpty(),
            metadata.title?.toString().orEmpty())
    }

    private fun currentIsClip(): Boolean =
        ChartClipSource.fromUri(player.currentMediaItem?.localConfiguration?.uri.toString()) != null

    private fun refresh() {
        val item = player.currentMediaItem
        val key = item?.let { player.currentMediaItemIndex to it.mediaId }
        if (key == itemKey) return
        itemKey = key
        generation++
        lookup?.cancel()
        original = null
        candidate = currentCandidate(item)
        mutableUi.value = ChartClipUi()
        val clip = candidate ?: return
        val token = generation
        if (currentIsClip()) {
            // Do not advertise a failed or audio-only HLS stream as a video.
            updateCurrentTracks()
            return
        }
        // Verify a candidate without touching the ongoing audio. The temporary
        // verifier is always paused and muted and never owns a MediaSession.
        lookup = scope.launch {
            val available = probe(clip)
            if (token == generation) mutableUi.value = ChartClipUi(available = available)
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { refresh() }

    override fun onEvents(player: Player, events: Player.Events) {
        refresh()
        if (events.contains(Player.EVENT_TRACKS_CHANGED) ||
            events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) updateCurrentTracks()
    }

    private fun updateCurrentTracks() {
        if (candidate == null || !currentIsClip() || player.playbackState != Player.STATE_READY) return
        val hasVideo = player.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO)
        val hasAudio = player.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
        if (hasVideo && hasAudio) mutableUi.value = mutableUi.value.copy(available = true, checking = false)
        else mutableUi.value = ChartClipUi(message = "Клип недоступен")
    }

    private suspend fun probe(clip: ChartClipSource.Candidate): Boolean {
        val stream = ChartClipSource.resolve(clip) ?: return false
        val verifier = ExoPlayer.Builder(context).build()
        return try {
            verifier.volume = 0f
            verifier.playWhenReady = false
            val result = withTimeoutOrNull(12_000L) {
                suspendCancellableCoroutine<Boolean> { continuation ->
                    val listener = object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_READY && continuation.isActive) {
                                continuation.resume(verifier.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO) &&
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
        val item = player.currentMediaItem ?: return
        if (currentIsClip()) {
            mutableUi.value = state.copy(enabled = true, message = null)
            return
        }
        // The probe completed before we replace the playing source. Capture
        // the position now, not at the earlier network lookup.
        original = item
        restorePosition = player.currentPosition.coerceAtLeast(0L)
        val index = player.currentMediaItemIndex
        val playing = player.playWhenReady
        mutableUi.value = state.copy(enabled = true, checking = true, message = null)
        player.replaceMediaItem(index, item.buildUpon().setUri(clip.uri)
            .setMimeType(MimeTypes.APPLICATION_M3U8).build())
        player.seekTo(index, restorePosition)
        player.prepare()
        player.playWhenReady = playing
    }

    override fun onPlayerError(error: PlaybackException) {
        if (!currentIsClip()) return
        val previous = original
        original = null
        mutableUi.value = ChartClipUi(message = "Клип недоступен")
        if (previous == null) return
        val index = player.currentMediaItemIndex
        val position = maxOf(restorePosition, player.currentPosition.coerceAtLeast(0L))
        val playing = player.playWhenReady
        val token = generation
        scope.launch {
            if (generation != token || !currentIsClip()) return@launch
            player.replaceMediaItem(index, previous)
            player.seekTo(index, position)
            player.prepare()
            player.playWhenReady = playing
        }
    }
}
