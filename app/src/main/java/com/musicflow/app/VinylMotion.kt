package com.musicflow.app

/** Playback, buffering and foreground transitions share the same phase. */
internal class VinylMotion {
    private var previous = -1L
    private var elapsed = 0L

    fun frame(nanos: Long): Float {
        if (previous >= 0L) elapsed = (elapsed + (nanos - previous)) % TURN_NANOS
        previous = nanos
        return elapsed * 360f / TURN_NANOS
    }

    fun pause() { previous = -1L }

    private companion object {
        const val TURN_NANOS = 4_000_000_000L
    }
}
