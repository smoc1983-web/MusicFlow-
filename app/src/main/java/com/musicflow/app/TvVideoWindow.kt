package com.musicflow.app

import android.view.KeyEvent as AndroidKey
import android.view.ViewGroup
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private enum class TvControlPanel { Main, Scale, Quality, Sound }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun TvPicture(player: Player, scale: TvScale, size: VideoSize, awake: Boolean, windowed: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize(if (windowed) .76f else 1f).clipToBounds(),
        contentAlignment = Alignment.Center) {
        val original = if (scale == TvScale.Original) tvOriginal(size.width, size.height,
            size.pixelWidthHeightRatio, constraints.maxWidth, constraints.maxHeight) else null
        val frame = if (original == null) Modifier.fillMaxSize() else with(LocalDensity.current) {
            Modifier.size(original.first.toDp(), original.second.toDp())
        }
        AndroidView(factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setKeepContentOnPlayerReset(false)
            }
        }, modifier = frame, onRelease = { it.player = null }, update = {
            it.player = player
            it.keepScreenOn = awake
            it.resizeMode = if (scale == TvScale.Fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                else AspectRatioFrameLayout.RESIZE_MODE_FIT
        })
    }
}

@Composable
internal fun TvVideoWindow(
    player: Player, title: String, live: TvLiveSession?, resume: Long, onStart: (Long) -> Unit,
    failure: String?, onRetry: () -> Unit, onClose: () -> Unit,
    qualities: List<String>, quality: String, onQuality: (String) -> Unit,
    audio: List<String>, selectedAudio: String, onAudio: (String) -> Unit,
    extras: @Composable RowScope.() -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("tv_video", 0) }
    var scale by remember { mutableStateOf(TvScale.entries.firstOrNull {
        it.name == prefs.getString("scale", null)
    } ?: TvScale.Fit) }
    var windowed by remember { mutableStateOf(false) }
    var visible by remember(player) { mutableStateOf(true) }
    var panel by remember(player) { mutableStateOf(TvControlPanel.Main) }
    var interaction by remember(player) { mutableIntStateOf(0) }
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var seekable by remember(player) { mutableStateOf(false) }
    var playing by remember(player) { mutableStateOf(false) }
    var waiting by remember(player) { mutableStateOf(false) }
    var size by remember(player) { mutableStateOf(VideoSize.UNKNOWN) }
    val first = remember { FocusRequester() }
    val hidden = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val decision = resume > 0L && failure == null
    val fixed = failure != null || decision
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            seekable = player.isCurrentMediaItemSeekable && duration > 0
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            waiting = player.playbackState == Player.STATE_BUFFERING
            size = player.videoSize
            delay(300)
        }
    }
    var externalUnavailable by remember(player) { mutableStateOf(false) }
    fun toggle() {
        if (live?.needsRenewal == true) return
        if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }
    fun show(next: TvControlPanel) {
        visible = true
        panel = next
        interaction++
    }
    Dialog(onDismissRequest = {
        if (panel != TvControlPanel.Main && !fixed) show(TvControlPanel.Main) else onClose()
    }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.let(::hideCinemaSystemBars)
            onDispose { window?.let(::showCinemaSystemBars) }
        }
        val controls = visible || fixed
        TvWindowFocus(if (controls) first else hidden, Triple(panel, failure, decision))
        LaunchedEffect(interaction, player, fixed, visible) {
            if (!fixed && visible) {
                delay(5000L)
                visible = false
                panel = TvControlPanel.Main
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("tv-video").onPreviewKeyEvent {
            val code = it.nativeKeyEvent.keyCode
            if (code !in listOf(AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER,
                    AndroidKey.KEYCODE_DPAD_LEFT, AndroidKey.KEYCODE_DPAD_RIGHT,
                    AndroidKey.KEYCODE_DPAD_UP, AndroidKey.KEYCODE_DPAD_DOWN,
                    AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKey.KEYCODE_MEDIA_PLAY,
                    AndroidKey.KEYCODE_MEDIA_PAUSE)) return@onPreviewKeyEvent false
            if (it.type == KeyEventType.KeyDown) {
                interaction++
                if (!fixed && code in listOf(AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE,
                        AndroidKey.KEYCODE_MEDIA_PLAY, AndroidKey.KEYCODE_MEDIA_PAUSE)) {
                    visible = true
                    if (it.nativeKeyEvent.repeatCount == 0) when (code) {
                        AndroidKey.KEYCODE_MEDIA_PLAY -> if (live?.needsRenewal != true) player.play()
                        AndroidKey.KEYCODE_MEDIA_PAUSE -> player.pause()
                        else -> toggle()
                    }
                    return@onPreviewKeyEvent true
                }
                if (!controls) { visible = true; return@onPreviewKeyEvent true }
            }
            false
        }, contentAlignment = Alignment.Center) {
            TvPicture(player, scale, size, playing && failure == null, windowed)
            if (!controls) Box(Modifier.fillMaxSize().focusRequester(hidden).focusable())
            if (!fixed && !player.isPlaying && (waiting || !live?.status.isNullOrEmpty())) {
                Text(live?.status?.takeIf { it.isNotBlank() } ?: "Буферизация…",
                    Modifier.background(night.copy(.88f), corners).padding(18.dp), color = cream, fontSize = 21.sp)
            }
            if (controls) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(night.copy(.90f))
                    .padding(horizontal = 26.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), color = cream, fontSize = 24.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (live != null && player.isPlaying && failure == null)
                        Text("● В эфире", color = Color(0xFFFF867C), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(night.copy(.96f))
                    .padding(22.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    val primary = Modifier.focusRequester(first)
                    when {
                        failure != null -> {
                            Text(failure, color = cream, fontSize = 20.sp, maxLines = 2)
                            if (externalUnavailable) Text("Откройте smotrim.ru/channel/3 в браузере",color = honey)
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TvControl("Повторить", primary, Icons.Default.Refresh, onClick = onRetry)
                                live?.officialPage?.let { address ->
                                    TvControl("Открыть в Смотрим",icon = Icons.Default.OpenInNew) {
                                        externalUnavailable = runCatching {
                                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse(address)))
                                        }.isFailure
                                    }
                                }
                                if (live != null) TvControl("Сменить источник") { live.switch(player,scope) }
                                TvControl("К каталогу", onClick = onClose)
                            }
                        }
                        decision -> {
                            Text("Продолжить с " + tvTime(resume) + "?", fontSize = 22.sp, color = cream)
                            Row {
                                TvControl("Продолжить", primary, Icons.Default.PlayArrow) { onStart(resume) }
                                TvControl("Сначала") { onStart(0L) }
                            }
                        }
                        panel != TvControlPanel.Main -> {
                            val options = when (panel) {
                                TvControlPanel.Scale -> TvScale.entries.map { it.label }
                                TvControlPanel.Quality -> listOf("Авто") + qualities
                                else -> listOf("Авто") + audio
                            }
                            val selected = when (panel) {
                                TvControlPanel.Scale -> scale.label
                                TvControlPanel.Quality -> quality
                                else -> selectedAudio
                            }
                            val index = options.indexOf(selected).coerceAtLeast(0)
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                options.forEachIndexed { i, label ->
                                    TvControl(label, if (i == index) primary else Modifier, selected = i == index) {
                                        when (panel) {
                                            TvControlPanel.Scale -> {
                                                scale = TvScale.entries[i]
                                                prefs.edit().putString("scale",scale.name).apply()
                                            }
                                            TvControlPanel.Quality -> onQuality(label)
                                            else -> onAudio(label)
                                        }
                                        show(TvControlPanel.Main)
                                    }
                                }
                            }
                        }
                        else -> {
                            if (seekable) {
                                LinearProgressIndicator(progress = { (position.toFloat() / duration).coerceIn(0f,1f) },
                                    modifier = Modifier.fillMaxWidth().height(7.dp), color = honey, trackColor = Color.DarkGray)
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                if (live?.canStep == true) TvControl("Канал −") { live.step(-1) }
                                if (seekable) TvControl("−10 с") { player.seekTo((position - 10000).coerceAtLeast(0)) }
                                TvControl(if (playing) "Пауза" else "Играть", primary,
                                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, onClick = ::toggle)
                                if (seekable) TvControl("+10 с") { player.seekTo((position + 10000).coerceAtMost(duration)) }
                                if (live?.canStep == true) TvControl("Канал +") { live.step(1) }
                                Spacer(Modifier.weight(1f))
                                if (seekable) Text(tvTime(position) + " / " + tvTime(duration), color = cream, fontSize = 18.sp)
                                TvControl("К каталогу", icon = Icons.Default.ArrowBack, onClick = onClose)
                            }
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically) {
                                TvControl(scale.label, icon = Icons.Default.AspectRatio) { show(TvControlPanel.Scale) }
                                if (qualities.isNotEmpty()) TvControl("Качество · $quality") { show(TvControlPanel.Quality) }
                                if (audio.size > 1) TvControl("Звук · $selectedAudio") { show(TvControlPanel.Sound) }
                                TvControl(if (windowed) "На весь экран" else "В окне") { windowed = !windowed }
                                extras()
                            }
                        }
                    }
                }
            }
        }
    }
}
