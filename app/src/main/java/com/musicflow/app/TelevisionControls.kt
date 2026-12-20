package com.musicflow.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal val honey: Color @Composable get() = LocalMusicFlowPalette.current.accent
internal val cream: Color @Composable get() = LocalMusicFlowPalette.current.foreground
internal val night: Color @Composable get() = LocalMusicFlowPalette.current.background
internal val quiet: Color @Composable get() = LocalMusicFlowPalette.current.muted
internal val panelTint: Color @Composable get() = LocalMusicFlowPalette.current.surface.copy(alpha = .96f)
internal val corners = RoundedCornerShape(10.dp)

internal fun TvPage.symbol() = when (this) {
    TvPage.Home -> Icons.Default.Home
    TvPage.Search -> Icons.Default.Search
    TvPage.Music -> Icons.Default.MusicNote
    TvPage.Radio -> Icons.Default.Radio
    TvPage.Cinema -> Icons.Default.Movie
    TvPage.Channels -> Icons.Default.Tv
    TvPage.Torrents -> Icons.Default.Download
    TvPage.Favorites -> Icons.Default.FavoriteBorder
    TvPage.Settings -> Icons.Default.Settings
    TvPage.Queue -> Icons.Default.QueueMusic
    TvPage.History -> Icons.Default.History
    TvPage.Collections -> Icons.Default.LibraryMusic
    TvPage.Popular -> Icons.Default.Whatshot
    TvPage.Fresh -> Icons.Default.NewReleases
    TvPage.Local -> Icons.Default.FolderOpen
    TvPage.Themes -> Icons.Default.Palette
    TvPage.Chart -> Icons.Default.BarChart
    TvPage.Genres -> Icons.Default.LibraryMusic
    else -> Icons.Default.PlayArrow
}

@Composable
internal fun TvClock() {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = LocalTime.now() } }
    Text(now.format(DateTimeFormatter.ofPattern("HH:mm")), color = cream, fontSize = 14.sp)
}

@Composable
internal fun TvControl(label: String, modifier: Modifier = Modifier, icon: ImageVector? = null,
    selected: Boolean = false, iconOnly: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val tint = if (focused) (if (LocalMusicFlowPalette.current.isLight) Color.White else Color.Black) else if (selected) honey else cream
    Row(modifier.heightIn(min = 47.dp).onFocusChanged { focused = it.isFocused }
        .border(3.dp, if (focused) cream else if (selected) honey else Color.Transparent, corners)
        .padding(3.dp).background(if (focused) night else Color.Transparent,corners).padding(2.dp).clip(RoundedCornerShape(7.dp))
        .background(if (focused) honey else if (selected) honey.copy(.20f) else cream.copy(.10f))
        .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, if (iconOnly) label else null, Modifier.size(23.dp), tint)
        if (!iconOnly) Text(label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (focused) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 16.sp)
    }
}

@Composable
internal fun TvRail(page: TvPage, fallback: FocusRequester, navigate: (TvPage) -> Unit) {
    Column(Modifier.width(202.dp).fillMaxHeight().background(night.copy(.87f))
        .padding(start = 22.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.GraphicEq, null, Modifier.size(27.dp), honey)
            Text("MusicFlow", color = cream, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            for (dest in TvPage.entries.takeWhile { it != TvPage.Settings }) {
                TvControl(dest.title, Modifier.fillMaxWidth().testTag("rail-" + dest.name)
                    .then(if (dest == TvPage.Home) Modifier.focusRequester(fallback) else Modifier), dest.symbol(),
                    selected = page == dest || dest == TvPage.Music && page in tvMusicPages && page !in listOf(TvPage.Search,TvPage.Favorites)) {
                    navigate(dest)
                }
            }
        }
        TvControl("Настройки", Modifier.fillMaxWidth().testTag("rail-Settings"), TvPage.Settings.symbol(),
            selected = page == TvPage.Settings || page == TvPage.Themes) { navigate(TvPage.Settings) }
    }
}

@Composable
internal fun TvHome(first: FocusRequester, selected: TvPage?, navigate: (TvPage) -> Unit) {
    val tiles = listOf(TvPage.Music, TvPage.Radio, TvPage.Cinema, TvPage.Channels, TvPage.Torrents)
    val target = selected?.takeIf { it in tiles || it == TvPage.Genres } ?: TvPage.Chart
    fun Modifier.initial(destination: TvPage) = if (target == destination) focusRequester(first) else this
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
        Text("М У З Ы К А      /      Р О С С И Я", color = honey, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("ТОП песен", color = cream, fontWeight = FontWeight.Bold, fontSize = 46.sp, lineHeight = 54.sp)
        Text("Самые популярные треки\nза эту неделю", color = quiet, fontSize = 16.sp, lineHeight = 22.sp)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvControl("Открыть чарт", Modifier.initial(TvPage.Chart), Icons.Default.PlayArrow) { navigate(TvPage.Chart) }
            TvControl("Жанры", Modifier.initial(TvPage.Genres), icon = Icons.Default.MusicNote) { navigate(TvPage.Genres) }
        }
        Spacer(Modifier.height(26.dp))
        Text("Разделы", color = cream, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        val colors = listOf(0xFF84442C,0xFF345957,0xFF654251,0xFF3B4D65,0xFF675039)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.forEachIndexed { i, dest ->
                var focused by remember { mutableStateOf(false) }
                Column(Modifier.weight(1f).initial(dest).height(84.dp).clip(corners)
                    .background(Brush.linearGradient(listOf(if (focused) honey else if (LocalMusicFlowPalette.current.isFestive) Color(colors[i]) else honey.copy(.25f), if (focused) honey else panelTint)))
                    .border(if (focused) 4.dp else 1.dp, if (focused) cream else cream.copy(.15f), corners)
                    .onFocusChanged { focused = it.isFocused }.clickable { navigate(dest) }.padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween) {
                    val ink = if (focused) night else cream
                    Icon(dest.symbol(), null, Modifier.size(22.dp), ink)
                    Text(dest.title, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

internal data class TvNow(
    val controller: Player?, val id: String, val title: String, val artist: String,
    val art: String?, val playing: Boolean, val canPause: Boolean, val position: Long,
    val duration: Long, val status: String?, val liked: Boolean, val angle: State<Float>,
    val bufferedMs: Long, val clipMode: ChartClipPolicy, val steps: MusicSeekSteps
) {
    fun toggle() {
        val p = controller ?: return
        if (canPause) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition()
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }
    fun seek(direction: Int) {
        if (controller?.isCurrentMediaItemSeekable == true) {
            steps.step(controller.currentPosition, duration, direction, android.os.SystemClock.elapsedRealtime())
                ?.let { controller.seekTo(it) }
        }
    }
}

@Composable
internal fun TvTransport(now: TvNow, first: FocusRequester? = null) {
    val player = now.controller
    TvControl("Предыдущий", icon = Icons.Default.SkipPrevious, iconOnly = true) {
        if (player?.hasPreviousMediaItem() == true) player.seekToPreviousMediaItem() else if (player?.isCurrentMediaItemSeekable == true) player.seekTo(0)
    }
    TvControl(if (now.canPause) "Пауза" else "Играть",
        if (first == null) Modifier else Modifier.focusRequester(first),
        if (now.canPause) Icons.Default.Pause else Icons.Default.PlayArrow, selected = true, iconOnly = true,
        onClick = now::toggle)
    TvControl("Следующий", icon = Icons.Default.SkipNext, iconOnly = true) {
        if (player?.hasNextMediaItem() == true) player.seekToNextMediaItem()
    }
}

@Composable
internal fun TvNowBar(now: TvNow, onOpen: () -> Unit) {
    HorizontalDivider(color = Color.White.copy(.12f))
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        if (now.title.isBlank()) {
            Text("Стрелки   Навигация        ОК   Выбор        Назад   К разделам", color = quiet, fontSize = 13.sp)
        } else {
            now.sleeve(46.dp)
            TvControl(now.title + "  ·  " + now.artist, Modifier.weight(1f), onClick = onOpen)
            Spacer(Modifier.width(10.dp))
            Text(if (now.duration > 0) tvTime(now.position) + " / " + tvTime(now.duration) else now.status.orEmpty(),
                color = quiet, fontSize = 13.sp)
            TvTransport(now)
        }
    }
}

@Composable
internal fun TvPlaying(now: TvNow, first: FocusRequester, favorite: () -> Unit, back: () -> Unit,
    panel: (TvAudioPage) -> Unit, utility: (TvUtility) -> Unit) {
    val player = now.controller
    val radio = now.id.startsWith("radio:")
    val live = radio || player?.isCurrentMediaItemLive == true
    val bookmark = remember(now.id, now.artist, now.title) { musicBookmarkKey(now.id, now.artist, now.title) }
    var showBookmark by remember(bookmark) { mutableStateOf(false) }
    if (showBookmark && bookmark != null && player != null) {
        MusicBookmarkDialog(player, bookmark, onSeek = {
            now.steps.clear()
            player.seekTo(it)
        }) { showBookmark = false }
    }
    val buffered = musicBufferFraction(now.bufferedMs, now.duration, now.position, now.id.startsWith("local:"), live)
    var shuffle by remember(player) { mutableStateOf(player?.shuffleModeEnabled == true) }
    var mode by remember(player) { mutableIntStateOf(player?.repeatMode ?: Player.REPEAT_MODE_OFF) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { shuffle = shuffleModeEnabled }
            override fun onRepeatModeChanged(repeatMode: Int) { mode = repeatMode }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val clip by ChartClipPlayback.ui.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 42.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvControl("К списку", icon = Icons.Default.ArrowBack) { back() }
            Spacer(Modifier.weight(1f))
            if (!radio && !now.id.startsWith("local:"))
                TvControl("Альбом", icon = Icons.Default.Album) { panel(TvAudioPage.Album) }
            if (!radio) TvControl("Текст песни", icon = Icons.Default.Subject) { panel(TvAudioPage.Lyrics) }
            TvControl("Эквалайзер", icon = Icons.Default.GraphicEq) { utility(TvUtility.Equalizer) }
            TvControl("Таймер сна", icon = Icons.Default.Timer) { utility(TvUtility.Timer) }
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Box(Modifier.weight(.43f), contentAlignment = Alignment.Center) {
                if (now.controller != null && clip.enabled && clip.available) {
                    ChartClipView(now.controller, Modifier.fillMaxWidth().aspectRatio(16f/9f))
                } else now.sleeve(238.dp)
            }
            Column(Modifier.weight(.57f)) {
                Text(now.status ?: if (now.playing) "Сейчас играет" else "Пауза", color = honey, fontSize = 14.sp)
                Text(now.title, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, color = cream,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(now.artist, fontSize = 20.sp, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(22.dp))
                if (live) {
                    Text("В эфире", color = honey, fontWeight = FontWeight.Bold)
                } else if (now.duration > 0 && player?.isCurrentMediaItemSeekable == true) {
                    var focused by remember { mutableStateOf(false) }
                    Column(Modifier.onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent {
                        if (it.key != Key.DirectionLeft && it.key != Key.DirectionRight) return@onPreviewKeyEvent false
                        if (it.type == KeyEventType.KeyDown) now.seek(if (it.key == Key.DirectionLeft) -1 else 1)
                        true
                    }.focusable().padding(vertical = 8.dp)) {
                        Box(Modifier.fillMaxWidth().height(if (focused) 10.dp else 6.dp)
                            .background(Color.White.copy(.25f))) {
                            if (buffered > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(buffered)
                                .background(cream.copy(.55f)))
                            Box(Modifier.fillMaxHeight().fillMaxWidth((now.position.toFloat() / now.duration).coerceIn(0f,1f))
                                .background(if (focused) cream else honey))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(tvTime(now.position), color = cream)
                            Text(tvTime(now.duration), color = quiet)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TvControl("Избранное", icon = if (now.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        iconOnly = true, selected = now.liked, onClick = favorite)
                    TvTransport(now, first)
                    TvControl("Очередь", icon = Icons.Default.QueueMusic, iconOnly = true, onClick = { panel(TvAudioPage.Queue) })
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(.12f))
        Row(Modifier.height(50.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TvControl("Случайный порядок",icon = Icons.Default.Shuffle,selected = shuffle,iconOnly = true) {
                player?.shuffleModeEnabled = !shuffle
            }
            if (!radio) TvControl("Повтор", icon = if (mode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                selected = mode != Player.REPEAT_MODE_OFF,iconOnly = true) {
                player?.repeatMode = when(mode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }
            if (bookmark != null && !live && now.duration > 0 && player?.isCurrentMediaItemSeekable == true) {
                TvControl("Закладка трека", icon = Icons.Default.Bookmark, iconOnly = true) { showBookmark = true }
            }
            if (!radio && (now.clipMode.canRequest || clip.enabled) && (clip.canSearch || clip.available)) {
                val label = when {
                    clip.checking -> "Проверка…"
                    clip.enabled -> "Звук"
                    clip.message != null -> "Клип недоступен"
                    else -> "Клип"
                }
                TvControl(label,icon = Icons.Default.PlayArrow,selected = clip.enabled) {
                    if (!clip.checking) ChartClipPlayback.toggle(!clip.enabled)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(if (!live && now.duration > 0 && player?.isCurrentMediaItemSeekable == true) "На шкале   ←  −10 с     →  +10 с        ОК   Выбор" else "ОК   Выбор",
                color = quiet, fontSize = 13.sp)
        }
    }
}
