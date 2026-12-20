package com.musicflow.app

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlinx.coroutines.*
import java.io.IOException

/** An exhausted exact search isn't a failed HTTP read. Retrying the same
 * pseudo-URI would repeat both searches before recovery can try the clip. */
internal class TvNoAudio : IOException("No matching TV audio")

@OptIn(UnstableApi::class)
internal class TvMusicLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val cause = loadErrorInfo.exception
        if (generateSequence<Throwable>(cause) { it.cause }.take(8)
                .any { it is TvNoAudio || it is ProviderHttpException }) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

/** Only resolve the adjacent recording, never preload video or request audio focus. */
internal class TvMusicQueue(private val scope: CoroutineScope, private val songs: TvSongLookup) : Player.Listener {
    private var warmup: Job? = null
    private var startMs: Long? = null

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        warmup?.cancel()
        startMs = if (mediaItem != null && isSupportedMusicId(mediaItem.mediaId))
            SystemClock.elapsedRealtime() else null
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (!events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) &&
            !events.contains(Player.EVENT_IS_PLAYING_CHANGED) &&
            !events.contains(Player.EVENT_TIMELINE_CHANGED)) return
        warmup?.cancel()
        if (!player.isPlaying) return
        startMs?.let {
            AppDiagnostics.info("TV Music","transition to playing ms=" + (SystemClock.elapsedRealtime() - it))
            startMs = null
        }
        val index = player.nextMediaItemIndex
        if (index == C.INDEX_UNSET) return
        val uri = player.getMediaItemAt(index).localConfiguration?.uri ?: return
        if (uri.scheme != "chart") return
        val request = ChartPlaylistQueue.parse(uri.toString()) ?: return
        warmup = scope.launch {
            delay(1_500)
            if (player.isPlaying && player.nextMediaItemIndex == index) songs.first(request)
        }
    }
}
