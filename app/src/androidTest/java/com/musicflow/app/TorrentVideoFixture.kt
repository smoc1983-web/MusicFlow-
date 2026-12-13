package com.musicflow.app

import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import mfengine.Mfengine
import okhttp3.mockwebserver.*
import okio.Buffer

/** Private v1 torrent with original synthetic clips. The tracker only returns a loopback peer. */
internal class TorrentVideoFixture(series: Boolean) : AutoCloseable {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val root = File.createTempFile("video-seed-", ".tmp", instrumentation.targetContext.cacheDir)
        .apply { delete(); mkdir() }
    private val seedPort = AtomicInteger()
    @Volatile private var delayAnnounce: java.util.concurrent.CountDownLatch? = null
    fun holdNextAnnounce() = java.util.concurrent.CountDownLatch(1).also { delayAnnounce = it }
    private val tracker = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                delayAnnounce?.await(15, java.util.concurrent.TimeUnit.SECONDS)
                val port = seedPort.get()
                val body = Buffer().writeUtf8("d8:completei1e10:incompletei1e8:intervali1e5:peers")
                if (port == 0) body.writeUtf8("0:")
                else body.writeUtf8("6:").write(byteArrayOf(127,0,0,1,(port shr 8).toByte(),port.toByte()))
                return MockResponse().setBody(body.writeUtf8("e"))
            }
        }
        start(InetAddress.getByName("127.0.0.1"), 0)
    }
    private val names = if (series) listOf("Winter/S01E01.mp4", "Winter/S01E02.mp4",
        "Spring/S02E01.mp4", "Spring/S02E02.mp4") else listOf("Pass.mp4")
    private val folder = "ProofVideo"
    private val clips = names.mapIndexed { index, name ->
        val asset = if (series && index == 0) "cinema-pass.mp4" else "cinema-single.mp4"
        val bytes = instrumentation.context.assets.open(asset).use { it.readBytes() }
        File(root, if (series) "$folder/$name" else name).apply { parentFile!!.mkdirs(); writeBytes(bytes) }
        bytes
    }
    private fun metadata(): ByteArray {
        val all = clips.fold(ByteArray(0)) { acc, clip -> acc + clip }
        val piece = 65536
        val hashes = ByteArrayOutputStream()
        for (start in all.indices step piece) {
            hashes.write(MessageDigest.getInstance("SHA-1").digest(all.copyOfRange(start, minOf(all.size, start + piece))))
        }
        val url = "http://127.0.0.1:" + tracker.port + "/announce"
        return ByteArrayOutputStream().apply {
            fun string(value: String) { write(value.toByteArray()) }
            fun encoded(value: String) { string(value.length.toString() + ":" + value) }
            string("d8:announce"); encoded(url); string("4:infod")
            if (names.size == 1) {
                string("6:lengthi" + all.size + "e4:name"); encoded(names.first())
            } else {
                string("5:filesl")
                for ((name, data) in names.zip(clips)) {
                    string("d6:lengthi" + data.size + "e4:pathl")
                    name.split('/').forEach { encoded(it) }
                    string("ee")
                }
                string("e4:name"); encoded(folder)
            }
            string("12:piece lengthi" + piece + "e6:pieces" + hashes.size() + ":")
            write(hashes.toByteArray())
            string("7:privatei1eee")
        }.toByteArray()
    }
    val catalog = TorrentCatalog.parse(metadata()).withCoverEntry(TorrentHomeEntry(
        if (series) "Последний свет за перевалом" else
            "Последний свет за перевалом. Долгая дорога через северные горы к далёкому озеру",
        "", TorrentMediaKind.VIDEO, "", ""))
    private val seed = Mfengine.openFixtureSeed(catalog.metadata, root.absolutePath)
    fun share() { seedPort.set(seed.port().toInt()) }
    override fun close() {
        seed.close()
        tracker.shutdown()
        root.deleteRecursively()
    }
}
