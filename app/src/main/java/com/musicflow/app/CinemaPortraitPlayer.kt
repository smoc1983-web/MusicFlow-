package com.musicflow.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay

// Only the five fixed-width bottom labels need a cap. Keep the requested font
// scale for the film, settings, and all touch controls above the navigation.
@Composable
internal fun cinemaNavigationDensity(expanded: Boolean): Density {
    val density = LocalDensity.current
    return if (expanded && density.fontScale > 1.1f) Density(density.density, 1.1f) else density
}

/** The movie and its controls scroll together inside the space above the app navigation. */
@Composable
internal fun CinemaPortraitPlayer(
    modifier: Modifier, title: String, subtitle: String?,
    player: Player, playbackRequested: Boolean,
    onCatalog: () -> Unit, onFullscreen: () -> Unit,
    onDownload: (() -> Unit)?, onDownloads: () -> Unit,
    video: @Composable () -> Unit, settings: @Composable () -> Unit,
    episodes: (@Composable () -> Unit)? = null
) {
    val palette = LocalMusicFlowPalette.current
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onCatalog, contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier.weight(1f, fill = false)) {
                Icon(Icons.Filled.ArrowBack, null, Modifier.size(32.dp)
                    .background(palette.muted.copy(alpha = 0.1f), CircleShape).padding(5.dp),
                    tint = palette.accent)
                Spacer(Modifier.width(8.dp))
                Text("К каталогу", color = palette.accent)
            }
            Text("MusicFlow", color = palette.foreground, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 4.dp))
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 5.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge,
                    color = palette.foreground, fontWeight = FontWeight.Bold)
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                }
            }
            video()
            Column(Modifier.fillMaxWidth().musicFlowGlass(palette, 20.dp)
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaTransportBar(player, playbackRequested, onFullscreen, compact = episodes != null)
                episodes?.invoke()
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    settings()
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (onDownload != null && maxWidth.value / LocalDensity.current.fontScale < 264f) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RemoteButton("Скачать", onDownload, Modifier.fillMaxWidth(), Icons.Filled.Download, true)
                            RemoteButton("Загрузки", onDownloads, Modifier.fillMaxWidth(), Icons.Filled.FolderOpen)
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (onDownload != null) {
                                RemoteButton("Скачать", onDownload, Modifier.weight(1f), Icons.Filled.Download, true)
                            }
                            RemoteButton("Загрузки", onDownloads, Modifier.weight(1f), Icons.Filled.FolderOpen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RemoteButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, highlighted: Boolean = false, selection: String? = null
) {
    val palette = LocalMusicFlowPalette.current
    val accent = if (highlighted) palette.accent else palette.foreground
    OutlinedButton(onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            if (selection != null) stateDescription = selection
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = if (highlighted) 0.5f else 0.18f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = accent.copy(alpha = if (highlighted) 0.11f else 0.035f),
            contentColor = accent),
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp)) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = if (icon == null) 14.sp else 15.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CinemaTransportBar(player: Player?, playing: Boolean, onFullscreen: () -> Unit, compact: Boolean = false) {
    val palette = LocalMusicFlowPalette.current
    var duration by remember(player) { mutableLongStateOf(player?.duration ?: -1L) }
    var position by remember(player) { mutableLongStateOf(player?.currentPosition ?: 0L) }
    var seekable by remember(player) { mutableStateOf(player?.isCurrentMediaItemSeekable == true) }
    var scrub by remember(player) { mutableStateOf<Float?>(null) }
    LaunchedEffect(player, playing) {
        if (player == null) return@LaunchedEffect
        while (true) {
            duration = player.duration
            position = player.currentPosition.coerceAtLeast(0L)
            seekable = player.isCurrentMediaItemSeekable
            delay(if (playing) 300 else 800)
        }
    }
    val canSeek = duration > 0 && seekable
    fun seek(delta: Long) {
        if (player == null || !player.isCurrentMediaItemSeekable) return
        position = CinemaTransport.target(player.currentPosition, duration, delta)
        player.seekTo(position)
    }
    val progress = scrub ?: if (canSeek) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column {
        Box(Modifier.fillMaxWidth()) {
            Slider(value = progress, onValueChange = { scrub = it },
                onValueChangeFinished = {
                    scrub?.let {
                        if (canSeek && player?.isCurrentMediaItemSeekable == true) {
                            position = (it * duration).toLong().coerceIn(0L, duration)
                            player.seekTo(position)
                        }
                    }
                    scrub = null
                }, enabled = canSeek, modifier = Modifier.fillMaxWidth().testTag("cinema-scrubber"),
                thumb = { Box(Modifier.size(12.dp).background(palette.accent, CircleShape)) },
                track = {
                    Box(Modifier.fillMaxWidth().height(4.dp)
                        .background(palette.foreground.copy(alpha = 0.24f), CircleShape)) {
                        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(palette.accent, CircleShape))
                    }
                })
            Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp).padding(top = if (compact) 29.dp else 48.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(CinemaTransport.time(scrub?.let { (it * duration).toLong() } ?: position),
                    Modifier.testTag("cinema-position"), color = palette.foreground, style = MaterialTheme.typography.labelMedium)
                Text(CinemaTransport.time(if (duration > 0) duration else -1), Modifier.testTag("cinema-duration"),
                    color = palette.muted, style = MaterialTheme.typography.labelMedium)
            }
        }
        val seekSize = minOf(16f, 19f / LocalDensity.current.fontScale).sp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                TextButton(onClick = { seek(-5000L) }, enabled = canSeek, contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.foreground)) {
                    Text("−5 с", fontSize = seekSize, fontWeight = FontWeight.Bold)
                }
            }
            FilledIconButton(enabled = player != null, onClick = {
                if (player == null) return@FilledIconButton
                if (playing) player.pause() else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.play()
                }
            }, modifier = Modifier.size(if (compact) 60.dp else 64.dp), colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = palette.accent, contentColor = palette.background)) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (playing) "Пауза видео" else "Воспроизвести видео", Modifier.size(34.dp))
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { seek(15000L) }, modifier = Modifier.weight(1f),
                    enabled = canSeek, contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = palette.foreground)) {
                    Text("+15 с", fontSize = seekSize, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onFullscreen, enabled = player != null) {
                    Icon(Icons.Filled.Fullscreen, "На весь экран", Modifier.size(28.dp),
                        tint = if (player == null) palette.muted.copy(alpha = 0.4f) else palette.accent)
                }
            }
        }
    }
}
