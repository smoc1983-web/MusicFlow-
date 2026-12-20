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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

@Composable
internal fun TvChart(first: FocusRequester, now: TvNow, period: TopSongsPeriod, region: TopSongsRegion,
    cache: MutableMap<Pair<TopSongsPeriod,TopSongsRegion>,Pair<Long,List<TopSong>>>, list: LazyListState,
    setPeriod: (TopSongsPeriod) -> Unit, setRegion: (TopSongsRegion) -> Unit,
    play: (TopSong,List<TopSong>) -> Unit, open: () -> Unit, rowFocus: TvRowFocus,
    focused: (String) -> Unit) {
    val key = period to region
    var rows by remember(key) { mutableStateOf(emptyList<TopSong>()) }
    val ids = remember(rows) { rows.map { musicKey(it.artist) + "|" + musicKey(it.title) } }
    val rowAnchor = rememberTvRowAnchor(list, ids, rowFocus)
    var revision by remember(key) { mutableIntStateOf(0) }
    var message by remember(key) { mutableStateOf("") }
    LaunchedEffect(key,revision) {
        val old = cache[key]
        if (revision == 0 && old != null && System.currentTimeMillis() - old.first < 1_800_000L) {
            rows = old.second
            return@LaunchedEffect
        }
        message = "Загружаем чарт…"
        try {
            rows = TopSongsDirectory.fetch(period,region)
            if (rows.isNotEmpty()) cache[key] = System.currentTimeMillis() to rows
            message = if (rows.isEmpty()) "В чарте пока нет записей" else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { message = "Не удалось загрузить чарт. Повторите попытку." }
    }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            val label = when(period) {
                TopSongsPeriod.WEEK -> "За неделю"
                TopSongsPeriod.MONTH -> "За месяц"
                TopSongsPeriod.YEAR -> "За год"
            }
            Text(region.label + "  ·  " + label, color = quiet)
            Spacer(Modifier.width(10.dp))
            TvControl("Обновить", Modifier.focusRequester(first), Icons.Default.Refresh) { revision++ }
            TvControl("Регион", icon = Icons.Default.Public) {
                list.requestScrollToItem(0)
                setRegion(if (region == TopSongsRegion.WORLD) TopSongsRegion.RUSSIA else TopSongsRegion.WORLD)
            }
            TvControl("Период", icon = Icons.Default.DateRange) {
                list.requestScrollToItem(0)
                setPeriod(TopSongsPeriod.entries[(period.ordinal + 1) % TopSongsPeriod.entries.size])
            }
        }
        if (message.isNotBlank()) Text(message,color = honey)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LazyColumn(Modifier.weight(1f),state = list) {
                itemsIndexed(rows) { index, song ->
                    val active = now.title == song.title && now.artist == song.artist
                    TvSongRow(index, song.title, song.artist, song.artwork, active,
                        detail = "%,d".format(song.listenCount),
                        modifier = rowAnchor(index).onFocusChanged { if (it.isFocused) focused(ids[index]) }) {
                        if (active) open() else play(song,rows)
                    }
                }
            }
            if (now.title.isNotBlank()) Column(Modifier.width(194.dp)) {
                now.sleeve(132.dp)
                Text(now.title, color = cream, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text(now.artist, color = quiet, maxLines = 1)
                Text(now.status.orEmpty(), color = honey, maxLines = 2)
            }
        }
    }
}

@Composable
internal fun TvFeed(page: TvPage, first: FocusRequester, now: TvNow,
    play: (HomeSong,List<HomeSong>) -> Unit, open: () -> Unit,
    list: LazyListState, rowFocus: TvRowFocus, collectionLink: String?,
    chooseCollection: (String) -> Unit, focused: (String) -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var sections by remember { mutableStateOf(emptyList<HomeCollection>()) }
    var selected by remember { mutableStateOf<HomeCollection?>(null) }
    var songs by remember { mutableStateOf(emptyList<HomeSong>()) }
    var notice by remember { mutableStateOf("") }
    val rowAnchor = rememberTvRowAnchor(list, songs.map { it.id }, rowFocus)
    LaunchedEffect(revision) {
        notice = "Загрузка…"
        songs = emptyList()
        if (revision > 0) list.requestScrollToItem(0)
        try {
            if (page == TvPage.Collections && selected == null) {
                sections = withContext(Dispatchers.IO) { parseCollections(getZaycevPage("https://zaycev.net/")) }
                selected = sections.firstOrNull { it.link == collectionLink } ?: sections.firstOrNull()
            }
            val address = when (page) {
                TvPage.Popular -> "https://zaycev.net/popular/index.html"
                TvPage.Fresh -> "https://zaycev.net/new/index.html"
                else -> selected?.link
            }
            if (address != null) songs = withContext(Dispatchers.IO) { parseHomeSongs(getZaycevPage(address)) }
            notice = if (songs.isEmpty()) "В этом разделе пока нет записей" else ""
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notice = "Раздел недоступен. Повторите загрузку." }
    }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            TvControl("Обновить",Modifier.focusRequester(first),Icons.Default.Refresh) {
                selected = null
                revision++
            }
            sections.forEach { item ->
                TvControl(item.title,selected = selected == item) { selected = item; chooseCollection(item.link); revision++ }
            }
        }
        if (notice.isNotBlank()) Text(notice, color = quiet)
        LazyColumn(state = list) { homeSongs(songs,now,play,open,rowAnchor,focused) }
    }
}

private fun LazyListScope.homeSongs(rows: List<HomeSong>, now: TvNow,
    play: (HomeSong,List<HomeSong>) -> Unit, open: () -> Unit,
    anchor: (Int) -> Modifier, focused: (String) -> Unit) {
    itemsIndexed(rows) { index,song ->
        val active = song.artist == now.artist && song.title == now.title
        TvSongRow(index,song.title,song.artist,song.image,active,song.id,
            if (song.durationSec > 0) formatTrackDuration(song.durationSec) else "",
            modifier = anchor(index).onFocusChanged { if (it.isFocused) focused(song.id) }) {
            if (active) open() else play(song,rows)
        }
    }
}

@Composable
internal fun TvGenres(first: FocusRequester, genre: String, choose: (String) -> Unit, now: TvNow,
    play: (HomeSong, List<HomeSong>) -> Unit, open: () -> Unit,
    rowFocus: TvRowFocus, focused: (String) -> Unit) {
    var refresh by remember { mutableIntStateOf(0) }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.width(170.dp).verticalScroll(rememberScrollState())) {
            musicGenres.forEach { (name,slug) ->
                TvControl(name, Modifier.fillMaxWidth().then(if (slug == genre) Modifier.focusRequester(first) else Modifier),
                    selected = slug == genre) { if (genre == slug) refresh++ else choose(slug) }
            }
        }
        key(genre,refresh) {
            var rows by remember { mutableStateOf(emptyList<HomeSong>()) }
            var candidates by remember { mutableStateOf(emptyList<HomeSong>()) }
            var checked by remember { mutableIntStateOf(0) }
            var batch by remember { mutableIntStateOf(0) }
            var busy by remember { mutableStateOf(true) }
            var message by remember { mutableStateOf("") }
            val verifier = remember { ZaycevGenre { path -> getZaycevPage(ZaycevGenre.ORIGIN + path,true) } }
            LaunchedEffect(batch) {
                message = "Проверяем жанр…"
                try {
                    if (batch == 0) candidates = withContext(Dispatchers.IO) {
                        ZaycevGenre.candidates(getZaycevPage(ZaycevGenre.ORIGIN + "/genres/$genre/index.html"),genre)
                    }
                    for (group in candidates.drop(checked).take(12).chunked(4)) {
                        rows = rows + withContext(Dispatchers.IO) { verifier.matching(group,genre) }
                        checked += group.size
                    }
                    message = if (rows.isEmpty()) "Нет подтверждённых записей" else ""
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { message = "Жанр недоступен. Выберите ещё раз." }
                finally { busy = false }
            }
            val list = rememberLazyListState()
            val anchor = rememberTvRowAnchor(list, rows.map { it.id }, rowFocus)
            LazyColumn(Modifier.weight(1f), state = list) {
                homeSongs(rows, now, play, open, anchor, focused)
                if (message.isNotBlank()) item { Text(message, color = honey) }
                if (checked < candidates.size) item {
                    TvControl(if (busy) "Проверяем…" else "Загрузить ещё") {
                        if (!busy) { busy = true; batch++ }
                    }
                }
            }
        }
    }
}
