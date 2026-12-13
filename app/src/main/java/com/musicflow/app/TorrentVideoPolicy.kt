package com.musicflow.app

internal object TorrentVideoPolicy {
    fun waiting(wasReady: Boolean, peers: Int?, received: Long) = when {
        wasReady -> "Буферизация"
        peers == null -> "Подготовка видео"
        peers == 0 && received == 0L -> "Ищем источники"
        else -> "Готовим видео"
    }

    private val seasonEpisode = Regex("""(?i)(?:^|[ ._-])S(\d{1,2})[ ._-]*E(\d{1,3})(?!\d)""")
    private val episodeNumber = Regex("""(?i)(?:^|[ ._-])(?:серия|episode|ep?)[ ._-]*(\d{1,3})(?!\d)""")

    fun title(known: String?, root: String, file: String, multiple: Boolean): String {
        if (!known.isNullOrBlank()) return known.trim()
        val name = if (multiple) root else file.substringBeforeLast('.')
        return name.replace('_', ' ').trim().ifBlank { file }
    }

    fun episode(file: String, index: Int, count: Int): String? {
        seasonEpisode.find(file)?.groupValues?.let {
            return "Сезон ${it[1].toInt()} · Серия ${it[2].toInt()}"
        }
        episodeNumber.find(file)?.groupValues?.let { return "Серия ${it[1].toInt()}" }
        return if (count > 1) "Серия ${index + 1} из $count" else null
    }

    fun parent(path: String) = path.substringBeforeLast('/', "")

    fun folders(paths: List<String>, dir: String): List<String> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        return paths.asSequence().filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }
            .filter { '/' in it }.map { prefix + it.substringBefore('/') }.distinct().toList()
    }
}
