package com.musicflow.app

/** One automatic focus request per page visit. Input always wins over a late result. */
internal class TvRowFocus(private val saved: String?) {
    private var allowed = true
    var moved = false
        private set
    fun interacted() { allowed = false; moved = true }
    fun initial(ids: List<String>): Int? {
        if (!allowed || ids.isEmpty()) return null
        allowed = false
        val index = ids.indexOfFirst { it == saved }
        return if (index >= 0) index else ids.indexOfFirst { it.isNotBlank() }.takeIf { it >= 0 }
    }
}

internal class MusicSeekSteps {
    private var last: Long? = null
    private var timestamp = 0L
    fun clear() { last = null }

    fun step(current: Long, duration: Long, direction: Int, now: Long): Long? {
        val anchor = last?.takeIf { now - timestamp in 0..500L } ?: current
        timestamp = now
        last = tvSeek(anchor, duration, direction)
        return last
    }
}

internal fun albumPublicPage(id: String): String? {
    val number = id.substringAfter(':', "")
    if (!number.matches(Regex("[1-9][0-9]{0,17}"))) return null
    return when (id.substringBefore(':')) {
        "itunes" -> "https://music.apple.com/album/$number"
        "deezer" -> "https://www.deezer.com/album/$number"
        else -> null
    }
}
