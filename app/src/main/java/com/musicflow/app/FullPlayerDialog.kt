package com.musicflow.app

import androidx.compose.material.icons.filled.Share

import android.view.WindowManager
import android.os.Bundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val PlayerBackground = Color(0xFF10131E)
private val PlayerPanel = Color(0xFF1D2333)
private val PlayerAccent = Color(0xFFB99CFF)

private enum class PlayerPage { NOW_PLAYING, QUEUE, ALBUM, LYRICS }

@Composable
internal fun FullPlayerDialog(
    vinylAngle: State<Float>,
    player: MediaController,
    title: String,
    artist: String,
    artwork: String?,
    playing: Boolean,
    canPause: Boolean,
    playbackStatus: String?,
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onStop: () -> Unit,
    availableTracks: List<Track>,
    onPlayAlbumTrack: (HomePlaylistQueue) -> Unit,
    onClose: () -> Unit
) {
    val isRadio = player.currentMediaItem?.mediaId?.startsWith("radio:") == true
    if (isRadio) {
        CompactGlassRadioDialog(
            player = player,
            title = title,
            artwork = artwork,
            playing = playing,
            favorite = favorite,
            onFavorite = onFavorite,
            onStop = onStop,
            onClose = onClose
        )
        return
    }
    val palette = LocalMusicFlowPalette.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var showTrackResumeDialog by remember { mutableStateOf(false) }
    if (showTrackResumeDialog) TrackResumeDialog(onDismiss = { showTrackResumeDialog = false })
    val isLocal = player.currentMediaItem?.mediaId?.startsWith("local:") == true
    val resolvedArtwork = if (isLocal) artwork else rememberCoverArt(artist, title, artwork).value
    val albumHint = player.currentMediaItem?.mediaMetadata?.albumTitle?.toString()
    val scope = rememberCoroutineScope()
    val clipUi by ChartClipPlayback.ui.collectAsState()
    val steps = remember(player, player.currentMediaItem?.mediaId, player.currentMediaItemIndex) { MusicSeekSteps() }
    val showClipSwitch = remember(context) { context.chartClipMode().canRequest }
    var page by remember { mutableStateOf(PlayerPage.NOW_PLAYING) }
    var playerActionsMenu by remember { mutableStateOf(false) }
    var immersive by remember { mutableStateOf(false) }
    var albumInfo by remember { mutableStateOf<AlbumListing?>(null) }
    var albumLoading by remember { mutableStateOf(false) }
    var albumMessage by remember { mutableStateOf<String?>(null) }
    var pendingTrack by remember { mutableStateOf<String?>(null) }
    var pendingNavigation by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(player.shuffleModeEnabled) }
    var repeat by remember { mutableIntStateOf(player.repeatMode) }
    var currentIndex by remember { mutableIntStateOf(player.currentMediaItemIndex) }
    var queue by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var sliderDragging by remember { mutableStateOf(false) }
    var seekPending by remember { mutableStateOf(false) }
    var sliderPositionMs by remember { mutableLongStateOf(positionMs.coerceAtLeast(0L)) }
    val bookmark = remember(player.currentMediaItem?.mediaId, artist, title) {
        musicBookmarkKey(player.currentMediaItem?.mediaId.orEmpty(), artist, title)
    }
    var showBookmark by remember(bookmark) { mutableStateOf(false) }
    if (showBookmark && bookmark != null) {
        MusicBookmarkDialog(player, bookmark, onSeek = {
            steps.clear()
            sliderDragging = false
            seekPending = false
            sliderPositionMs = it
            player.seekTo(it)
        }) { showBookmark = false }
    }
    LaunchedEffect(isRadio) {
        if (isRadio) {
            page = PlayerPage.NOW_PLAYING
            immersive = false
        }
    }

    DisposableEffect(player) {
        fun refresh(timelineChanged: Boolean) {
            shuffle = player.shuffleModeEnabled
            repeat = player.repeatMode
            currentIndex = player.currentMediaItemIndex
            if (timelineChanged) queue = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                refresh(events.contains(Player.EVENT_TIMELINE_CHANGED))
            }
        }
        player.addListener(listener)
        refresh(true)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(positionMs, sliderDragging, seekPending) {
        if (!sliderDragging && !seekPending) sliderPositionMs = positionMs.coerceAtLeast(0L)
    }
    LaunchedEffect(seekPending) {
        if (seekPending) {
            delay(850)
            seekPending = false
        }
    }
    LaunchedEffect(title, artist) {
        sliderDragging = false
        seekPending = false
        sliderPositionMs = 0L
    }
    // Load only when requested, rather than issuing expensive catalog lookups for
    // every displayed card and risking a false album association.
    LaunchedEffect(page, title, artist, albumHint) {
        if (isLocal || page != PlayerPage.ALBUM) return@LaunchedEffect
        if (albumInfo?.let { listing ->
                musicKey(listing.title) == musicKey(albumHint.orEmpty()) &&
                    listing.tracks.any {
                        musicKey(it.title) == musicKey(title) && musicKey(it.artist) == musicKey(artist)
                    }
            } == true) return@LaunchedEffect
        albumInfo = null
        albumLoading = true
        albumMessage = null
        try {
            val found = AlbumCatalog.lookup(artist, title, albumHint)
            if (found != null) albumInfo = found
            else {
                albumInfo = null
                albumMessage = "Подтверждённый альбом для этой записи не найден."
            }
        } catch (e: Exception) {
            AppDiagnostics.failure("Album", "tracklist", e)
            albumMessage = "Не удалось получить список композиций."
        } finally {
            albumLoading = false
        }
    }

    fun playAlbumSong(song: AlbumSong, album: AlbumListing) {
        if (pendingTrack != null || pendingNavigation) return
        val originalId = player.currentMediaItem?.mediaId
        pendingTrack = song.title
        albumMessage = null
        scope.launch {
            try {
                val track = resolvePlayableAlbumTrack(
                    song.artist.ifBlank { album.artist }, song.title, availableTracks, song.durationMs / 1000, scope, PlaybackService.tvSongs
                )
                if (player.currentMediaItem?.mediaId != originalId) return@launch
                if (track != null) {
                    albumInfo = album
                    onPlayAlbumTrack(albumQueue(album, album.tracks.indexOf(song), track, availableTracks))
                } else {
                    albumMessage = "Для выбранной композиции нет доступного аудиопотока."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDiagnostics.failure("Album", "play selection", e)
                albumMessage = "Не удалось запустить выбранную композицию."
            } finally { pendingTrack = null }
        }
    }

    fun navigate(direction: Int) {
        if (pendingNavigation || pendingTrack != null) return
        val canMove = if (direction > 0) player.hasNextMediaItem()
            else player.hasPreviousMediaItem()
        if (canMove) {
            TrackResumeSettings.select(context,player,
                if (direction > 0) player.nextMediaItemIndex else player.previousMediaItemIndex)
            player.play()
            return
        }
        // The chart itself is a playlist. At its boundaries, never look up a
        // different album and accidentally jump outside the chart.
        if (isLocal || player.currentMediaItem?.mediaMetadata?.extras
                ?.getBoolean(MUSIC_CHART_PLAYLIST, false) == true) {
            albumMessage = if (direction > 0) "Это последняя композиция очереди."
            else "Это первая композиция очереди."
            return
        }
        // Single-track queues, including recommendations and album selections,
        // navigate the verified album tracklist directly inside this player.
        val originalId = player.currentMediaItem?.mediaId
        pendingNavigation = true
        albumMessage = null
        scope.launch {
            try {
                val album = albumInfo?.takeIf { cached ->
                    cached.tracks.any { it.title.equals(title, ignoreCase = true) }
                } ?: AlbumCatalog.lookup(artist, title, albumHint)
                if (album == null) {
                    albumMessage = "Не найден альбом для перехода к соседнему треку."
                } else {
                    albumInfo = album
                    val current = title.lowercase(Locale.ROOT).trim()
                    val index = album.tracks.indexOfFirst {
                        it.title.lowercase(Locale.ROOT).trim() == current
                    }
                    val target = album.tracks.getOrNull(index + direction)
                    if (index < 0 || target == null) {
                        albumMessage = if (direction > 0) "Это последняя композиция альбома."
                        else "Это первая композиция альбома."
                    } else {
                        val track = resolvePlayableAlbumTrack(
                            target.artist.ifBlank { album.artist }, target.title, availableTracks, target.durationMs / 1000, scope, PlaybackService.tvSongs
                        )
                        if (player.currentMediaItem?.mediaId != originalId) return@launch
                        if (track == null) albumMessage =
                            "Следующая композиция не найдена в доступных аудиокаталогах."
                        else onPlayAlbumTrack(albumQueue(album, index + direction, track, availableTracks))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDiagnostics.failure("Album", "next/previous track", e)
                albumMessage = "Не удалось переключить композицию."
            } finally { pendingNavigation = false }
        }
    }

    Dialog(
        onDismissRequest = {
            if (page != PlayerPage.NOW_PLAYING) page = PlayerPage.NOW_PLAYING else onClose()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = !immersive
        )
    ) {
        val view = LocalView.current
        DisposableEffect(view, immersive) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            if (window != null && immersive) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                WindowInsetsControllerCompat(window, window.decorView)
                    .hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                if (window != null) {
                    WindowCompat.setDecorFitsSystemWindows(window, true)
                    WindowInsetsControllerCompat(window, window.decorView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        val currentClose by rememberUpdatedState(onClose)
        val density = LocalDensity.current
        Surface(
            Modifier.fillMaxSize().then(
                if (page == PlayerPage.NOW_PLAYING) {
                    Modifier.pointerInput(page, density) {
                        val thresholdPx = with(density) { 96.dp.toPx() }
                        var dragDownPx = 0f
                        detectVerticalDragGestures(
                            onDragStart = { dragDownPx = 0f },
                            onVerticalDrag = { change, amount ->
                                dragDownPx += amount
                                // Swipe down is a navigation gesture; preserve horizontal seeking.
                                if (dragDownPx > 0f) change.consume()
                            },
                            onDragEnd = {
                                if (PlayerMinimizePolicy.shouldMinimize(dragDownPx, thresholdPx))
                                    currentClose()
                                dragDownPx = 0f
                            },
                            onDragCancel = { dragDownPx = 0f }
                        )
                    }
                } else Modifier
            ),
            color = palette.background
        ) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(palette.gradientTop, palette.background, palette.gradientBottom)
            ))) {
                if (!immersive) MobileBackdrop()
                if (immersive && page == PlayerPage.NOW_PLAYING) {
                    if (!resolvedArtwork.isNullOrBlank()) {
                        Image(
                            painter = rememberAsyncImagePainter(resolvedArtwork),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(Modifier.fillMaxSize().background(Color(0xA8000000)))
                }
                Column(
                    modifier = Modifier.fillMaxSize()
                        .then(
                            if (immersive) Modifier
                            else Modifier.statusBarsPadding().navigationBarsPadding()
                        )
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(50.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            modifier = Modifier.size(42.dp),
                            onClick = {
                                if (page != PlayerPage.NOW_PLAYING)
                                    page = PlayerPage.NOW_PLAYING else onClose()
                            }
                        ) {
                            Icon(
                                if (page == PlayerPage.NOW_PLAYING) Icons.Filled.KeyboardArrowDown
                                else Icons.Filled.ArrowBack,
                                if (page == PlayerPage.NOW_PLAYING) "Свернуть плеер"
                                else "Назад",
                                tint = palette.foreground
                            )
                        }
                        Text(
                            when (page) {
                                PlayerPage.NOW_PLAYING -> "Сейчас играет"
                                PlayerPage.QUEUE -> "Очередь"
                                PlayerPage.ALBUM -> "Треки альбома"
                                PlayerPage.LYRICS -> "Текст песни"
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = palette.foreground
                        )
                        PlayerEqualizerButton(
                            modifier = Modifier.size(38.dp),
                            tint = palette.accent
                        )
                        if (!isRadio) {
                            Box {
                                IconButton(modifier = Modifier.size(38.dp),
                                    onClick = { playerActionsMenu = true }) {
                                    Icon(Icons.Filled.MoreVert, "Другие функции плеера",
                                        tint = palette.foreground)
                                }
                                DropdownMenu(
                                    expanded = playerActionsMenu,
                                    onDismissRequest = { playerActionsMenu = false }
                                ) {
                                    if (!isLocal) DropdownMenuItem(text = { Text("Альбом") }, onClick = {
                                        playerActionsMenu = false
                                        page = PlayerPage.ALBUM
                                    })
                                    if (bookmark != null && durationMs > 0 && player.isCurrentMediaItemSeekable &&
                                        !player.isCurrentMediaItemLive) DropdownMenuItem(text = { Text("Закладка трека") }, onClick = {
                                            playerActionsMenu = false
                                            showBookmark = true
                                        })
                                    DropdownMenuItem(text = { Text("Начало воспроизведения") }, onClick = {
                                        playerActionsMenu = false
                                        showTrackResumeDialog = true
                                    })
                                    DropdownMenuItem(text = { Text("Очередь") }, onClick = {
                                        playerActionsMenu = false
                                        page = PlayerPage.QUEUE
                                    })
                                    DropdownMenuItem(text = { Text("Текст песни") }, onClick = {
                                        playerActionsMenu = false
                                        page = PlayerPage.LYRICS
                                    })
                                    DropdownMenuItem(
                                        text = { Text(if (immersive) "Обычный экран"
                                            else "Полный экран") },
                                        onClick = {
                                            playerActionsMenu = false
                                            immersive = !immersive
                                        }
                                    )
                                }
                            }
                            IconButton(modifier = Modifier.size(38.dp), onClick = onStop) {
                                Icon(Icons.Filled.Close, "Выключить музыку", tint = palette.foreground)
                            }
                        } else {
                            IconButton(modifier = Modifier.size(42.dp), onClick = onStop) {
                                Icon(Icons.Filled.Close, "Закрыть радио-плеер",
                                    tint = palette.foreground)
                            }
                        }
                    }
                    playbackStatus?.let {
                        Text(it, color = palette.muted, style = MaterialTheme.typography.labelSmall)
                    }
                    when (page) {
                        PlayerPage.LYRICS -> {
                            SyncedLyricsScreen(
                                artist = artist,
                                title = title,
                                durationMs = durationMs,
                                positionMs = positionMs,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                        }
                        PlayerPage.ALBUM -> {
                            Column(Modifier.weight(1f).fillMaxWidth()) {
                                if (albumLoading) {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                albumMessage?.let {
                                    Text(it, color = Color(0xFFFFC0B2),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                albumInfo?.let { listing ->
                                    listing.artwork?.let { cover ->
                                        Image(
                                            painter = rememberAsyncImagePainter(cover),
                                            contentDescription = "Обложка альбома",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(listing.title, modifier = Modifier.weight(1f), color = palette.foreground,
                                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                                        if (albumPublicPage(listing.releaseId) != null) {
                                            IconButton(onClick = { shareAlbum(context, listing) }) {
                                                Icon(Icons.Filled.Share, "Поделиться альбомом", tint = palette.accent)
                                            }
                                        }
                                    }
                                    Text(listOfNotNull(listing.artist, listing.year, "${listing.tracks.size} композиций")
                                        .joinToString(" · "), color = palette.muted)
                                    Spacer(Modifier.height(8.dp))
                                    LazyColumn(Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        itemsIndexed(listing.tracks) { index, song ->
                                            val isActive = musicKey(song.title) == musicKey(title) &&
                                                musicKey(song.artist.ifBlank { listing.artist }) == musicKey(artist)
                                            Row(
                                                Modifier.fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (isActive) seasonalColor(Color(0xFF4A325E), Color(0xFF69401D)) else palette.surface)
                                                    .clickable(enabled = pendingTrack == null) {
                                                        if (isActive) {
                                                            if (player.playerError != null) player.prepare()
                                                            if (!playing) player.play()
                                                        } else playAlbumSong(song, listing)
                                                    }
                                                    .padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text((index + 1).toString(),
                                                    modifier = Modifier.width(30.dp),
                                                    color = palette.accent)
                                                Column(Modifier.weight(1f)) {
                                                    Text(song.title, maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal)
                                                    Text(song.artist, color = palette.muted,
                                                        maxLines = 1,
                                                        style = MaterialTheme.typography.bodySmall)
                                                    if (isActive) {
                                                        Text(playbackStatus.orEmpty(),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = palette.accent)
                                                    }
                                                }
                                                if (pendingTrack == song.title)
                                                    CircularProgressIndicator(Modifier.size(18.dp),
                                                        strokeWidth = 2.dp)
                                                else Text(if (isActive) "♫" else "▶", color = palette.accent)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        PlayerPage.QUEUE -> {
                            Column(Modifier.weight(1f)) {
                                Text("В очереди: " + queue.size,
                                    color = palette.muted)
                                LazyColumn(Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemsIndexed(queue) { index, item ->
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (index == currentIndex)
                                                        Color(0xFF493463) else palette.surface
                                                )
                                                .clickable {
                                                    TrackResumeSettings.select(context,player,index)
                                                    player.play()
                                                    page = PlayerPage.NOW_PLAYING
                                                }.padding(10.dp)
                                        ) {
                                            Text(if (index == currentIndex) "♫"
                                                else (index + 1).toString(),
                                                modifier = Modifier.width(30.dp),
                                                color = palette.accent)
                                            Column {
                                                Text(item.mediaMetadata.title?.toString()
                                                    ?: "Без названия", maxLines = 1)
                                                Text(item.mediaMetadata.artist?.toString()
                                                    ?: "", color = palette.muted,
                                                    style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        PlayerPage.NOW_PLAYING -> {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    BoxWithConstraints(
                                        Modifier.fillMaxWidth().weight(1f),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (maxHeight > 0.dp) {
                                            ChartClipArtwork(player, clipUi, resolvedArtwork, vinylAngle,
                                                minOf(maxWidth * 0.96f / VINYL_WIDTH, maxHeight), immersive, artist, title, artwork)
                                        }
                                    }
                                    if (showClipSwitch || clipUi.enabled) {
                                        ChartClipToggle(clipUi, ChartClipPlayback::toggle)
                                    }
                                    if (clipUi.checking) Text("Проверка клипа…", color = palette.muted,
                                        style = MaterialTheme.typography.bodySmall)
                                    clipUi.message?.let {
                                        Text(it, color = palette.muted,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(
                                        title, color = palette.foreground,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis
                                    )
                                    if (!isRadio) {
                                    Text(artist, color = palette.muted,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    TextButton(onClick = { page = if (isLocal) PlayerPage.QUEUE else PlayerPage.ALBUM }) {
                                        Text(
                                            if (albumHint.isNullOrBlank())
                                                "Альбом · Все композиции"
                                            else albumHint + " · Все композиции",
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    }
                                }
                            }
                        }
                    }

                    // Transport controls stay outside every scrollable list, even
                    // with TalkBack, larger fonts and a small phone display.
                    if (isRadio) {
                        Row(
                            Modifier.fillMaxWidth()
                                .background(seasonalColor(Color(0xFF161A29), Color(0xFF261A13)))
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(32.dp,
                                Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledIconButton(
                                onClick = {
                                    if (canPause) player.pause()
                                    else {
                                        if (player.playbackState == Player.STATE_IDLE ||
                                            player.playbackState == Player.STATE_ENDED ||
                                            player.playerError != null) player.prepare()
                                        player.play()
                                    }
                                },
                                modifier = Modifier.size(64.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = palette.accent,
                                    contentColor = Color(0xFF170E25)
                                )
                            ) {
                                Icon(
                                    if (canPause) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    if (canPause) "Пауза" else "Воспроизвести",
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            IconButton(onClick = onFavorite, modifier = Modifier.size(58.dp)) {
                                Icon(
                                    if (favorite) Icons.Filled.Favorite
                                    else Icons.Filled.FavoriteBorder,
                                    "Радиостанция в избранном",
                                    tint = if (favorite) palette.accent else palette.muted,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    } else {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(
                                if (immersive) Color(0xA8000000) else Color(0xFF161A29)
                            )
                            .padding(top = 2.dp, bottom = 5.dp)
                    ) {
                        val end = durationMs.coerceAtLeast(1L)
                        val shown = if (sliderDragging || seekPending) sliderPositionMs
                            else positionMs
                        val buffered = musicBufferFraction(bufferedMs, durationMs, shown,
                            isLocal,player.isCurrentMediaItemLive)
                        Slider(
                            value = shown.coerceIn(0L, end).toFloat(),
                            onValueChange = { value ->
                                sliderDragging = true
                                seekPending = false
                                sliderPositionMs = value.toLong().coerceIn(0L, end)
                            },
                            onValueChangeFinished = {
                                if (sliderDragging && durationMs > 0) {
                                    sliderDragging = false
                                    seekPending = true
                                    steps.clear()
                                    player.seekTo(sliderPositionMs.coerceIn(0, end))
                                } else sliderDragging = false
                            },
                            valueRange = 0f..end.toFloat(),
                            enabled = durationMs > 0L &&
                                player.isCurrentMediaItemSeekable,
                            modifier = Modifier.fillMaxWidth().height(36.dp).drawBehind {
                                val inset = 4.dp.toPx()
                                val width = (size.width - 2 * inset).coerceAtLeast(0f)
                                fun rail(fraction: Float, color: Color) {
                                    val start = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                                        size.width - inset else inset
                                    val dir = if (start == inset) 1f else -1f
                                    drawLine(color, Offset(start,center.y),
                                        Offset(start + dir * width * fraction,center.y),
                                        6.dp.toPx(),StrokeCap.Round)
                                }
                                rail(1f,Color(0xFF51415C))
                                if (buffered > 0f) rail(buffered,Color(0xFFB4ABBA))
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = Color.Transparent
                            )
                        )
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(timeLabel(shown), color = palette.muted,
                                style = MaterialTheme.typography.labelSmall)
                            Text(if (durationMs > 0L) timeLabel(durationMs) else "--:--",
                                color = palette.muted,
                                style = MaterialTheme.typography.labelSmall)
                        }
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { navigate(-1) },
                                enabled = !pendingNavigation) {
                                Icon(Icons.Filled.SkipPrevious, "Предыдущий трек",
                                    tint = palette.foreground)
                            }
                            IconButton(onClick = {
                                steps.step(player.currentPosition, durationMs, -1, android.os.SystemClock.elapsedRealtime())?.let { player.seekTo(it) }
                            }, enabled = durationMs > 0L &&
                                player.isCurrentMediaItemSeekable) {
                                Icon(Icons.Filled.Replay10, "Назад 10 секунд",
                                    tint = palette.foreground)
                            }
                            FilledIconButton(
                                onClick = {
                                    if (canPause) player.pause()
                                    else {
                                        if (player.playbackState == Player.STATE_IDLE ||
                                            player.playerError != null) player.prepare()
                                        player.play()
                                    }
                                },
                                modifier = Modifier.size(60.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = palette.accent,
                                    contentColor = Color(0xFF170E25)
                                )
                            ) {
                                Icon(if (canPause) Icons.Filled.Pause
                                    else Icons.Filled.PlayArrow,
                                    if (canPause) "Пауза" else "Воспроизвести",
                                    modifier = Modifier.size(30.dp))
                            }
                            IconButton(onClick = {
                                steps.step(player.currentPosition, durationMs, 1, android.os.SystemClock.elapsedRealtime())?.let { player.seekTo(it) }
                            }, enabled = durationMs > 0L &&
                                player.isCurrentMediaItemSeekable) {
                                Icon(Icons.Filled.Forward10, "Вперёд 10 секунд",
                                    tint = palette.foreground)
                            }
                            IconButton(onClick = { navigate(1) },
                                enabled = !pendingNavigation) {
                                Icon(Icons.Filled.SkipNext, "Следующий трек",
                                    tint = palette.foreground)
                            }
                        }
                        Row(Modifier.fillMaxWidth().height(42.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                player.shuffleModeEnabled = !shuffle
                                shuffle = !shuffle
                            }) {
                                Icon(Icons.Filled.Shuffle, "Случайный порядок",
                                    tint = if (shuffle) palette.accent else palette.muted)
                            }
                            IconButton(onClick = onFavorite) {
                                Icon(
                                    if (favorite) Icons.Filled.Favorite
                                    else Icons.Filled.FavoriteBorder,
                                    "Добавить в избранное",
                                    tint = if (favorite) palette.accent else palette.muted
                                )
                            }
                            IconButton(onClick = {
                                val next = when (repeat) {
                                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                    else -> Player.REPEAT_MODE_OFF
                                }
                                player.repeatMode = next
                                repeat = next
                            }) {
                                Icon(
                                    if (repeat == Player.REPEAT_MODE_ONE)
                                        Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                    "Режим повтора",
                                    tint = if (repeat == Player.REPEAT_MODE_OFF)
                                        palette.muted else palette.accent
                                )
                            }
                        }
                        if (pendingNavigation) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else if (albumMessage != null && page == PlayerPage.NOW_PLAYING) {
                            Text(albumMessage.orEmpty(), color = Color(0xFFFFC0B2),
                                maxLines = 2, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    }
                }
            }
        }
    }
}

private fun timeLabel(timeMs: Long): String {
    val seconds = timeMs.coerceAtLeast(0) / 1000L
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val remaining = seconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, remaining)
    else "%d:%02d".format(minutes, remaining)
}
