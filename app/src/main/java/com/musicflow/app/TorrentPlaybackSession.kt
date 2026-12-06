package com.musicflow.app

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import mfengine.Mfengine
import org.json.JSONObject
import java.io.IOException

internal class TorrentCatalog private constructor(
    val name: String, val key: String, val pieceLength: Int, val multiFile: Boolean,
    internal val metadata: ByteArray, val files: List<TorrentMediaFile>,
    val coverEntry: TorrentHomeEntry? = null
) {
    fun withCoverEntry(entry: TorrentHomeEntry) = TorrentCatalog(name, key, pieceLength, multiFile, metadata, files, entry)
    companion object {
        fun parse(bytes: ByteArray): TorrentCatalog {
            require(bytes.size in 1..TorrentStreamPolicy.MAX_METADATA_BYTES)
            val info = JSONObject(Mfengine.catalogJSON(bytes))
            val array = info.getJSONArray("files")
            require(array.length() in 1..TorrentStreamPolicy.MAX_FILES)
            val files = (0 until array.length()).mapNotNull { i ->
                val item = array.getJSONObject(i)
                val path = item.getString("path")
                val size = item.getLong("size")
                val offset = item.getLong("offset")
                require(TorrentStreamPolicy.safePath(path) && offset >= 0 && size >= 0)
                val kind = TorrentStreamPolicy.kind(path)
                if (kind == null || size !in 1..TorrentStreamPolicy.MAX_FILE_BYTES) null
                else TorrentMediaFile(i,path,size,offset,kind)
            }
            require(files.isNotEmpty()) { "Поддерживаемые аудио и видео не найдены" }
            return TorrentCatalog(info.getString("name"),info.getString("key"),
                info.getInt("pieceLength"),info.getBoolean("multiFile"),bytes.copyOf(),files)
        }
    }
}

/** Use the same bounded startup buffer in the actual player and the controlled proof. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun torrentLoadControl() = androidx.media3.exoplayer.DefaultLoadControl.Builder()
    .setBufferDurationsMs(2500,15000,1000,2000)
    // A byte threshold alone can stop loading while high-bitrate A/V is starved.
    .setTargetBufferBytes(24 * 1024 * 1024)
    .setPrioritizeTimeOverSizeThresholds(true)
    .build()

internal data class TorrentStreamStats(
    val peers: Int, val bytesPerSecond: Int, val received: Long, val total: Long,
    val seeds: Int = 0, val nativeError: Int = 0,
    val discovered: Int = -1, val engine: String = "Anacrolix"
)

internal interface TorrentMediaSession : AutoCloseable {
    val media: TorrentMediaFile
    val uri: Uri
    val sourceKey: String
    fun stats(): TorrentStreamStats
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int

    @androidx.annotation.OptIn(UnstableApi::class)
    fun dataSourceFactory(): DataSource.Factory = DataSource.Factory { TorrentMediaDataSource(this) }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class TorrentMediaDataSource(private val session: TorrentMediaSession) : BaseDataSource(true) {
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
