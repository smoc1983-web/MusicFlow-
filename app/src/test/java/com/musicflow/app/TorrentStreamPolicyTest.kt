package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TorrentStreamPolicyTest {
    @Test fun seekUsesAbsoluteTorrentOffsetAndDoesNotCrossUnverifiedPiece() {
        assertEquals(2, TorrentStreamPolicy.piece(10000L, 20000L, 12000))
        assertEquals(6000, TorrentStreamPolicy.bytesInPiece(10000L, 20000L, 12000))
        assertEquals(3, TorrentStreamPolicy.piece(10000L, 26000L, 12000))
    }

    @Test fun searchDistinguishesTorrentMediaAndRetainsVersions() {
        val files = listOf(
            TorrentMediaFile(0,"film/voice-a.mkv",100,0,TorrentMediaKind.VIDEO),
            TorrentMediaFile(1,"film/voice-b.mkv",100,100,TorrentMediaKind.VIDEO),
            TorrentMediaFile(2,"album/song.flac",100,200,TorrentMediaKind.AUDIO)
        )
        assertEquals(listOf(0,1), TorrentStreamPolicy.filter(files,"voice",TorrentMediaKind.VIDEO).map { it.index })
        assertEquals("TORRENT", TorrentStreamPolicy.filter(files,"song",TorrentMediaKind.AUDIO).single().badge)
        assertEquals(TorrentMediaKind.AUDIO, TorrentStreamPolicy.kind("SONG.MP3"))
        assertNull(TorrentStreamPolicy.kind("application.apk"))
    }

    @Test fun explicitTorrentSelectionStartsAtBeginningButOrdinaryCinemaResumes() {
        assertEquals(0L, TorrentStreamPolicy.initialPosition(true, 90000L))
        assertEquals(0L, TorrentStreamPolicy.initialPosition(true, 12000L))
        assertEquals(12000L, TorrentStreamPolicy.initialPosition(false, 12000L))
    }

    @Test fun dangerousPathsRejected() {
        listOf("../escape.mp4", "/absolute.mp4", "folder/../../escape", "C:/file.mp4",
            "folder\\file.mp4", "folder//file.mp4", "folder/./file.mp4").forEach {
            assertFalse(it, TorrentStreamPolicy.safePath(it))
        }
        assertTrue(TorrentStreamPolicy.safePath("Album/01 Song.flac"))
    }
}
