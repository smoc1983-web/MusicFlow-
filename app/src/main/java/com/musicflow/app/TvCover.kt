package com.musicflow.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import kotlinx.coroutines.delay

/** Try the actual provider image first. Missing metadata and failed decoding
 * both fall back to verified recording matches. Never send local titles out. */
@Composable
internal fun TvCover(id: String, artist: String, title: String, provided: String?,
    side: Dp = 48.dp, angle: State<Float>? = null) {
    key(id, artist, title, provided) {
        if (id.startsWith("radio:")) {
            val context = LocalContext.current
            var logo by remember { mutableStateOf(provided) }
            LaunchedEffect(Unit) {
                val station = RussianRadioStation(id.removePrefix("radio:"),title,"",provided,"","",0)
                logo = RadioArtworkCatalog.resolve(context,station) ?: provided
            }
            RadioStationArtwork(title,logo,Modifier.size(side))
        } else {
            TvRecordingCover(id,artist,title,provided,side,angle)
        }
    }
}

@Composable
private fun TvRecordingCover(id: String, artist: String, title: String, provided: String?,
    side: Dp, angle: State<Float>?) {
    val context = LocalContext.current
    val original = remember { tvCovers(id, provided, null).firstOrNull() }
    var candidate by remember { mutableStateOf(original) }
    val image = candidate?.let { url ->
        key(url) {
            val request = remember(url, side) {
                ImageRequest.Builder(context).data(url).size(if (side > 90.dp) 800 else 180).build()
            }
            rememberAsyncImagePainter(request, imageLoader = LocalTvImages.current ?: context.imageLoader)
        }
    }
    val failed = image?.state is AsyncImagePainter.State.Error
    LaunchedEffect(failed) {
        if (candidate != null && !failed) return@LaunchedEffect
        if (id.startsWith("local:") || candidate != original) return@LaunchedEffect
        if (angle == null) delay(300) // Skip rows passing quickly on the remote.
        val backup = CoverLookup.resolve(context, artist, title, null)
        candidate = tvCovers(id, null, backup).firstOrNull { it != original }
    }
    if (angle != null) {
        VinylSleeve(image.takeUnless { failed }, angle, side, "Обложка")
    } else {
        Box(Modifier.size(side).clip(corners).background(night), contentAlignment = Alignment.Center) {
            if (image?.state !is AsyncImagePainter.State.Success) Icon(Icons.Default.MusicNote,null,tint = honey)
            if (image != null) Image(image, "Обложка", Modifier.fillMaxSize()
                .then(if (image.state is AsyncImagePainter.State.Success) Modifier.testTag("tv-cover-ready") else Modifier),
                contentScale = ContentScale.Crop)
        }
    }
}

@Composable
internal fun TvNow.sleeve(size: Dp) = TvCover(id, artist, title, art, size, angle)

/** One shared decoder for TV logos and film posters. Keep the placeholder
 * until a real bitmap is ready and retry a failed request only once. */
internal val LocalTvImages = staticCompositionLocalOf<coil.ImageLoader?> { null }

@Composable
internal fun TvNetworkImage(raw: String?, description: String, scale: ContentScale, fallback: @Composable () -> Unit) {
    val url = remember(raw) { tvImageAddress(raw) }
    if (url == null) {
        fallback()
        return
    }
    val loader = LocalTvImages.current ?: LocalContext.current.imageLoader
    key(url) {
        var attempt by remember { mutableIntStateOf(0) }
        val painter = key(attempt) { rememberAsyncImagePainter(url, imageLoader = loader) }
        val failed = painter.state is AsyncImagePainter.State.Error
        LaunchedEffect(failed) {
            if (failed && attempt == 0) {
                delay(1200)
                attempt++
            }
        }
        val ready = painter.state is AsyncImagePainter.State.Success
        if (!ready) fallback()
        Image(painter,if (ready) description else null,Modifier.fillMaxSize()
            .then(if (ready) Modifier.testTag("tv-art-ready") else Modifier),contentScale = scale)
    }
}
