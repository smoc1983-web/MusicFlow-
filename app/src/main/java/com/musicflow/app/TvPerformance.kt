package com.musicflow.app

internal enum class TvPerformance(val title: String) {
    AUTO("Автоматический"), LITE("Lite"), STANDARD("Стандартный");

    fun lite(lowRam: Boolean, ramMiB: Long, heapMiB: Int): Boolean = when (this) {
        AUTO -> lowRam || ramMiB in 1L..2048L || heapMiB in 1..128
        LITE -> true
        STANDARD -> false
    }

    companion object {
        const val KEY = "tv_performance_mode"
        fun read(value: String?) = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

internal class TvGuideIndex(rows: List<TvProgramme>) {
    // Match the existing equals(ignoreCase = true) semantics and keep XMLTV order.
    private val byChannel = rows.groupByTo(
        java.util.TreeMap<String,MutableList<TvProgramme>>(String.CASE_INSENSITIVE_ORDER)
    ) { it.channelId }
    val empty get() = byChannel.isEmpty()
    fun current(id: String, now: Long) = byChannel[id]?.firstOrNull { it.isNow(now) }
    fun next(id: String, now: Long) = byChannel[id].orEmpty().asSequence()
        .filter { it.endMillis > now && it.startMillis < now + 8 * 3_600_000L }
        .take(3).toList()
}

internal fun <T> tvHistory(rows: List<T>, keys: List<String>, key: (T) -> String): List<T> {
    if (keys.isEmpty()) return emptyList()
    val missing = keys.toMutableSet()
    val found = mutableMapOf<String,T>()
    for (row in rows) {
        val id = key(row)
        if (missing.remove(id)) found[id] = row
        if (missing.isEmpty()) break
    }
    return keys.mapNotNull { found[it] }
}

internal fun <T> tvRelated(rows: List<T>, preferred: (T) -> Boolean, allowed: (T) -> Boolean,
    id: (T) -> String): List<T> =
    (rows.asSequence().filter(preferred) + rows.asSequence())
        .filter(allowed).distinctBy(id).take(12).toList()
