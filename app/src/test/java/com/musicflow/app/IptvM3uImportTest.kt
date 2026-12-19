package com.musicflow.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class IptvM3uImportTest {
    private val source = IptvSource("test", "IPTV",
        "https://example.org/catalog/index.m3u", IptvSourceKind.PLAYLIST)

    @Test fun importsMetadataAndResolvesRelativeUrls() {
        val channels = parseUserIptvPlaylist("""
            #EXTM3U
            #EXTINF:-1 not-tvg-name="Ignore" TVG-ID="one" TVG-LOGO="art.png" group-title="Музыка, Jazz",Первый, HD
            live/one.m3u8
            #EXTINF:-1 tvg-name="Второй",
            #EXTGRP:Новости
            https://example.org/live/two.m3u8
        """.trimIndent(), source)
        assertEquals(listOf("Первый, HD", "Второй"), channels.map { it.title })
        assertEquals(listOf("Музыка, Jazz", "Новости"), channels.map { it.group })
        assertEquals("one", channels[0].epgId)
        assertEquals("https://example.org/catalog/art.png", channels[0].logo)
        assertEquals("https://example.org/catalog/live/one.m3u8", channels[0].streamUrl)
    }

    @Test fun fileAcceptsAbsoluteHttpOnly() {
        val result = parseUserIptvPlaylist("""
            #EXTM3U
            #EXTINF:-1,Локальный файл
            file:///private/video.mp4
            #EXTINF:-1,Относительный
            live.m3u8
            #EXTINF:-1,Пароль
            https://user:pass@example.org/live.m3u8
            #EXTINF:-1,Открытый эфир
            https://example.org/live.m3u8
        """.trimIndent(), source.copy(address = "local://test", kind = IptvSourceKind.FILE))
        assertEquals(listOf("Открытый эфир"), result.map { it.title })
    }

    @Test fun rejectsHlsManifestAndInvalidHeaderWithoutMatchingChannelTitles() {
        listOf("#EXTM3Ubad", "#EXTM3U\n#ext-x-targetduration:6",
            "#EXTM3U\n#ext-x-i-frame-stream-inf:URI=foo").forEach { header ->
            assertThrows(IllegalArgumentException::class.java) {
                parseUserIptvPlaylist("$header\n#EXTINF:-1,Канал\nhttps://example.org/live", source)
            }
        }
        assertEquals("Эфир #EXT-X-STREAM-INF", parseUserIptvPlaylist(
            "\uFEFF#EXTM3U\n#EXTINF:-1,Эфир #EXT-X-STREAM-INF\nhttps://example.org/live",
            source).single().title)
    }
}
