package com.musicflow.app

import android.content.Context
import androidx.media3.common.Player

/** Shared preference for both audio services. Switching it does not seek the active item. */
internal object TrackResumeSettings {
    private const val PREFS = "musicflow_player_state_v1"
    private const val ENABLED = "resume_tracks"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(context: Context): Boolean = prefs(context).getBoolean(ENABLED,true)
    fun setEnabled(context: Context, enabled: Boolean) { prefs(context).edit().putBoolean(ENABLED,enabled).apply() }

    fun knownLength(context: Context, id: String): Long =
        prefs(context).getLong("length_" + id.take(160), 0L).coerceAtLeast(0L)

    fun position(context: Context, id: String, durationMs: Long = 0L): Long {
        val p = prefs(context)
        val key = id.take(160)
        return ResumePositionPolicy.resumePosition(id,p.getLong("resume_"+key,0L),
            durationMs.takeIf { it > 0L } ?: p.getLong("length_"+key,0L),
            p.getBoolean("seekable_"+key,false),enabled(context))
    }

    private fun eligible(id: String) = id.isNotBlank() && !id.startsWith("radio:") &&
        !id.startsWith("ruvideo:") && !id.startsWith("vk:")

    fun record(context: Context, player: Player) {
        val id = player.currentMediaItem?.mediaId ?: return
        if (!eligible(id) || player.playerError != null ||
            player.playbackState !in setOf(Player.STATE_READY,Player.STATE_ENDED)) return
        val key = id.take(160)
        val duration = player.duration.coerceAtLeast(0L)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val editor = prefs(context).edit().putBoolean("seekable_"+key,player.isCurrentMediaItemSeekable)
        if (duration > 0L) editor.putLong("length_"+key,duration)
        if (duration > 0L || player.isCurrentMediaItemSeekable || player.playbackState == Player.STATE_ENDED)
            editor.putLong("resume_"+key,if (player.playbackState == Player.STATE_ENDED ||
                duration > 0L && pos >= duration-4_000L) 0L else pos)
        editor.apply()
    }

    fun departure(context: Context, old: Player.PositionInfo, next: Player.PositionInfo, reason: Int) {
        val id = old.mediaItem?.mediaId ?: return
        if (!eligible(id) || id == next.mediaItem?.mediaId) return
        val key = id.take(160)
        val p = prefs(context)
        val duration = p.getLong("length_"+key,0L)
        if (duration <= 0L && !p.getBoolean("seekable_"+key,false)) return
        val pos = old.positionMs.coerceAtLeast(0L)
        p.edit().putLong("resume_"+key,if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION ||
            duration > 0L && pos >= duration-4_000L) 0L else pos).apply()
    }

    fun select(context: Context, player: Player, index: Int) {
        if (index !in 0 until player.mediaItemCount) return
        val item = player.getMediaItemAt(index)
        // Radio and TV preserve their original default-position semantics.
        if (!eligible(item.mediaId)) { player.seekToDefaultPosition(index); return }
        if (player.currentMediaItem?.mediaId == item.mediaId && enabled(context)) {
            // Re-select the currently playing track without jumping back to a stale tick.
            return
        }
        player.seekTo(index,position(context,item.mediaId))
    }
}
