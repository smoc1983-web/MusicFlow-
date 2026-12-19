package com.musicflow.app

import kotlinx.coroutines.*
import java.io.IOException

/** One bounded, service-owned search per recording. A Media3 loader and the
 * next-item warmup can independently stop waiting without cancelling each other. */
internal class TvSongLookup(
    private val scope: CoroutineScope,
    private val waitMs: Long = 7_500L,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val search: suspend (ChartPlaylistQueue.Lookup, (List<Track>) -> Unit) -> Unit
) {
    private class Entry(val started: Long) {
        val first = CompletableDeferred<Track?>()
        lateinit var job: Job
        var waiting = 0
        @Volatile var completedSearch = false
        @Volatile var rows = emptyList<Track>()
    }
    private val entries = LinkedHashMap<ChartPlaylistQueue.Lookup,Entry>()

    @Synchronized
    private fun acquire(key: ChartPlaylistQueue.Lookup): Entry {
        val now = clock()
        entries.entries.removeAll { (_, entry) ->
            val lifetime = if (entry.rows.isEmpty()) 30_000L else 240_000L
            entry.job.isCompleted && now - entry.started >= lifetime
        }
        entries[key]?.let { it.waiting++; return it }
        if (entries.size >= 12) {
            entries.entries.firstOrNull { it.value.waiting == 0 }?.let {
                entries.remove(it.key)?.job?.cancel()
            }
        }
        val entry = Entry(now)
        entry.waiting++
        entry.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                withTimeoutOrNull(waitMs) {
                    search(key) { results ->
                        ensureActive()
                        val matches = results.filter {
                            (it.id.startsWith("zaycev:") || it.id.startsWith("mailru:")) &&
                                recordingMatches(it,key.artist,key.title,key.durationSec)
                        }
                        if (matches.isNotEmpty()) {
                            entry.rows = (entry.rows + matches).distinctBy { it.stream }
                            entry.first.complete(combineMusicTracks(emptyList(),entry.rows).first())
                        }
                    }
                    entry.completedSearch = true
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: IOException) { /* A missing recording can still have a verified clip. */ }
        }
        entry.job.invokeOnCompletion { entry.first.complete(null) }
        entries[key] = entry
        return entry
    }

    suspend fun first(key: ChartPlaylistQueue.Lookup): Track? {
        val entry = acquire(key)
        try {
            entry.job.start()
            return withTimeoutOrNull(waitMs) { entry.first.await() }
        } finally {
            synchronized(this) {
                entry.waiting--
                if (entry.waiting == 0 && !entry.completedSearch && entry.rows.isEmpty() && entries[key] === entry) {
                    entries.remove(key)
                    entry.job.cancel()
                }
            }
        }
    }

    suspend fun afterPrimary(key: ChartPlaylistQueue.Lookup): List<Track> {
        val primary = synchronized(this) { entries[key]?.rows?.firstOrNull() } ?: return emptyList()
        return remaining(key,setOf(primary.stream))
    }

    /** Do not start a second search for an exhausted deferred queue entry. */
    suspend fun remaining(key: ChartPlaylistQueue.Lookup, attempted: Set<String>): List<Track> {
        val entry = synchronized(this) { entries[key] } ?: return emptyList()
        if (entry.rows.none { it.stream !in attempted }) {
            withTimeoutOrNull(1_500L) { entry.job.join() }
        }
        return entry.rows.filter { it.stream !in attempted }
    }
}
