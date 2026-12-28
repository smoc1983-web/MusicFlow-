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
import coil.request.CachePolicy
import coil.network.HttpException
import kotlinx.coroutines.delay

/** Try the actual provider image first. Missing metadata and failed decoding
 * both fall back to verified recording matches. Never send local titles out. */
@Composable
internal fun TvCover(id: String, artist: String, title: String, provided: String?,
    side: Dp = 48.dp, angle: State<Float>? = null) {
    val revision by TvImageHealth.refresh.collectAsState()
    key(id, artist, title, provided, revision) {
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
    val local = id.startsWith("local:")
    val group = if (local) TvArt.Local else TvArt.Music
    val image = candidate?.let { url ->
        key(url) { tvPainter(url,group,if (side > 90.dp) 800 else 180) }
    }
    val failed = image?.state is AsyncImagePainter.State.Error
    LaunchedEffect(failed, candidate) {
        if (candidate != null && !failed) return@LaunchedEffect
        if (local) {
            if (candidate == null) TvImageHealth.report(group,"Нет обложки файла")
            return@LaunchedEffect
        }
        if (candidate != original) return@LaunchedEffect
        if (angle == null) delay(300)
        val backup = CoverLookup.resolve(context, artist, title, null)
        val next = tvCovers(id, null, backup).firstOrNull { it != original }
        if (next != null) candidate = next
        else if (original == null) TvImageHealth.report(group,"Нет совпадения")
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

internal val LocalTvImages = staticCompositionLocalOf<coil.ImageLoader?> { null }

/** Skip both caches on retry: a cached HTML response can have HTTP 200.
 * Do not turn a persistent failure into an infinite recomposition loop. */
@Composable
private fun tvPainter(url: String, group: TvArt, pixels: Int): AsyncImagePainter? {
    val context = LocalContext.current
    val loader = LocalTvImages.current ?: context.imageLoader
    val target = if (LocalTvLite.current) (pixels / 2).coerceIn(96,400) else pixels
    var attempt by remember { mutableIntStateOf(0) }
    val painter = key(attempt) {
        val request = remember(url,target) {
            ImageRequest.Builder(context).data(url).size(target).allowHardware(false)
                .apply {
                    if (url.startsWith("https://")) {
                        setHeader("User-Agent","Mozilla/5.0 (Linux; Android TV) MusicFlow/0.8.3")
                        setHeader("Accept","image/webp,image/jpeg,image/png,image/svg+xml,image/*;q=0.8")
                    }
                    if (attempt > 0) {
                        diskCachePolicy(CachePolicy.DISABLED)
                        memoryCachePolicy(CachePolicy.WRITE_ONLY)
                    }
                }.build()
        }
        rememberAsyncImagePainter(request,imageLoader = loader)
    }
    val state = painter.state
    val cause = (state as? AsyncImagePainter.State.Error)?.result?.throwable
    val code = (cause as? HttpException)?.response?.code
    val retry = cause != null && group != TvArt.Local && tvRetryImage(code,attempt)
    LaunchedEffect(state) {
        if (state is AsyncImagePainter.State.Success) TvImageHealth.report(group)
        if (cause != null) {
            TvImageHealth.report(group,tvImageProblem(cause,code))
            if (retry) {
                delay(950)
                attempt++
            }
        }
    }
    return if (retry) null else painter
}

@Composable
internal fun TvNetworkImage(raw: String?, description: String, scale: ContentScale, group: TvArt,
    alternate: String? = null, pixels: Int = 200, fallback: @Composable () -> Unit) {
    val revision by TvImageHealth.refresh.collectAsState()
    key(raw, alternate, revision) {
        val urls = remember { listOfNotNull(tvImageAddress(raw),tvImageAddress(alternate)).distinct() }
        var index by remember { mutableIntStateOf(0) }
        val url = urls.getOrNull(index)
        if (url == null) {
            LaunchedEffect(Unit) { TvImageHealth.report(group,"Нет адреса") }
            fallback()
        } else {
            val painter = key(url) { tvPainter(url,group,pixels) }
            val ready = painter?.state is AsyncImagePainter.State.Success
            if (painter?.state is AsyncImagePainter.State.Error && index < urls.lastIndex) {
                LaunchedEffect(url) { index++ }
            }
            if (!ready) fallback()
            if (painter != null) Image(painter,if (ready) description else null,Modifier.fillMaxSize()
                .then(if (ready) Modifier.testTag("tv-art-ready") else Modifier),contentScale = scale)
        }
    }
}
