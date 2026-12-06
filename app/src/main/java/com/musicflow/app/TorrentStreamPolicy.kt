package com.musicflow.app

import java.io.File

internal enum class TorrentMediaKind { VIDEO, AUDIO }

internal data class TorrentMediaFile(
    val index: Int, val path: String, val size: Long, val offset: Long,
    val kind: TorrentMediaKind
) {
    val name: String get() = path.substringAfterLast('/')
    val badge: String get() = "TORRENT"
}

internal object TorrentStreamPolicy {
    const val MAX_METADATA_BYTES = 2 * 1024 * 1024
    const val MAX_FILES = 1000
    const val MAX_FILE_BYTES = 8L * 1024 * 1024 * 1024
    const val MAX_PIECE_BYTES = 8 * 1024 * 1024
    private val video = setOf("mp4", "mkv", "webm", "mov", "m4v")
    private val audio = setOf("mp3", "flac", "aac", "m4a", "wav", "ogg", "opus")

    // Selecting a file in the experimental torrent catalogue is an explicit new play.
    // In-session pause/seek remains available; never restore a previous EOF into it.
    fun initialPosition(torrent: Boolean, saved: Long): Long = if (torrent) 0L else saved.coerceAtLeast(0L)

    fun kind(path: String): TorrentMediaKind? = when (path.substringAfterLast('.', "").lowercase()) {
        in video -> TorrentMediaKind.VIDEO
        in audio -> TorrentMediaKind.AUDIO
        else -> null
    }

    fun safePath(path: String): Boolean =
        path.isNotBlank() && path.length <= 1024 && !path.startsWith('/') &&
        !path.contains('\\') && !path.contains(':') && !path.contains('\u0000') &&
        path.split('/').all { it.isNotBlank() && it != "." && it != ".." }

    fun containedFile(root: File, path: String): File {
        require(safePath(path)) { "Небезопасный путь в раздаче" }
        val file = File(root, path).canonicalFile
        require(file.path.startsWith(root.canonicalPath + File.separator))
        return file
    }

    fun filter(files: List<TorrentMediaFile>, query: String, kind: TorrentMediaKind?): List<TorrentMediaFile> =
        files.filter { (kind == null || it.kind == kind) && it.path.contains(query.trim(), true) }

    /** Map a byte offset within one selected file to a bounded torrent piece. */
    fun piece(fileOffset: Long, position: Long, pieceLength: Int): Int {
        require(fileOffset >= 0 && position >= 0 && pieceLength > 0)
        return Math.toIntExact(Math.addExact(fileOffset, position) / pieceLength)
    }

    fun bytesInPiece(fileOffset: Long, position: Long, pieceLength: Int): Int {
        require(fileOffset >= 0 && position >= 0 && pieceLength > 0)
        return pieceLength - (Math.addExact(fileOffset, position) % pieceLength).toInt()
    }
}
