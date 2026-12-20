package com.musicflow.app

internal enum class ChartClipPolicy(val automatic: Boolean, val canRequest: Boolean) {
    MANUAL(false, true),
    AUTO(true, true),
    AUDIO(false, false);

    companion object {
        fun read(saved: String?, tv: Boolean): ChartClipPolicy =
            if (tv) AUTO else entries.firstOrNull { it.name == saved } ?: MANUAL
    }
}

/** Media3 reports the end of the buffered interval, not its length. */
internal fun musicBufferFraction(
    buffer: Long, duration: Long, played: Long, local: Boolean, live: Boolean
): Float {
    if (local || live || duration <= 0L || buffer <= played.coerceAtLeast(0L)) return 0f
    return buffer.coerceAtMost(duration).toFloat() / duration
}
