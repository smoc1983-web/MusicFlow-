package com.musicflow.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

internal enum class TvUtility { Timer, Equalizer, Resume }
internal enum class TvAudioPage { Playing, Queue, Album, Lyrics }

@Composable
internal fun TvUtilityDialog(item: TvUtility?, close: () -> Unit) {
    when (item) {
        TvUtility.Timer -> MusicFlowSleepTimerDialog(onDismiss = close)
        TvUtility.Equalizer -> MusicFlowEqualizerDialog(onDismiss = close)
        TvUtility.Resume -> TrackResumeDialog(onDismiss = close)
        null -> Unit
    }
}

@Composable
internal fun TvMusicMenu(first: FocusRequester, last: TvPage?, navigate: (TvPage) -> Unit,
    utility: (TvUtility) -> Unit, downloads: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        tvMusicPages.chunked(3).forEach { group ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (page in group) {
                    val anchor = if (page == (last ?: TvPage.Chart)) Modifier.focusRequester(first) else Modifier
                    TvControl(page.title, Modifier.weight(1f).then(anchor).heightIn(min = 60.dp), page.symbol()) {
                        navigate(page)
                    }
                }
            }
        }
        HorizontalDivider(color = quiet.copy(.3f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvControl("Эквалайзер", Modifier.weight(1f), Icons.Default.GraphicEq) { utility(TvUtility.Equalizer) }
            TvControl("Таймер сна", Modifier.weight(1f), Icons.Default.Timer) { utility(TvUtility.Timer) }
            TvControl("Загрузки", Modifier.weight(1f), Icons.Default.Download, onClick = downloads)
        }
        TvControl("Начало воспроизведения", icon = Icons.Default.Restore) { utility(TvUtility.Resume) }
    }
}

@Composable
internal fun TvThemes(first: FocusRequester, theme: MusicFlowStyle, choose: (MusicFlowStyle) -> Unit) {
    val initial = remember { theme }
    var preview by remember { mutableStateOf(theme) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        Column(Modifier.width(310.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (style in MusicFlowStyle.entries) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(76.dp,43.dp).clip(corners).background(panelTint)) {
                        rememberTvScene(style,8)?.let {
                            Image(it,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
                        }
                    }
                    TvControl(style.title, Modifier.weight(1f)
                        .then(if (style == initial) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { if (it.isFocused) preview = style },
                        if (style == theme) Icons.Default.Check else null, selected = style == theme) {
                        preview = style
                        choose(style)
                    }
                }
            }
        }
        ThemePreview(preview,preview == theme,Modifier.weight(1f))
    }
}

@Composable
private fun ThemePreview(style: MusicFlowStyle, applied: Boolean, modifier: Modifier) {
    val palette = musicFlowPalette(style)
    Column(modifier.verticalScroll(rememberScrollState()).clip(corners)
        .background(palette.background).border(1.dp,cream.copy(.23f),corners)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            rememberTvScene(style,2)?.let {
                Image(it,null,Modifier.fillMaxSize().testTag("tv-preview-" + style.scene),
                    contentScale = ContentScale.Fit,filterQuality = FilterQuality.High)
            }
        }
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (color in listOf(palette.accent,palette.gradientTop,palette.foreground)) {
                    Box(Modifier.size(15.dp).background(color,androidx.compose.foundation.shape.CircleShape))
                }
                Spacer(Modifier.weight(1f))
                Text(if (applied) "Выбрано" else "ОК  ·  Применить",
                    color = palette.accent, fontWeight = FontWeight.Bold,fontSize = 15.sp)
            }
            Text(style.subtitle,color = palette.foreground,fontSize = 16.sp,lineHeight = 21.sp)
        }
    }
}

@Composable
internal fun TvSongRow(index: Int, title: String, artist: String, art: String?, active: Boolean,
    id: String = "", detail: String = "", modifier: Modifier = Modifier, choose: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    val ink = if (focus) night else if (active) honey else cream
    val secondary = if (focus) night else quiet
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp).height(66.dp).clip(corners)
        .background(if (focus) honey else panelTint)
        .border(3.dp, if (focus) cream else if (active) honey else Color.Transparent, corners)
        .onFocusChanged { focus = it.isFocused }.clickable(onClick = choose).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text((index + 1).toString(), color = secondary, modifier = Modifier.width(32.dp))
        TvCover(id, artist, title, art)
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, color = secondary, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (detail.isNotEmpty()) Text(detail, color = secondary, fontSize = 14.sp)
        Icon(if (active) Icons.Default.GraphicEq else Icons.Default.PlayArrow, null, tint = ink)
    }
}

@Composable
internal fun TvTracks(rows: List<Track>, now: TvNow, list: LazyListState, favorites: List<Track>,
    toggle: (Track) -> Unit, play: (List<Track>, Int) -> Unit, open: () -> Unit,
    rowFocus: TvRowFocus?, focused: (String) -> Unit) {
    val groups = remember(rows) { groupTracksByAlbum(rows) }
    val ids = remember(groups) {
        buildList {
            for (group in groups) {
                if (group.albumTitle != null || groups.size > 1) add("")
                group.songs.forEach { add(it.id) }
            }
        }
    }
    val positions = remember(ids) { ids.withIndex().associate { it.value to it.index } }
    val rowAnchor = rememberTvRowAnchor(list, ids, rowFocus)
    val saved = remember(favorites) { favorites.mapTo(hashSetOf()) { it.id } }
    LazyColumn(state = list) {
        for (group in groups) {
            if (group.albumTitle != null || groups.size > 1) item {
                Text(group.albumTitle ?: "Отдельные треки",color = honey, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 6.dp))
            }
            itemsIndexed(group.songs, key = { _,track -> track.id }) { index,track ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        TvSongRow(index, track.title, track.artist, track.artwork, track.id == now.id, track.id,
                            if (track.durationSec > 0) formatTrackDuration(track.durationSec) else "",
                            modifier = rowAnchor(positions.getValue(track.id)).onFocusChanged {
                                if (it.isFocused) focused(track.id)
                            }) {
                            val queue = if (group.albumTitle != null && group.songs.size > 1) group.songs else rows
                            if (track.id == now.id) open() else play(queue,queue.indexOf(track))
                        }
                    }
                    val liked = track.id in saved
                    TvControl(if (liked) "Убрать из избранного" else "В избранное",
                        icon = if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        iconOnly = true, selected = liked) { toggle(track) }
                }
            }
        }
    }
}

/** Let the section enter first. A D-pad event during loading cancels restoration. */
@Composable
internal fun rememberTvRowAnchor(list: LazyListState, ids: List<String>, focus: TvRowFocus?): (Int) -> Modifier {
    val requester = remember(focus) { FocusRequester() }
    var target by remember(focus) { mutableIntStateOf(-1) }
    LaunchedEffect(ids, focus) {
        if (focus == null || ids.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val index = focus.initial(ids) ?: return@LaunchedEffect
        target = index
        if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
        withFrameNanos { }
        if (!focus.moved && list.layoutInfo.visibleItemsInfo.any { it.index == index }) {
            requester.requestFocus()
        }
        target = -1
    }
    val row = target
    return { index -> if (index == row) Modifier.focusRequester(requester) else Modifier }
}

@Composable
internal fun TvClipOffer(song: TopSong, rows: List<TopSong>, actions: TvSelection) {
    val first = remember(song) { FocusRequester() }
    val next = remember(song, rows) { ChartPlaylistQueue.next(song, rows) }
    androidx.compose.ui.window.Dialog(onDismissRequest = actions.closeOffer) {
        Column(Modifier.clip(corners).background(panelTint).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Аудио недоступно", color = cream, fontSize = 22.sp)
            Text(song.artist + " — " + song.title, color = quiet, maxLines = 2)
            TvControl("Проверить клип", Modifier.focusRequester(first)) { actions.requestClip(song, rows) }
            if (next != null) TvControl("Следующая") { actions.chart(next, rows) }
            TvControl("Закрыть", onClick = actions.closeOffer)
        }
        TvWindowFocus(first, song)
    }
}
