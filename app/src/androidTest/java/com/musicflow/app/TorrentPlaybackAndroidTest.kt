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
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class TorrentPlaybackAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Build original single-file v1 metadata; no trackers, DHT or public content. */
    private fun metadata(file: File, pieceSize: Int = 16384, tracker: String? = null): ByteArray {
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
            write("d".toByteArray())
            if (tracker != null) {
                val url = tracker.toByteArray(Charsets.UTF_8)
                write(("8:announce" + url.size + ":").toByteArray())
                write(url)
            }
            write(("4:infod6:lengthi" + file.length() + "e4:name" + bytes.size + ":").toByteArray())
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

    private fun checkMedia(filename: String, seekMs: Long, go: Boolean = false,
        viaTracker: Boolean = false, pieceSize: Int = 16384, limit: Int = 128 * 1024) {
        val seedRoot = File.createTempFile("seed-", ".tmp",context.cacheDir).apply { delete(); mkdir() }
        val source = File(seedRoot, filename)
        instrumentation.context.assets.open("torrent-fixtures/" + filename).use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        val seedPort = AtomicInteger(0)
        val tracker = if (viaTracker) MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val port = seedPort.get()
                    val requesterPort = request.requestUrl?.queryParameter("port")?.toIntOrNull()
                    android.util.Log.i("TorrentProof", "fixture tracker: requestPort=" + requesterPort + " seedPort=" + port)
                    val body = Buffer().writeUtf8("d8:completei1e10:incompletei1e8:intervali1e5:peers")
                    if (port == 0 || requesterPort == port) body.writeUtf8("0:")
                    else body.writeUtf8("6:").write(byteArrayOf(127,0,0,1,(port shr 8).toByte(),port.toByte()))
                    body.writeUtf8("e")
                    return MockResponse().setHeader("Content-Type","text/plain").setBody(body)
                }
            }
            start(InetAddress.getByName("127.0.0.1"),0)
        } else null
        val catalog = TorrentCatalog.parse(metadata(source, pieceSize,
            tracker?.let { "http://127.0.0.1:" + it.port + "/announce" }))
        val seeder = SessionManager()
        var session: TorrentMediaSession? = null
        var player: ExoPlayer? = null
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
            seedPort.set(seeder.swig().listen_port())
            val started = SystemClock.elapsedRealtime()
            val active: TorrentMediaSession = if (go) GoTorrentPlaybackSession.start(context.cacheDir,
                catalog, catalog.files.single(), localOnly = true, downloadLimit = limit)
            else TorrentPlaybackSession.start(context.cacheDir, catalog, catalog.files.single(),
                if (viaTracker) emptyList() else listOf(TcpEndpoint("127.0.0.1", seedPort.get())),
                true, limit, fixtureTracker = tracker?.let { "http://127.0.0.1:" + it.port + "/announce" })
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
            var lastDiagnostic = 0L
            waitFor("actual playback", 120000) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastDiagnostic >= 5000) {
                    android.util.Log.i("TorrentProof", "waiting engine=" + active.stats().engine +
                        " trackerRequests=" + (tracker?.requestCount ?: -1) + " stats=" + active.stats())
                    lastDiagnostic = now
                }
                playingPosition() >= 500
            }
            val startupMs = SystemClock.elapsedRealtime() - started
            val partial = active.stats()
            android.util.Log.i("TorrentProof", filename + " engine=" + partial.engine + " tracker=" + viaTracker + " startupMs=" + startupMs + " " + partial)
            assertTrue("Must start before full torrent download: " + partial,
                partial.received > 0 && partial.received < partial.total)
            if (go) waitFor("sustained playback beyond 15 seconds", 120000) { playingPosition() >= 15000L }
            instrumentation.runOnMainSync { player!!.seekTo(seekMs) }
            val seeking = SystemClock.elapsedRealtime()
            waitFor("playback after seeking", 120000) { playingPosition() > seekMs + 500 }
            android.util.Log.i("TorrentProof", filename + " engine=" + partial.engine + " seekMs=" + (SystemClock.elapsedRealtime() - seeking))
            if (viaTracker) assertTrue("Tracker was contacted", tracker!!.requestCount > 0)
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
            seeder.stop()
            tracker?.shutdown()
            seedRoot.deleteRecursively()
        }
    }

    @Test fun videoStartsBeforeCompleteAndSeeks() = checkMedia("video.mp4",30000)
    @Test fun audioStartsBeforeCompleteAndSeeks() = checkMedia("audio.wav",45000)
    @Test fun legacyAudioViaTracker() = checkMedia("audio.wav",45000,viaTracker=true)
    @Test fun anacrolixAudioViaTracker() = checkMedia("audio.wav",45000,go=true,viaTracker=true)
    @Test fun legacyMkvViaTracker() = checkMedia("video.mkv",60000,viaTracker=true,pieceSize=8*1024*1024,limit=512*1024)
    @Test fun anacrolixMkvViaTracker() = checkMedia("video.mkv",60000,go=true,viaTracker=true,pieceSize=8*1024*1024,limit=512*1024)
    @Test fun anacrolixMp4SustainedPlayback() = checkMedia("video.mp4",30000,go=true,viaTracker=true,pieceSize=1024*1024,limit=256*1024)
}
