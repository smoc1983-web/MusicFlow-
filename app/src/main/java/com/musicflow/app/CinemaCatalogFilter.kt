package com.musicflow.app

/** Once a shelf is selected, a query narrows that shelf, even while it loads. */
internal data class CinemaCatalogFilter(
    val section: String,
    val shelf: CinemaRutubeShelf?,
    val rutube: Boolean,
    val term: String
) {
    val globalSearch = rutube && shelf == null && term.length >= 2
    val needsGenre = rutube && section == "Жанры" && shelf == null && term.isBlank()

    fun results(
        all: List<CinemaTitle>, selected: List<CinemaTitle>, searched: List<CinemaTitle>,
        favorites: Set<String>
    ): List<CinemaTitle> {
        val rows = when {
            !rutube || shelf != null -> selected
            globalSearch -> return searched
            needsGenre -> return emptyList()
            section == "Избранное" -> all.filter { it.key in favorites }
            section == "Сериалы" -> all.filter { it.kind == CinemaKind.SERIES }
            section == "Фильмы" -> all.filter { it.kind == CinemaKind.MOVIE }
            else -> all
        }
        if (term.isBlank()) return rows
        return rows.filter { it.title.contains(term, ignoreCase = true) && !CinemaPromotion.marked(it.title) }
    }
}
