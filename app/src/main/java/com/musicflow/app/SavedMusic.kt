package com.musicflow.app

import java.net.URI

internal const val QUEUE_SNAPSHOT_SIZE = 120

/** Limit the persisted payload while retaining both neighbors of the playing song. */
internal fun queueSnapshotRange(size: Int, index: Int): IntRange {
    val length = minOf(size, QUEUE_SNAPSHOT_SIZE)
    val start = (index - length / 2).coerceIn(0, size - length)
    return start until start + length
}

internal fun restoredQueueIndex(ids: List<String>, selectedId: String?, index: Int): Int {
    if (ids.isEmpty()) return 0
    if (selectedId != null && ids.getOrNull(index) != selectedId) {
        ids.indexOf(selectedId).takeIf { it >= 0 }?.let { return it }
    }
    return index.coerceIn(ids.indices)
}

internal fun validSavedTrack(id: String, uri: String): Boolean = when (id.substringBefore(':')) {
    "local" -> id == "local:$uri" && uri.startsWith("content://") &&
        !runCatching { URI(uri).authority }.getOrNull().isNullOrBlank()
    "chart" -> ChartPlaylistQueue.parse(uri) != null || validOnlineStream(uri)
    "zaycev", "mailru" -> validOnlineStream(uri)
    else -> false
}

// A successful source switch keeps the original queue ID.
private fun validOnlineStream(uri: String): Boolean {
    if (ChartClipSource.fromUri(uri) != null) return true
    if (Regex("zaycev://track/[0-9]{1,16}").matches(uri)) return true
    if (!uri.startsWith("https://")) return false
    val host = runCatching { URI(uri).host?.lowercase() }.getOrNull() ?: return false
    return host == "my.mail.ru" || host.endsWith(".my.mail.ru") ||
        host == "zaycev.net" || host.endsWith(".zaycev.net")
}
