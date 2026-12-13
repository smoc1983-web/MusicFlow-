package com.musicflow.app

import java.util.Locale

internal object CinemaTransport {
    fun target(position: Long, duration: Long, delta: Long): Long =
        (position + delta).coerceIn(0L, duration.coerceAtLeast(0L))

    fun time(milliseconds: Long): String {
        if (milliseconds < 0) return "—:—"
        val seconds = milliseconds / 1000
        val minutes = seconds / 60
        return if (minutes >= 60) String.format(Locale.ROOT, "%d:%02d:%02d",
            minutes / 60, minutes % 60, seconds % 60)
        else String.format(Locale.ROOT, "%02d:%02d", minutes, seconds % 60)
    }

    fun showQuality(local: Boolean, count: Int) = count > 0 && (!local || count > 1)
    fun canDownload(local: Boolean, supported: Boolean) = !local && supported
}
