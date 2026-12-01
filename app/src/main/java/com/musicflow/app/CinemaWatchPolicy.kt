package com.musicflow.app

/** Completion is based on the playback position, not opening a video. */
internal object CinemaWatchPolicy {
    fun isComplete(positionMs: Long, durationMs: Long, ended: Boolean): Boolean {
        if (durationMs <= 0L || positionMs <= 0L) return false
        return ended || positionMs >= durationMs - durationMs / 10L
    }

    fun update(keys: Set<String>, key: String, watched: Boolean): Set<String> =
        if (key.isBlank()) keys else if (watched) keys + key else keys - key

    fun countWatched(keys: Iterable<String>, watched: Set<String>): Int =
        keys.toSet().count { it in watched }
}
