package com.musicflow.app

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import mfengine.Mfengine
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TorrentRouteAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun awaitState(expected: String) {
        repeat(200) {
            if (TorrentTunnel.status.value == expected) return
            SystemClock.sleep(50)
        }
        assertEquals(expected, TorrentTunnel.status.value)
    }

    private fun wav(): ByteArray {
        val n = 16000 * 45
        return ByteBuffer.allocate(44 + n).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(n + 36); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(8000); putInt(16000)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(n)
            repeat(n / 2) { putShort((if (it % 32 < 16) 500 else -500).toShort()) }
        }.array()
    }

    @Test fun privateTransferStopsButDirectPlayersContinue() {
        val pin = InstrumentationRegistry.getArguments().getString("fixturePin")
        assumeTrue(!pin.isNullOrEmpty())
        val music = MockWebServer()
        val film = MockWebServer()
        val players = mutableListOf<ExoPlayer>()
        fun progress(): Long {
            var position = -1L
            instrumentation.runOnMainSync {
                players.forEach { it.playerError?.let { error -> throw AssertionError(error) } }
                if (players.all { it.isPlaying }) position = players.first().currentPosition
            }
            return position
        }
        try {
            TorrentTunnel.change(true)
            awaitState("setup")
            assertTrue(runCatching { Mfengine.fetchCatalog("http://tracker.invalid/catalog", 100, false) }.isFailure)
            TorrentTunnel.change(true, "127.0.0.1:23222", "fixture", "local", pin!!)
            awaitState("connected")
            val body = Mfengine.fetchCatalog("http://tracker.invalid/catalog", 100000, false)
            val catalog = TorrentCatalog.parse(body.copyOfRange(3, body.size))
            val audio = wav()
            val video = instrumentation.context.assets.open("cinema-pass.mp4").use { it.readBytes() }
            repeat(8) {
                music.enqueue(MockResponse().setBody(Buffer().write(audio)))
                film.enqueue(MockResponse().setBody(Buffer().write(video)))
            }
            val urls = listOf(music.url("/song.wav"), film.url("/movie.mp4"))
            instrumentation.runOnMainSync {
                urls.forEach { url ->
                    players.add(ExoPlayer.Builder(context).build().apply {
                        repeatMode = Player.REPEAT_MODE_ONE
                        setMediaItem(MediaItem.fromUri(url.toString()))
                        prepare()
                        play()
                    })
                }
            }
            GoTorrentPlaybackSession.start(context.cacheDir, catalog, catalog.files.single(), downloadLimit = 65536).use { session ->
                val data = ByteArray(16384)
                assertEquals(data.size, session.read(0, data, 0, data.size))
                assertTrue(data.decodeToString().startsWith("original test media"))
                val deadline = SystemClock.elapsedRealtime() + 20000
                while (progress() < 500 && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
                assertTrue(progress() >= 500)
                assertTrue(music.requestCount > 0 && film.requestCount > 0)
                assertTrue(session.stats().received in 1L until session.media.size)
                instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                assertEquals(1024, session.read(262144, data, 0, 1024))
                val before = progress()
                assertTrue(before > 0)
                runCatching { Mfengine.fetchCatalog("http://tracker.invalid/drop", 100, false) }
                awaitState("lost")
                assertTrue(runCatching { session.read(0, data, 0, 1024) }.isFailure)
                val count = music.requestCount
                assertTrue(runCatching { Mfengine.fetchCatalog(urls.first().toString(), 1000000, false) }.isFailure)
                assertEquals(count, music.requestCount)
                SystemClock.sleep(1200)
                assertTrue(progress() > before + 500)
            }
        } finally {
            instrumentation.runOnMainSync { players.forEach { it.release() } }
            TorrentTunnel.change(false)
            awaitState("off")
            music.shutdown()
            film.shutdown()
        }
    }
}
