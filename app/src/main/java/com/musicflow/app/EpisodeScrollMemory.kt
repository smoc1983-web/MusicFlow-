package com.musicflow.app

internal data class ScrollAnchor(val index: Int, val offset: Int)

/** One playback selection owns these bookmarks. Rows can arrive in batches or change order. */
internal class EpisodeScrollMemory {
    private data class Bookmark(val key: String, val offset: Int)
    private val saved = mutableMapOf<String, Bookmark>()

    fun save(section: String, key: String, offset: Int) {
        saved[section] = Bookmark(key, offset)
    }

    fun forget(section: String) { saved.remove(section) }

    fun resolve(section: String, keys: List<String>, playing: String?): ScrollAnchor? {
        val bookmark = saved[section]
        val target = bookmark?.key ?: playing ?: return null
        val index = keys.indexOf(target)
        return if (index < 0) null else ScrollAnchor(index, bookmark?.offset ?: 0)
    }
}
