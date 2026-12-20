package com.musicflow.app

import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.rememberAsyncImagePainter
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

private val Violet = Color(0xFFB99CFF)
private val Panel = Color(0xFF1D2130)

internal data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artwork: String?,
    val stream: String,
    val durationSec: Long,
    val collectionTitle: String? = null,
    val alternatives: List<MusicStream> = emptyList()
)

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val playerState = mutableStateOf<MediaController?>(null)
    private var torrentReturn by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == OPEN_TORRENT_AUDIO) torrentReturn++
        AppDiagnostics.initialize(this)
        // Erase credentials used by the retired provider; this release does
        // not retain account tokens or related Android Keystore entries.
        runCatching { deleteSharedPreferences("musicflow_vk_private") }
        runCatching {
            java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                .deleteEntry("com.musicflow.app.vk.audio.credentials.v1")
        }
        val appVersion = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty()
        AppDiagnostics.info("App", "MusicFlow " + appVersion +
            " launched; package=" + packageName + "; Android SDK=" + android.os.Build.VERSION.SDK_INT)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync().also { future ->
            future.addListener({
                runCatching {
                    playerState.value = future.get().also {
                        TvVideoSurfaceBridge.registerMainController(it)
                    }
                    AppDiagnostics.info("Player", "controller connected")
                }.onFailure { AppDiagnostics.failure("Player", "connect", it) }
            }, ContextCompat.getMainExecutor(this))
        }
        setContent {
            var themeStyle by remember {
                val preferences = getSharedPreferences("musicflow", MODE_PRIVATE)
                val oldKey = preferences.getString("ui_theme", null)
                val seasonalApplied = preferences.getBoolean("christmas_fireplace_789_applied", false)
                val selected = MusicFlowStyle.firstLaunchStyle(oldKey, seasonalApplied)
                // Persist both values together. Future launches preserve a manual choice.
                if (!seasonalApplied || oldKey != selected.name) {
                    preferences.edit().putString("ui_theme", selected.name)
                        .putBoolean("christmas_fireplace_789_applied", true).apply()
                }
                mutableStateOf(selected)
            }
            val palette = musicFlowPalette(themeStyle)
            // Material3 DropdownMenu/AlertDialog use surfaceContainer, not surface.
            // Override the container family so popups match the AudioBook theme.
            val scheme = if (palette.isLight) lightColorScheme(
                primary = palette.accent,
                onPrimary = palette.background,
                secondary = palette.accent,
                background = palette.background,
                surface = palette.surface,
                surfaceContainer = palette.surface,
                surfaceContainerLow = palette.surface,
                surfaceContainerHigh = palette.surface,
                surfaceContainerHighest = palette.surface,
                surfaceVariant = palette.surface,
                onBackground = palette.foreground,
                onSurface = palette.foreground,
                onSurfaceVariant = palette.foreground,
                outline = palette.muted
            ) else darkColorScheme(
                primary = palette.accent,
                onPrimary = palette.background,
                secondary = palette.accent,
                background = palette.background,
                surface = palette.surface,
                surfaceContainer = palette.surface,
                surfaceContainerLow = palette.surface,
                surfaceContainerHigh = palette.surface,
                surfaceContainerHighest = palette.surface,
                surfaceVariant = palette.surface,
                onBackground = palette.foreground,
                onSurface = palette.foreground,
                onSurfaceVariant = palette.foreground,
                outline = palette.muted
            )
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = palette.isLight
                    isAppearanceLightNavigationBars = palette.isLight
                }
            }
            MaterialTheme(colorScheme = if (palette.isFestive) scheme.copy(
                secondaryContainer = Color(0xFF824517),
                onSecondaryContainer = palette.foreground,
                primaryContainer = Color(0xFF633514),
                onPrimaryContainer = palette.foreground,
                tertiaryContainer = palette.surface,
                onTertiaryContainer = palette.foreground
            ) else scheme) {
                CompositionLocalProvider(LocalMusicFlowPalette provides palette) {
                    Surface(color = palette.background) {
                        Box(Modifier.fillMaxSize()) {
                        MusicScreen(
                            player = playerState.value,
                            torrentReturn = torrentReturn,
                            saved = { loadFavorites() },
                            save = { saveFavorites(it) },
                            themeStyle = themeStyle,
                            onThemeSelect = { selected ->
                                themeStyle = selected
                                getSharedPreferences("musicflow", MODE_PRIVATE).edit()
                                    .putString("ui_theme", selected.name).apply()
                            }
                        )
                        // Official and stable TEST packages have isolated, verified update feeds.
                        if (MusicFlowUpdates.supportsUpdates(this@MainActivity)) MusicFlowAutoUpdate()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == OPEN_TORRENT_AUDIO) torrentReturn++
    }

    override fun onResume() {
        super.onResume()
        TvVideoSurfaceBridge.onMainResume()
    }

    override fun onPause() {
        TvVideoSurfaceBridge.onMainPause()
        super.onPause()
    }

    override fun onDestroy() {
        TvVideoSurfaceBridge.unregisterMainController(playerState.value)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }

    private fun loadFavorites(): List<Track> = runCatching {
        val text = getSharedPreferences("musicflow", MODE_PRIVATE).getString("favorites", "[]")
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val id = obj.optString("id")
            val stream = obj.optString("stream")
            if (id.isBlank() || id.startsWith("archive:")) return@mapNotNull null
            val alternatives = decodeStreams(obj.optString("alternatives"))
            val fallback = if (validSavedTrack(id, stream)) null
                else alternatives.firstOrNull() ?: return@mapNotNull null
            Track(
                fallback?.id ?: id,
                obj.optString("title"),
                obj.optString("artist"),
                obj.optString("artwork").takeIf {
                    it.startsWith("https://") || (id.startsWith("local:") && it.startsWith("content://"))
                },
                fallback?.uri ?: stream,
                obj.optLong("durationSec"),
                obj.optString("collectionTitle").takeIf { it.isNotBlank() },
                if (fallback != null) alternatives.drop(1) else alternatives
            )
        }
    }.getOrDefault(emptyList())

    private fun saveFavorites(items: List<Track>) {
        val a = JSONArray()
        items.forEach { t ->
            a.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("artist", t.artist)
                put("artwork", t.artwork ?: "")
                put("stream", t.stream)
                put("durationSec", t.durationSec)
                put("collectionTitle", t.collectionTitle ?: "")
                put("alternatives", encodeStreams(t.alternatives))
            })
        }
        getSharedPreferences("musicflow", MODE_PRIVATE)
            .edit().putString("favorites", a.toString()).apply()
    }
}

@Composable
private fun MusicScreen(
    player: MediaController?,
    torrentReturn: Int,
    saved: () -> List<Track>,
    save: (List<Track>) -> Unit,
    themeStyle: MusicFlowStyle,
    onThemeSelect: (MusicFlowStyle) -> Unit
) {
    val palette = LocalMusicFlowPalette.current
    val scope = rememberCoroutineScope()
    val resultListState = rememberLazyListState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var failedSources by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    val homeSequence = remember { AtomicInteger(0) }
    var tvSelection by remember { mutableStateOf<Job?>(null) }
    var pendingHomeSong by remember { mutableStateOf<String?>(null) }
    var homePlaybackMessage by remember { mutableStateOf<String?>(null) }
    var clipMode by remember { mutableStateOf(context.chartClipMode()) }
    var showClipSettings by remember { mutableStateOf(false) }
    var clipOffer by remember { mutableStateOf<Pair<TopSong,List<TopSong>>?>(null) }
    val favorites = remember { mutableStateListOf<Track>().also { it.addAll(saved()) } }
    var radioFavoritesRevision by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var appliedSearch by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(SearchMode.ALL) }
    var sortMode by remember { mutableStateOf(SortMode.RELEVANCE) }
    // Unified MusicFlow opens the usual music home. Cinema TEST v12 is available as "Кино".
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var localMusic by rememberSaveable { mutableStateOf(false) }
    var localCinema by rememberSaveable { mutableStateOf(false) }
    var localVideo by remember { mutableStateOf<LocalMediaEntry?>(null) }
    val onlineExpanded = remember(tab, localCinema) { mutableStateOf(false) }
    val torrentSelection = remember(tab) { mutableStateOf<TorrentMediaFile?>(null) }
    val videoFocused = (tab == 7 && (if (localCinema) localVideo != null else onlineExpanded.value)) ||
        (tab == 9 && torrentSelection.value?.kind == TorrentMediaKind.VIDEO)
    var sectionMenu by remember { mutableStateOf(false) }
    var torrentWarning by remember { mutableStateOf(false) }
    val torrentQueue by TorrentAudioPlayback.queue.collectAsState()
    fun openTorrent() {
        if (torrentQueue != null || TorrentPreferences.skipVpnWarning(context)) tab = 9
        else torrentWarning = true
    }
    var showAppearanceMenu by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showTrackResumeDialog by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var previewNote by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var expandedPlayer by remember { mutableStateOf(false) }
    var queueCatalog by remember { mutableStateOf<List<Track>>(emptyList()) }
    val recoveryMessage by MusicPlaybackRecovery.message.collectAsState()
    var canPause by remember { mutableStateOf(false) }
    var playerStatus by remember { mutableStateOf<String?>(null) }
    val playbackStatus = recoveryMessage ?: playerStatus
    var playing by remember { mutableStateOf(false) }
    var currentArtwork by remember { mutableStateOf<String?>(null) }
    var radioShuffleEnabled by remember { mutableStateOf(false) }
    var currentMediaId by remember { mutableStateOf("") }
    var trackTitle by remember { mutableStateOf("") }
    var trackArtist by remember { mutableStateOf("") }
    val vinylAngle = rememberVinylAngle(
        currentMediaId, playing && trackTitle.isNotBlank() &&
            !currentMediaId.startsWith("radio:") && !currentMediaId.startsWith("ruvideo:")
    )
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(torrentReturn) {
        if (torrentReturn > 0) {
            tab = 0
            localVideo = null
            expandedPlayer = false
            showThemePicker = false
            showAppearanceMenu = false
            showAboutDialog = false
            showSleepTimerDialog = false
            showTrackResumeDialog = false
            sectionMenu = false
            torrentWarning = false
        }
    }

    val musicSearchHistory = rememberSearchHistory(SearchSection.MUSIC)
    fun fetch(query: String = "", retry: Boolean = false) {
        val requested = query.trim()
        val only = if (retry) failedSources.filterValues { it }.keys else null
        if (retry && (busy || requested != appliedSearch || only.isNullOrEmpty())) return
        searchJob?.cancel()
        if (!retry) {
            if (tab == 1) resultListState.requestScrollToItem(0)
            tracks = emptyList()
            failedSources = emptyMap()
            previewNote = null
            appliedSearch = requested
        }
        problem = null
        busy = requested.isNotEmpty()
        if (!busy) return
        if (!retry) musicSearchHistory.record(requested)
        searchJob = scope.launch {
            val failures = failedSources.toMutableMap()
            var receivedTracks = false
            AppDiagnostics.info("Search", if (retry) "retry sources=" + only?.size else "request started")
            val skippedPreview = java.util.concurrent.atomic.AtomicBoolean()
            searchMusic(requested, onPreview = { skippedPreview.set(true) }, only = only) { source, found, error ->
                if (error != null) {
                    failures[source] = retryableMusicFailure(error)
                    AppDiagnostics.failure("Search", "source=$source", error)
                } else {
                    failures.remove(source)
                    if (!found.isNullOrEmpty()) {
                        tracks = combineMusicTracks(tracks, found)
                        receivedTracks = true
                    }
                    AppDiagnostics.info("Search", "source=$source matches=" + found.orEmpty().size)
                }
            }
            ensureActive()
            if (skippedPreview.get()) previewNote = "Ознакомительные фрагменты скрыты"
            failedSources = failures
            busy = false
            if (failures.isNotEmpty()) {
                problem = if (tracks.isEmpty()) "Не удалось получить результаты поиска."
                else "Часть источников недоступна."
            }
            if (receivedTracks) {
                val batch = tracks
                try {
                    val enriched = AlbumCatalog.enrichTracks(context, batch, requested)
                    ensureActive()
                    tracks = combineMusicTracks(tracks, enriched)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    AppDiagnostics.failure("Album", "enrich search results", failure)
                }
            }
        }
    }
    LaunchedEffect(Unit) { AppDiagnostics.info("Search", "Awaiting music search input") }

    // Back-fill album tags for favorites saved by older versions, but do not
    // request metadata for every song separately.
    var tvFavoritesOpen by remember { mutableStateOf(false) }
    val favoritesOpen = if (context.isMusicFlowTv) tvFavoritesOpen else tab == 2
    LaunchedEffect(favoritesOpen, favorites.size) {
        if (!favoritesOpen || favorites.isEmpty()) return@LaunchedEffect
        val pending = favorites.toList().filter { it.collectionTitle.isNullOrBlank() }
        val artistGroups = pending.groupBy { it.artist.trim() }.entries.take(4)
        for ((artist, items) in artistGroups) {
            val updates = runCatching {
                AlbumCatalog.enrichTracks(context, items, artist)
            }.getOrElse {
                AppDiagnostics.failure("Album", "enrich saved tracks", it)
                emptyList()
            }
            if (!favoritesOpen) return@LaunchedEffect
            if (updates.isNotEmpty()) {
                val byId = updates.filter { !it.collectionTitle.isNullOrBlank() }
                    .associateBy { it.id }
                if (byId.isNotEmpty()) {
                    val refreshed = favorites.map { byId[it.id] ?: it }
                    favorites.clear()
                    favorites.addAll(refreshed)
                    save(refreshed)
                }
            }
        }
    }
    fun openTvFullscreen() {
        if (TvPlaybackHandoff.snapshot() == null) return
        if (!TvVideoSurfaceBridge.requestFullscreen()) return
        try {
            context.startActivity(Intent(context, TvFullscreenActivity::class.java))
        } catch (error: Exception) {
            TvVideoSurfaceBridge.cancelFullscreenRequest()
            AppDiagnostics.failure("TV", "open fullscreen", error)
        }
    }

    // Expand TV on a rotation into landscape only, never on return from fullscreen.
    val orientation = LocalConfiguration.current.orientation
    var previousOrientation by remember { mutableIntStateOf(orientation) }
    LaunchedEffect(orientation) {
        val rotatedToLandscape = previousOrientation != orientation &&
            orientation == Configuration.ORIENTATION_LANDSCAPE
        previousOrientation = orientation
        if (!context.isMusicFlowTv && TvVideoSurfaceBridge.allowRotationLaunch(
                rotatedToLandscape,
                portrait = orientation == Configuration.ORIENTATION_PORTRAIT
            ) &&
            player?.currentMediaItem?.mediaId?.startsWith("ruvideo:") == true &&
            TvPlaybackHandoff.snapshot() != null) {
            openTvFullscreen()
        }
    }

    fun updateActiveMedia(item: MediaItem?) {
        // React to Media3 transitions immediately. The old polling-only path
        // could display the previous title/cover for up to 650 ms.
        if (currentMediaId != item?.mediaId) {
            bufferedMs = 0L
            positionMs = 0L
            durationMs = 0L
            playerStatus = null
        }
        currentMediaId = item?.mediaId.orEmpty()
        currentArtwork = item?.mediaMetadata?.artworkUri?.toString()
        trackTitle = item?.mediaMetadata?.title?.toString().orEmpty()
        trackArtist = item?.mediaMetadata?.artist?.toString().orEmpty()
    }

    val connected by rememberUpdatedState(rememberMusicNetwork())
    fun syncPlaybackState(active: androidx.media3.common.Player) {
        playing = active.isPlaying
        canPause = active.playWhenReady && active.playbackState != androidx.media3.common.Player.STATE_ENDED &&
            (active.playerError == null || MusicPlaybackRecovery.message.value != null)
        playerStatus = when {
            active.playerError != null -> "Поток недоступен"
            active.playbackState == androidx.media3.common.Player.STATE_ENDED -> "Воспроизведение завершено"
            !active.playWhenReady -> "На паузе"
            active.playbackState == androidx.media3.common.Player.STATE_BUFFERING ->
                musicLoadingHint(currentMediaId.startsWith("local:"), connected, active.currentPosition)
            active.isPlaying -> "Сейчас играет"
            else -> null
        }
    }

    LaunchedEffect(player, recoveryMessage, connected) {
        player?.let { syncPlaybackState(it) }
    }
    DisposableEffect(player) {
        val active = player
        if (active == null) {
            onDispose { }
        } else {
            val listener = object : androidx.media3.common.Player.Listener {
                override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                    syncPlaybackState(player)
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_SEEK &&
                        tvSelection?.isActive == true) {
                        tvSelection?.cancel()
                        homeSequence.incrementAndGet()
                        pendingHomeSong = null
                        homePlaybackMessage = null
                    }
                    updateActiveMedia(mediaItem)
                }
                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    updateActiveMedia(active.currentMediaItem)
                }
            }
            active.addListener(listener)
            updateActiveMedia(active.currentMediaItem)
            onDispose { active.removeListener(listener) }
        }
    }

    // Preload images for the next chart entries while this song is playing.
    // CoverLookup uses a bounded IO semaphore and a persistent positive cache.
    // No audio streams are requested here.
    LaunchedEffect(player, currentMediaId) {
        val active = player ?: return@LaunchedEffect
        if (currentMediaId.isBlank() ||
            active.currentMediaItem?.mediaMetadata?.extras
                ?.getBoolean(MUSIC_CHART_PLAYLIST, false) != true) return@LaunchedEffect
        val next = active.currentMediaItemIndex
        for (index in (next + 1)..minOf(next + 2, active.mediaItemCount - 1)) {
            val neighbor = active.getMediaItemAt(index).mediaMetadata
            val nextArtist = neighbor.artist?.toString().orEmpty()
            val nextTitle = neighbor.title?.toString().orEmpty()
            val provided = neighbor.artworkUri?.toString()
            if (nextArtist.isNotBlank() && nextTitle.isNotBlank()) {
                launch {
                    runCatching {
                        CoverLookup.resolve(context, nextArtist, nextTitle, provided)
                    }.onFailure {
                        if (it !is CancellationException) {
                            AppDiagnostics.failure("Cover", "prefetch next chart artwork", it)
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(player) {
        while (player != null) {
            radioShuffleEnabled = player.shuffleModeEnabled
            if (expandedPlayer || context.isMusicFlowTv) bufferedMs = player.bufferedPosition
            positionMs = player.currentPosition.coerceAtLeast(0)
            durationMs = player.duration.coerceAtLeast(0)
            delay(650)
        }
    }

    fun queueAndPlay(
        list: List<Track>, index: Int,
        homePlaylist: Boolean = false,
        chartPlaylist: Boolean = false,
        radioPlaylist: Boolean = false
    ) {
        val p = player ?: run {
            problem = "Плеер подключается. Повторите попытку."
            AppDiagnostics.warning("Player", "play requested before connection")
            return
        }
        homeSequence.incrementAndGet()
        pendingHomeSong = null
        homePlaybackMessage = null
        tvSelection?.cancel()
        TvPlaybackHandoff.clear()
        TorrentAudioPlayback.stop(context)
        queueCatalog = list.toList()
        if (radioPlaylist) {
            // Switching to another station must NOT undo an explicitly selected
            // shuffle mode. A fresh radio session starts in ordered mode.
            val alreadyInRadio = p.currentMediaItem?.mediaId?.startsWith("radio:") == true
            p.shuffleModeEnabled = RadioQueuePolicy.preserveShuffle(
                alreadyInRadio, p.shuffleModeEnabled
            )
            p.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
            radioShuffleEnabled = p.shuffleModeEnabled
        } else {
            p.shuffleModeEnabled = false
            radioShuffleEnabled = false
            p.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
        }
        AppDiagnostics.info("Player", "queue size=" + list.size + "; index=" + index)
        ChartClipPlayback.newQueue()
        p.setMediaItems(list.map { t ->
            MediaItem.Builder()
                .setMediaId(t.id)
                .setUri(t.stream)
                .setMimeType(if (ChartClipSource.fromUri(t.stream) != null)
                    androidx.media3.common.MimeTypes.APPLICATION_M3U8 else null)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(t.title)
                        .setArtist(t.artist)
                        .setAlbumTitle(t.collectionTitle)
                        .setExtras(Bundle().apply {
                            putString(MUSIC_STREAMS, encodeStreams(t.streams()))
                            putString(MUSIC_SOURCE, t.id.substringBefore(':'))
                            putLong(MUSIC_DURATION_SECONDS, t.durationSec)
                            putBoolean(MUSIC_HOME_PLAYLIST, homePlaylist)
                            putBoolean(MUSIC_CHART_PLAYLIST, chartPlaylist)
                        })
                        .setArtworkUri(t.artwork?.let(Uri::parse))
                        .build()
                ).build()
        }, index, PlaybackJournal.resumePosition(
            context, list[index].id, list[index].durationSec
        ))
        p.prepare()
        p.play()
    }

    fun stopMusic() {
        tvSelection?.cancel()
        homePlaybackMessage = null
        pendingHomeSong = null
        homeSequence.incrementAndGet()
        TvPlaybackHandoff.clear()
        TorrentAudioPlayback.stop(context)
        player?.pause()
        val controller = player ?: return
        controller.stop()
        controller.clearMediaItems()
        queueCatalog = emptyList()
        expandedPlayer = false
        AppDiagnostics.info("Player", "Music stopped and playback queue cleared by user")
    }

    fun playHomeSong(song: HomeSong, section: List<HomeSong>) {
        val request = homeSequence.incrementAndGet()
        pendingHomeSong = song.id
        homePlaybackMessage = "Подключение: " + song.title
        tvSelection?.cancel()
        val native = buildHomePlaylistQueue(song, section, null)
        if (native != null) {
            queueAndPlay(native.tracks, native.selectedIndex, homePlaylist = true)
            return
        }
        val selection = scope.launch {
            val lookup = PlaybackService.tvSongs
            val candidate = if (lookup != null) lookup.first(ChartPlaylistQueue.Lookup(
                song.artist.trim().replace(Regex("(?i)^by\\s+"),""),song.title,song.durationSec))
                else resolveRecommendedTrack(song.artist, song.title)
            if (request != homeSequence.get()) return@launch
            pendingHomeSong = null
            val queue = buildHomePlaylistQueue(song, section, candidate)
            if (queue == null) {
                homePlaybackMessage = "Для этой записи не найден доступный поток. Попробуй другую композицию."
                AppDiagnostics.warning("Home", "Selected song has no playable queue entry")
            } else {
                homePlaybackMessage = null
                queueAndPlay(queue.tracks, queue.selectedIndex, homePlaylist = true)
                AppDiagnostics.info("Home", "collection queue size=" + queue.tracks.size +
                    "; chosen=" + queue.selectedIndex)
            }
        }
        tvSelection = selection
    }

    fun updateClipMode(choice: ChartClipPolicy) {
        if (clipMode == choice) return
        clipMode = choice
        context.saveChartClipMode(choice)
        clipOffer = null
        if (pendingHomeSong?.startsWith("chart:") == true) {
            homeSequence.incrementAndGet()
            tvSelection?.cancel()
            pendingHomeSong = null
            homePlaybackMessage = null
        }
    }

    fun playChartSong(song: TopSong, chartSection: List<TopSong>, explicitClip: Boolean = false) {
        clipOffer = null
        val request = homeSequence.incrementAndGet()
        pendingHomeSong = "chart:" + musicKey(song.artist) + ":" + musicKey(song.title)
        homePlaybackMessage = if (explicitClip) "Проверка клипа…" else "Поиск записи: " + song.artist + " — " + song.title
        tvSelection?.cancel()
        val selection = scope.launch {
            val candidate = if (explicitClip) null else try {
                val lookup = PlaybackService.tvSongs ?: TvSongLookup(scope) { key, emit ->
                    findRecording(key.artist, key.title, key.durationSec, emit)
                }
                lookup.first(ChartPlaylistQueue.Lookup(song.artist, song.title))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                AppDiagnostics.failure("Charts", "play selection", failure)
                null
            }
            if (request != homeSequence.get()) return@launch
            if (candidate == null && !explicitClip && !clipMode.automatic) {
                pendingHomeSong = null
                homePlaybackMessage = "Аудио недоступно: " + song.artist + " — " + song.title
                if (clipMode.canRequest && (context.isMusicFlowTv || tab == 0 && !localMusic)) clipOffer = song to chartSection
                return@launch
            }
            if (candidate == null) homePlaybackMessage = "Проверка клипа…"
            val playable = candidate ?: try {
                ChartClipSource.fallback(context, song.artist, song.title)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                AppDiagnostics.failure("Charts", "clip lookup", error)
                null
            }
            if (request != homeSequence.get()) return@launch
            pendingHomeSong = null
            val chartQueue = ChartPlaylistQueue.build(song, chartSection, playable)
            if (chartQueue != null) {
                queueAndPlay(chartQueue.tracks, chartQueue.selectedIndex,
                    homePlaylist = true, chartPlaylist = true)
                expandedPlayer = true
                AppDiagnostics.info("Charts", "queue=" + chartQueue.tracks.size +
                    "; selected=" + chartQueue.selectedIndex)
            } else {
                homePlaybackMessage = "Запись и подходящий ролик недоступны: " + song.artist + " — " + song.title
            }
        }
        tvSelection = selection
    }

    fun isCurrentRadioFavorite(): Boolean {
        radioFavoritesRevision // trigger refresh after saving the radio favorite
        return RussianRadioDirectory.favorites(context).any {
            it.mediaId == currentMediaId
        }
    }

    fun toggleCurrentFavorite() {
        val item = player?.currentMediaItem ?: return
        val id = item.mediaId
        if (id.startsWith("radio:")) {
            val uuid = id.removePrefix("radio:")
            val savedStations = RussianRadioDirectory.favorites(context)
            val updated = if (savedStations.any { it.uuid == uuid }) {
                savedStations.filterNot { it.uuid == uuid }
            } else {
                val stream = item.localConfiguration?.uri?.toString().orEmpty()
                if (!RussianRadioDirectory.isPublicStream(stream)) return
                val station = RussianRadioStation(
                    uuid = uuid,
                    name = item.mediaMetadata.title?.toString().orEmpty()
                        .ifBlank { "Радиостанция" },
                    stream = stream,
                    favicon = item.mediaMetadata.artworkUri?.toString()
                        ?.takeIf { it.startsWith("https://") },
                    tags = "", codec = "", bitrate = 0
                )
                (listOf(station) + savedStations).take(100)
            }
            RussianRadioDirectory.saveFavorites(context, updated)
            radioFavoritesRevision++
            return
        }
        if (favorites.any { it.id == id }) {
            favorites.removeAll { it.id == id }
        } else {
            val existing = queueCatalog.firstOrNull { it.id == id }
                ?: tracks.firstOrNull { it.id == id }
            val currentTrack = existing ?: item.localConfiguration?.uri?.toString()?.let { uri ->
                Track(
                    id = id,
                    title = item.mediaMetadata.title?.toString() ?: "Без названия",
                    artist = item.mediaMetadata.artist?.toString() ?: "Неизвестный исполнитель",
                    artwork = item.mediaMetadata.artworkUri?.toString(),
                    stream = uri,
                    durationSec = player.duration.coerceAtLeast(0) / 1000
                )
            }
            if (currentTrack != null) favorites.add(0, currentTrack)
        }
        save(favorites.toList())
    }

    if (context.isMusicFlowTv) {
        val images = remember(context) { tvImageLoader(context) }
        DisposableEffect(images) { onDispose { images.shutdown() } }
        WatchTvImageConnection()
        CompositionLocalProvider(LocalTvImages provides images, LocalTvStopAudio provides ::stopMusic) {
        TelevisionScreen(
            now = TvNow(player, currentMediaId, trackTitle, trackArtist, currentArtwork, playing,
                canPause, positionMs, durationMs, playbackStatus, if (currentMediaId.startsWith("radio:"))
                    isCurrentRadioFavorite() else favorites.any { it.id == currentMediaId }, vinylAngle,
                bufferedMs, clipMode, remember(player, currentMediaId) { MusicSeekSteps() }),
            actions = TvSelection(
                search = { fetch(it) }, retry = { fetch(appliedSearch, retry = true) },
                retryCount = failedSources.count { it.value },
                clipMode = ::updateClipMode, offer = clipOffer,
                closeOffer = { clipOffer = null },
                requestClip = { song, rows -> playChartSong(song, rows, explicitClip = true) },
                leaveChart = {
                    clipOffer = null
                    if (pendingHomeSong?.startsWith("chart:") == true) {
                        homeSequence.incrementAndGet()
                        tvSelection?.cancel()
                        pendingHomeSong = null
                    }
                    homePlaybackMessage = null
                },
                play = { rows, index -> queueAndPlay(rows, index) },
                chart = { song, rows -> playChartSong(song, rows) }, song = ::playHomeSong,
                station = { station, shown ->
                    val (ordered, index) = RadioQueuePolicy.playlist(station, shown)
                    queueAndPlay(ordered.map { (if (it.uuid == station.uuid) station else it).toTrack() }, index, radioPlaylist = true)
                },
                favorite = ::toggleCurrentFavorite, stop = ::stopMusic, fullscreen = ::openTvFullscreen
            ),
            theme = themeStyle, chooseTheme = onThemeSelect,
            appliedSearch = appliedSearch, favoritesVisible = { tvFavoritesOpen = it },
            toggleTrack = { track ->
                if (!favorites.removeAll { it.id == track.id }) favorites.add(0, track)
                save(favorites.toList())
            },
            availableTracks = remember(queueCatalog, tracks, favorites.toList()) {
                combineMusicTracks(queueCatalog, tracks + favorites.toList())
            },
            tracks = tracks, favorites = favorites.toList(), busy = busy,
            notice = homePlaybackMessage ?: problem ?: previewNote ?: if (!busy && appliedSearch.isNotBlank() && tracks.isEmpty())
                "По этому запросу ничего не найдено" else null,
            torrentReturn = torrentReturn
        )
        }
        return
    }

    val mobileImages = remember(context) { tvImageLoader(context) }
    DisposableEffect(mobileImages) { onDispose { mobileImages.shutdown() } }
    WatchTvImageConnection()
    CompositionLocalProvider(LocalTvImages provides mobileImages,
        LocalMobileScene provides rememberTvScene(themeStyle), LocalTvStopAudio provides ::stopMusic) {
    val visible = when (tab) {
        2 -> favorites.toList()
        1 -> filterAndSortTracks(tracks, appliedSearch, searchMode, sortMode)
        else -> tracks
    }
    LaunchedEffect(tab, appliedSearch, searchMode, sortMode) {
        if (tab == 1) {
            resultListState.requestScrollToItem(0)
            resultListState.scrollToItem(0)
        } else if (tab == 2) resultListState.scrollToItem(0)
    }
    // Android 15+ draws behind status and navigation bars by default.
    // Insets belong to the whole screen, including header actions and floating TV.
    Box(
        Modifier.fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
    MobileBackdrop()
    Column(
        Modifier.fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        if (!videoFocused) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Text("MusicFlow", style = MaterialTheme.typography.titleLarge,
                    color = palette.foreground, fontWeight = FontWeight.Bold)
                if (palette.isFestive) ChristmasHat(Modifier.align(Alignment.TopStart)
                    .offset(x = (-4).dp, y = (-9).dp).size(20.dp))
            }
            if (PlayerMinimizePolicy.canShowNowPlaying(
                    hasTrack = trackTitle.isNotBlank(),
                    isTelevision = currentMediaId.startsWith("ruvideo:")
                )) {
                TextButton(
                    onClick = { expandedPlayer = true },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null,
                        modifier = Modifier.size(16.dp))
                    Text("Сейчас играет", style = MaterialTheme.typography.labelSmall,
                        maxLines = 1)
                }
            }
            IconButton(onClick = {
                tab = 1
                if (search.isNotBlank()) fetch(search)
            }) { Icon(Icons.Filled.Search, contentDescription = "Поиск", tint = palette.foreground) }
            Box {
                IconButton(onClick = { showAppearanceMenu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Настройки",
                        tint = palette.muted)
                }
                DropdownMenu(expanded = showAppearanceMenu,
                    onDismissRequest = { showAppearanceMenu = false },
                    modifier = Modifier.musicFlowMenuSurface(palette),
                    containerColor = palette.surface,
                    shadowElevation = 14.dp) {
                    DropdownMenuItem(text = { Text("Оформление") }, onClick = {
                        showAppearanceMenu = false
                        showThemePicker = true
                    })
                    DropdownMenuItem(text = { Text("Начало воспроизведения") }, onClick = {
                        showAppearanceMenu = false
                        showTrackResumeDialog = true
                    })
                    DropdownMenuItem(text = { Text("Клипы в ТОПе песен") }, onClick = {
                        showAppearanceMenu = false
                        showClipSettings = true
                    })
                    DropdownMenuItem(text = { Text("Таймер сна") }, onClick = {
                        showAppearanceMenu = false
                        showSleepTimerDialog = true
                    })
                    DropdownMenuItem(text = { Text("История прослушивания") }, onClick = {
                        showAppearanceMenu = false
                        tab = 5
                    })
                    DropdownMenuItem(text = { Text("Открыть загрузки") }, onClick = {
                        showAppearanceMenu = false
                        MediaDownloads.openDownloads(context)
                    })
                    DropdownMenuItem(text = { Text("Диагностика") }, onClick = {
                        showAppearanceMenu = false
                        tab = 4
                    })
                    DropdownMenuItem(text = { Text("О приложении · обновления") }, onClick = {
                        showAppearanceMenu = false
                        showAboutDialog = true
                    })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                OutlinedButton(onClick = { sectionMenu = true },
                    modifier = Modifier.height(42.dp),
                    shape = RoundedCornerShape(12.dp)) {
                    Text(when (tab) {
                        2 -> "Избранное"
                        3 -> "ТВ"
                        7 -> "Кино"
                        8 -> "Загрузки"
                        9 -> "Торренты"
                        6 -> "Радио"
                        5 -> "История"
                        else -> "Музыка"
                    })
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null,
                        modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = sectionMenu,
                    onDismissRequest = { sectionMenu = false },
                    modifier = Modifier.musicFlowMenuSurface(palette),
                    containerColor = palette.surface,
                    shadowElevation = 14.dp) {
                    listOf(2 to "Избранное", 5 to "История", 8 to "Загрузки")
                        .forEach { (index, label) ->
                            DropdownMenuItem(text = { Text(label) },
                                onClick = {
                                    tab = index
                                    sectionMenu = false
                                })
                        }
                }
            }
            if (tab == 1 || tab == 4) {
                Spacer(Modifier.width(12.dp))
                Text(if (tab == 1) "Поиск музыки" else "Диагностика",
                    color = palette.accent, style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(5.dp))
        if (tab == 0 || tab == 7) {
            val local = if (tab == 0) localMusic else localCinema
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !local, onClick = { if (tab == 0) localMusic = false else { localCinema = false; localVideo = null } }, label = { Text("Онлайн") })
                FilterChip(selected = local, onClick = { if (tab == 0) localMusic = true else localCinema = true }, label = { Text(if (tab == 0) "Моя музыка" else "Мои фильмы") })
            }
        }
        }
        if (tab == 0 && localMusic) {
            LocalMediaScreen(LocalMediaKind.AUDIO, Modifier.weight(1f), onPlay = { rows, index ->
                TorrentAudioPlayback.stop(context)
                queueAndPlay(rows.map { it.track() },index)
            })
        } else if (tab == 0) {
            MusicHomeScreen(
                onSearch = { suggested ->
                    tab = 1
                    search = suggested
                    if (suggested.isNotBlank()) fetch(suggested)
                },
                onPlay = { song, section -> playHomeSong(song, section) },
                onPlayChart = { song, section -> playChartSong(song, section) },
                pendingSongId = pendingHomeSong,
                playbackMessage = homePlaybackMessage,
                modifier = Modifier.weight(1f)
            )
        } else if (tab == 3) {
            RuVideoHubTvScreen(player = player, modifier = Modifier.weight(1f))
        } else if (tab == 7 && localCinema) {
            val video = localVideo
            LocalMediaScreen(LocalMediaKind.VIDEO, Modifier.weight(1f), visible = video == null,
                onPlay = { rows, index ->
                    player?.pause()
                    TorrentAudioPlayback.stop(context)
                    localVideo = rows[index]
                }, onDownloads = { tab = 8 })
            if (video != null) {
                CinemaNativeInlinePlayer(title = video.name, sourceKey = "local:" + video.uri,
                    streamUrl = video.uri, localFile = true, modifier = Modifier.weight(1f),
                    onClose = { localVideo = null })
            }
        } else if (tab == 7) {
            CinemaLabScreen(modifier = Modifier.weight(1f), expandedState = onlineExpanded)
        } else if (tab == 9) {
            TorrentStreamLab(onDismiss = { tab = 0 }, modifier = Modifier.weight(1f),
                embedded = true, selection = torrentSelection)
        } else if (tab == 8) {
            VideoDownloadsScreen(
                modifier = Modifier.weight(1f)
            )
        } else if (tab == 4) {
            DiagnosticsScreen(modifier = Modifier.weight(1f))
        } else if (tab == 6) {
            RussianRadioScreen(
                activeId = currentMediaId,
                playing = playing,
                onPlay = { station, shown ->
                    val (ordered, index) = RadioQueuePolicy.playlist(station, shown)
                    val tracks = ordered.map {
                        (if (it.uuid == station.uuid) station else it).toTrack()
                    }
                    queueAndPlay(tracks, index, radioPlaylist = true)
                },
                onStop = { stopMusic() },
                modifier = Modifier.weight(1f)
            )
        } else if (tab == 5) {
            MusicPlaybackHistoryScreen(
                activeId = currentMediaId,
                onPlay = { track -> queueAndPlay(listOf(track), 0) },
                modifier = Modifier.weight(1f)
            )
        } else {
        if (tab == 1) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SearchMode.entries.forEach { mode ->
                    FilterChip(
                        selected = searchMode == mode,
                        onClick = { searchMode = mode },
                        label = { Text(mode.label) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Исполнитель или название песни") },
                trailingIcon = {
                    SearchHistoryButton(SearchSection.MUSIC) {
                        search = it
                        fetch(it)
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    fetch(search)
                    focusManager.clearFocus()
                }),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { fetch(search) },
                enabled = !busy && search.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Искать")
            }
            Spacer(Modifier.height(6.dp))
            Text("Сортировка", color = palette.muted, style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SortMode.entries.forEach { mode ->
                    FilterChip(
                        selected = sortMode == mode,
                        onClick = { sortMode = mode },
                        label = { Text(mode.label) }
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (busy && tab != 2) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (tab == 1) previewNote?.let { Text(it, color = palette.muted) }
        problem?.let {
            Text(it, color = Color(0xFFFFB3A8), modifier = Modifier.padding(vertical = 10.dp))
            val retryCount = failedSources.count { it.value }
            if (tab == 1 && search.trim() == appliedSearch && retryCount > 0 && !busy) {
                TextButton(onClick = { fetch(search, retry = true) }) {
                    Text(if (retryCount == 1) "Повторить для одного источника" else "Повторить для всех недоступных источников")
                }
            }
        }
        Text(
            if (tab == 2) "Сохранённые треки" else if (tab == 1) "Результаты: " + visible.size else "Музыка онлайн",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        val albumGroups = groupTracksByAlbum(visible)
        LazyColumn(
            modifier = Modifier.weight(1f),
            state = resultListState,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            albumGroups.forEach { albumGroup ->
                item(key = "section:" + albumGroup.id) {
                    if (albumGroup.albumTitle != null) {
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
                            Text(
                                "♫ " + albumGroup.albumTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                albumGroup.artist.orEmpty() + " · " +
                                    albumGroup.songs.size + " композиций",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.muted
                            )
                        }
                    } else if (albumGroups.size > 1) {
                        Text("Отдельные треки", color = palette.muted,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
                items(albumGroup.songs, key = { "track:" + it.id }) { track ->
                val isFavorite = favorites.any { it.id == track.id }
                val isActive = currentMediaId == track.id
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .musicFlowGlass(palette, 12.dp, active = isActive).clickable {
                            val albumQueue = if (albumGroup.albumTitle != null &&
                                albumGroup.songs.size > 1) albumGroup.songs else visible
                            val index = albumQueue.indexOfFirst { it.id == track.id }
                            if (index >= 0) queueAndPlay(albumQueue, index)
                        }.padding(9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvCover(track.id, track.artist, track.title, track.artwork, 56.dp, if (isActive) vinylAngle else null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = palette.muted)
                        if (isActive) {
                            Text(
                                playbackStatus.orEmpty(),
                                color = palette.accent,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        track.collectionTitle?.takeIf { it.isNotBlank() }?.let {
                            Text("Альбом: " + it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                 color = palette.muted, style = MaterialTheme.typography.labelSmall)
                        }
                        if (track.durationSec > 0L) {
                            Text(
                                formatTrackDuration(track.durationSec),
                                color = palette.accent, style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    TextButton(onClick = {
                        if (isFavorite) favorites.removeAll { it.id == track.id }
                        else favorites.add(0, track)
                        save(favorites.toList())
                    }) { Text(if (isFavorite) "♥" else "♡") }
                }
                }
            }
            if (visible.isEmpty() && !busy) item {
                Text(
                    when {
                        tab == 2 -> "Избранного пока нет"
                        tab == 1 && appliedSearch.isBlank() -> "Введите название песни или исполнителя для поиска"
                        tab == 1 && tracks.isNotEmpty() -> "Нет совпадений по выбранному полю. Попробуй режим «Везде»."
                        else -> "Треки не найдены"
                    },
                    color = palette.muted, modifier = Modifier.padding(12.dp)
                )
            }
        }
        }
        val currentTorrent = torrentQueue
        if (!videoFocused && currentTorrent != null && tab != 9) {
            TorrentAudioMiniPlayer(currentTorrent, onExpand = { tab = 9 },
                onStop = { TorrentAudioPlayback.stop(context) })
            Spacer(Modifier.height(4.dp))
        }
        if (!videoFocused && trackTitle.isNotBlank() && !currentMediaId.startsWith("ruvideo:") &&
            (currentTorrent == null || playing)) {
            val isRadio = currentMediaId.startsWith("radio:")
            val radioCover by produceState<String?>(currentArtwork, currentMediaId, currentArtwork) {
                value = currentArtwork
                if (isRadio) {
                    val uri = player?.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                    if (RussianRadioDirectory.isPublicStream(uri)) {
                        val station = RussianRadioStation(
                            currentMediaId.removePrefix("radio:"), trackTitle, uri,
                            currentArtwork, "", "", 0
                        )
                        value = RadioArtworkCatalog.resolve(context, station) ?: currentArtwork
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth()
                    .musicFlowGlass(palette, radius = 18.dp)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).clickable { expandedPlayer = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isRadio) {
                            RadioStationArtwork(
                                name = trackTitle,
                                logo = radioCover,
                                modifier = Modifier.size(48.dp),
                                radius = 12.dp
                            )
                        } else {
                            TvCover(currentMediaId,trackArtist,trackTitle,currentArtwork,44.dp,vinylAngle)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(trackTitle, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            if (!isRadio) Text(trackArtist, color = palette.muted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall)
                            Text(playbackStatus.orEmpty(), color = palette.accent,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    IconButton(onClick = {
                        if (canPause) player?.pause()
                        else {
                            if (player?.playerError != null ||
                                player?.playbackState == androidx.media3.common.Player.STATE_IDLE)
                                player?.prepare()
                            player?.play()
                        }
                    }) {
                        Icon(
                            if (canPause) androidx.compose.material.icons.Icons.Filled.Pause
                            else androidx.compose.material.icons.Icons.Filled.PlayArrow,
                            contentDescription = if (canPause) "Пауза" else "Воспроизвести",
                            tint = palette.foreground
                        )
                    }
                    PlayerEqualizerButton(
                        modifier = Modifier.size(42.dp),
                        tint = palette.accent
                    )
                    if (isRadio) {
                        IconButton(onClick = { toggleCurrentFavorite() }) {
                            Icon(
                                if (isCurrentRadioFavorite())
                                    androidx.compose.material.icons.Icons.Filled.Favorite
                                else androidx.compose.material.icons.Icons.Filled.FavoriteBorder,
                                contentDescription = "Радио в избранное",
                                tint = palette.accent
                            )
                        }
                        IconButton(onClick = { stopMusic() }) {
                            Icon(
                                androidx.compose.material.icons.Icons.Filled.Close,
                                contentDescription = "Закрыть радио-плеер",
                                tint = palette.foreground
                            )
                        }
                    } else {
                    IconButton(onClick = { player?.let { TrackResumeSettings.select(context,it,it.nextMediaItemIndex) } }) {
                        Icon(
                            androidx.compose.material.icons.Icons.Filled.SkipNext,
                            contentDescription = "Следующий трек",
                            tint = palette.foreground
                        )
                    }
                    IconButton(onClick = { stopMusic() }) {
                        Icon(
                            androidx.compose.material.icons.Icons.Filled.Close,
                            contentDescription = "Выключить музыку",
                            tint = palette.foreground
                        )
                    }
                    }
                }
                if (isRadio && (player?.mediaItemCount ?: 0) > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            val active = player ?: return@IconButton
                            if (active.hasPreviousMediaItem()) active.seekToPreviousMediaItem()
                            else active.seekTo(active.mediaItemCount - 1, 0L)
                            active.play()
                        }) {
                            Icon(Icons.Filled.SkipPrevious, "Предыдущая радиостанция",
                                tint = palette.foreground)
                        }
                        Text(
                            if (radioShuffleEnabled) "Вразнобой" else "По списку",
                            color = palette.muted,
                            style = MaterialTheme.typography.labelSmall
                        )
                        IconButton(onClick = {
                            val active = player ?: return@IconButton
                            radioShuffleEnabled = !active.shuffleModeEnabled
                            active.shuffleModeEnabled = radioShuffleEnabled
                        }) {
                            Icon(
                                if (radioShuffleEnabled) Icons.Filled.Shuffle
                                else Icons.Filled.FormatListNumbered,
                                if (radioShuffleEnabled) "Случайный порядок включён"
                                else "Включить случайный порядок",
                                tint = if (radioShuffleEnabled) palette.accent
                                    else palette.foreground
                            )
                        }
                        IconButton(onClick = {
                            val active = player ?: return@IconButton
                            if (active.hasNextMediaItem()) active.seekToNextMediaItem()
                            else active.seekTo(0, 0L)
                            active.play()
                        }) {
                            Icon(Icons.Filled.SkipNext, "Следующая радиостанция",
                                tint = palette.foreground)
                        }
                    }
                }
                if (!isRadio) LinearProgressIndicator(
                    progress = { if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                    color = palette.accent,
                    trackColor = palette.accent.copy(alpha = 0.23f)
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        CompositionLocalProvider(LocalDensity provides cinemaNavigationDensity(videoFocused)) {
            MusicFlowPrimaryNavigation(tab, onSelect = { next ->
                if (next != 7) localVideo = null
                if (next == 9) openTorrent() else tab = next
            })
        }
    }
    if (torrentWarning) TorrentVpnWarning(
        onCancel = { torrentWarning = false },
        onRemember = { TorrentPreferences.setSkipVpnWarning(context, true) },
        onContinue = { torrentWarning = false; tab = 9 }
    )
    // Floating TV controls do not occupy list height. Channel rows scroll below.
    if (!videoFocused && currentMediaId.startsWith("ruvideo:") && player != null) {
        TvMiniPlayer(
            player = player,
            channelTitle = trackTitle,
            modifier = Modifier.padding(bottom = if (palette.isFestive) 82.dp else 64.dp),
            onExpand = {
                openTvFullscreen()
            },
            onStop = {
                stopMusic()
                TvPlaybackHandoff.clear()
            }
        )
    }
    }
    if (showClipSettings) ChartClipSettings(clipMode, select = ::updateClipMode, close = { showClipSettings = false })
    clipOffer?.let { (song, rows) ->
        val next = ChartPlaylistQueue.next(song, rows)
        AlertDialog(onDismissRequest = { clipOffer = null },
            title = { Text("Аудио недоступно") },
            text = { Text(song.artist + " — " + song.title) },
            confirmButton = {
                TextButton(onClick = { playChartSong(song, rows, explicitClip = true) }) { Text("Проверить клип") }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (next != null) playChartSong(next, rows) else clipOffer = null
                }) { Text(if (next != null) "Следующая" else "Закрыть") }
            })
    }
    if (showAboutDialog) {
        MusicFlowAboutDialog(onDismiss = { showAboutDialog = false })
    }
    if (showTrackResumeDialog) TrackResumeDialog(onDismiss = { showTrackResumeDialog = false })
    if (showSleepTimerDialog) {
        MusicFlowSleepTimerDialog(onDismiss = { showSleepTimerDialog = false })
    }
    if (showThemePicker) {
        MobileThemePicker(themeStyle, onThemeSelect) { showThemePicker = false }
    }
    if (expandedPlayer && player != null && trackTitle.isNotBlank() && !currentMediaId.startsWith("ruvideo:")) {
        FullPlayerDialog(
            vinylAngle = vinylAngle,
            player = player,
            title = trackTitle,
            artist = trackArtist,
            artwork = currentArtwork,
            playing = playing,
            canPause = canPause,
            playbackStatus = playbackStatus,
            positionMs = positionMs,
            bufferedMs = bufferedMs,
            durationMs = durationMs,
            favorite = if (currentMediaId.startsWith("radio:"))
                isCurrentRadioFavorite() else favorites.any { it.id == currentMediaId },
            onFavorite = { toggleCurrentFavorite() },
            onStop = { stopMusic() },
            availableTracks = remember(queueCatalog, tracks, favorites.toList()) {
                combineMusicTracks(queueCatalog, tracks + favorites.toList())
            },
            onPlayAlbumTrack = { queue ->
                queueAndPlay(queue.tracks, queue.selectedIndex)
            },
            onClose = { expandedPlayer = false }
        )
    }
    }
}

internal fun combineMusicTracks(existing: List<Track>, incoming: List<Track>): List<Track> {
    val combined = existing.toMutableList()
    for (track in incoming) {
        val index = combined.indexOfFirst {
            it.id == track.id || (track.artist != "Неизвестный исполнитель" &&
                recordingMatches(it, track.artist, track.title, track.durationSec))
        }
        if (index < 0) {
            combined.add(track)
            continue
        }
        val original = combined[index]
        // Retain the original playable source; other results stay as alternatives.
        val primary = original
        val secondary = track
        combined[index] = primary.copy(
            artwork = primary.artwork?.takeIf { it.isNotBlank() } ?: secondary.artwork,
            collectionTitle = primary.collectionTitle?.takeIf { it.isNotBlank() }
                ?: secondary.collectionTitle,
            durationSec = primary.durationSec.takeIf { it > 0 } ?: secondary.durationSec,
            alternatives = (primary.streams() + secondary.streams()).distinctBy { it.uri }
                .drop(1).take(11)
        )
    }
    return combined
}
