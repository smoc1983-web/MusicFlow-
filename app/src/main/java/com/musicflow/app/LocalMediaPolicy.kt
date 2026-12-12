package com.musicflow.app

internal enum class LocalMediaKind { AUDIO, VIDEO }
internal enum class LocalMediaFilter(val label: String) {
    ALL("Все"), ALBUMS("Альбомы"), ARTISTS("Исполнители"), FOLDERS("Папки"), DOWNLOADS("Скачанные")
}
internal data class LocalMediaEntry(
    val key: String, val uri: String, val name: String, val kind: LocalMediaKind,
    val folder: String = "", val artist: String = "", val album: String = "",
    val durationMs: Long = 0, val bytes: Long = 0, val downloaded: Boolean = false,
    val artwork: String? = null, val albumKey: String? = null
) {
    fun track(): Track {
        require(kind == LocalMediaKind.AUDIO && uri.startsWith("content://"))
        return Track("local:$uri", name.substringBeforeLast('.', name),
            artist.ifBlank { "Локальный файл" }, artwork, uri,
            durationMs.coerceAtLeast(0) / 1000, album.ifBlank { folder.substringAfterLast('/') }.ifBlank { null })
    }
}

internal object LocalMediaPolicy {
    private val audio = setOf("mp3","flac","wav","m4a","aac","ogg","opus","wma","aiff","amr","ac3","alac")
    private val video = setOf("mp4","mkv","webm","avi","mov","m4v","ts","mpeg","mpg","3gp","wmv","m2ts")
    fun kind(name: String, mime: String?): LocalMediaKind? {
        val ext = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return when {
            mime?.startsWith("audio/") == true && ext !in video -> LocalMediaKind.AUDIO
            mime?.startsWith("video/") == true && ext !in audio -> LocalMediaKind.VIDEO
            mime.isNullOrBlank() || mime == "application/octet-stream" || mime == "application/x-matroska" ->
                when (ext) { in audio -> LocalMediaKind.AUDIO; in video -> LocalMediaKind.VIDEO; else -> null }
            else -> null
        }
    }
    fun downloaded(folder: String): Boolean {
        val p = folder.trim('/').split('/')
        return p.size >= 2 && p[0].equals("Download", true) &&
            p[1] in setOf("Музыка", "Кино", "MusicFlow")
    }
    fun merge(entries: List<LocalMediaEntry>): List<LocalMediaEntry> =
        entries.groupBy { it.key }.values.map { group ->
            val best = group.maxBy { (if (it.artist.isNotBlank()) 4 else 0) +
                (if (it.album.isNotBlank()) 2 else 0) + (if (it.durationMs > 0) 1 else 0) }
            best.copy(downloaded = group.any { it.downloaded },
                folder = best.folder.ifBlank { group.firstOrNull { it.folder.isNotBlank() }?.folder.orEmpty() })
        }.sortedWith(compareBy<LocalMediaEntry>({ it.folder.lowercase(java.util.Locale.ROOT) },
            { it.name.lowercase(java.util.Locale.ROOT) }, { it.key }))
    fun visible(entries: List<LocalMediaEntry>, kind: LocalMediaKind, filter: LocalMediaFilter,
        query: String): List<LocalMediaEntry> = entries.filter {
        it.kind == kind && (filter != LocalMediaFilter.DOWNLOADS || it.downloaded) &&
            listOf(it.name,it.artist,it.album,it.folder).any { value -> value.contains(query.trim(), true) }
    }
    fun albumLabel(entry: LocalMediaEntry): String {
        val album = entry.album.ifBlank { entry.folder.trimEnd('/').substringAfterLast('/') }
            .ifBlank { "Без альбома" }
        return if (entry.artist.isBlank()) album else "$album · ${entry.artist}"
    }
    fun group(entry: LocalMediaEntry, filter: LocalMediaFilter): String = when (filter) {
        LocalMediaFilter.ALBUMS -> entry.albumKey ?: albumLabel(entry)
        LocalMediaFilter.ARTISTS -> entry.artist.ifBlank { "Неизвестный исполнитель" }
        LocalMediaFilter.FOLDERS -> entry.folder.ifBlank { "Выбранные файлы" }
        else -> ""
    }
}
