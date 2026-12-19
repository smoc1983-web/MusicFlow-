package com.musicflow.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private fun Track.isAlbumAudio() = stream.isNotBlank() &&
    !stream.startsWith("chart:") && !stream.startsWith("rutubechart:")

internal suspend fun resolvePlayableAlbumTrack(
    artist: String,
    title: String,
    knownTracks: List<Track>,
    durationSec: Long = 0,
    owner: CoroutineScope? = null,
    lookup: TvSongLookup? = null
): Track? {
    val known = knownTracks.filter {
        it.isAlbumAudio() && recordingMatches(it, artist, title, durationSec)
    }
    if (known.isNotEmpty()) return combineMusicTracks(emptyList(), known).first()
    if (lookup != null) return lookup.first(ChartPlaylistQueue.Lookup(artist,title,durationSec))
    if (owner == null) {
        return combineMusicTracks(emptyList(), findRecording(artist, title, durationSec)).firstOrNull()
    }
    // The caller owns the remaining requests. Starting playback need not await
    // the slower catalog. Late results are available to service recovery.
    val first = CompletableDeferred<Track?>()
    val job = owner.launch {
        findRecording(artist, title, durationSec) { matches ->
            AlbumAlternatives.remember(matches)
            first.complete(combineMusicTracks(emptyList(), matches).first())
        }
    }
    job.invokeOnCompletion { first.complete(null) }
    return first.await()
}

internal object AlbumAlternatives {
    private data class Batch(val created: Long, val tracks: List<Track>)
    @Volatile private var last: Batch? = null

    fun remember(tracks: List<Track>) {
        last = Batch(System.nanoTime(), tracks)
    }

    fun matching(artist: String, title: String, duration: Long): List<Track> {
        val batch = last ?: return emptyList()
        if (System.nanoTime() - batch.created > TimeUnit.SECONDS.toNanos(60)) return emptyList()
        return batch.tracks.filter { it.isAlbumAudio() && recordingMatches(it, artist, title, duration) }
    }
}

internal fun albumQueue(
    album: AlbumListing, selectedIndex: Int, selected: Track, available: List<Track>
): HomePlaylistQueue {
    val tracks = album.tracks.mapIndexed { index, song ->
        val artist = song.artist.ifBlank { album.artist }
        val seconds = song.durationMs / 1000
        val known = if (index == selectedIndex) selected else available.firstOrNull {
            it.isAlbumAudio() && recordingMatches(it, artist, song.title, seconds)
        }
        // Reuse the deferred lookup used by chart playback. No metadata previews.
        val track = known ?: Track(
            id = "chart:album:${album.releaseId}:$index",
            title = song.title, artist = artist, artwork = album.artwork,
            stream = ChartPlaylistQueue.uri(TopSong(song.title, artist, 0), seconds),
            durationSec = seconds
        )
        track.copy(collectionTitle = album.title, artwork = album.artwork ?: track.artwork)
    }
    return HomePlaylistQueue(tracks, selectedIndex)
}
