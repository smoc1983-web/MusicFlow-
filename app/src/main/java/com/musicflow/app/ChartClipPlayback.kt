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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class ChartClipUi(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val checking: Boolean = false,
    val message: String? = null,
    val canSearch: Boolean = false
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
        // On TV a playable song must not compete with a second HLS player.
        // Discover a video only when explicitly requested or after audio failed.
        if (context.isMusicFlowTv && discoverOverride == null) {
            mutableUi.value = ChartClipUi(canSearch = true)
            return
        }
        val token = generation
        // Verify a candidate without touching the ongoing audio. The temporary
        // verifier is always paused and muted and never owns a MediaSession.
        lookup = scope.launch {
            val found = if (discoverOverride == null) {
                ChartClipSource.discover(artist, title, accept = ::probeSafely)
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
        probeOverride?.invoke(clip) ?: ChartClipVerifier.ready(context, clip, player.duration)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        false
    }

    private fun select(enabled: Boolean) {
        val state = mutableUi.value
        if (!enabled) {
            mutableUi.value = state.copy(enabled = false)
            return
        }
        if (state.checking) return
        if (state.canSearch && !state.available) {
            val (artist,title) = chartIdentity() ?: return
            val token = generation
            mutableUi.value = state.copy(checking = true,message = null)
            lookup = scope.launch {
                val clip = ChartClipSource.tvClip(context,artist,title,player.duration)
                if (token != generation || currentIsClip()) return@launch
                if (clip == null) {
                    mutableUi.value = state.copy(message = "Клип недоступен")
                    return@launch
                }
                candidate = clip
                mutableUi.value = ChartClipUi(available = true)
                switchToClip(clip, verifiedNow = true)
            }
            return
        }
        if (!state.available) return
        val clip = candidate ?: return
        if (currentIsClip()) {
            mutableUi.value = state.copy(enabled = true, message = null)
            return
        }
        switchToClip(clip, verifiedNow = false)
    }

    private fun switchToClip(clip: ChartClipSource.Candidate, verifiedNow: Boolean) {
        val state = mutableUi.value
        val token = generation
        mutableUi.value = state.copy(checking = true, message = null)
        switching = scope.launch {
            // A previously available clip may have expired. Keep the primary
            // audio playing until a fresh, paused/muted verification succeeds.
            val verified = verifiedNow || probeSafely(clip)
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
