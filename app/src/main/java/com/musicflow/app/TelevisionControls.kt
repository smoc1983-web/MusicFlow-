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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal val honey = Color(0xFFFFC47D)
internal val cream = Color(0xFFFFF3E4)
internal val night = Color(0xFF100E10)
internal val quiet = Color(0xFFE9DED3)
internal val panelTint = Color(0xED242123)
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
    TvPage.Genres -> Icons.Default.LibraryMusic
    else -> Icons.Default.PlayArrow
}

@Composable
internal fun TvBackdrop(home: Boolean) {
    Box(Modifier.fillMaxSize().background(night)) {
        Image(painterResource(R.drawable.tv_winter), null,
            Modifier.align(Alignment.TopEnd).fillMaxWidth(.83f).aspectRatio(16f / 9f),
            contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0.18f to night, .38f to night.copy(alpha = .80f), .80f to Color.Transparent))
            .background(Brush.verticalGradient(0f to Color.Transparent, .41f to Color.Transparent, .8f to night)))
        if (!home) Box(Modifier.fillMaxSize().background(night.copy(alpha = .56f)))
    }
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
    val tint = if (focused) night else if (selected) honey else cream
    Row(modifier.heightIn(min = 47.dp).onFocusChanged { focused = it.isFocused }
        .border(2.5.dp, if (focused) cream else Color.Transparent, corners)
        .padding(3.dp).clip(RoundedCornerShape(7.dp))
        .background(if (focused) honey else if (selected) Color(0xFF422A1F) else Color.White.copy(.075f))
        .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, if (iconOnly) label else null, Modifier.size(23.dp), tint)
        if (!iconOnly) Text(label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
                    selected = page == dest || dest == TvPage.Music && page in listOf(TvPage.Chart,TvPage.Genres)) {
                    navigate(dest)
                }
            }
        }
        TvControl("Настройки", Modifier.fillMaxWidth().testTag("rail-Settings"), TvPage.Settings.symbol(),
            selected = page == TvPage.Settings) { navigate(TvPage.Settings) }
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
                    .background(Brush.linearGradient(listOf(Color(colors[i]), panelTint)))
                    .border(if (focused) 3.dp else 1.dp, if (focused) honey else Color.White.copy(.1f), corners)
                    .onFocusChanged { focused = it.isFocused }.clickable { navigate(dest) }.padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween) {
                    Icon(dest.symbol(), null, Modifier.size(22.dp), cream)
                    Text(dest.title, color = cream, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

internal data class TvNow(
    val controller: Player?, val id: String, val title: String, val artist: String,
    val art: String?, val playing: Boolean, val canPause: Boolean, val position: Long,
    val duration: Long, val status: String?, val liked: Boolean, val angle: State<Float>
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
            tvSeek(controller.currentPosition, duration, direction)?.let { controller.seekTo(it) }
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
            VinylArtwork(now.art, now.angle, 37.dp, "Обложка")
            TvControl(now.title + "  ·  " + now.artist, Modifier.weight(1f), onClick = onOpen)
            Spacer(Modifier.width(10.dp))
            Text(if (now.duration > 0) tvTime(now.position) + " / " + tvTime(now.duration) else now.status.orEmpty(),
                color = quiet, fontSize = 13.sp)
            TvTransport(now)
        }
    }
}

@Composable
internal fun TvPlaying(now: TvNow, first: FocusRequester, favorite: () -> Unit, back: () -> Unit, queue: () -> Unit) {
    val clip by ChartClipPlayback.ui.collectAsState()
    val cover by rememberCoverArt(now.artist, now.title, now.art)
    Column(Modifier.fillMaxSize().padding(horizontal = 42.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvControl("К списку", icon = Icons.Default.ArrowBack) { back() }
            Spacer(Modifier.weight(1f))
            TvClock()
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Box(Modifier.weight(.43f), contentAlignment = Alignment.Center) {
                if (now.controller != null && clip.enabled && clip.available) {
                    ChartClipView(now.controller, Modifier.fillMaxWidth().aspectRatio(16f/9f))
                } else VinylArtwork(cover, now.angle, 238.dp, "Обложка")
            }
            Column(Modifier.weight(.57f)) {
                Text(now.status ?: if (now.playing) "Сейчас играет" else "Пауза", color = honey, fontSize = 14.sp)
                Text(now.title, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, color = cream,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(now.artist, fontSize = 20.sp, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(22.dp))
                if (now.duration > 0) {
                    var focused by remember { mutableStateOf(false) }
                    Column(Modifier.onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent {
                        if (it.key != Key.DirectionLeft && it.key != Key.DirectionRight) return@onPreviewKeyEvent false
                        if (it.type == KeyEventType.KeyDown) now.seek(if (it.key == Key.DirectionLeft) -1 else 1)
                        true
                    }.focusable().padding(vertical = 8.dp)) {
                        LinearProgressIndicator(progress = { (now.position.toFloat() / now.duration).coerceIn(0f,1f) },
                            modifier = Modifier.fillMaxWidth().height(if (focused) 9.dp else 4.dp),
                            color = if (focused) cream else honey, trackColor = Color.White.copy(.25f))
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
                    TvControl("Очередь", icon = Icons.Default.QueueMusic, iconOnly = true, onClick = queue)
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(.12f))
        Row(Modifier.height(50.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ChartClipToggle(clip) { ChartClipPlayback.toggle(it) }
            Spacer(Modifier.weight(1f))
            Text(if (now.duration > 0) "На шкале   ←  −10 с     →  +10 с        ОК   Выбор" else "ОК   Выбор",
                color = quiet, fontSize = 13.sp)
        }
    }
}
