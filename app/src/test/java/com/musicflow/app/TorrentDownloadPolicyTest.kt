package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class TorrentDownloadPolicyTest {
    private fun file(path: String, kind: TorrentMediaKind = TorrentMediaKind.VIDEO) =
        TorrentMediaFile(0,path,1024,0,kind)
    @Test fun singleFilesGoDirectlyIntoCategory() {
        assertEquals("Download/Кино/", TorrentDownloadPolicy.relativeDirectory("film.mkv", false, file("film.mkv")))
        assertEquals("Download/Музыка/", TorrentDownloadPolicy.relativeDirectory("song.mp3", false, file("song.mp3", TorrentMediaKind.AUDIO)))
    }
    @Test fun albumAndSeasonFoldersPreserved() {
        assertEquals("Download/Музыка/Album/CD 2/", TorrentDownloadPolicy.relativeDirectory("Album", true, file("Album/CD 2/track.flac", TorrentMediaKind.AUDIO)))
        assertEquals("Download/Кино/Series/Season 1/", TorrentDownloadPolicy.relativeDirectory("Series", true, file("Series/Season 1/Episode.mkv")))
    }
    @Test(expected = IllegalArgumentException::class)
    fun traversalRejected() {
        TorrentDownloadPolicy.relativeDirectory("Album", true, file("Album/../track.mp3"))
    }
    @Test(expected = IllegalArgumentException::class)
    fun mismatchedRootRejected() {
        TorrentDownloadPolicy.relativeDirectory("Album", true, file("Other/track.mp3"))
    }
    @Test fun copyVerifiedPreservesAllBytesEvenOnShortReads() {
        val data = ByteArray(10003) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()
        var last = 0L
        TorrentDownloadPolicy.copyVerified(data.size.toLong(), output, { pos, buf, size ->
            val count = minOf(size, 37)
            data.copyInto(buf, 0, pos.toInt(), pos.toInt() + count)
            count
        }, { last = it })
        assertArrayEquals(data, output.toByteArray())
        assertEquals(data.size.toLong(), last)
    }
    @Test(expected = IOException::class)
    fun prematureEndRejected() {
        TorrentDownloadPolicy.copyVerified(100, ByteArrayOutputStream(), { _, _, _ -> -1 }, {})
    }
}
