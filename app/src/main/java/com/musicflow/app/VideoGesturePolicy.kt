package com.musicflow.app

import kotlin.math.abs

internal enum class VideoEdgeControl { BRIGHTNESS, VOLUME }

internal object VideoGesturePolicy {
    fun edge(x: Float, y: Float, width: Int, height: Int): VideoEdgeControl? {
        if (width <= 0 || height <= 0 || y < height * .10f || y > height * .84f) return null
        return when {
            x >= 0f && x <= width * .25f -> VideoEdgeControl.BRIGHTNESS
            x >= width * .75f && x <= width -> VideoEdgeControl.VOLUME
            else -> null
        }
    }

    fun vertical(dx: Float, dy: Float, slop: Float): Boolean =
        abs(dy) > slop && abs(dy) > abs(dx) * 1.25f

    fun level(initial: Float, startY: Float, y: Float, height: Int, min: Float = 0f): Float =
        if (height <= 0) initial.coerceIn(min, 1f)
        else (initial + (startY - y) / height * 1.5f).coerceIn(min, 1f)
}
