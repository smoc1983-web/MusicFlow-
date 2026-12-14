package com.musicflow.app

/** Candidates are from the existing show's reconciled season, never a global search. */
internal object CinemaEpisodeNavigation {
    data class Targets(val previous: CinemaTitle? = null, val next: CinemaTitle? = null)

    fun neighbors(current: CinemaTitle, rows: List<CinemaTitle>): Targets {
        val number = current.episodeNumber ?: rows.firstOrNull { it.key == current.key }?.episodeNumber
            ?: return Targets()
        fun target(n: Int): CinemaTitle? {
            if (n < 1) return null
            return rows.asSequence().filter {
                it.episodeNumber == n && it.key != current.key && sameShow(current, it) &&
                    (!it.streamUrl.isNullOrBlank() || !it.pageUrl.isNullOrBlank())
            }.minByOrNull { it.streamUrl.isNullOrBlank() }
        }
        return Targets(target(number - 1), target(number + 1))
    }

    private fun sameShow(a: CinemaTitle, b: CinemaTitle) =
        a.sourceId == b.sourceId &&
            (a.seasonNumber == null || b.seasonNumber == null || a.seasonNumber == b.seasonNumber) &&
            (a.tvShowId == null || b.tvShowId == null || a.tvShowId == b.tvShowId)

    /** Resolving a page can omit metadata or return a different episode. */
    fun verified(requested: CinemaTitle, resolved: CinemaTitle): CinemaTitle? {
        if (requested.key != resolved.key || !sameShow(requested, resolved)) return null
        if (requested.episodeNumber != null && resolved.episodeNumber != null &&
            requested.episodeNumber != resolved.episodeNumber) return null
        return resolved.copy(
            kind = requested.kind,
            seasonNumber = resolved.seasonNumber ?: requested.seasonNumber,
            episodeNumber = resolved.episodeNumber ?: requested.episodeNumber,
            tvShowId = resolved.tvShowId ?: requested.tvShowId
        )
    }
}
