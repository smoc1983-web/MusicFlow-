package com.musicflow.app

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import mfengine.Mfengine
import mfengine.Session
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Experimental independent P2P engine. libtorrent4j is used only for catalog validation and CI reference. */
internal class GoTorrentPlaybackSession private constructor(
    private val engine: Session,
    private val root: File,
    catalog: TorrentCatalog,
    override val media: TorrentMediaFile
) : TorrentMediaSession {
    private val closed = AtomicBoolean(false)
    private var lastBytes = 0L
    private var lastSample = SystemClock.elapsedRealtime()
    private var lastRate = 0
    override val uri: Uri = Uri.Builder().scheme("torrent").authority("anacrolix").appendPath(media.name).build()
    override val sourceKey = "torrent:anacrolix:" + catalog.key + ":" + media.index

    @Synchronized
    override fun stats(): TorrentStreamStats {
        if (closed.get()) return TorrentStreamStats(0,0,0,media.size,engine = "Anacrolix")
        val data = JSONObject(engine.statsJson())
        val now = SystemClock.elapsedRealtime()
        val bytes = data.optLong("networkBytes")
        val elapsed = now - lastSample
        if (elapsed >= 500) {
            lastRate = ((bytes - lastBytes).coerceAtLeast(0) * 1000 / elapsed)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            lastBytes = bytes
            lastSample = now
        }
        return TorrentStreamStats(data.optInt("connected"), lastRate,
            data.optLong("received").coerceIn(0, media.size), media.size,
            data.optInt("seeders"), discovered = data.optInt("discovered"), engine = "Anacrolix")
    }

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (closed.get() || Thread.currentThread().isInterrupted) throw IOException("Torrent stream closed")
        if (position < 0) throw IOException("Invalid position")
        if (position >= media.size) return C.RESULT_END_OF_INPUT
        val count = minOf(length.toLong(), media.size - position, 1024L * 1024)
        val data = try { engine.readAt(position, count) }
            catch (e: Exception) { throw IOException("Anacrolix: " + e.message, e) }
        if (data.isEmpty() || data.size > count) throw IOException("Invalid torrent read")
        data.copyInto(buffer, offset)
        return data.size
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try { engine.close() } finally { root.deleteRecursively() }
        }
    }

    companion object {
        fun start(cacheRoot: File, catalog: TorrentCatalog, media: TorrentMediaFile,
            localOnly: Boolean = false, downloadLimit: Int = 0): GoTorrentPlaybackSession {
            require(media in catalog.files)
            require(cacheRoot.usableSpace > media.size + 64L * 1024 * 1024) { "Недостаточно места для временного буфера" }
            val root = File.createTempFile("anacrolix-", ".tmp", cacheRoot)
            check(root.delete() && root.mkdir())
            try {
                val piece = catalog.info.pieceLength().toLong()
                val readahead = maxOf(piece, if (media.kind == TorrentMediaKind.VIDEO) 16L * 1024 * 1024 else 2L * 1024 * 1024)
                val engine = Mfengine.openSession(catalog.metadata, root.absolutePath, media.path, media.size,
                    localOnly, downloadLimit.toLong(), readahead)
                return GoTorrentPlaybackSession(engine, root, catalog, media)
            } catch (failure: Throwable) {
                root.deleteRecursively()
                throw failure
            }
        }
    }
}
