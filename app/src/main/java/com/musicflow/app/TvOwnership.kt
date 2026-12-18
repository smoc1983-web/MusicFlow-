package com.musicflow.app

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.Player

internal val Context.isMusicFlowTv get() = packageName == TvUpdateChannel.PACKAGE
internal val LocalTvStopAudio = staticCompositionLocalOf<() -> Unit> { {} }

/** The two service sessions and the foreground video run on the main looper.
 * Stop the actual player synchronously, including during buffering. */
internal object TvOwnership {
    private val owner = TvOwner<Player> { previous ->
        previous.pause()
        previous.stop()
        previous.clearMediaItems()
    }
    private var video: Player? = null
    fun video(player: Player) {
        video = player
        owner.take(player)
    }
    fun audio(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady) return
                if (video != null) player.pause() else owner.take(player)
            }
        })
    }
    fun release(player: Player) {
        if (video === player) video = null
        owner.release(player)
    }
}
