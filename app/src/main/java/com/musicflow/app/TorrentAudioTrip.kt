package com.musicflow.app

internal data class TorrentTrip(val files: List<TorrentMediaFile>, val availableMs: Long, val unknown: Boolean)

internal fun torrentTrip(files: List<TorrentMediaFile>, times: List<Long>, saved: Set<Int>,
    start: Int, position: Long, speed: Float, minutes: Int?): TorrentTrip {
    val empty = TorrentTrip(emptyList(), 0, false)
    if (start !in files.indices || !speed.isFinite() || speed <= 0 ||
        files.any { it.kind != TorrentMediaKind.AUDIO }) return empty
    val target = minutes?.let { it * 60_000L * speed.toDouble() }
    var media = 0L
    var continuous = true
    var ready = 0L
    var unknown = false
    val requested = mutableListOf<TorrentMediaFile>()
    for (index in start..files.lastIndex) {
        if (target != null && media >= target) break
        val duration = times.getOrNull(index) ?: 0L
        val offset = if (index == start) position.coerceAtLeast(0L) else 0L
        if (duration > 0 && duration <= offset) continue
        val file = files[index]
        if (file.index !in saved) {
            requested.add(file)
            continuous = false
        }
        if (duration <= 0) {
            unknown = true
            continuous = false
            if (target != null) break
        } else {
            media += duration - offset
            if (continuous) ready = media
        }
    }
    return TorrentTrip(requested, (ready / speed.toDouble()).toLong(), unknown)
}
