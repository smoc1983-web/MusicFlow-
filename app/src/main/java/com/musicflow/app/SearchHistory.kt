package com.musicflow.app

internal enum class SearchSection(val label: String) {
    MUSIC("Музыка"), RADIO("Радио"), CINEMA("Кино"), TV("ТВ"), TORRENTS("Торренты"),
    LOCAL_MUSIC("Моя музыка"), LOCAL_VIDEO("Мои фильмы")
}

internal object SearchHistory {
    private val spaces = Regex("[\\s\\p{Z}]+")
    private val link = Regex("://|magnet:", RegexOption.IGNORE_CASE)

    fun record(previous: List<String>, input: String): List<String> {
        val query = input.trim()
        if (query.isEmpty() || query.length > 512 || link.containsMatchIn(query)) return previous
        val key = spaces.replace(query, " ")
        return listOf(query) + previous.filterNot {
            spaces.replace(it, " ").equals(key, ignoreCase = true)
        }.take(19)
    }
}
