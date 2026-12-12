package com.musicflow.app
import org.junit.Assert.*
import org.junit.Test
class LocalMediaPolicyTest {
    @Test fun sameAlbumNameFromDifferentArtistsStaysSeparate() {
        val first = LocalMediaEntry("1", "content://media/1", "One", LocalMediaKind.AUDIO,
            artist = "Queen", album = "Greatest Hits")
        val second = first.copy(key = "2", artist = "ABBA")
        assertNotEquals(LocalMediaPolicy.group(first, LocalMediaFilter.ALBUMS),
            LocalMediaPolicy.group(second, LocalMediaFilter.ALBUMS))
    }

    @Test fun typesAreSeparated() {
        assertEquals(LocalMediaKind.AUDIO,LocalMediaPolicy.kind("Song.FLAC","application/octet-stream"))
        assertEquals(LocalMediaKind.VIDEO,LocalMediaPolicy.kind("movie.mkv","application/x-matroska"))
        assertNull(LocalMediaPolicy.kind("book.pdf","application/pdf"))
        assertNull(LocalMediaPolicy.kind("movie.mp4","audio/mpeg"))
    }
    @Test fun nestedDownloadFoldersAreRecognized() {
        assertTrue(LocalMediaPolicy.downloaded("Download/Музыка/Album/CD1/"))
        assertTrue(LocalMediaPolicy.downloaded("Download/Кино/Series/Season 1"))
        assertFalse(LocalMediaPolicy.downloaded("Download/Музыка-old"))
    }
    @Test fun duplicatesRetainMetadataAndDownloadFlag() {
        val a=LocalMediaEntry("external:1","content://media/external/audio/media/1","a.mp3",LocalMediaKind.AUDIO,artist="A",album="B")
        val b=a.copy(uri="content://media/external/downloads/1",artist="",album="",folder="Download/Музыка/B",downloaded=true)
        val result=LocalMediaPolicy.merge(listOf(a,b)).single()
        assertTrue(result.downloaded)
        assertEquals("B",result.album)
        assertEquals("Download/Музыка/B",result.folder)
        assertEquals(a.uri,result.track().stream)
        assertEquals("local:"+a.uri,result.track().id)
        assertTrue(LocalMediaPolicy.visible(listOf(result),LocalMediaKind.VIDEO,LocalMediaFilter.ALL,"").isEmpty())
        assertEquals(listOf(result),LocalMediaPolicy.visible(listOf(result),LocalMediaKind.AUDIO,LocalMediaFilter.DOWNLOADS,"B"))
    }
}
