package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TorrentAudioTripTest {
    private val minute = 60_000L
    private val tracks = List(7) { i -> TorrentMediaFile(i * 2, "Music/$i.mp3", 400, i * 400L, TorrentMediaKind.AUDIO) }
    private val times = List(7) { 30 * minute }
    @Test fun startFromCurrentSecondAndSkipSavedFilesWithoutSkippingTheirTime() {
        val plan = torrentTrip(tracks, times, setOf(2, 6), 1, 10 * minute, 1.5f, 60)
        assertEquals(listOf(tracks[2], tracks[4]), plan.files)
        assertEquals(20 * minute * 2 / 3, plan.availableMs)
        assertFalse(plan.unknown)
    }
    @Test fun earlierGapStopsOfflineEstimateAndUnknownTrackStopsTimedPlan() {
        val durations = times.toMutableList().apply { set(2, 0) }
        val plan = torrentTrip(tracks, durations, setOf(2, 8), 0, 0, 1f, 120)
        assertEquals(listOf(tracks[0], tracks[2]), plan.files)
        assertEquals(0L, plan.availableMs)
        assertTrue(plan.unknown)
        assertEquals(tracks.drop(3), torrentTrip(tracks, durations, setOf(4), 2, 0, 1f, null).files)
    }
    @Test fun unknownOrIneligibleEntriesNeverQueueVideoOrTheWrongItem() {
        val mixed = listOf(tracks[0].copy(kind = TorrentMediaKind.VIDEO))
        assertTrue(torrentTrip(mixed, times, emptySet(), 0, 0, 1f, null).files.isEmpty())
        assertTrue(torrentTrip(tracks, times, emptySet(), -1, 0, 1f, null).files.isEmpty())
        assertTrue(torrentTrip(tracks, times, emptySet(), 6, 30 * minute, 1f, null).files.isEmpty())
    }
}
