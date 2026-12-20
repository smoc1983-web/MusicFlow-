package com.musicflow.app

import java.util.UUID

internal fun musicBookmarkKey(id: String, artist: String, title: String): String? {
    if (id.isBlank() || id.startsWith("radio:") || id.startsWith("ruvideo:")) return null
    val identity = listOf(id, artist, title).joinToString("\u0000")
    return "point_" + UUID.nameUUIDFromBytes(identity.toByteArray(Charsets.UTF_8))
}

internal fun validBookmark(position: Long, duration: Long): Long? =
    position.takeIf { it >= 0L && it < duration }

internal fun musicLoadingHint(local: Boolean, network: Boolean?, position: Long): String = when {
    !local && network == false -> "Ожидание сети…"
    position > 0L || local -> "Буферизация…"
    else -> "Подключение…"
}

internal fun musicSourcePlayable(enabled: Boolean, preview: Boolean, onPreview: (() -> Unit)? = null): Boolean {
    if (preview) onPreview?.invoke()
    return enabled && !preview
}
