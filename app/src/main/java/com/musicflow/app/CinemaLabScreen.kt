package com.musicflow.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val CinemaPurple: Color
    @Composable get() = seasonalColor(Color(0xFFBB9BFF), Color(0xFFFFB45E))
private val CinemaDark: Color
    @Composable get() = seasonalColor(Color(0xFF151923), Color(0xFF18110E))
private val CinemaTile: Color
    @Composable get() = seasonalColor(Color(0xFF23283A), Color(0xFF32241F))
private val CinemaTextMuted: Color
    @Composable get() = seasonalColor(Color(0xFFB5B6C5), Color(0xFFD8BCA2))

@Composable
internal fun CinemaLabScreen(modifier: Modifier = Modifier,
    expandedState: MutableState<Boolean> = remember { mutableStateOf(false) },
    tvDirectory: TvCinemaDirectory = remember { TvCinemaDirectory() }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf(CinemaNativeSources.sources(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var shelves by remember { mutableStateOf<List<CinemaRutubeShelf>>(emptyList()) }
    var shelfCache by remember { mutableStateOf<Map<String, CinemaRutubePage>>(emptyMap()) }
    var otherCatalogs by remember { mutableStateOf<Map<String, List<CinemaTitle>>>(emptyMap()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var section by remember { mutableStateOf("Главная") }
    var selectedShelf by remember { mutableStateOf<CinemaRutubeShelf?>(null) }
    var shelfBusy by remember { mutableStateOf(false) }
    val liveSearch = rememberLiveSearch(SearchSection.CINEMA)
    var query by remember { mutableStateOf("") }
    var searched by remember { mutableStateOf<List<CinemaTitle>>(emptyList()) }
    var searchBusy by remember { mutableStateOf(false) }
    var repeatSearch by remember { mutableIntStateOf(0) }
    var selectedSource by remember { mutableStateOf("all") }
    var addDialog by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<CinemaTitle?>(null) }
    var detailsBusy by remember { mutableStateOf(false) }
    var detailsError by remember { mutableStateOf<String?>(null) }
    var tvShow by remember { mutableStateOf<CinemaTvShow?>(null) }
    var season by remember { mutableIntStateOf(1) }
    var episodes by remember { mutableStateOf<List<CinemaTitle>>(emptyList()) }
    var episodesBusy by remember { mutableStateOf(false) }
    var episodeAuditMessage by remember { mutableStateOf("") }
    var seriesLookup by remember { mutableStateOf<CinemaSeriesLookup?>(null) }
    var activeSeriesGroup by remember { mutableStateOf<CinemaSeriesGroup?>(null) }
    var playing by remember { mutableStateOf<Pair<CinemaTitle, String>?>(null) }
    var playerExpanded by expandedState
    var playerShow by remember { mutableStateOf<CinemaTvShow?>(null) }
    var playerSeriesLookup by remember { mutableStateOf<CinemaSeriesLookup?>(null) }
    var playerGroup by remember { mutableStateOf<CinemaSeriesGroup?>(null) }
    var playerSeason by remember { mutableIntStateOf(1) }
    // Browsing another season must not redirect the transport for the playing episode.
    var playerSeasons by remember { mutableStateOf<Map<Int, List<CinemaTitle>>>(emptyMap()) }
    val playerEpisodes = playerSeasons[playerSeason].orEmpty()
    var pendingEpisode by remember { mutableStateOf<CinemaTitle?>(null) }
    var playerEpisodesBusy by remember { mutableStateOf(false) }
    var playerAuditMessage by remember { mutableStateOf("") }
    var playerError by remember { mutableStateOf<String?>(null) }
    var favorites by remember { mutableStateOf(CinemaLabSources.favoriteKeys(context)) }
    var watchedKeys by remember(context) { mutableStateOf(CinemaLabSources.watchedKeys(context)) }
    DisposableEffect(context) {
        val unsubscribe = CinemaLabSources.observeWatched(context) { watchedKeys = it }
        onDispose { unsubscribe() }
    }
    val firstSource = sources.firstOrNull {
        it.format == CinemaSourceFormat.RUTUBE_FEED
    }
    val displayMedia = selectedSource == "all" || selectedSource == firstSource?.id

    val tv = context.isMusicFlowTv
    var searchError by remember { mutableStateOf<Exception?>(null) }
    var failedContinuation by remember { mutableStateOf<String?>(null) }
    var shelfError by remember { mutableStateOf<String?>(null) }
    var retryShelf by remember { mutableIntStateOf(0) }
    var cacheOwner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sources, refresh) {
        loading = true
        loadError = null
        if (!tv || cacheOwner != firstSource?.id) {
            shelves = emptyList()
            shelfCache = emptyMap()
            cacheOwner = firstSource?.id
        }
        try {
            if (firstSource != null && tv) {
                fun show(snapshot: TvCinemaSnapshot) {
                    shelves = snapshot.shelves
                    shelfCache = shelfCache + snapshot.pages
                }
                if (shelfCache.isEmpty()) TvCinemaCache.read(context,firstSource.id)?.let(::show)
                val catalog = tvDirectory.home(firstSource.id,::show)
                TvCinemaCache.save(context,catalog)
            } else if (firstSource != null) {
                val available = CinemaRutubeCatalog.shelves()
                shelves = available
                val priority = (
                    available.filter { it.section == "Главная" }.take(3) +
                    available.filter { it.section == "По жанрам" }.take(4)
                ).distinctBy { it.url }
                val list = coroutineScope {
                    priority.map { item ->
                        async(Dispatchers.IO) {
                            item.url to runCatching {
                                CinemaRutubeCatalog.loadShelf(item, firstSource.id)
                            }.getOrNull()
                        }
                    }.awaitAll()
                }
                val initialCache = list.mapNotNull { (url, data) ->
                    if (data == null) null else url to data
                }.toMap()
                shelfCache = initialCache + shelfCache
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            loadError = if (tv) tvCatalogError(e,shelfCache.isNotEmpty())
                else "Каталог временно недоступен: " + (e.message ?: "ошибка сети")
        } finally {
            loading = false
        }
    }

    // A denied built-in feed must not prevent the user's other sources loading.
    LaunchedEffect(sources, refresh) {
            val extras = sources.filter { it.format != CinemaSourceFormat.RUTUBE_FEED }
            for (source in extras) {
                try {
                    otherCatalogs = otherCatalogs + (source.id to
                        CinemaNativeSources.load(source))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    otherCatalogs = otherCatalogs + (source.id to listOf(
                        CinemaNativeSources.placeholder(source, e)
                    ))
                }
            }
            otherCatalogs = otherCatalogs.filterKeys { key ->
                extras.any { it.id == key }
            }
    }

    LaunchedEffect(selectedShelf?.url, firstSource?.id, refresh, sources, retryShelf) {
        shelfError = null
        failedContinuation = null
        val wanted = selectedShelf ?: return@LaunchedEffect
        val src = firstSource ?: return@LaunchedEffect
        if (shelfCache.containsKey(wanted.url) && !tv) return@LaunchedEffect
        shelfBusy = true
        try {
            val page = if (tv) tvCatalogRequest { tvDirectory.page(wanted,src.id) }
                else CinemaRutubeCatalog.loadShelf(wanted, src.id)
            shelfCache = shelfCache + (wanted.url to page)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            shelfError = if (tv) tvCatalogError(e,shelfCache.containsKey(wanted.url))
                else "Подборка недоступна: " + (e.message ?: "ошибка сети")
        } finally {
            shelfBusy = false
        }
    }

    val catalogFilter = CinemaCatalogFilter(section, selectedShelf, displayMedia, query.trim())
    LaunchedEffect(query, firstSource?.id, if (tv) null else shelves, selectedSource, selectedShelf?.url, repeatSearch) {
        searchError = null
        searched = emptyList()
        val text = query.trim()
        if (!catalogFilter.globalSearch || firstSource == null) return@LaunchedEffect
        if (tv) searched = tvDirectory.previous(text,firstSource.id)
        searchBusy = true
        try {
            delay(550)
            val hits = if (tv) tvDirectory.search(text,firstSource.id)
                else CinemaRutubeCatalog.search(text,firstSource.id,shelves)
            searched = hits
                .distinctBy { it.key }
                .sortedWith(compareBy<CinemaTitle> {
                    if (it.title.equals(text, true)) 0
                    else if (it.title.startsWith(text, true)) 1
                    else 2
                }.thenBy { it.title.lowercase() })
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            searchError = e
        } finally {
            searchBusy = false
        }
    }

    // One episode must discover its complete show, not only nearby cached cards.
    LaunchedEffect(details?.key) {
        val film = details ?: return@LaunchedEffect
        detailsError = null
        tvShow = null
        seriesLookup = null
        episodes = emptyList()
        episodeAuditMessage = ""
        season = film.seasonNumber ?: 1
        if (film.pageUrl == null) return@LaunchedEffect
        detailsBusy = true
        try {
            val resolved = CinemaNativeSources.resolvePage(film)
            if (details?.key == film.key) {
                details = resolved
                season = resolved.seasonNumber ?: season
            }
            val id = CinemaRutubeSource.videoId(film.pageUrl)
            if (id != null) {
                val lookup = CinemaSeriesSearch.lookup(
                    resolved, shelves,
                    (shelfCache.values.flatMap { it.films } +
                        otherCatalogs.values.flatten() + searched +
                        activeSeriesGroup?.items.orEmpty()).distinctBy { it.key }
                )
                seriesLookup = lookup
                tvShow = CinemaSeriesSearch.fallbackShow(lookup, resolved)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            detailsError = e.message ?: "Не удалось загрузить информацию"
        } finally {
            detailsBusy = false
        }
    }

    LaunchedEffect(tvShow?.id, season, details?.key, seriesLookup) {
        val show = tvShow ?: activeSeriesGroup?.let { group ->
            CinemaTvShow(0, group.title, "", group.seasons.maxOrNull() ?: 1,
                group.representative.poster)
        } ?: return@LaunchedEffect
        val film = details ?: return@LaunchedEffect
        episodesBusy = true
        episodes = emptyList()
        episodeAuditMessage = "Загружаем список серий для сверки…"
        try {
            val cached = (shelfCache.values.flatMap { it.films } +
                otherCatalogs.values.flatten() + searched +
                activeSeriesGroup?.items.orEmpty() + film).distinctBy { it.key }
            val native = if (show.id > 0) {
                try {
                    CinemaRutubeSeries.loadEpisodes(show.id, season, film.sourceId)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                CinemaSeriesSearch.inSeason(
                    seriesLookup ?: CinemaSeriesLookup(null, cached, false, ""), season
                )
            }
            episodes = CinemaSeriesSearch.reconcileSeason(
                show, season, film.sourceId, shelves, cached, native,
                seriesLookup?.guide
            ) { found, progress ->
                episodes = found
                episodeAuditMessage = progress
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            detailsError = "Список серий: " + (e.message ?: "недоступен")
            episodeAuditMessage = "Не удалось завершить сверку"
        } finally {
            episodesBusy = false
        }
    }

    fun openFilm(item: CinemaTitle) {
        liveSearch.finish()
        activeSeriesGroup = null
        details = item
    }

    fun toggleFavorite(item: CinemaTitle) {
        favorites = if (item.key in favorites) favorites - item.key
            else favorites + item.key
        CinemaLabSources.saveFavorites(context, favorites)
    }

    fun startVideo(item: CinemaTitle) {
        val uri = item.streamUrl ?: return
        if (!CinemaLabSources.isSafeHttps(uri)) return
        CinemaLabSources.markRecent(context, item.key)
        playerGroup = activeSeriesGroup
        playerSeriesLookup = seriesLookup
        playerShow = tvShow ?: activeSeriesGroup?.let { group ->
            CinemaTvShow(
                id = 0, name = group.title, description = "",
                seasons = group.seasons.maxOrNull() ?: 1,
                cover = group.representative.poster
            )
        }
        pendingEpisode = null
        playerSeason = item.seasonNumber ?: season
        playerSeasons = if (playerShow != null) mapOf(playerSeason to CinemaSeriesSearch.organize(
            episodes + activeSeriesGroup?.episodesIn(playerSeason).orEmpty() + item
        )) else emptyMap()
        playerError = null
        details = null
        playerExpanded = true
        playing = (if (playerShow != null && item.seasonNumber == null)
            item.copy(seasonNumber = playerSeason) else item) to uri
    }

    fun openEpisode(item: CinemaTitle) {
        detailsBusy = true
        detailsError = null
        scope.launch {
            try {
                val resolved = CinemaNativeSources.resolvePage(item)
                if (resolved.hasPlayback) startVideo(resolved)
                else detailsError = resolved.playbackDiagnostic ?:
                    "Для выбранной серии нет разрешённого видеопотока"
            } catch (e: Exception) {
                detailsError = e.message ?: "Не удалось открыть серию"
            } finally {
                detailsBusy = false
            }
        }
    }

    fun choosePlayerEpisode(item: CinemaTitle) {
        if (pendingEpisode != null) return
        playerError = null
        pendingEpisode = item.copy(seasonNumber = item.seasonNumber ?: playerSeason)
    }

    LaunchedEffect(pendingEpisode) {
        val target = pendingEpisode ?: return@LaunchedEffect
        try {
            val resolved = CinemaEpisodeNavigation.verified(target,
                CinemaSeriesSearch.enrich(CinemaNativeSources.resolvePage(target)))
            if (pendingEpisode != target) return@LaunchedEffect
            val uri = resolved?.streamUrl
            if (resolved != null && uri != null && CinemaLabSources.isSafeHttps(uri)) {
                CinemaLabSources.markRecent(context, resolved.key)
                playerSeason = resolved.seasonNumber ?: playerSeason
                playerExpanded = true
                playing = resolved to uri
            } else {
                playerError = "Не удалось открыть серию. Выберите другой вариант в списке."
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (pendingEpisode == target) playerError = "Не удалось открыть серию. Повторите попытку."
        } finally {
            if (pendingEpisode == target) pendingEpisode = null
        }
    }

    LaunchedEffect(playing?.first?.key) {
        val item = playing?.first ?: return@LaunchedEffect
        if (playerShow == null &&
            CinemaRutubeSource.videoId(item.pageUrl.orEmpty()) != null) {
            try {
                val lookup = CinemaSeriesSearch.lookup(
                    item, shelves,
                    (shelfCache.values.flatMap { it.films } +
                        otherCatalogs.values.flatten() + searched +
                        playerGroup?.items.orEmpty()).distinctBy { it.key }
                )
                playerSeriesLookup = lookup
                playerShow = CinemaSeriesSearch.fallbackShow(lookup, item)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                playerError = "Поиск сезонов: " + (e.message ?: "ошибка")
            }
        }
    }

    LaunchedEffect(playerShow, playerSeason, playing?.first?.sourceId) {
        val show = playerShow ?: return@LaunchedEffect
        val current = playing?.first ?: return@LaunchedEffect
        playerEpisodesBusy = true
        val requestedSeason = playerSeason
        playerAuditMessage = "Сверяем серии…"
        try {
            val cached = (shelfCache.values.flatMap { it.films } +
                otherCatalogs.values.flatten() + searched +
                playerGroup?.items.orEmpty() + current).distinctBy { it.key }
            val native = if (show.id > 0) {
                try {
                    CinemaRutubeSeries.loadEpisodes(
                        show.id, requestedSeason, current.sourceId
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                CinemaSeriesSearch.organize(
                    playerSeriesLookup?.let {
                        CinemaSeriesSearch.inSeason(it, requestedSeason)
                    }.orEmpty() + playerGroup?.episodesIn(requestedSeason).orEmpty()
                )
            }
            val result = CinemaSeriesSearch.reconcileSeason(
                show, requestedSeason, current.sourceId, shelves, cached, native,
                playerSeriesLookup?.guide
            ) { found, progress ->
                playerSeasons = playerSeasons + (requestedSeason to found)
                playerAuditMessage = progress
            }
            playerSeasons = playerSeasons + (requestedSeason to result)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            playerError = "Список серий: " + (e.message ?: "ошибка загрузки")
            playerAuditMessage = "Не удалось завершить сверку"
        } finally {
            playerEpisodesBusy = false
        }
    }

    fun requestNextShelf(item: CinemaRutubeShelf) {
        val src = firstSource ?: return
        val old = shelfCache[item.url] ?: return
        val next = old.next ?: return
        shelfBusy = true
        shelfError = null
        failedContinuation = null
        scope.launch {
            try {
                val extra = if (tv) tvCatalogRequest { CinemaRutubeCatalog.loadShelf(item,src.id,next) }
                    else CinemaRutubeCatalog.loadShelf(item, src.id, next)
                if (selectedShelf != item || shelfCache[item.url] != old) return@launch
                shelfCache = shelfCache + (item.url to CinemaRutubePage(
                    (old.films + extra.films).distinctBy { it.id },
                    extra.next
                ))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                if (selectedShelf != item) return@launch
                failedContinuation = item.url
                shelfError = if (tv) tvCatalogError(e,true) else "Не удалось загрузить продолжение: " +
                    (e.message ?: "ошибка")
            } finally { shelfBusy = false }
        }
    }

    val allItems = (
        shelfCache.values.flatMap { it.films } +
        otherCatalogs.values.flatten()
    ).distinctBy { it.key }
    val activeSelected = selectedShelf
    val selectedTitles = if (displayMedia) activeSelected?.let { shelfCache[it.url]?.films }.orEmpty()
        else otherCatalogs[selectedSource].orEmpty()
    val matches = if (tv && catalogFilter.globalSearch && searched.isEmpty())
        tvCachedMatches(query,shelfCache.values.flatMap { it.films }) else searched
    val categoryTitles = catalogFilter.results(allItems, selectedTitles, matches, favorites)
    val visibleProblem = when {
        catalogFilter.globalSearch -> searchError?.let { tvCatalogError(it,matches.isNotEmpty()) }
        activeSelected != null -> shelfError
        displayMedia -> loadError
        else -> null
    }
    fun reload() {
        when {
            catalogFilter.globalSearch -> repeatSearch++
            activeSelected != null && failedContinuation == activeSelected.url -> requestNextShelf(activeSelected)
            activeSelected != null -> retryShelf++
            else -> refresh++
        }
    }
    val groupedSeries = CinemaSeriesGrouping.group(categoryTitles)
    val groupingEnabled = section == "Сериалы" &&
        selectedShelf == null && query.isBlank()

    // Initial/empty lists often contain only the keyed footer. When RUTUBE
    // shelves or search results arrive, Compose would otherwise preserve that
    // footer anchor and visually jump to the END of the populated catalogue.
    val isHomeCatalog = section == "Главная" && query.isBlank() &&
        selectedShelf == null && selectedSource == "all" && displayMedia
    val hasVisibleContent = if (isHomeCatalog) {
        shelves.any { shelfCache[it.url]?.films?.isNotEmpty() == true }
    } else categoryTitles.isNotEmpty()
    val catalogScrollIdentity = CinemaCatalogScrollPolicy.identity(
        query = query,
        section = section,
        sourceId = selectedSource,
        shelfUrl = selectedShelf?.url,
        hasVisibleContent = hasVisibleContent,
        searching = searchBusy && query.trim().length >= 2
    )

    // Remember the scroll state outside the visibility branch so returning
    // from a video restores the same catalogue position and query.
    val catalogListState = key(catalogScrollIdentity) { rememberLazyListState() }
    CinemaPlayerCatalogLayout(modifier.fillMaxWidth().background(seasonalColor(CinemaDark, Color.Transparent)),
        playerExpanded = !context.isMusicFlowTv && playing != null && playerExpanded,
        player = {
        playing?.let { (item, url) ->
            CinemaNativeInlinePlayer(
                title = item.title,
                displayTitle = if (item.kind == CinemaKind.SERIES)
                    playerShow?.name ?: CinemaSeriesGrouping.titleFor(item.title) else item.title,
                episodeSubtitle = CinemaEpisodeVariantsPolicy.playerSubtitle(item),
                genre = item.genre,
                sourceKey = item.key,
                streamUrl = url,
                pageUrl = item.pageUrl,
                seriesShow = playerShow,
                seriesCurrent = item,
                seriesSeason = playerSeason,
                seriesEpisodes = playerEpisodes,
                navigationEpisodes = playerSeasons[item.seasonNumber ?: playerSeason].orEmpty(),
                episodeSwitching = pendingEpisode != null,
                episodeError = playerError,
                seriesLoading = playerEpisodesBusy,
                seriesExpected = playerSeriesLookup?.guide?.inSeason(playerSeason).orEmpty(),
                seriesGuideUrl = playerSeriesLookup?.guide?.url,
                seriesAuditMessage = playerAuditMessage,
                watchedKeys = watchedKeys,
                expanded = playerExpanded,
                modifier = if (playerExpanded) Modifier.weight(1f) else Modifier,
                onExpandedChange = { playerExpanded = it },
                onSeasonSelected = { playerSeason = it },
                onEpisodeSelected = ::choosePlayerEpisode,
                onClose = {
                    playerExpanded = false
                    pendingEpisode = null
                    playerSeasons = emptyMap()
                    playing = null
                    playerShow = null
                    playerGroup = null
                    playerSeriesLookup = null
                    playerError = null
                }
            )
            if (playerExpanded) playerError?.let { message ->
                Text(message, color = Color(0xFFFFB4B4),
                    modifier = Modifier.padding(horizontal = 15.dp))
            }
        }
        },
        catalog = {
        LazyColumn(
            state = catalogListState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 13.dp, end = 13.dp, bottom = 25.dp, top = 7.dp)
        ) {
            item(key = "catalog-header") {
                Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Кино", style = MaterialTheme.typography.headlineMedium,
                    color = Color.White, fontWeight = FontWeight.Bold)
                Text("Фильмы • Сериалы • Подборки",
                    style = MaterialTheme.typography.labelMedium,
                    color = CinemaTextMuted)
            }
            IconButton(onClick = { reload() }) {
                Icon(Icons.Filled.Refresh, "Обновить каталог", tint = CinemaPurple)
            }
            TextButton(onClick = { addDialog = true }) {
                Icon(Icons.Filled.Add, null, tint = CinemaPurple)
                Text("Источник", color = CinemaPurple)
            }
        }
        LiveSearchField(
            liveSearch, query, { query = it }, limit = 90, onRepeat = { repeatSearch++ },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
            placeholder = { Text(activeSelected?.let { "Поиск в подборке «${it.title}»" } ?: "Название фильма или сериала", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            shape = RoundedCornerShape(18.dp)
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("Главная", "Фильмы", "Сериалы", "Жанры", "По годам",
                "По странам", "Избранное").forEach { tab ->
                FilterChip(
                    selected = section == tab,
                    onClick = {
                        section = tab
                        selectedShelf = null
                        liveSearch.finish()
                        query = ""
                        selectedSource = "all"
                    },
                    label = { Text(tab) }
                )
            }
        }
        if (sources.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 13.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                sources.forEach { source ->
                    FilterChip(
                        selected = selectedSource == source.id,
                        onClick = { selectedSource = source.id; selectedShelf = null },
                        label = { Text(source.name.take(25)) }
                    )
                }
                if (selectedSource != "all" && selectedSource != firstSource?.id) {
                    TextButton(onClick = {
                        val updated = sources.filterNot { it.id == selectedSource }
                        sources = updated
                        CinemaNativeSources.save(context, updated)
                        selectedSource = "all"
                        selectedShelf = null
                    }) { Text("Удалить источник") }
                }
                TextButton(onClick = { selectedSource = "all" }) {
                    Text("Все источники")
                }
            }
        }
        if (loading || shelfBusy || searchBusy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        visibleProblem?.let { message ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(message, modifier = Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium,
                    color = if (tv) cream else Color(0xFFFFB4B4))
                if (tv) TvControl("Повторить",icon = Icons.Filled.Refresh) { reload() }
            }
        }

                }
            }
            val genreTab = when (section) {
                "Жанры" -> "По жанрам"
                "По годам" -> "По годам"
                "По странам" -> "По странам"
                else -> ""
            }
            if (genreTab.isNotEmpty() && displayMedia) {
                item(key = "genre-chips") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        shelves.filter { it.section == genreTab }.forEach { option ->
                            FilterChip(
                                selected = option.url == activeSelected?.url,
                                onClick = { selectedShelf = option },
                                label = { Text(option.title) }
                            )
                        }
                    }
                }
            }

            if (section == "Главная" && query.isBlank() && activeSelected == null &&
                selectedSource == "all" && displayMedia) {
                val featured = shelves.firstOrNull { it.section == "Главная" &&
                    shelfCache[it.url]?.films?.isNotEmpty() == true }
                val hero = featured?.let { shelfCache[it.url]?.films?.firstOrNull() }
                if (hero != null) {
                    item(key = "cinema-hero") {
                        CinemaHeroCard(hero, hero.key in watchedKeys, onClick = { openFilm(hero) })
                    }
                }
                shelves.filter { shelfCache[it.url]?.films?.isNotEmpty() == true }
                    .take(8).forEach { shelf ->
                        item(key = "shelf-" + shelf.url) {
                            CinemaPosterRail(shelf.title,
                                shelfCache[shelf.url]?.films.orEmpty().take(20),
                                watchedKeys = watchedKeys,
                                onClick = { openFilm(it) },
                                onMore = {
                                    selectedShelf = shelf
                                    section = "Жанры"
                                })
                        }
                    }
            } else {
                if (activeSelected != null) {
                    item(key = "selected-shelf") {
                        TextButton(onClick = { selectedShelf = null }) {
                            Icon(Icons.Filled.ArrowBack, null)
                            Text(activeSelected.title)
                        }
                    }
                }
                if (categoryTitles.isNotEmpty()) {
                    item(key = "count") {
                        Text(
                            if (query.length >= 2) "Найдено: " + categoryTitles.size
                            else activeSelected?.title ?: section,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (groupingEnabled && groupedSeries.isNotEmpty()) {
                    item(key = "series-group-hint") {
                        Text(
                            "Сериалы сгруппированы по названию. Выберите сериал, " +
                                "чтобы открыть сезоны и серии.",
                            color = CinemaTextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    items(groupedSeries, key = { group ->
                        group.representative.key
                    }) { group ->
                        CinemaSeriesGroupRow(
                            group = group,
                            watchedKeys = watchedKeys,
                            onClick = {
                                activeSeriesGroup = group
                                details = group.representative
                                season = group.seasons.firstOrNull() ?: 1
                            }
                        )
                    }
                } else {
                    items(categoryTitles, key = { it.key }) { film ->
                        CinemaBrowseRow(film, film.key in favorites, film.key in watchedKeys,
                            onClick = { openFilm(film) },
                            onFavorite = { toggleFavorite(film) })
                    }
                }
                if (activeSelected?.let { shelfCache[it.url]?.next != null } == true) {
                    item(key = "load-more") {
                        Button(
                            onClick = { requestNextShelf(activeSelected) },
                            enabled = !shelfBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Загрузить ещё") }
                    }
                }
                if (categoryTitles.isEmpty() && visibleProblem == null && !loading && !shelfBusy && !searchBusy) {
                    item(key = "empty") {
                        Text(when {
                            catalogFilter.needsGenre -> "Выберите жанр выше"
                            query.isNotBlank() && activeSelected != null -> "В загруженной части подборки совпадений нет."
                            query.isNotBlank() -> "Фильмы и серии не найдены. Попробуйте другое название."
                            else -> "В этой подборке пока нет доступных видео."
                        },
                            color = CinemaTextMuted, modifier = Modifier.padding(15.dp))
                    }
                }
            }
            item(key = "rights") {
                Text("Доступность просмотра зависит от условий правообладателей.",
                    color = CinemaTextMuted,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        }
    )

    details?.let { current ->
        Dialog(
            onDismissRequest = { details = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.96f).heightIn(max = 670.dp),
                color = CinemaTile, shape = RoundedCornerShape(24.dp)
            ) {
                val chosenGroup = activeSeriesGroup
                val selectedShow = tvShow ?: chosenGroup?.let { group ->
                    CinemaTvShow(
                        id = 0, name = group.title, description = "",
                        seasons = group.seasons.maxOrNull() ?: 1,
                        cover = group.representative.poster
                    )
                }
                val guide = seriesLookup?.guide
                val groupedEpisodes = remember(selectedShow, season, current.sourceId, episodes, chosenGroup) {
                    selectedShow?.let { show ->
                        CinemaSeriesSearch.mergeSeasonCandidates(
                            show.name, show.id, season, current.sourceId,
                            episodes, chosenGroup?.episodesIn(season).orEmpty()
                        )
                    }.orEmpty()
                }
                val coverage = remember(guide, season, groupedEpisodes) {
                    CinemaEpisodeAudit.coverage(guide, season, groupedEpisodes)
                }
                val rows = remember(groupedEpisodes, season, coverage) {
                    CinemaEpisodeVariantsPolicy.rows(groupedEpisodes, season, coverage.missing)
                }
                LazyColumn(
                    contentPadding = PaddingValues(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "details") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                CinemaPoster(current.poster, Modifier.width(110.dp).height(155.dp), current.alternatePoster)
                                Spacer(Modifier.width(13.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(current.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = Color.White, fontWeight = FontWeight.Bold)
                                    Text(current.genre, color = CinemaPurple)
                                    if (current.kind == CinemaKind.MOVIE ||
                                        (current.episodeNumber != null && activeSeriesGroup == null)) {
                                        CinemaWatchedLabel(current.key in watchedKeys)
                                        TextButton(onClick = {
                                            CinemaLabSources.setWatched(context, current.key,
                                                current.key !in watchedKeys)
                                        }) {
                                            Text(if (current.key in watchedKeys) "Снять отметку"
                                                else "Отметить просмотренным", color = CinemaPurple)
                                        }
                                    }
                                    current.year?.let {
                                        Text(it.toString(), color = CinemaTextMuted)
                                    }
                                }
                            }
                            Text(current.description, color = Color.White,
                                style = MaterialTheme.typography.bodyMedium)
                            if (detailsBusy) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text("Загружаем сведения…", color = CinemaTextMuted)
                            }
                            detailsError?.let {
                                Text(it, color = Color(0xFFFFB4B4),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (current.hasPlayback) {
                                Button(onClick = { startVideo(current) },
                                    modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Filled.PlayArrow, null)
                                    Text("Смотреть")
                                }
                            }
                        }
                    }
                    selectedShow?.let { show ->
                        item(key = "season-selector") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HorizontalDivider()
                                Text("Сериал: " + show.name, fontWeight = FontWeight.Bold,
                                    color = Color.White)
                                Text("Выберите сезон", color = CinemaTextMuted)
                                CinemaSeasonStrip(show.seasons, season, { season = it }) { n ->
                                    seriesLookup?.guide?.inSeason(n)?.size?.takeIf { it > 0 }?.let { " · $it" } ?: ""
                                }
                                if (episodesBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                val episodeGroups = rows.filter { it.variants.isNotEmpty() }
                                Text("Просмотрено в найденных сериях: " +
                                    CinemaEpisodeVariantsPolicy.countWatched(episodeGroups, watchedKeys) +
                                    " из " + episodeGroups.count { it.number != null },
                                    color = CinemaTextMuted, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    if (coverage.verifiedGuide) {
                                        "Эталон TVmaze: " + guide!!.seasons().size +
                                            " сезонов · " + coverage.expectedCount +
                                            " серий в сезоне. Найдено: " + coverage.foundCount
                                    } else {
                                        "Эталонное количество серий не подтверждено. " +
                                            "В источниках найдено: " + groupedEpisodes.size +
                                            ". Пропуски проверяются по нумерации."
                                    },
                                    color = CinemaTextMuted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (guide != null) {
                                    TextButton(onClick = {
                                        runCatching {
                                            context.startActivity(Intent(
                                                Intent.ACTION_VIEW, Uri.parse(guide.url)
                                            ))
                                        }
                                    }) {
                                        Text("Источник списка: TVmaze", color = CinemaPurple)
                                    }
                                }
                                if (episodeAuditMessage.isNotBlank()) {
                                    Text(episodeAuditMessage, color = CinemaTextMuted,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                if (groupedEpisodes.isEmpty() &&
                                    coverage.expected.isEmpty() && !episodesBusy) {
                                    Text("Для выбранного сезона серии пока недоступны.",
                                        color = CinemaTextMuted)
                                }
                            }
                        }
                        items(rows, key = { it.key }) { episode ->
                            CinemaEpisodeVariantCard(episode, watchedKeys, episodesBusy, ::openEpisode)
                        }
                    }
                    item(key = "details-footer") {
                        Column(Modifier.fillMaxWidth()) {
                            current.playbackDiagnostic?.let {
                                Text(it, color = CinemaTextMuted,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { details = null },
                                modifier = Modifier.align(Alignment.End)) {
                                Text("Закрыть", color = CinemaPurple)
                            }
                        }
                    }
                }
            }
        }
    }

    if (addDialog) {
        var input by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text("Добавить киноисточник") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    CatalogField(
                        value = input, onValueChange = { input = it.take(2048) },
                        label = { Text("HTTPS-ссылка на каталог или видео") }
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text("Поддерживаются страницы, JSON, M3U и прямые видеопотоки.",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    try {
                        require(sources.size < 30) { "Максимум 30 источников" }
                        val newSource = CinemaNativeSources.register(
                            "Каталог " + (sources.size + 1), input
                        )
                        require(sources.none { it.url == newSource.url }) {
                            "Этот источник уже добавлен"
                        }
                        val updated = sources + newSource
                        sources = updated
                        CinemaNativeSources.save(context, updated)
                        addDialog = false
                    } catch (e: Exception) {
                        error = e.message ?: "Ошибка адреса"
                    }
                }) { Text("Добавить") }
            },
            dismissButton = {
                TextButton(onClick = { addDialog = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
internal fun CinemaPoster(url: String?, modifier: Modifier = Modifier, alternate: String? = null, size: Int = 400) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(seasonalColor(Color(0xFF343248), Color(0xFF4D3022))),
        contentAlignment = Alignment.Center) {
        if (LocalContext.current.isMusicFlowTv) {
            TvNetworkImage(url,"Постер",ContentScale.Crop,TvArt.Movies,alternate,size) {
                Icon(Icons.Filled.Movie,null,tint = CinemaPurple)
            }
        } else if (!url.isNullOrBlank()) {
            Image(
                painter = rememberAsyncImagePainter(url),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else Icon(Icons.Filled.Movie, null, tint = CinemaPurple)
    }
}

@Composable
private fun CinemaHeroCard(film: CinemaTitle, watched: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().tvHighlight().clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFF342841)
    ) {
        Box(Modifier.fillMaxWidth().height(215.dp)) {
            CinemaPoster(film.poster, Modifier.fillMaxSize(), film.alternatePoster, 960)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.05f), Color(0xEB11121D))
            )))
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Text("Рекомендуем", color = CinemaPurple,
                    style = MaterialTheme.typography.labelMedium)
                Text(film.title, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = Color.White,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                CinemaWatchedLabel(watched)
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White)
                    Text("Подробнее", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun CinemaPosterRail(
    name: String,
    films: List<CinemaTitle>,
    watchedKeys: Set<String>,
    onClick: (CinemaTitle) -> Unit,
    onMore: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = Color.White, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f))
            TextButton(onClick = onMore) { Text("Все", color = CinemaPurple) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            items(films, key = { it.key }) { film ->
                Column(Modifier.width(126.dp).tvHighlight().clickable { onClick(film) }) {
                    Box {
                        CinemaPoster(film.poster, Modifier.fillMaxWidth().height(165.dp), film.alternatePoster)
                        if (film.key in watchedKeys) {
                            Surface(modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                                color = Color(0xE620442F), shape = RoundedCornerShape(8.dp)) {
                                Text("✓", modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    color = Color(0xFFB7F5C6), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(film.title, maxLines = 2, minLines = 2,
                        overflow = TextOverflow.Ellipsis, color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium)
                    CinemaWatchedLabel(film.key in watchedKeys)
                }
            }
        }
    }
}

@Composable
internal fun CinemaWatchedLabel(watched: Boolean) {
    if (watched) Text("✓ Просмотрено", color = Color(0xFF9CE3AF),
        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun CinemaBrowseRow(
    film: CinemaTitle,
    favorite: Boolean,
    watched: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit
) {
    Surface(
        color = seasonalColor(CinemaTile, Color.Transparent),
        shape = RoundedCornerShape(17.dp),
        modifier = Modifier.fillMaxWidth().seasonalGlass(17.dp)
    ) {
        Row(Modifier.fillMaxWidth().tvHighlight().clickable(onClick = onClick).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CinemaPoster(film.poster, Modifier.width(89.dp).height(117.dp), film.alternatePoster)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(film.title, color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                CinemaWatchedLabel(watched)
                Text(film.genre, color = CinemaPurple,
                    style = MaterialTheme.typography.labelSmall)
                Text(film.description, color = CinemaTextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onFavorite) {
                Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    "Избранное", tint = CinemaPurple)
            }
        }
    }
}

@Composable
private fun CinemaSeriesGroupRow(
    group: CinemaSeriesGroup,
    watchedKeys: Set<String>,
    onClick: () -> Unit
) {
    Surface(
        color = seasonalColor(CinemaTile, Color.Transparent),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().seasonalGlass(18.dp).tvHighlight().clickable(onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CinemaPoster(
                group.representative.poster,
                Modifier.width(90.dp).height(123.dp), group.representative.alternatePoster
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    group.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "Сезонов в каталоге: " + group.seasons.size +
                        " · Серий найдено: " + group.episodesCount,
                    color = CinemaPurple,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Просмотрено из найденных: " +
                        CinemaWatchPolicy.countWatched(group.items.map { it.key }, watchedKeys) +
                        " / " + group.episodesCount,
                    color = CinemaTextMuted,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Icon(Icons.Filled.PlayArrow, "Открыть сериал", tint = CinemaPurple)
        }
    }
}
