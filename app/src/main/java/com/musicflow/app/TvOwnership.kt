package com.musicflow.app

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.Player

internal val Context.isMusicFlowTv get() = packageName == TvUpdateChannel.PACKAGE
internal val LocalTvStopAudio = staticCompositionLocalOf<() -> Unit> { {} }

/** The two service sessions and the foreground video run on the main looper.
 * Stop the actual player synchronously, including during buffering. */
internal object TvOwnership {
    private val videos = linkedSetOf<Player>()
    private val owner = TvOwner<Player> { previous ->
        previous.pause()
        previous.stop()
        if (previous !in videos) previous.clearMediaItems()
    }
    fun video(player: Player) {
        videos.add(player)
        owner.take(player)
    }
    fun audio(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) return
                if (videos.isNotEmpty()) player.pause() else owner.take(player)
            }
        })
    }
    fun release(player: Player) {
        owner.release(player)
        if (videos.remove(player)) videos.lastOrNull()?.let { owner.take(it) }
    }
}
