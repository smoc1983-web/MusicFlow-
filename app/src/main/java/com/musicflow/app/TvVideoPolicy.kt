package com.musicflow.app

import kotlin.math.roundToInt

/** All callbacks run on the Media3 application looper (main). A disposed
 * previous screen must never release the player which replaced it. */
internal class TvOwner<T : Any>(private val stop: (T) -> Unit) {
    private var active: T? = null
    fun take(next: T) {
        val previous = active
        if (previous === next) return
        active = next
        if (previous != null) stop(previous)
    }
    fun release(previous: T) {
        if (active === previous) active = null
    }
}

internal enum class TvScale(val label: String) {
    Fit("По размеру экрана"), Fill("Заполнение"), Original("Оригинальный размер")
}

internal fun tvOriginal(w: Int, h: Int, pixelRatio: Float, maxW: Int, maxH: Int): Pair<Int, Int>? {
    if (w <= 0 || h <= 0 || maxW <= 0 || maxH <= 0) return null
    val width = w * (pixelRatio.takeIf { it.isFinite() && it > 0 } ?: 1f)
    val scale = minOf(1f, maxW / width, maxH.toFloat() / h)
    return (width * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
}

internal class TvRetryPlan {
    private var retries = 0
    private var switches = 0
    fun delayMs(temporary: Boolean): Long? {
        if (!temporary || retries >= 2) return null
        return if (retries++ == 0) 1200L else 3000L
    }
    fun nextSource(): Boolean {
        if (switches >= 2) return false
        switches++
        return true
    }
}

internal fun tvSameChannel(title: String, epg: String?, other: String, otherEpg: String?): Boolean {
    if (!epg.isNullOrBlank() && !otherEpg.isNullOrBlank() &&
        epg !in setOf("-", "0")) return epg.trim().equals(otherEpg.trim(), true)
    val name = title.trim()
    return name.isNotEmpty() && !name.equals("Без названия", true) &&
        !name.matches(Regex("Канал [0-9]+")) && name.equals(other.trim(), true)
}

internal fun tvLinkExpired(url: String, nowSeconds: Long = System.currentTimeMillis() / 1000): Boolean {
    val query = url.substringBefore('#').substringAfter('?', "")
    return query.split('&').any { arg ->
        val key = arg.substringBefore('=')
        val time = arg.substringAfter('=',"").toLongOrNull() ?: return@any false
        (key == "expire" || key == "e") && time in 1..nowSeconds
    }
}

internal fun tvBroadcasterPage(title: String, builtIn: Boolean): String? =
    if (builtIn && title.trim().equals("Россия 24", ignoreCase = true)) "https://smotrim.ru/channel/3" else null
