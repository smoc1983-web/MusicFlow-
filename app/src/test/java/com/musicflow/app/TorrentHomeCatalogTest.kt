package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TorrentHomeCatalogTest {
    @Test fun mediaOnlyAndDuplicateFiltering() {
        val html = """
            <table>
            <tr><td>01</td><td><a href="/torrent/1/demo">Original movie WEB-DL 1080p</a></td><td>5.18 GB</td><td>7 12</td></tr>
            <tr><td>01</td><td><a href="/torrent/2/demo">Original album FLAC</a></td><td>562 MB</td><td>2 3</td></tr>
            <tr><td>01</td><td><a href="/torrent/3/demo">PC RePack MP4</a></td><td>20 GB</td><td>8 9</td></tr>
            <tr><td>01</td><td><a href="/torrent/4/demo">Book FB2</a></td><td>1 MB</td><td>8 9</td></tr>
            <tr><td>01</td><td><a href="https://example.org/torrent/5/demo">Other film MKV</a></td><td>1 GB</td><td>1 2</td></tr>
            <tr><td>01</td><td><a href="/torrent/1/demo">Original movie WEB-DL 1080p</a></td><td>5.18 GB</td><td>7 12</td></tr>
            </table>
        """.trimIndent()
        val rows = TorrentHomeCatalog.parseHome(html)
        assertEquals(2, rows.size)
        assertEquals(TorrentMediaKind.VIDEO, rows[0].kind)
        assertEquals(TorrentMediaKind.AUDIO, rows[1].kind)
        assertEquals("5.18 GB", rows[0].size)
        assertEquals("7 12", rows[0].swarm)
    }

    @Test fun metadataHostIsRestrictedAndHttpsIsRequiredForRequest() {
        val page = "https://rutor.info/torrent/1/demo"
        val html = """<a href="https://example.org/f.torrent">Скачать f.torrent</a>
            <a href="http://d.rutor.info/download/1">Скачать demo.torrent</a>"""
        assertEquals("https://d.rutor.info/download/1", TorrentHomeCatalog.metadataLink(html, page))
        assertNull(TorrentHomeCatalog.metadataLink("""<a href="https://rutor.info.example.org/x">Скачать demo.torrent</a>""", page))
    }
}
