package com.musicflow.app

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.libtorrent4j.*
import org.libtorrent4j.swig.settings_pack
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class TorrentPlaybackAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Build original single-file v1 metadata; no trackers, DHT or public content. */
    private fun metadata(file: File): ByteArray {
        val pieceSize = 16384
        val hashes = ByteArrayOutputStream()
        file.inputStream().use { input ->
            val block = ByteArray(pieceSize)
            while (true) {
                var size = 0
                while (size < block.size) {
                    val n = input.read(block,size,block.size-size)
                    if (n < 0) break
                    size += n
                }
                if (size == 0) break
                hashes.write(MessageDigest.getInstance("SHA-1").digest(block.copyOf(size)))
            }
        }
        val bytes = file.name.toByteArray(Charsets.UTF_8)
        return ByteArrayOutputStream().apply {
            write(("d4:infod6:lengthi" + file.length() + "e4:name" + bytes.size + ":").toByteArray())
            write(bytes)
            write(("12:piece lengthi" + pieceSize + "e6:pieces" + hashes.size() + ":").toByteArray())
            write(hashes.toByteArray())
            write("7:privatei1eee".toByteArray())
        }.toByteArray()
    }

    private fun waitFor(label: String, timeoutMs: Long = 60000L, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (check()) return
            SystemClock.sleep(100)
        }
        fail("Timeout: " + label)
    }

    private fun checkMedia(filename: String, seekMs: Long, viaProxy: Boolean = false) {
        val seedRoot = File.createTempFile("seed-", ".tmp",context.cacheDir).apply { delete(); mkdir() }
        val source = File(seedRoot, filename)
        instrumentation.context.assets.open("torrent-fixtures/" + filename).use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        val catalog = TorrentCatalog.parse(metadata(source))
        val seeder = SessionManager()
        var session: TorrentPlaybackSession? = null
        var player: ExoPlayer? = null
        var proxy: TorrentTestSocks? = null
        try {
            val settings = SettingsPack()
            settings.setEnableDht(false)
            settings.setEnableLsd(false)
            settings.listenInterfaces("127.0.0.1:0")
            settings.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
            settings.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
            settings.setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
            seeder.start(SessionParams(settings))
            seeder.download(catalog.info, seedRoot, null, null, null, TorrentFlags.SEED_MODE)
            waitFor("seed available") {
                val h = seeder.find(catalog.info.infoHash())
                if (h != null) { h.unsetFlags(TorrentFlags.AUTO_MANAGED); h.resume() }
                seeder.swig().listen_port() > 0 && h?.status()?.isSeeding == true
            }
            val peerPort = seeder.swig().listen_port()
            val route = if (viaProxy) {
                val relay = TorrentTestSocks(peerPort)
                proxy = relay
                TorrentNetworkRoute.localSocks5(relay.port.toString())
            } else TorrentNetworkRoute.SYSTEM
            val active = TorrentPlaybackSession.start(context.cacheDir, catalog, catalog.files.single(),
                listOf(TcpEndpoint("127.0.0.1", peerPort)), true, 128 * 1024, route)
            session = active
            instrumentation.runOnMainSync {
                player = ExoPlayer.Builder(context)
                    .setLoadControl(torrentLoadControl())
                    .setMediaSourceFactory(DefaultMediaSourceFactory(active.dataSourceFactory()))
                    .build().apply {
                        setMediaItem(MediaItem.fromUri(active.uri))
                        prepare()
                        play()
                    }
            }
            fun playingPosition(): Long {
                var value = -1L
                instrumentation.runOnMainSync {
                    player?.playerError?.let { throw AssertionError(it) }
                    if (player!!.isPlaying) value = player!!.currentPosition
                }
                return value
            }
            waitFor("actual playback") { playingPosition() >= 500 }
            val partial = active.stats()
            if (viaProxy) assertTrue("Native peer used SOCKS5 CONNECT", proxy!!.connects.get() > 0)
            android.util.Log.i("TorrentProof", filename + " at initial playback: " + partial)
            assertTrue("Must start before full torrent download: " + partial,
                partial.received > 0 && partial.received < partial.total)
            instrumentation.runOnMainSync { player!!.seekTo(seekMs) }
            waitFor("playback after seeking") { playingPosition() > seekMs + 500 }
            // Cross-check bytes at a nonzero offset against the original seed.
            val offset = source.length()/2
            val wanted = minOf(4096, TorrentStreamPolicy.bytesInPiece(0,offset,catalog.info.pieceLength()))
            val actual = ByteArray(wanted)
            assertEquals(wanted, active.read(offset,actual,0,wanted))
            val expected = ByteArray(wanted)
            java.io.RandomAccessFile(source,"r").use { it.seek(offset); it.readFully(expected) }
            assertArrayEquals(expected,actual)
            // Repeat explicit file selection with a saved position from the previous play.
            instrumentation.runOnMainSync {
                player!!.setMediaItem(MediaItem.fromUri(active.uri))
                player!!.seekTo(TorrentStreamPolicy.initialPosition(true,seekMs))
                player!!.prepare()
                player!!.play()
            }
            waitFor("repeat playback from beginning") { playingPosition() in 500L..5000L }
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            session?.close()
            proxy?.close()
            seeder.stop()
            seedRoot.deleteRecursively()
        }
    }

    @Test fun videoStartsBeforeCompleteAndSeeks() = checkMedia("video.mp4",30000)
    @Test fun audioStartsBeforeCompleteAndSeeks() = checkMedia("audio.wav",45000)

    @Test fun audioStreamsViaLocalSocks5() = checkMedia("audio.wav",45000,true)

    @Test fun proxySettingsOnlyAffectTorrentSession() {
        val direct = SettingsPack()
        val proxied = SettingsPack()
        val type = settings_pack.int_types.proxy_type.swigValue()
        val original = direct.getInteger(type)
        configureTorrentRoute(proxied, TorrentNetworkRoute.localSocks5("1080"))
        assertEquals(original,direct.getInteger(type))
        assertEquals(settings_pack.proxy_type_t.socks5.swigValue(),proxied.getInteger(type))
        assertEquals("127.0.0.1",proxied.getString(settings_pack.string_types.proxy_hostname.swigValue()))
        assertEquals(1080,proxied.getInteger(settings_pack.int_types.proxy_port.swigValue()))
        assertTrue(proxied.getBoolean(settings_pack.bool_types.proxy_peer_connections.swigValue()))
        assertTrue(proxied.getBoolean(settings_pack.bool_types.proxy_tracker_connections.swigValue()))
        assertFalse(proxied.getBoolean(settings_pack.bool_types.enable_dht.swigValue()))
    }
}
