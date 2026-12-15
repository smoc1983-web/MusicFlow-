package com.musicflow.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

// Chart credits are not provider search terms. Keep all artists and version markers
// when verifying a result, even if a shorter query was needed to retrieve it.
internal class ChartRecording(private val artist: String, title: String) {
    private val name = title.trim().replace(filmLabel, "")
    private val guest = guestLabel.find(name)
    private val base = name.removeSuffix(guest?.value.orEmpty()).trim()
    private val credits = (artist.split(separator) +
        guest?.groupValues?.get(1).orEmpty().split(separator))
        .map(::musicKey).filter(String::isNotEmpty).map { if (it == "мот") "mot" else it }.distinct()

    fun matches(track: Track): Boolean {
        if (credits.isEmpty() || "неизвестный исполнитель" in credits || musicKey(base).isEmpty()) return false
        val other = ChartRecording(track.artist, track.title)
        return credits == other.credits && musicKey(base) == musicKey(other.base)
    }

    fun queries(): List<String> {
        val lead = artist.split(separator, limit = 2).first().trim()
        return listOf("$artist $base", "$lead $base", base).map { it.trim() }
            .filter { it.isNotBlank() }.distinct()
    }

    companion object {
        private val filmLabel = Regex("""(?i)\s+\(из (?:кино)?фильма «[^»]+»\)$""")
        private val guestLabel = Regex("""(?i)\s+\((?:feat\.?|ft\.?|featuring|with)\s+([^()]+)\)$""")
        private val separator = Regex("""(?i)\s*,\s*|\s+(?:feat\.?|ft\.?|featuring|with|&)\s+""")
    }
}

internal data class ChartResult(val track: Track?, val incomplete: Boolean)

internal suspend fun lookupChartRecording(
    artist: String,
    title: String,
    sources: Map<String, suspend (String) -> List<Track>>,
    onFound: (Track) -> Unit = {}
): ChartResult = coroutineScope {
    val recording = ChartRecording(artist, title)
    val queries = recording.queries()
    val replies = sources.values.map { search ->
        async {
            try {
                withTimeoutOrNull(18_000L) {
                    var found = emptyList<Track>()
                    for (query in queries) {
                        // Normalize only after verification, so differently formatted
                        // credits still allow a second provider as a fallback.
                        found = search(query).filter(recording::matches)
                            .map { it.copy(artist = artist, title = title) }
                        if (found.isNotEmpty()) break
                    }
                    found.firstOrNull()?.let(onFound)
                    found
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
        }
    }.awaitAll()
    // A provider can return dozens of copies. Reserve the first slots in the
    // bounded stream list for independent audio sources before those copies.
    val batches = replies.filterNotNull()
    val matches = batches.mapNotNull { it.firstOrNull() } + batches.flatMap { it.drop(1) }
    ChartResult(combineMusicTracks(emptyList(), matches).firstOrNull(), replies.any { it == null })
}

// A slow or unreachable second provider must not delay the first playable result.
// Keep looking in the caller's scope so recovery can use late alternatives.
internal suspend fun startChartLookup(
    artist: String,
    title: String,
    sources: Map<String, suspend (String) -> List<Track>>,
    owner: CoroutineScope,
    remember: (List<Track>) -> Unit
): ChartResult {
    val first = CompletableDeferred<ChartResult>()
    val job = owner.launch {
        val result = lookupChartRecording(artist, title, sources) { match ->
            remember(listOf(match))
            first.complete(ChartResult(match, false))
        }
        result.track?.let { remember(listOf(it)) }
        first.complete(result)
    }
    job.invokeOnCompletion { first.complete(ChartResult(null, true)) }
    return first.await()
}

// A completed search with no matching audio should not be repeated in recovery.
internal class MissingChartRecording : java.io.FileNotFoundException("No matching chart recording")
