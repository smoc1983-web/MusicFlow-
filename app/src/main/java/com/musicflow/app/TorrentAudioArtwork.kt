package com.musicflow.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Observe the same metadata as the system media panel. */
@Composable
internal fun rememberTorrentMetadata(player: Player): MediaMetadata {
    var metadata by remember(player) { mutableStateOf(player.mediaMetadata) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(value: MediaMetadata) { metadata = value }
        }
        player.addListener(listener)
        metadata = player.mediaMetadata
        onDispose { player.removeListener(listener) }
    }
    return metadata
}

internal fun decodeTorrentCover(bytes: ByteArray?): ImageBitmap? {
    if (bytes == null || bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) return null
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    if (opts.outWidth !in 1..16000 || opts.outHeight !in 1..16000) return null
    var sample = 1
    while (opts.outWidth / sample > 768 || opts.outHeight / sample > 768) sample *= 2
    opts.inJustDecodeBounds = false
    opts.inSampleSize = sample
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
}

@Composable
internal fun TorrentCover(entry: TorrentHomeEntry?, embedded: ByteArray? = null,
    modifier: Modifier = Modifier, audio: Boolean = entry?.kind == TorrentMediaKind.AUDIO) {
    val tv = androidx.compose.ui.platform.LocalContext.current.isMusicFlowTv
    val revision = if (tv) TvImageHealth.refresh.collectAsState().value else 0
    val bitmap by key(entry,embedded,revision) { produceState<ImageBitmap?>(null) {
        value = withContext(Dispatchers.Default) { decodeTorrentCover(embedded) }
            ?: entry?.let { row ->
                val data = TorrentHomeCatalog.cover(row)
                withContext(Dispatchers.Default) { decodeTorrentCover(data) }
            }
        if (tv) TvImageHealth.report(TvArt.Torrents,if (value == null) "Нет доступной картинки" else null)
    } }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center) {
        val cover = bitmap
        if (cover != null) Image(cover, "Обложка торрента", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(if (audio) Icons.Filled.MusicNote else Icons.Filled.Movie, null,
            tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun TorrentAudioMiniPlayer(queue: TorrentAudioQueue, onExpand: () -> Unit,
    onStop: () -> Unit, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val player = queue.player
    val metadata = rememberTorrentMetadata(player)
    var index by remember(player) { mutableIntStateOf(player.currentMediaItemIndex) }
    var playing by remember(player) { mutableStateOf(player.playWhenReady) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                index = player.currentMediaItemIndex
                playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val current = queue.files.getOrNull(index) ?: return
    val palette = LocalMusicFlowPalette.current
    Surface(modifier.fillMaxWidth().seasonalGlass(16.dp, playing).testTag("torrent-mini-player"), shape = RoundedCornerShape(16.dp),
        color = if (palette.isFestive) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (palette.isFestive) 0.dp else 2.dp) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                TorrentCover(queue.catalog.coverEntry, metadata.artworkData,
                    Modifier.size(48.dp).clickable(onClick = onExpand), audio = true)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f).clickable(onClick = onExpand)) {
                    Text(metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: current.name,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(queue.catalog.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            IconButton(onClick = onExpand) {
                Icon(Icons.Filled.KeyboardArrowUp, "Открыть торрент-плеер")
            }
            IconButton(onClick = {
                if (playing) player.pause() else {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                    player.play()
                }
            }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Пауза торрента" else "Играть торрент") }
            IconButton(onClick = { TrackResumeSettings.select(context,player,player.nextMediaItemIndex) }, enabled = index + 1 < queue.files.size) {
                Icon(Icons.Filled.SkipNext, "Следующий торрент-трек")
            }
            IconButton(onClick = onStop) { Icon(Icons.Filled.Close, "Остановить торрент") }
        }
    }
}
