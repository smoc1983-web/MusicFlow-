package com.musicflow.app

import kotlinx.coroutines.*

private val separators = Regex("[^\\p{L}\\p{N}]+")
private fun words(value: String) = value.lowercase().replace('ё','е').replace(separators," ").trim()

internal fun mobileTitleMatches(term: String, source: String, films: List<CinemaTitle>): List<CinemaTitle> {
    val query = words(term)
    if (query.isEmpty()) return emptyList()
    return films.asSequence()
        .filter { it.sourceId == source && (" " + words(it.title)).contains(" $query") }
        .filterNot { CinemaPromotion.marked(it.title) }
        .distinctBy { it.key }.take(80).toList()
}

/** One screen only. Keep the extra listings out of the home page and disk cache. */
internal class MobileCinemaSearch(private val directory: TvCinemaDirectory) {
    private val extra = linkedMapOf<Pair<String,String>,List<CinemaTitle>>()

    suspend fun search(term: String, source: String, snapshot: suspend () -> TvCinemaSnapshot): List<CinemaTitle> {
        val query = term.trim().take(90)
        if (query.length < 2 || words(query).isEmpty()) return emptyList()
        return directory.search(query,source) {
            val home = snapshot()
            val cached = home.pages.values.flatMap { it.films } +
                home.shelves.flatMap { extra[source to it.url].orEmpty() }
            mobileTitleMatches(query,source,cached + directory.previous(query,source)).ifEmpty {
                val missing = home.shelves.asSequence()
                    .filter { it.section == "Главная" || it.section == "По жанрам" }
                    .filterNot { it.url in home.pages }
                    .distinctBy { it.url }.take(8)
                    .filterNot { (source to it.url) in extra }.toList()
                scan(query,source,missing)
            }
        }
    }

    private suspend fun scan(query: String, source: String, missing: List<CinemaRutubeShelf>): List<CinemaTitle> {
        var failure: Exception? = null
        for (pair in missing.chunked(2)) {
            currentCoroutineContext().ensureActive()
            val batch = coroutineScope { pair.map { async { read(it,source) } }.awaitAll() }
            currentCoroutineContext().ensureActive()
            val films = mutableListOf<CinemaTitle>()
            for ((index,result) in batch.withIndex()) {
                result.onSuccess { rows ->
                    if (rows.isNotEmpty()) {
                        extra[source to pair[index].url] = rows
                        if (extra.size > 8) extra.remove(extra.keys.first())
                        films.addAll(rows)
                    }
                }
            }
            val hits = mobileTitleMatches(query,source,films)
            if (hits.isNotEmpty()) return hits
            for (result in batch) {
                val error = result.exceptionOrNull() as? Exception ?: continue
                if (error is CinemaHttpStatus && error.status in listOf(401,403,429)) throw error
                failure = error
            }
            if (batch.all { it.isFailure }) break
        }
        failure?.let { throw it }
        return emptyList()
    }

    private suspend fun read(shelf: CinemaRutubeShelf, source: String): Result<List<CinemaTitle>> =
        try { Result.success(directory.page(shelf,source).films) }
        catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { Result.failure(error) }
}
