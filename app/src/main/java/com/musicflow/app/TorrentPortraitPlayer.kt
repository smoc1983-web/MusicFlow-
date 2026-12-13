package com.musicflow.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay

@Composable
internal fun TorrentPortraitPlayer(
    model: TorrentVideoUi, modifier: Modifier, player: Player? = null,
    playing: Boolean = false, failed: Boolean = false, wasReady: Boolean = false,
    onFullscreen: () -> Unit = {}, video: (@Composable () -> Unit)? = null,
    settings: @Composable () -> Unit = {}
) {
    val palette = LocalMusicFlowPalette.current
    Column(modifier.fillMaxWidth()) {
        TextButton(onClick = model.onCatalog, modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(32.dp)
                .background(palette.muted.copy(alpha = 0.1f), CircleShape).padding(5.dp), tint = palette.accent)
            Spacer(Modifier.width(8.dp))
            Text("К каталогу", color = palette.accent)
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(model.title, color = palette.foreground, fontWeight = FontWeight.Bold,
                    fontSize = 20.sp, lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                model.episode?.let { Text(it, color = palette.muted, fontSize = 14.sp) }
            }
            if (video != null) video() else Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .background(palette.surface.copy(alpha = 1f)))
            Column(Modifier.fillMaxWidth().background(palette.surface.copy(alpha = 1f), RoundedCornerShape(20.dp))
                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
                CinemaTransportBar(player.takeUnless { failed }, playing && !failed, onFullscreen, compact = true)
                TorrentStatus(model, player, failed, wasReady)
                if (model.series) EpisodeControls(model)
                FlowRow(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) { settings() }
                Spacer(Modifier.height(8.dp))
                DownloadActions(model)
            }
        }
    }
}

@Composable
private fun TorrentStatus(model: TorrentVideoUi, player: Player?, failed: Boolean, wasReady: Boolean) {
    val palette = LocalMusicFlowPalette.current
    var state by remember(player) { mutableIntStateOf(player?.playbackState ?: Player.STATE_IDLE) }
    var watching by remember(player) { mutableStateOf(player?.isPlaying == true) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) { state = playbackState }
            override fun onIsPlayingChanged(isPlaying: Boolean) { watching = isPlaying }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val waiting = !failed && state != Player.STATE_READY && state != Player.STATE_ENDED
    var prolonged by remember(waiting) { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) { delay(8000); prolonged = true }
    }
    val label = when {
        failed -> "Не удалось запустить"
        state == Player.STATE_ENDED -> "Просмотр завершён"
        state == Player.STATE_READY -> if (watching) "Идёт просмотр" else "Пауза"
        else -> TorrentVideoPolicy.waiting(wasReady, model.stats?.peers, model.stats?.received ?: 0L)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val tint = if (failed) MaterialTheme.colorScheme.error else palette.accent
        if (waiting) CircularProgressIndicator(Modifier.size(14.dp), color = tint, strokeWidth = 2.dp)
        else Box(Modifier.size(8.dp).background(tint, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label, Modifier.weight(1f), color = if (failed) tint else palette.foreground, fontSize = 14.sp)
        TextButton(onClick = { model.show(TorrentSheet.INFO) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("О потоке", color = palette.accent)
        }
    }
    if (failed || prolonged) RemoteButton("Повторить", model.onRetry, Modifier.fillMaxWidth(), Icons.Filled.Refresh)
}

@Composable
private fun EpisodeControls(model: TorrentVideoUi) {
    val palette = LocalMusicFlowPalette.current
    @Composable fun adjacent(delta: Int, label: String) {
        val target = model.videos.getOrNull(model.index + delta)
        TextButton(enabled = target != null, onClick = { target?.let(model.onSelect) },
            modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 3.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = palette.foreground)) {
            Text(label, fontSize = 14.sp)
        }
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        adjacent(-1, "Пред.")
        RemoteButton("Серии ${model.index + 1} из ${model.videos.size}",
            { model.show(TorrentSheet.FILES) }, Modifier.weight(1f), highlighted = true)
        adjacent(1, "След.")
    }
}

@Composable
private fun DownloadActions(model: TorrentVideoUi) {
    val label = if (model.series) "Скачать серию" else "Скачать фильм"
    val downloads = { model.show(TorrentSheet.DOWNLOADS) }
    if (model.saved) Text("Скачано", color = LocalMusicFlowPalette.current.accent, fontSize = 14.sp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val save = model.onDownload
        if (save == null) RemoteButton("Загрузки", downloads, Modifier.fillMaxWidth(), Icons.Filled.FolderOpen)
        else if (maxWidth.value / LocalDensity.current.fontScale < 296f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RemoteButton(label, save, Modifier.fillMaxWidth(), Icons.Filled.Download, true)
                RemoteButton("Загрузки", downloads, Modifier.fillMaxWidth(), Icons.Filled.FolderOpen)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RemoteButton(label, save, Modifier.weight(1.2f), Icons.Filled.Download, true)
                RemoteButton("Загрузки", downloads, Modifier.weight(1f), Icons.Filled.FolderOpen)
            }
        }
    }
}
