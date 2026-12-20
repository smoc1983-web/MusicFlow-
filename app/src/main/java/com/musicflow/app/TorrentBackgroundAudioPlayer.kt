package com.musicflow.app

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
internal fun TorrentBackgroundAudioPlayer(queue: TorrentAudioQueue, onList: () -> Unit,
    onStop: () -> Unit, onDownload: ((List<TorrentMediaFile>) -> Unit)?, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showTrackResumeDialog by remember { mutableStateOf(false) }
    if (showTrackResumeDialog) TrackResumeDialog(onDismiss = { showTrackResumeDialog = false })
    val player = queue.player
    val metadata = rememberTorrentMetadata(player)
    var index by remember(player) { mutableIntStateOf(player.currentMediaItemIndex) }
    var pos by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var playing by remember(player) { mutableStateOf(player.playWhenReady) }
    var error by remember(player) { mutableStateOf<String?>(null) }
    var buffering by remember(player) { mutableStateOf(false) }
    var dragging by remember(player) { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) {
            index = player.currentMediaItemIndex
            pos = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.coerceAtLeast(0L)
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            buffering = player.playbackState == Player.STATE_BUFFERING
            error = player.playerError?.let { it.errorCodeName + ": " + (it.cause?.message ?: it.message.orEmpty()).take(160) }
            delay(400L)
        }
    }
    val current = queue.files.getOrNull(index) ?: return
    var trip by remember(queue, onDownload != null) { mutableStateOf(false) }
    if (trip && onDownload != null) TorrentTripDialog(queue, index, pos, duration,
        player.playbackParameters.speed, { trip = false }, onDownload)
    val palette = LocalMusicFlowPalette.current
    Card(modifier.fillMaxWidth().seasonalGlass(14.dp),
        colors = if (palette.isFestive) CardDefaults.cardColors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = palette.foreground)
        else CardDefaults.cardColors()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TorrentCover(queue.catalog.coverEntry, metadata.artworkData, Modifier.size(96.dp), audio = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Музыка · Anacrolix", style = MaterialTheme.typography.labelMedium)
                    Text(metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: current.name,
                        style = MaterialTheme.typography.titleMedium, maxLines = 3)
                }
            }
            Text(queue.catalog.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            if (buffering) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Буферизация…") }
            Slider(value = dragging ?: (if (duration > 0) pos.toFloat()/duration else 0f).coerceIn(0f,1f),
                onValueChange = { dragging = it }, onValueChangeFinished = {
                    dragging?.let { if (duration > 0) player.seekTo((duration*it).toLong()) }
                    dragging = null
                }, enabled = duration > 0)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text((pos/1000).toString()+" сек.")
                IconButton(onClick = {
                    if (playing) player.pause() else {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                        player.play()
                    }
                }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (playing) "Пауза" else "Воспроизвести") }
                Text(if (duration > 0) (duration/1000).toString()+" сек." else "—")
            }
            TorrentPlayerTrackControls(TorrentPlayerNavigation(index,queue.files.size,
                if (index > 0) ({ TrackResumeSettings.select(context,player,player.previousMediaItemIndex) }) else null,
                if (index + 1 < queue.files.size) ({ TrackResumeSettings.select(context,player,player.nextMediaItemIndex) }) else null,
                onList, null), Modifier.fillMaxWidth())
            if (onDownload != null && queue.files.size > 1) {
                OutlinedButton(onClick = { trip = true }, modifier = Modifier.fillMaxWidth()) { Text("В дорогу") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDownload != null) IconButton(onClick = { onDownload(listOf(current)) }) {
                    Icon(Icons.Filled.Download,"Скачать трек")
                }
                TextButton(onClick = onStop) { Text("Остановить") }
                TextButton(onClick = { showTrackResumeDialog = true }) { Text("Начало трека") }
            }
            error?.let { Text(it,color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { player.prepare(); player.play() }) { Text("Повторить") } }
        }
    }
}
