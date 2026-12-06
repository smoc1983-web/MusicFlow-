package com.musicflow.app

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import org.libtorrent4j.*
import org.libtorrent4j.swig.address
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.ip_filter
import org.libtorrent4j.swig.settings_pack
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class TorrentCatalog private constructor(
    internal val info: TorrentInfo,
    val files: List<TorrentMediaFile>
) {
    val name: String get() = info.name()
    val key: String get() = info.infoHashes().getV1().toHex()

    companion object {
        fun parse(bytes: ByteArray): TorrentCatalog {
            require(bytes.size in 1..TorrentStreamPolicy.MAX_METADATA_BYTES) { "Размер .torrent превышает лимит" }
            val info = TorrentInfo(bytes)
            require(info.isValid && info.infoHashes().hasV1()) { "На первом этапе поддерживаются BitTorrent v1 и hybrid" }
            require(info.numFiles() in 1..TorrentStreamPolicy.MAX_FILES)
            require(info.pieceLength() in 1..TorrentStreamPolicy.MAX_PIECE_BYTES)
            require(info.totalSize() > 0 && info.numPieces() > 0)
            val storage = info.files()
            val paths = HashSet<String>()
            val files = (0 until info.numFiles()).mapNotNull { i ->
                val path = storage.filePath(i)
                require(TorrentStreamPolicy.safePath(path) && paths.add(path)) { "Небезопасный или повторный путь" }
                require(storage.fileFlags(i).and_(FileStorage.FLAG_SYMLINK).to_int() == 0) { "Ссылки в раздачах запрещены" }
                val size = storage.fileSize(i)
                val offset = storage.fileOffset(i)
                require(size >= 0 && offset >= 0 && offset <= info.totalSize() && size <= info.totalSize() - offset)
                val kind = TorrentStreamPolicy.kind(path)
                if (kind == null || size !in 1..TorrentStreamPolicy.MAX_FILE_BYTES) null
                else TorrentMediaFile(i, path, size, offset, kind)
            }
            require(files.isNotEmpty()) { "Поддерживаемые аудио и видео не найдены" }
            return TorrentCatalog(info, files)
        }
    }
}

/** Use the same bounded startup buffer in the actual player and the controlled proof. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun torrentLoadControl() = androidx.media3.exoplayer.DefaultLoadControl.Builder()
    .setBufferDurationsMs(1000,2500,250,500)
    .setTargetBufferBytes(512 * 1024).build()

internal data class TorrentStreamStats(
    val peers: Int, val bytesPerSecond: Int, val received: Long, val total: Long,
    val seeds: Int = 0, val nativeError: Int = 0
)

internal fun configureTorrentRoute(settings: SettingsPack, route: TorrentNetworkRoute) {
    val port = route.proxyPort ?: return
    settings.setString(settings_pack.string_types.proxy_hostname.swigValue(), "127.0.0.1")
    settings.setInteger(settings_pack.int_types.proxy_port.swigValue(), port)
    settings.setInteger(settings_pack.int_types.proxy_type.swigValue(), settings_pack.proxy_type_t.socks5.swigValue())
    settings.setBoolean(settings_pack.bool_types.proxy_hostnames.swigValue(), true)
    settings.setBoolean(settings_pack.bool_types.proxy_peer_connections.swigValue(), true)
    settings.setBoolean(settings_pack.bool_types.proxy_tracker_connections.swigValue(), true)
    settings.setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), false)
    settings.setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), false)
    settings.setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), false)
    settings.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
    settings.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
    settings.setBoolean(settings_pack.bool_types.anonymous_mode.swigValue(), true)
    settings.setEnableDht(false)
    settings.setEnableLsd(false)
}

/** A single selected file in a temporary private directory. No media-library export. */
internal class TorrentPlaybackSession private constructor(
    private val manager: SessionManager,
    private val handle: TorrentHandle,
    private val root: File,
    private val catalog: TorrentCatalog,
    val media: TorrentMediaFile,
    val route: TorrentNetworkRoute
) : AutoCloseable {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val file = TorrentStreamPolicy.containedFile(root, media.path)
    private val pieceLength = catalog.info.pieceLength()
    private val lastPiece = TorrentStreamPolicy.piece(media.offset, media.size - 1, pieceLength)
    private var windowStart = -1
    val uri: Uri = Uri.Builder().scheme("torrent").authority("local").appendPath(media.name).build()
    val sourceKey: String = "torrent:" + catalog.key + ":" + media.index

    fun stats(): TorrentStreamStats = synchronized(lock) {
        if (closed.get()) return@synchronized TorrentStreamStats(0, 0, 0L, media.size)
        val status = handle.status(true)
        TorrentStreamStats(status.numPeers(), status.downloadRate(), status.totalWantedDone(), media.size,
            status.numSeeds(), status.errorCode().value)
    }

    /** Never expose sparse/incomplete data. Request the current and upcoming pieces.
     * Each extractor open/seek can request a different byte range. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= media.size) return C.RESULT_END_OF_INPUT
        if (position < 0) throw IOException("Negative file offset")
        val piece = TorrentStreamPolicy.piece(media.offset, position, pieceLength)
        val count = minOf(length.toLong(), media.size - position,
            TorrentStreamPolicy.bytesInPiece(media.offset, position, pieceLength).toLong()).toInt()
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(45)
        while (true) {
            if (closed.get() || Thread.currentThread().isInterrupted) throw IOException("Torrent stream closed")
            val ready = synchronized(lock) {
                if (closed.get()) throw IOException("Torrent stream closed")
                if (piece != windowStart) {
                    handle.clearPieceDeadlines()
                    for (n in piece..minOf(lastPiece, piece + 7)) {
                        if (!handle.havePiece(n)) handle.setPieceDeadline(n, (n - piece) * 500)
                    }
                    windowStart = piece
                }
                handle.havePiece(piece)
            }
            if (ready) {
                try {
                    RandomAccessFile(file, "r").use { input ->
                        input.seek(position)
                        input.readFully(buffer, offset, count)
                    }
                    return count
                } catch (_: IOException) {
                    // A verified piece can be waiting for its disk write; retry briefly.
                }
            }
            if (System.nanoTime() >= end) {
                val current = stats()
                throw IOException("Нет нужного блока (45 сек.): " + route.label +
                    ", пиры " + current.peers + ", получено " + current.received + " из " + current.total +
                    " Б, код " + current.nativeError)
            }
            try { Thread.sleep(100) } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Torrent read interrupted", e)
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun dataSourceFactory(): DataSource.Factory = DataSource.Factory { TorrentMediaDataSource(this) }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        synchronized(lock) { try { manager.stop() } finally { root.deleteRecursively() } }
    }

    companion object {
        /** Called off the main thread. The peer override is only used by the local CI fixture. */
        fun start(
            cacheRoot: File, catalog: TorrentCatalog, media: TorrentMediaFile,
            peers: List<TcpEndpoint> = emptyList(), localOnly: Boolean = false,
            downloadLimit: Int = 0,
            route: TorrentNetworkRoute = TorrentNetworkRoute.SYSTEM
        ): TorrentPlaybackSession {
            require(media in catalog.files)
            require(cacheRoot.usableSpace > media.size + 64L * 1024 * 1024) { "Недостаточно места для временного буфера" }
            val root = File.createTempFile("torrent-", ".tmp", cacheRoot)
            check(root.delete() && root.mkdir())
            val manager = SessionManager()
            try {
                val settings = SettingsPack()
                settings.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
                settings.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
                settings.setEnableLsd(false)
                if (localOnly) {
                    settings.setEnableDht(false)
                    settings.listenInterfaces("127.0.0.1:0")
                    settings.setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
                }
                if (downloadLimit > 0) settings.downloadRateLimit(downloadLimit)
                configureTorrentRoute(settings, route)
                manager.start(SessionParams(settings))
                if (localOnly && downloadLimit > 0) {
                    // libtorrent exempts LAN peers from global limits by default.
                    // Assign the global (id 0) peer class to loopback before adding
                    // the torrent, otherwise the partial-download proof is invalid.
                    val filter = ip_filter()
                    val ec = error_code()
                    val loopback = address.from_string("127.0.0.1", ec)
                    check(ec.value() == 0) { ec.message() }
                    filter.add_rule(loopback, loopback, 1L)
                    manager.swig().set_peer_class_filter(filter)
                }
                val priorities = Priority.array(Priority.IGNORE, catalog.info.numFiles())
                priorities[media.index] = Priority.DEFAULT
                manager.download(catalog.info, root, null, priorities, peers, torrent_flags_t())
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
                var handle = manager.find(catalog.info.infoHash())
                while (handle == null && System.nanoTime() < deadline) {
                    Thread.sleep(100)
                    handle = manager.find(catalog.info.infoHash())
                }
                val active = handle ?: throw IOException("Не удалось создать торрент-сессию")
                active.unsetFlags(TorrentFlags.AUTO_MANAGED)
                active.resume()
                return TorrentPlaybackSession(manager, active, root, catalog, media, route)
            } catch (failure: Throwable) {
                try { manager.stop() } finally { root.deleteRecursively() }
                throw failure
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class TorrentMediaDataSource(private val session: TorrentPlaybackSession) : BaseDataSource(true) {
    private var position = 0L
    private var remaining = 0L
    private var opened = false
    private var currentUri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        if (dataSpec.uri != session.uri || dataSpec.position > session.media.size) {
            throw IOException("Invalid torrent range")
        }
        position = dataSpec.position
        val available = session.media.size - position
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else minOf(available, dataSpec.length)
        currentUri = dataSpec.uri
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val count = session.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (count > 0) {
            position += count
            remaining -= count
            bytesTransferred(count)
        }
        return count
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}
