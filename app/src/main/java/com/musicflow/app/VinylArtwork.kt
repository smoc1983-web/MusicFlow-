package com.musicflow.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.flow.collectLatest

/** One clock for the active row and both player sizes. Only the record layer reads it. */
@Composable
internal fun rememberVinylAngle(mediaId: String, playing: Boolean): State<Float> {
    val angle = remember(mediaId) { mutableFloatStateOf(0f) }
    val motion = remember(mediaId) { VinylMotion() }
    val owner = LocalView.current.findViewTreeLifecycleOwner()
    LaunchedEffect(motion, playing, owner) {
        if (!playing || owner == null) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { (scale?.scaleFactor ?: 1f) > 0f }.collectLatest { enabled ->
                if (enabled) {
                    motion.pause()
                    while (true) withFrameNanos { angle.floatValue = motion.frame(it) }
                }
            }
        }
    }
    return angle
}

internal const val VINYL_WIDTH = 1.46f

@Composable
internal fun VinylArtwork(
    artwork: String?, angle: State<Float>, side: Dp, description: String
) {
    val image = if (artwork.isNullOrBlank()) null else key(artwork) {
        rememberAsyncImagePainter(artwork)
    }
    VinylSleeve(image, angle, side, description)
}

@Composable
internal fun VinylSleeve(
    image: Painter?, angle: State<Float>, side: Dp, description: String
) {
    val palette = LocalMusicFlowPalette.current
    val corners = RoundedCornerShape(minOf(20.dp, side * 0.12f))
    val disc = side * 0.94f
    Box(Modifier.size(side * VINYL_WIDTH, side)) {
        Box(
            Modifier.align(Alignment.CenterEnd).size(disc)
                .shadow(side * 0.028f, CircleShape)
                .background(Color(0xFF101116))
        ) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { rotationZ = angle.value }
                    .pressedVinyl(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(disc * 0.43f).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(palette.accent, palette.surface))),
                    contentAlignment = Alignment.Center
                ) {
                    if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.size(disc * 0.044f).background(Color.Black, CircleShape)
                        .border(0.7.dp, Color(0x80FFFFFF), CircleShape))
                }
            }
            // The light and the sleeve's shadow stay in place as the label rotates.
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                0.46f to Color(0xBC000000), 0.58f to Color.Transparent,
                0.92f to Color.Transparent, 1f to Color(0x16FFFFFF)
            )))
        }
        Box(
            Modifier.align(Alignment.CenterStart).size(side).shadow(side * 0.04f, corners)
                .background(palette.surface).border(0.7.dp, Color(0x26FFFFFF), corners),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.MusicNote, null, Modifier.size(side * 0.4f), tint = palette.accent)
            if (image != null) Image(image, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private fun Modifier.pressedVinyl() = drawWithCache {
    val radius = size.minDimension / 2f
    val dark = Color(0xFF0A0B0F)
    val shine = Brush.sweepGradient(
        0f to dark, 0.09f to Color(0xFF24262C), 0.13f to Color(0xFF535660),
        0.19f to Color(0xFF17191E), 0.29f to dark, 0.39f to Color(0xFF343740),
        0.49f to dark, 0.61f to Color(0xFF41444D), 0.66f to Color(0xFF1E2128),
        0.77f to dark, 0.89f to Color(0xFF272A32), 1f to dark
    )
    val count = (radius / 3.5f).toInt().coerceIn(8, 64)
    val groove = Stroke((radius * 0.5f / count).coerceAtLeast(0.6f))
    val rim = Stroke((radius * 0.006f).coerceAtLeast(0.8f))
    onDrawBehind {
        drawCircle(shine)
        repeat(count) { i ->
            val gap = i % 13 == 0
            drawCircle(if (gap) Color(0x38FFFFFF) else Color(0x73000000),
                radius * (0.49f + 0.47f * i / count), style = if (gap) rim else groove)
        }
        drawCircle(Color(0xB0000000), radius * 0.455f, style = Stroke(radius * 0.04f))
        drawCircle(Color(0x70FFFFFF), radius - rim.width, style = rim)
        drawCircle(Color(0xAA000000), radius * 0.975f, style = rim)
    }
}
