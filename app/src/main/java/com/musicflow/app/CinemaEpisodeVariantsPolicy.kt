package com.musicflow.app

/** A displayed episode retains each distinct upload; unknown numbers never merge. */
internal data class CinemaEpisodeVariants(
    val season: Int,
    val number: Int?,
    val variants: List<CinemaTitle>
) {
    val key: String get() = if (number != null) "episode:$season:$number"
        else "unknown:$season:" + variants.first().key
    fun watched(keys: Set<String>): Boolean = variants.any { it.key in keys }
}

internal object CinemaEpisodeVariantsPolicy {
    fun group(items: List<CinemaTitle>, season: Int): List<CinemaEpisodeVariants> =
        items.map(CinemaSeriesSearch::enrich)
            .filter { (it.seasonNumber ?: season) == season }
            .distinctBy { it.key }
            .groupBy { item -> item.episodeNumber?.let { "episode:$it" } ?: "unknown:" + item.key }
            .values.map { variants ->
                CinemaEpisodeVariants(season, variants.first().episodeNumber, variants)
            }.sortedWith(compareBy<CinemaEpisodeVariants> { it.number ?: Int.MAX_VALUE }
                .thenBy { it.key })

    fun rows(items: List<CinemaTitle>, season: Int, missing: List<Int>): List<CinemaEpisodeVariants> {
        val found = group(items, season)
        val known = found.mapNotNull { it.number }.toSet()
        return (found + missing.distinct().filterNot { it in known }
            .map { CinemaEpisodeVariants(season, it, emptyList()) })
            .sortedWith(compareBy<CinemaEpisodeVariants> { it.number ?: Int.MAX_VALUE }
                .thenBy { it.key })
    }

    fun countWatched(groups: List<CinemaEpisodeVariants>, keys: Set<String>): Int =
        groups.count { it.number != null && it.watched(keys) }

    fun playerSubtitle(item: CinemaTitle): String? =
        if (item.kind == CinemaKind.SERIES || item.episodeNumber != null) {
            val rich = CinemaSeriesSearch.enrich(item)
            listOfNotNull(rich.seasonNumber?.let { "$it сезон" },
                rich.episodeNumber?.let { "$it серия" }).joinToString(" • ").ifBlank { null }
        } else null
}
