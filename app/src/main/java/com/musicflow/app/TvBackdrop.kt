package com.musicflow.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

internal val MusicFlowStyle.scene: String
    get() = when (this) {
        MusicFlowStyle.OBSIDIAN_GLASS -> "obsidian"
        MusicFlowStyle.ARCTIC_CRYSTAL -> "arctic"
        MusicFlowStyle.PEARL_VISION -> "pearl"
        MusicFlowStyle.EMERALD_FLOW -> "emerald"
        MusicFlowStyle.SOLAR_GLASS -> "solar"
        MusicFlowStyle.CHRISTMAS_FIREPLACE -> "winter"
    }

/** Decode the selected picture once for the catalogue and its player dialog.
 * Small overview images use a sampled decode, never a full gallery in RAM. */
@Composable
internal fun rememberTvScene(style: MusicFlowStyle, sample: Int = 1): ImageBitmap? {
    val assets = LocalContext.current.applicationContext.assets
    return key(style, sample) {
        val image by produceState<ImageBitmap?>(null, assets) {
            value = withContext(Dispatchers.IO) {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inScaled = false
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                try {
                    assets.open("scenes/" + style.scene + ".webp").use { stream ->
                        BitmapFactory.decodeStream(stream, null, options)?.asImageBitmap()
                    }
                } catch (_: IOException) {
                    AppDiagnostics.warning("TV", "Theme image unavailable")
                    null
                }
            }
        }
        image
    }
}

@Composable
internal fun TvBackdrop(home: Boolean, style: MusicFlowStyle, image: ImageBitmap?) {
    val palette = LocalMusicFlowPalette.current
    val base = palette.background
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.gradientTop, palette.gradientBottom)))) {
        if (image == null) return@Box
        // At 1920x1080 this occupies 1651x929 pixels within the 1672x941 master.
        Image(image, null, Modifier.align(Alignment.TopEnd).fillMaxWidth(.86f)
            .aspectRatio(16f / 9f).testTag("tv-scene-" + style.scene),
            contentScale = ContentScale.Fit, filterQuality = if (LocalTvLite.current) FilterQuality.Low else FilterQuality.High)
        if (LocalTvLite.current) {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                listOf(base, base.copy(alpha = if (home) .42f else .82f)))))
            return@Box
        }
        Box(Modifier.fillMaxSize()
            .background(Brush.horizontalGradient(
                .18f to base, .38f to base.copy(alpha = .88f),
                .52f to base.copy(alpha = .57f), .72f to Color.Transparent))
            .background(Brush.verticalGradient(
                0f to base.copy(alpha = .55f), .13f to Color.Transparent,
                .46f to Color.Transparent, .67f to base.copy(alpha = .70f), .85f to base)))
        if (!home) Box(Modifier.fillMaxSize().background(base.copy(alpha = .68f)))
    }
}
