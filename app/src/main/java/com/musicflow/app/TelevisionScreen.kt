package com.musicflow.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.*

internal data class TvSelection(
    val search: (String) -> Unit, val play: (List<Track>, Int) -> Unit,
    val chart: (TopSong, List<TopSong>) -> Unit, val song: (HomeSong, List<HomeSong>) -> Unit,
    val station: (RussianRadioStation, List<RussianRadioStation>) -> Unit,
    val favorite: () -> Unit, val stop: () -> Unit, val fullscreen: () -> Unit
)

@Composable
internal fun TelevisionScreen(
    now: TvNow, actions: TvSelection, tracks: List<Track>, favorites: List<Track>,
    busy: Boolean, notice: String?, torrentReturn: Int
) {
    val context = LocalContext.current
    val needsX86 = remember(context) {
        val dir = context.applicationInfo.nativeLibraryDir.orEmpty()
        tvNeedsX86Engine(android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty(), dir) ||
            tvNeedsX86Engine(android.system.Os.uname().machine, dir)
    }
    var page by rememberSaveable { mutableStateOf(TvPage.Home) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val history = remember { mutableStateListOf<TvPage>() }
    val selected = remember { mutableMapOf<TvPage,TvPage>() }
    var warning by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    if (showDownloads) PlaybackDownloadsDialog(null, { showDownloads = false }, actions.stop)
    if (showUpdate) MusicFlowAboutDialog { showUpdate = false }
    val first = remember(page) { FocusRequester() }
    val railFallback = remember { FocusRequester() }
    val chartState = rememberLazyListState()
    val searchState = rememberLazyListState()
    var chart by remember { mutableStateOf<List<TopSong>>(emptyList()) }
    var query by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("pop") }
    val player = now.controller as? MediaController
    fun navigate(next: TvPage) {
        if (next == TvPage.Torrents && !needsX86 && !TorrentPreferences.skipVpnWarning(context)) {
            warning = true
            return
        }
        if (next == page) return
        if (page == TvPage.Home || page == TvPage.Settings ||
            page == TvPage.Music && next in listOf(TvPage.Chart,TvPage.Genres,TvPage.Search,TvPage.Local,TvPage.Favorites)) {
            selected[page] = next
        }
        if (next == TvPage.Home) history.clear()
        else if (page == TvPage.Home && next == TvPage.Genres) history.add(TvPage.Music)
        else history.add(page)
        page = next
    }
    fun openPlayer() {
        if (now.id.startsWith("ruvideo:")) actions.fullscreen() else playerOpen = true
    }
    BackHandler(enabled = page != TvPage.Home) {
        page = history.removeLastOrNull() ?: TvPage.Home
    }
    LaunchedEffect(torrentReturn) {
        if (torrentReturn > 0) { playerOpen = false; queueOpen = false; page = TvPage.Torrents }
    }
    if (warning) TorrentVpnWarning({ warning = false }, {
        warning = false
        selected[page] = TvPage.Torrents
        history.add(page)
        page = TvPage.Torrents
    }, { TorrentPreferences.setSkipVpnWarning(context, true) })

    Box(Modifier.fillMaxSize()) {
        TvBackdrop(page == TvPage.Home)
        if (playerOpen) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { if (queueOpen) queueOpen = false else playerOpen = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
            ) {
                val audioFocus = remember(queueOpen) { FocusRequester() }
                Box(Modifier.fillMaxSize()) {
                    TvBackdrop(false)
                    if (!queueOpen) TvPlaying(now, audioFocus, actions.favorite,
                        { playerOpen = false }, { queueOpen = true })
                    else TvAudioQueue(player, audioFocus) { queueOpen = false }
                }
                LaunchedEffect(queueOpen) { withFrameNanos { }; audioFocus.requestFocus() }
            }
        }
        key(page) {
            Row(Modifier.fillMaxSize()) {
                TvRail(page, railFallback, ::navigate)
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 26.dp, end = 32.dp, top = 20.dp, bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (page !in listOf(TvPage.Home,TvPage.Cinema,TvPage.Torrents,TvPage.Radio)) Text(page.title, fontSize = 26.sp, lineHeight = 32.sp,
                            color = cream, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        TvClock()
                    }
                    if (page in listOf(TvPage.Chart,TvPage.Search,TvPage.Genres) && !notice.isNullOrBlank()) Text(notice, color = honey, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.weight(1f).fillMaxWidth().testTag("section-" + page.name).padding(vertical = 8.dp)) {
                        when (page) {
                            TvPage.Home -> TvHome(first, selected[page], ::navigate)
                            TvPage.Chart -> TvChart(first, now, chart, { chart = it }, chartState) { index ->
                                if (now.title == chart[index].title && now.artist == chart[index].artist) openPlayer()
                                else actions.chart(chart[index], chart)
                            }
                            TvPage.Search -> Column {
                                fun submit(value: String) {
                                    query = value
                                    searchState.requestScrollToItem(0)
                                    actions.search(value)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CatalogField(query, { query = it }, Modifier.weight(1f).focusRequester(first),
                                        singleLine = true, placeholder = { Text("Название или исполнитель") },
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { submit(query) }))
                                    TvControl("Найти", icon = Icons.Default.Search) { submit(query) }
                                    SearchHistoryButton(SearchSection.MUSIC, onSearch = ::submit)
                                }
                                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                TvTracks(tracks, now, searchState, actions.play, ::openPlayer)
                            }
                            TvPage.Favorites -> Column {
                                TvControl("Избранные станции", Modifier.focusRequester(first), Icons.Default.Radio) {
                                    navigate(TvPage.Radio)
                                }
                                if (favorites.isEmpty()) Text("Добавляйте песни кнопкой с сердцем в плеере", color = quiet)
                                TvTracks(favorites, now, rememberLazyListState(), actions.play, ::openPlayer)
                            }
                            TvPage.Music -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                listOf(TvPage.Chart,TvPage.Genres,TvPage.Search,TvPage.Local,TvPage.Favorites).forEachIndexed { index, dest ->
                                    TvControl(dest.title, Modifier.fillMaxWidth().then(if (dest == (selected[page] ?: TvPage.Chart)) Modifier.focusRequester(first) else Modifier),
                                        dest.symbol()) { navigate(dest) }
                                }
                            }
                            TvPage.Genres -> TvGenres(first,genre,{ genre = it },actions.song)
                            TvPage.Settings -> {
                                val restore = selected[page]?.takeIf { it == TvPage.History || it == TvPage.Diagnostics }
                                fun anchor(target: TvPage?) = if (restore == target) Modifier.focusRequester(first) else Modifier
                                var resume by remember { mutableStateOf(TrackResumeSettings.enabled(context)) }
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvControl("Продолжать с места остановки · " + if (resume) "Да" else "Нет",
                                        anchor(null), Icons.Default.Restore) {
                                        resume = !resume
                                        TrackResumeSettings.setEnabled(context,resume)
                                    }
                                    TvControl("История прослушивания", anchor(TvPage.History), icon = Icons.Default.History) { navigate(TvPage.History) }
                                    TvControl("Диагностика", anchor(TvPage.Diagnostics), icon = Icons.Default.Settings) { navigate(TvPage.Diagnostics) }
                                    TvControl("Загрузки", icon = Icons.Default.FolderOpen) { showDownloads = true }
                                    TvControl("Остановить воспроизведение", icon = Icons.Default.Stop, onClick = actions.stop)
                                    TvControl("Обновления MusicFlow TV", icon = Icons.Default.Download) { showUpdate = true }
                                    Text("Версия " + MusicFlowUpdates.currentVersion(context), color = quiet)
                                }
                            }
                            else -> Column(Modifier.fillMaxSize().background(night.copy(.8f), corners).padding(6.dp)) {
                                val content = Modifier.weight(1f).fillMaxWidth().focusRequester(first).focusGroup()
                                when (page) {
                                    TvPage.Local -> LocalMediaScreen(LocalMediaKind.AUDIO, content, onPlay = { rows, index ->
                                        TorrentAudioPlayback.stop(context)
                                        actions.play(rows.map { it.track() },index)
                                    })
                                    TvPage.History -> MusicPlaybackHistoryScreen(now.id, { actions.play(listOf(it),0) },content)
                                    TvPage.Diagnostics -> DiagnosticsScreen(content)
                                    TvPage.Channels -> RuVideoHubTvScreen(player, content)
                                    TvPage.Cinema -> CinemaLabScreen(content)
                                    TvPage.Torrents -> if (needsX86) {
                                        TvControl("К разделам", Modifier.focusRequester(first)) { navigate(TvPage.Home) }
                                        Text("Для торрентов на этой приставке нужна версия MusicFlow TV для x86. " +
                                            "Сейчас установлена версия для ARM.", color = cream,
                                            modifier = Modifier.padding(16.dp))
                                    } else {
                                        TorrentStreamLab({ page = history.removeLastOrNull() ?: TvPage.Home }, content, embedded = true)
                                    }
                                    TvPage.Radio -> RussianRadioScreen(activeId = now.id, playing = now.playing,
                                        onPlay = actions.station, onStop = actions.stop, modifier = content)
                                    else -> Unit
                                }
                            }
                        }
                    }
                    if (!playerOpen) TvNowBar(now, ::openPlayer)
                }
            }
        }
    }
    LaunchedEffect(page) {
        withFrameNanos { }
        if (!first.requestFocus()) {
            // Empty catalogues can have no actionable row until the first network result.
            railFallback.requestFocus()
        }
    }
}

@Composable
private fun TvSongRow(index: Int, title: String, artist: String, art: String?, active: Boolean, choose: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(62.dp).clip(corners)
        .background(if (focused) Color(0xFF52382B) else panelTint)
        .border(1.5.dp, if (focused) honey else Color.Transparent, corners)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = choose).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text((index + 1).toString(), color = if (active) honey else quiet, modifier = Modifier.width(30.dp))
        Box(Modifier.size(38.dp).clip(corners).background(Color(0xFF3B302C)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MusicNote, null, tint = honey)
            if (!art.isNullOrBlank()) AsyncImage(art,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (active) honey else cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, color = quiet, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (active) Icons.Default.GraphicEq else Icons.Default.PlayArrow, null, tint = cream)
    }
}

@Composable
private fun TvTracks(rows: List<Track>, now: TvNow, list: LazyListState, play: (List<Track>, Int) -> Unit, open: () -> Unit) {
    LazyColumn(state = list) {
        itemsIndexed(rows) { index, track ->
            TvSongRow(index, track.title, track.artist, track.artwork, track.id == now.id) {
                if (track.id == now.id) open() else play(rows,index)
            }
        }
    }
}

@Composable
private fun TvChart(first: FocusRequester, now: TvNow, rows: List<TopSong>, update: (List<TopSong>) -> Unit,
    list: LazyListState, select: (Int) -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(revision) {
        if (rows.isNotEmpty() && revision == 0) return@LaunchedEffect
        message = "Загружаем чарт…"
        try {
            val result = TopSongsDirectory.fetch(TopSongsPeriod.WEEK,TopSongsRegion.RUSSIA)
            update(result)
            message = if (result.isEmpty()) "В чарте пока нет записей" else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { message = "Не удалось загрузить чарт. Повторите попытку." }
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Россия  ·  За неделю", color = quiet)
            Spacer(Modifier.width(10.dp))
            TvControl("Обновить", Modifier.focusRequester(first), Icons.Default.Refresh) { revision++ }
        }
        if (message.isNotBlank()) Text(message,color = honey)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            LazyColumn(Modifier.weight(1f),state = list) {
                itemsIndexed(rows) { index, row ->
                    TvSongRow(index, row.title, row.artist, row.artwork, now.title == row.title && now.artist == row.artist) {
                        select(index)
                    }
                }
            }
            if (now.title.isNotBlank()) Column(Modifier.width(194.dp)) {
                VinylArtwork(now.art, now.angle, 132.dp, "Обложка")
                Text(now.title, color = cream, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text(now.artist, color = quiet, maxLines = 1)
                Text(now.status.orEmpty(), color = honey, maxLines = 2)
            }
        }
    }
}

@Composable
private fun TvGenres(first: FocusRequester, genre: String, choose: (String) -> Unit,
    play: (HomeSong, List<HomeSong>) -> Unit) {
    val options = listOf("Поп" to "pop","Рок" to "rock","Рэп" to "rap","Электроника" to "electronic",
        "Шансон" to "shanson","Метал" to "metal","Джаз" to "jazz")
    var rows by remember(genre) { mutableStateOf(emptyList<HomeSong>()) }
    var message by remember(genre) { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(genre, refresh) {
        message = "Проверяем жанр…"
        rows = emptyList()
        try {
            val verifier = ZaycevGenre { path -> getZaycevPage(ZaycevGenre.ORIGIN + path,true) }
            val candidates = withContext(Dispatchers.IO) {
                ZaycevGenre.candidates(getZaycevPage(ZaycevGenre.ORIGIN + "/genres/$genre/index.html"),genre)
            }
            for (group in candidates.take(12).chunked(4)) {
                rows = rows + withContext(Dispatchers.IO) { verifier.matching(group,genre) }
            }
            message = if (rows.isEmpty()) "Нет подтверждённых записей" else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { message = "Жанр недоступен. Выберите ещё раз." }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.width(170.dp).verticalScroll(rememberScrollState())) {
            options.forEach { (name,slug) ->
                TvControl(name, Modifier.fillMaxWidth().then(if (slug == genre) Modifier.focusRequester(first) else Modifier),
                    selected = slug == genre) { if (genre == slug) refresh++ else choose(slug) }
            }
        }
        key(genre) {
            LazyColumn(Modifier.weight(1f)) {
                if (message.isNotBlank()) item { Text(message, color = honey) }
                itemsIndexed(rows) { i, row -> TvSongRow(i,row.title,row.artist,row.image,false) { play(row,rows) } }
            }
        }
    }
}


@Composable
private fun TvAudioQueue(player: MediaController?, first: FocusRequester, close: () -> Unit) {
    val context = LocalContext.current
    val size = player?.mediaItemCount ?: 0
    val index = player?.currentMediaItemIndex?.coerceAtLeast(0) ?: 0
    Column {
        TvControl("К плееру", Modifier.focusRequester(first), Icons.Default.ArrowBack) { close() }
        LazyColumn(state = rememberLazyListState(index)) {
            items(size) { i ->
                val item = player?.takeIf { i < it.mediaItemCount }?.getMediaItemAt(i)?.mediaMetadata
                if (item != null && player != null) TvSongRow(i, item.title.toString(), item.artist?.toString().orEmpty(),
                    item.artworkUri?.toString(), index == i) {
                    TrackResumeSettings.select(context, player, i)
                    player.play()
                    close()
                }
            }
        }
    }
}
