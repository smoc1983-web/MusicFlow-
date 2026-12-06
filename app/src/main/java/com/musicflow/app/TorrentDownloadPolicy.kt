package com.musicflow.app

import java.io.IOException
import java.io.OutputStream

internal object TorrentDownloadPolicy {
    fun relativeDirectory(root: String, multiFile: Boolean, file: TorrentMediaFile): String {
        require(TorrentStreamPolicy.safePath(root) && '/' !in root)
        require(TorrentStreamPolicy.safePath(file.path))
        val category = if (file.kind == TorrentMediaKind.AUDIO) "Музыка" else "Кино"
        val base = "Download/$category/"
        if (!multiFile) return base
        require(file.path.startsWith("$root/"))
        val folder = file.path.substringBeforeLast('/')
        return base + folder + "/"
    }

    /** The reader must return only hash-verified bytes, never sparse-file holes. */
    fun copyVerified(size: Long, output: OutputStream,
        read: (Long, ByteArray, Int) -> Int, progress: (Long) -> Unit) {
        require(size > 0)
        val buffer = ByteArray(256 * 1024)
        var done = 0L
        while (done < size) {
            val wanted = minOf(buffer.size.toLong(), size - done).toInt()
            val n = read(done, buffer, wanted)
            if (n !in 1..wanted) throw IOException("Неполный блок торрента")
            output.write(buffer, 0, n)
            done += n
            progress(done)
        }
    }
}
