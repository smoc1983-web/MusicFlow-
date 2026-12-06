package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TorrentHomeCatalogTest {
    @Test fun topPagePreservesRankingAndMusicAfterLargeVideoSection() {
        assertEquals("https://rutor.info/top", TorrentHomeCatalog.TOP_URL)
        val rows = (1..205).joinToString("") {
            """<tr><td><a href="/torrent/$it/video">Original film $it WEB-DL 1080p</a></td><td>1 GB</td><td>5 2</td></tr>"""
        }
        val html = """<h2>Топ за сутки</h2><table>$rows</table>
            <h2>Музыка</h2><table>
            <tr><td><a href="/torrent/206/album">Original album МР3</a></td><td>90 MB</td><td>3 1</td></tr>
            <tr><td><a href="/torrent/1/video">Original film 1 WEB-DL 1080p</a></td><td>1 GB</td><td>5 2</td></tr>
            <tr><td><a href="/torrent/207/game">PC RePack MP4</a></td><td>1 GB</td><td>9 9</td></tr>
            </table>"""
        val parsed = TorrentHomeCatalog.parseHome(html)
        assertEquals(206, parsed.size)
        assertEquals("Original film 1 WEB-DL 1080p", parsed.first().title)
        assertEquals(TorrentMediaKind.AUDIO, parsed.last().kind)
    }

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

    @Test fun realPosterHostAndLazyImageAreAcceptedButIconsAndUntrustedHostsAreNot() {
        val page = "https://rutor.info/torrent/12/demo"
        val html = """<img src="https://cdnbunny.org/icon.png">
            <img src="https://i129.fastpic.org.evil.example/fake.jpg">
            <img data-src="https://i129.fastpic.org/big/2026/1206/poster.jpg">
            <img src="https://i116.fastpic.org/screenshot.jpg">"""
        assertEquals("https://i129.fastpic.org/big/2026/1206/poster.jpg", TorrentHomeCatalog.coverLink(html, page))
        assertNull(TorrentHomeCatalog.coverLink("""<img src="http://127.0.0.1/a.jpg"><img src="https://i129.fastpic.org/a.svg">""", page))
    }

    @Test fun explicitPosterMetadataWinsOverLaterImages() {
        assertEquals("https://i129.fastpic.org/cover.png", TorrentHomeCatalog.coverLink(
            """<meta property="og:image" content="//i129.fastpic.org/cover.png"><img src="https://i116.fastpic.org/frame.jpg">""",
            "https://rutor.info/torrent/12/demo"))
    }

    @Test fun metadataHostIsRestrictedAndHttpsIsRequiredForRequest() {
        val page = "https://rutor.info/torrent/1/demo"
        val html = """<a href="https://example.org/f.torrent">Скачать f.torrent</a>
            <a href="http://d.rutor.info/download/1">Скачать demo.torrent</a>"""
        assertEquals("https://d.rutor.info/download/1", TorrentHomeCatalog.metadataLink(html, page))
        assertNull(TorrentHomeCatalog.metadataLink("""<a href="https://rutor.info.example.org/x">Скачать demo.torrent</a>""", page))
    }

    @Test fun searchEncodesRussianAndSpecialCharacters() {
        assertEquals("https://rutor.info/search/0/0/000/0/%D0%9C%D0%B8%D1%80%20%2B%20%26",
            TorrentHomeCatalog.searchUrl(" Мир + & "))
        assertTrue(runCatching { TorrentHomeCatalog.searchUrl("ab") }.isFailure)
    }

    @Test fun metadataDownloadPathDoesNotRequireButtonText() {
        val page = "https://rutor.info/torrent/12/demo"
        val html = """<a href="https://example.org/download/12">bad</a><a href="https://d.rutor.info/download/12"><img alt="D"></a>"""
        assertEquals("https://d.rutor.info/download/12", TorrentHomeCatalog.metadataLink(html, page))
    }
}
