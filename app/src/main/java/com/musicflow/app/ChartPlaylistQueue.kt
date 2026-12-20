package com.musicflow.app

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Chart entries are metadata, never trusted audio URLs. Defer resolving each
 * next/previous entry until Media3 requests its bytes, so opening a top-100
 * chart does not fire one hundred searches on the UI thread.
 */
internal object ChartPlaylistQueue {
    internal data class Lookup(val artist: String, val title: String, val durationSec: Long = 0)

    private fun key(song: TopSong): String = musicKey(song.artist) + "|" + musicKey(song.title)

    internal fun uri(song: TopSong, durationSec: Long = 0): String {
        val artist = URLEncoder.encode(song.artist.take(200), StandardCharsets.UTF_8.name())
        val title = URLEncoder.encode(song.title.take(240), StandardCharsets.UTF_8.name())
        val duration = if (durationSec > 0) "&duration=$durationSec" else ""
        return "chart://track?artist=$artist&title=$title$duration"
    }

    internal fun parse(raw: String): Lookup? = runCatching {
        val parsed = URI(raw)
        if (parsed.scheme != "chart" || parsed.host != "track" ||
            parsed.path.orEmpty().isNotEmpty() || parsed.fragment != null ||
            parsed.userInfo != null || parsed.port != -1) return@runCatching null
        val pairs = parsed.rawQuery.orEmpty().split('&')
        if (pairs.size !in 2..3 || pairs.any { '=' !in it }) return@runCatching null
        val parts = pairs.associate { it.substringBefore('=') to
                URLDecoder.decode(it.substringAfter('='), StandardCharsets.UTF_8.name()) }
        if (parts.size != pairs.size || parts.keys - "duration" != setOf("artist", "title")) return@runCatching null
        val seconds = parts["duration"]?.let {
            it.toLongOrNull()?.takeIf { value -> value > 0 } ?: return@runCatching null
        } ?: 0L
        val artist = parts["artist"].orEmpty().trim()
        val title = parts["title"].orEmpty().trim()
        if (artist.isBlank() || title.isBlank() || artist.length > 200 || title.length > 240 ||
            artist.any { it.code < 32 } || title.any { it.code < 32 }) return@runCatching null
        Lookup(artist, title, seconds)
    }.getOrNull()

    internal fun next(selected: TopSong, chartSection: List<TopSong>): TopSong? {
        val unique = chartSection.distinctBy(::key)
        val selectedKey = key(selected)
        val index = unique.indexOfFirst { key(it) == selectedKey }
        return if (index < 0) null else unique.getOrNull(index + 1)
    }

    internal fun build(
        selected: TopSong,
        chartSection: List<TopSong>,
        selectedPlayable: Track?
    ): HomePlaylistQueue? {
        if (selectedPlayable == null ||
            !recordingMatches(selectedPlayable, selected.artist, selected.title)) return null

        val unique = (if (chartSection.any { key(it) == key(selected) }) chartSection
            else listOf(selected) + chartSection)
            .distinctBy(::key)
        val selectedKey = key(selected)
        val selectedPosition = unique.indexOfFirst { key(it) == selectedKey }
        // Bound memory without dropping a selected song or its neighbors.
        val start = (selectedPosition - 50).coerceIn(0, (unique.size - 100).coerceAtLeast(0))
        val ordered = unique.drop(start).take(100)
        var index = -1
        val entries = ordered.mapIndexed { position, song ->
            if (key(song) == selectedKey) {
                index = position
                selectedPlayable.copy(
                    title = song.title,
                    artist = song.artist,
                    artwork = song.artwork ?: selectedPlayable.artwork,
                    collectionTitle = "ТОП песен"
                )
            } else {
                // The chart index is stable for this queue; title/artist are
                // persisted separately for accurate source lookup.
                Track(
                    id = "chart:" + song.artist.hashCode().toUInt().toString(16) +
                        ":" + song.title.hashCode().toUInt().toString(16),
                    title = song.title,
                    artist = song.artist,
                    artwork = song.artwork,
                    stream = uri(song),
                    durationSec = 0L,
                    collectionTitle = "ТОП песен"
                )
            }
        }
        return if (index in entries.indices) HomePlaylistQueue(entries, index) else null
    }
}
