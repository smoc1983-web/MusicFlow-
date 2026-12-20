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
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import kotlinx.coroutines.*

internal data class TvSelection(
    val retry: () -> Unit, val retryCount: Int, val clipMode: (ChartClipPolicy) -> Unit,
    val offer: Pair<TopSong, List<TopSong>>?, val closeOffer: () -> Unit, val leaveChart: () -> Unit,
    val requestClip: (TopSong, List<TopSong>) -> Unit,
    val search: (String) -> Unit, val play: (List<Track>, Int) -> Unit,
    val chart: (TopSong, List<TopSong>) -> Unit, val song: (HomeSong, List<HomeSong>) -> Unit,
    val station: (RussianRadioStation, List<RussianRadioStation>) -> Unit,
    val favorite: () -> Unit, val stop: () -> Unit, val fullscreen: () -> Unit
)

@Composable
internal fun TelevisionScreen(
    now: TvNow, actions: TvSelection, tracks: List<Track>, favorites: List<Track>,
    theme: MusicFlowStyle, chooseTheme: (MusicFlowStyle) -> Unit,
    appliedSearch: String, favoritesVisible: (Boolean) -> Unit, toggleTrack: (Track) -> Unit,
    availableTracks: List<Track>, busy: Boolean, notice: String?, torrentReturn: Int
) {
    val context = LocalContext.current
    val needsX86 = remember(context) {
        val dir = context.applicationInfo.nativeLibraryDir.orEmpty()
        tvNeedsX86Engine(android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty(), dir) ||
            tvNeedsX86Engine(android.system.Os.uname().machine, dir)
    }
    var page by rememberSaveable { mutableStateOf(TvPage.Home) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var audioPage by rememberSaveable { mutableStateOf(TvAudioPage.Playing) }
    var utility by remember { mutableStateOf<TvUtility?>(null) }
    TvUtilityDialog(utility) { utility = null }
    LaunchedEffect(page) { favoritesVisible(page == TvPage.Favorites) }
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
    val favoritesState = rememberLazyListState()
    val feedLists = remember { mutableMapOf<TvPage, LazyListState>() }
    var collectionLink by rememberSaveable { mutableStateOf<String?>(null) }
    val savedRows = remember { mutableMapOf<TvPage, String>() }
    val rowFocus = remember(page) { TvRowFocus(savedRows[page]) }
    val leaveChart by rememberUpdatedState(actions.leaveChart)
    if (page == TvPage.Chart) {
        DisposableEffect(Unit) { onDispose { leaveChart() } }
        if (!playerOpen) actions.offer?.let { (song, rows) ->
            TvClipOffer(song, rows, actions)
        }
    }
    var chartPeriod by rememberSaveable { mutableStateOf(TopSongsPeriod.WEEK) }
    var chartRegion by rememberSaveable { mutableStateOf(TopSongsRegion.RUSSIA) }
    val chartCache = remember { mutableMapOf<Pair<TopSongsPeriod,TopSongsRegion>,Pair<Long,List<TopSong>>>() }
    var mode by rememberSaveable { mutableStateOf(SearchMode.ALL) }
    var sort by rememberSaveable { mutableStateOf(SortMode.RELEVANCE) }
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
            page == TvPage.Music && next in tvMusicPages) {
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
        if (torrentReturn > 0) { playerOpen = false; audioPage = TvAudioPage.Playing; page = TvPage.Torrents }
    }
    if (warning) TorrentVpnWarning({ warning = false }, {
        warning = false
        selected[page] = TvPage.Torrents
        history.add(page)
        page = TvPage.Torrents
    }, { TorrentPreferences.setSkipVpnWarning(context, true) })

    val scene = rememberTvScene(theme)
    Box(Modifier.fillMaxSize()) {
        TvBackdrop(page == TvPage.Home, theme, scene)
        if (playerOpen) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { if (audioPage != TvAudioPage.Playing) audioPage = TvAudioPage.Playing else playerOpen = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
            ) {
                val audioFocus = remember(audioPage) { FocusRequester() }
                fun closePanel() { audioPage = TvAudioPage.Playing }
                Box(Modifier.fillMaxSize().tvFocusRing()) {
                    TvBackdrop(false, theme, scene)
                    when (audioPage) {
                        TvAudioPage.Playing -> TvPlaying(now, audioFocus, actions.favorite,
                            { playerOpen = false }, { audioPage = it }, { utility = it })
                        TvAudioPage.Queue -> TvAudioQueue(player, audioFocus, ::closePanel)
                        TvAudioPage.Album -> TvAlbum(now, audioFocus, availableTracks, actions.play, ::closePanel)
                        TvAudioPage.Lyrics -> Column(Modifier.fillMaxSize().padding(20.dp)) {
                            TvControl("К плееру", Modifier.focusRequester(audioFocus), Icons.Default.ArrowBack, onClick = ::closePanel)
                            key(now.id) { SyncedLyricsScreen(now.artist,now.title,now.duration,now.position,Modifier.weight(1f)) }
                        }
                    }
                }
                TvWindowFocus(audioFocus, audioPage)
            }
        }
        key(page) {
            Row(Modifier.fillMaxSize().tvFocusRing().onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) rowFocus.interacted()
                false
            }) {
                TvRail(page, railFallback, ::navigate)
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 26.dp, end = 32.dp, top = 20.dp, bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (page !in listOf(TvPage.Home,TvPage.Cinema,TvPage.Torrents,TvPage.Radio)) Text(page.title, fontSize = 26.sp, lineHeight = 32.sp,
                            color = cream, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        TvClock()
                    }
                    if (page in tvMusicPages && !notice.isNullOrBlank()) Text(notice, color = honey, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.weight(1f).fillMaxWidth().testTag("section-" + page.name).padding(vertical = 8.dp)) {
                        when (page) {
                            TvPage.Home -> TvHome(first, selected[page], ::navigate)
                            TvPage.Chart -> TvChart(first, now, chartPeriod, chartRegion, chartCache, chartState,
                                { chartPeriod = it; savedRows.remove(TvPage.Chart) },
                                { chartRegion = it; savedRows.remove(TvPage.Chart) },
                                actions.chart, ::openPlayer, rowFocus) { savedRows[TvPage.Chart] = it }
                            TvPage.Search -> Column {
                                fun submit(value: String) {
                                    query = value
                                    savedRows.remove(TvPage.Search)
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
                                val visible = remember(tracks, appliedSearch, mode, sort) {
                                    filterAndSortTracks(tracks, appliedSearch, mode, sort)
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    if (!busy && actions.retryCount > 0 && query.trim() == appliedSearch) {
                                        TvControl("Повторить · " + actions.retryCount, icon = Icons.Default.Refresh,
                                            onClick = actions.retry)
                                    }
                                    TvControl("Где · " + mode.label, icon = Icons.Default.Search) {
                                        mode = SearchMode.entries[(mode.ordinal + 1) % SearchMode.entries.size]
                                        searchState.requestScrollToItem(0)
                                    }
                                    TvControl("Порядок · " + sort.label, icon = Icons.Default.Sort) {
                                        sort = SortMode.entries[(sort.ordinal + 1) % SortMode.entries.size]
                                        searchState.requestScrollToItem(0)
                                    }
                                    Text("Найдено " + visible.size, color = quiet, modifier = Modifier.align(Alignment.CenterVertically))
                                }
                                if (tracks.isNotEmpty() && visible.isEmpty()) Text("Нет совпадений, выберите «Везде»",color = quiet)
                                TvTracks(visible, now, searchState, favorites, toggleTrack, actions.play, ::openPlayer,
                                    if (TvPage.Search in savedRows) rowFocus else null) { savedRows[TvPage.Search] = it }
                            }
                            TvPage.Favorites -> Column {
                                TvControl("Избранные станции", Modifier.focusRequester(first), Icons.Default.Radio) {
                                    navigate(TvPage.Radio)
                                }
                                if (favorites.isEmpty()) Text("Добавляйте песни кнопкой с сердцем в плеере", color = quiet)
                                TvTracks(favorites, now, favoritesState, favorites, toggleTrack, actions.play, ::openPlayer,
                                    rowFocus) { savedRows[TvPage.Favorites] = it }
                            }
                            TvPage.Music -> TvMusicMenu(first, selected[page], ::navigate, { utility = it }) {
                                showDownloads = true
                            }
                            TvPage.Themes -> TvThemes(first, theme, chooseTheme)
                            TvPage.Collections, TvPage.Fresh, TvPage.Popular ->
                                TvFeed(page, first, now, actions.song, ::openPlayer,
                                    feedLists.getOrPut(page) { LazyListState() }, rowFocus, collectionLink,
                                    { collectionLink = it }, { savedRows[page] = it })
                            TvPage.Genres -> TvGenres(first,genre,{ genre = it },now,actions.song,::openPlayer,
                                rowFocus) { savedRows[TvPage.Genres] = it }
                            TvPage.Settings -> {
                                val restore = selected[page]?.takeIf { it in listOf(TvPage.History,TvPage.Diagnostics,TvPage.Themes) }
                                fun anchor(target: TvPage?) = if (restore == target) Modifier.focusRequester(first) else Modifier
                                var resume by remember { mutableStateOf(TrackResumeSettings.enabled(context)) }
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvControl("Оформление", anchor(TvPage.Themes), Icons.Default.Palette) { navigate(TvPage.Themes) }
                                    TvControl("Продолжать с места остановки · " + if (resume) "Да" else "Нет",
                                        anchor(null), Icons.Default.Restore) {
                                        resume = !resume
                                        TrackResumeSettings.setEnabled(context,resume)
                                    }
                                    val clipLabel = when (now.clipMode) {
                                        ChartClipPolicy.MANUAL -> "Вручную"
                                        ChartClipPolicy.AUTO -> "Автоматически"
                                        ChartClipPolicy.AUDIO -> "Только аудио"
                                    }
                                    TvControl("Клипы в ТОПе · " + clipLabel, icon = Icons.Default.PlayArrow) {
                                        val modes = ChartClipPolicy.entries
                                        actions.clipMode(modes[(now.clipMode.ordinal + 1) % modes.size])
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
private fun TvAudioQueue(player: MediaController?, first: FocusRequester, close: () -> Unit) {
    val context = LocalContext.current
    val size = player?.mediaItemCount ?: 0
    val index = player?.currentMediaItemIndex?.coerceAtLeast(0) ?: 0
    Column {
        TvControl("К плееру", Modifier.focusRequester(first), Icons.Default.ArrowBack) { close() }
        LazyColumn(state = rememberLazyListState(index)) {
            items(size) { i ->
                val media = player?.takeIf { i < it.mediaItemCount }?.getMediaItemAt(i)
                val item = media?.mediaMetadata
                if (item != null) TvSongRow(i, item.title.toString(), item.artist?.toString().orEmpty(),
                    item.artworkUri?.toString(), index == i, id = media?.mediaId.orEmpty()) {
                    TrackResumeSettings.select(context, player, i)
                    player.play()
                    close()
                }
            }
        }
    }
}
