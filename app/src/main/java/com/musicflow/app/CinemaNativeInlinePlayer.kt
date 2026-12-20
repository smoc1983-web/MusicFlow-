package com.musicflow.app

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.content.pm.ActivityInfo
import android.view.View
import android.view.Window
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import coil.compose.rememberAsyncImagePainter

private data class CinemaVideoQuality(
    val label: String,
    val mediaGroup: androidx.media3.common.TrackGroup,
    val trackIndex: Int,
    val estimatedBytes: Long? = null
)

private data class CinemaAudioOption(
    val label: String,
    val mediaGroup: androidx.media3.common.TrackGroup,
    val trackIndex: Int
)

@OptIn(UnstableApi::class)
@Composable
internal fun CinemaNativeInlinePlayer(
    title: String,
    sourceKey: String,
    streamUrl: String,
    displayTitle: String = title,
    episodeSubtitle: String? = null,
    genre: String? = null,
    pageUrl: String? = null,
    torrentFactory: androidx.media3.datasource.DataSource.Factory? = null,
    torrentVideo: TorrentVideoUi? = null,
    torrentDownloadsOpen: Boolean = false,
    dismissTorrentDownloads: () -> Unit = {},
    torrentFullscreen: MutableState<Boolean>? = null,
    torrentAudioOnly: Boolean = false,
    onTorrentDownload: (() -> Unit)? = null,
    localFile: Boolean = false,
    seriesShow: CinemaTvShow? = null,
    seriesCurrent: CinemaTitle? = null,
    seriesSeason: Int = 1,
    seriesEpisodes: List<CinemaTitle> = emptyList(),
    navigationEpisodes: List<CinemaTitle> = seriesEpisodes,
    episodeSwitching: Boolean = false,
    episodeError: String? = null,
    seriesLoading: Boolean = false,
    seriesExpected: List<CinemaExpectedEpisode> = emptyList(),
    seriesGuideUrl: String? = null,
    seriesAuditMessage: String = "",
    watchedKeys: Set<String> = emptySet(),
    expanded: Boolean = true,
    modifier: Modifier = Modifier,
    onExpandedChange: (Boolean) -> Unit = {},
    onSeasonSelected: (Int) -> Unit = {},
    onEpisodeSelected: (CinemaTitle) -> Unit = {},
    tvLive: TvLiveSession? = null,
    offlineItem: MediaItem? = null,
    offlineSource: DefaultMediaSourceFactory? = null,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val tv = context.isMusicFlowTv
    val stopAudio = LocalTvStopAudio.current
    val tvPrefs = remember { context.getSharedPreferences("tv_video", 0) }
    var scale by remember { mutableStateOf(TvScale.entries.firstOrNull {
        it.name == tvPrefs.getString("movie_scale", null)
    } ?: TvScale.Fit) }
    var resume by remember(sourceKey, streamUrl) {
        mutableLongStateOf(if (tvLive == null && (tv || torrentFactory == null))
            CinemaLabSources.progress(context, sourceKey).takeIf { it >= 1000L } ?: 0L else 0L)
    }
    var errorText by remember(sourceKey, streamUrl) { mutableStateOf<String?>(null) }
    var position by remember(sourceKey, streamUrl) { mutableLongStateOf(0L) }
    val screenMode: MutableState<Boolean> = torrentFullscreen ?: remember { mutableStateOf(false) }
    var fullScreen by screenMode
    var seriesOpen by remember { mutableStateOf(false) }
    var showDownloadsLibrary by remember { mutableStateOf(false) }
    var showVideoDownloadQuality by remember(streamUrl) { mutableStateOf(false) }
    var downloadInspecting by remember(streamUrl) { mutableStateOf(false) }
    var downloadMessage by remember(streamUrl) { mutableStateOf("") }
    var downloadHlsOptions by remember(streamUrl) { mutableStateOf<List<HlsQuality>>(emptyList()) }
    var downloadDashOptions by remember(streamUrl) { mutableStateOf<List<DashVideoQuality>>(emptyList()) }
    var downloadSelectedHls by remember(streamUrl) { mutableStateOf<Int?>(null) }
    var downloadSelectedDash by remember(streamUrl) { mutableStateOf<Int?>(null) }
    var downloadDirectSize by remember(streamUrl) { mutableStateOf<Long?>(null) }
    val downloadType = remember(streamUrl) { OfflineDownloadRoute.classify(streamUrl) }
    var controllerVisible by remember(sourceKey) { mutableStateOf(true) }
    var qualityOpen by remember { mutableStateOf(false) }
    var selectedQuality by remember(sourceKey, streamUrl) { mutableStateOf("Авто") }
    var audioOpen by remember { mutableStateOf(false) }
    var selectedAudio by remember(sourceKey, streamUrl) { mutableStateOf("Авто") }
    var tracksVersion by remember { mutableIntStateOf(0) }
    var subtitlesEnabled by remember { mutableStateOf(TorrentPreferences.subtitlesEnabled(context)) }

    // Independent cinema ExoPlayer must use the same user-selected PCM EQ as
    // PlaybackService (music, radio and TV), without pausing during edits.
    val cinemaEq = remember(sourceKey, streamUrl, pageUrl) {
        PcmEqAudioProcessor(AudioEqSettings.load(context))
    }
    val player = remember(sourceKey, streamUrl, pageUrl, torrentFactory) {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf<AudioProcessor>(cinemaEq))
                .setEnableFloatOutput(false)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
        val page = pageUrl?.takeIf(CinemaLabSources::isSafeHttps)
        val http = DefaultHttpDataSource.Factory()
        if (tvLive != null) http.setConnectTimeoutMs(TvPlaybackTuning.CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(TvPlaybackTuning.READ_TIMEOUT_MS)
        if (page != null) http.setDefaultRequestProperties(mapOf("Referer" to page))
        ExoPlayer.Builder(context, renderers)
            .apply {
                if (torrentFactory != null) setLoadControl(torrentLoadControl())
                if (tvLive != null) setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(TvPlaybackTuning.MIN_BUFFER_MS, TvPlaybackTuning.MAX_BUFFER_MS,
                        TvPlaybackTuning.START_BUFFER_MS, TvPlaybackTuning.REBUFFER_MS)
                    .setTargetBufferBytes(TvPlaybackTuning.TARGET_BUFFER_BYTES).build())
            }
            .setMediaSourceFactory(
                offlineSource ?: DefaultMediaSourceFactory(torrentFactory ?: DefaultDataSource.Factory(context, http)).apply {
                    if (tvLive != null) setLoadErrorHandlingPolicy(TvLiveLoadPolicy())
                }
            )
            .build().apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled).build()
                setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                setHandleAudioBecomingNoisy(true)
                setMediaItem(tvLive?.item() ?: offlineItem ?: MediaItem.fromUri(streamUrl))
            }
    }

    // PlayerView lives inside the Activity in inline mode and inside a separate
    // Dialog Window in fullscreen. The view's keepScreenOn flag follows actual
    // playback (including buffering), so Android may sleep on pause or closure.
    var keepVideoScreenAwake by remember(player) {
        mutableStateOf(CinemaScreenAwakePolicy.shouldKeepScreenOn(
            player.playWhenReady, player.playbackState, player.playerError != null
        ))
    }
    var playbackRequested by remember(player) {
        mutableStateOf(player.playWhenReady && player.playbackState != Player.STATE_ENDED)
    }
    // A torrent becomes seekable only after its container has been parsed.
    // Do not overwrite the last position during startup, failure or retry.
    var readyOnce by remember(player) { mutableStateOf(false) }
    var pictureSize by remember(player) { mutableStateOf(player.videoSize) }
    fun savePosition(value: Long) {
        if (tv || torrentVideo == null) {
            if (tvLive == null && resume == 0L && readyOnce && player.playerError == null &&
                player.playbackState != Player.STATE_IDLE) {
                val complete = player.playbackState == Player.STATE_ENDED ||
                    (player.duration > 60_000L && value >= player.duration - 5000L)
                CinemaLabSources.saveProgress(context, sourceKey, if (complete) 0L else value)
            }
        } else if (readyOnce && player.playerError == null) {
            CinemaLabSources.saveProgress(context, sourceKey,
                if (player.playbackState == Player.STATE_ENDED) 0L else value)
        }
    }
    DisposableEffect(player) {
        val wakeListener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if ((tv || torrentVideo == null) && player.playbackState == Player.STATE_READY) readyOnce = true
                if (!tv && torrentVideo != null && !readyOnce && player.playbackState == Player.STATE_READY) {
                    readyOnce = true
                    if (player.isCurrentMediaItemSeekable) {
                        val saved = CinemaLabSources.progress(context, sourceKey)
                        ResumePositionPolicy.resumePosition(sourceKey, saved, player.duration, true,
                            TrackResumeSettings.enabled(context)).takeIf { it > 0L }?.let { player.seekTo(it) }
                    }
                }
                playbackRequested = player.playWhenReady &&
                    player.playbackState != Player.STATE_ENDED && player.playerError == null
                keepVideoScreenAwake = CinemaScreenAwakePolicy.shouldKeepScreenOn(
                    player.playWhenReady, player.playbackState, player.playerError != null
                )
            }
        }
        player.addListener(wakeListener)
        onDispose {
            player.removeListener(wakeListener)
            keepVideoScreenAwake = false
        }
    }

    fun recordWatched() {
        if (tvLive == null && player.playerError == null && CinemaWatchPolicy.isComplete(
                player.currentPosition, player.duration, player.playbackState == Player.STATE_ENDED
            )) {
            CinemaLabSources.setWatched(context, sourceKey, true)
        }
    }

    DisposableEffect(player, sourceKey) {
        val preferences = context.getSharedPreferences(AudioEqSettings.PREFS,
            Context.MODE_PRIVATE)
        val eqListener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == "enabled" || changed == "preset" ||
                changed?.startsWith("gain_") == true ||
                changed == "boost_enabled" || changed == "boost_db") {
                cinemaEq.update(AudioEqSettings.load(context))
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(eqListener)
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) { tracksVersion++ }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) { pictureSize = videoSize }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    recordWatched()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                val message = error.cause?.message ?: error.message.orEmpty()
                errorText = if (message.contains("Response code: 403") ||
                    message.contains("Response code: 401")) {
                    "Видеосервис отклонил запрос (HTTP 401/403). " +
                        "Для этого потока доступ не предоставлен."
                } else error.errorCodeName + ": " + message.take(180)
            }
        }
        player.addListener(listener)
        stopAudio()
        TvOwnership.video(player)
        if (tvLive?.needsRenewal != true) {
            player.prepare()
            if (resume == 0L) player.play()
        }
        onDispose {
            player.pause()
            TvOwnership.release(player)
            recordWatched()
            savePosition(player.currentPosition.coerceAtLeast(0L))
            preferences.unregisterOnSharedPreferenceChangeListener(eqListener)
            player.removeListener(listener)
            player.release()
        }
    }

    if (!tv && resume > 0) {
        fun startMovie(at: Long) {
            resume = 0L
            player.seekTo(at)
            if (at == 0L) CinemaLabSources.saveProgress(context, sourceKey, 0L)
            player.play()
        }
        AlertDialog(onDismissRequest = onClose,
            title = { Text("Продолжить с " + tvTime(resume) + "?") },
            text = { Text(displayTitle, maxLines = 3) },
            confirmButton = { Button(onClick = { startMovie(resume) }) { Text("Продолжить") } },
            dismissButton = { TextButton(onClick = { startMovie(0L) }) { Text("С начала") } })
    }
    if (!tv && torrentFullscreen == null) CinemaScreenOrientation(fullScreen)
    fun collapseVideo() {
        fullScreen = false
        qualityOpen = false
        audioOpen = false
        activity?.window?.let(::showCinemaSystemBars)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    fun closeVideo() {
        collapseVideo()
        onClose()
    }
    BackHandler(enabled = !tv && (fullScreen || expanded)) {
        if (fullScreen) collapseVideo() else if (localFile) closeVideo() else onExpandedChange(false)
    }

    LaunchedEffect(player) {
        while (true) {
            delay(if (torrentAudioOnly) 500L else 2400L)
            position = player.currentPosition.coerceAtLeast(0L)
            savePosition(position)
            if (player.isPlaying || player.playbackState == Player.STATE_ENDED) recordWatched()
        }
    }

    val qualityOptions = remember(player, tracksVersion) {
        val audioRates = player.currentTracks.groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .mapNotNull { group ->
                (0 until group.length).firstOrNull { group.isTrackSelected(it) }
                    ?.let { group.getTrackFormat(it).bitrate.toLong().takeIf { rate -> rate > 0L } }
            }
        val durationSeconds = player.duration
            .takeIf { it > 0 && it != C.TIME_UNSET }?.toDouble()?.div(1000.0)
        buildList {
            for (group in player.currentTracks.groups) {
                if (group.type != C.TRACK_TYPE_VIDEO) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val format = group.getTrackFormat(i)
                    if (format.height <= 0) continue
                    add(CinemaVideoQuality(
                        format.height.toString() + "p", group.mediaTrackGroup, i,
                        DownloadSizeEstimate.bytes(durationSeconds,
                            format.bitrate.toLong().takeIf { it > 0L }
                                ?.plus(audioRates.firstOrNull() ?: 0L))
                    ))
                }
            }
        }.distinctBy { it.label }.sortedByDescending {
            it.label.removeSuffix("p").toIntOrNull() ?: 0
        }
    }

    fun selectQuality(option: CinemaVideoQuality?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .apply {
                if (option != null) {
                    addOverride(TrackSelectionOverride(
                        option.mediaGroup, listOf(option.trackIndex)
                    ))
                }
            }.build()
        selectedQuality = option?.label ?: "Авто"
        if (!tv && !localFile) tvPrefs.edit().putString("movie_quality", selectedQuality).apply()
        qualityOpen = false
    }

    LaunchedEffect(player, qualityOptions) {
        if (!tv && !localFile) {
            val desired = tvPrefs.getString("movie_quality", "Авто")
            if (desired != selectedQuality) qualityOptions.firstOrNull { it.label == desired }?.let(::selectQuality)
        }
    }
    val audioOptions = remember(player, tracksVersion) {
        val available = buildList {
            var count = 0
            for (group in player.currentTracks.groups) {
                if (group.type != C.TRACK_TYPE_AUDIO) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    count++
                    val format = group.getTrackFormat(i)
                    add(CinemaAudioOption(
                        CinemaAudioTrackLabels.display(
                            format.label, format.language, count
                        ), group.mediaTrackGroup, i
                    ))
                }
            }
        }
        available.mapIndexed { index, option ->
            if (available.count { it.label == option.label } > 1)
                option.copy(label = option.label + " · " + (index + 1))
            else option
        }
    }

    fun selectAudio(option: CinemaAudioOption?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .apply {
                if (option != null) addOverride(
                    TrackSelectionOverride(
                        option.mediaGroup, listOf(option.trackIndex)
                    )
                )
            }.build()
        selectedAudio = option?.label ?: "Авто"
        audioOpen = false
    }

    @Composable
    fun AudioPicker(remote: Boolean = false) {
        if (!CinemaAudioPickerPolicy.canOpen(audioOptions.size)) return
        Box {
            if (remote) {
                RemoteButton("Озвучка", { audioOpen = true }, selection = selectedAudio)
            } else {
                TextButton(onClick = { audioOpen = true }) {
                    Text("Озвучка: " + selectedAudio, color = Color(0xFFBCA2FF))
                }
            }
            DropdownMenu(
                expanded = audioOpen,
                onDismissRequest = { audioOpen = false }
            ) {
                Text(
                    CinemaAudioPickerPolicy.status(audioOptions.size),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelSmall
                )
                DropdownMenuItem(
                    text = { Text("Автоматически") },
                    onClick = { selectAudio(null) }
                )
                audioOptions.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = { selectAudio(option) }
                    )
                }
            }
        }
    }

    @Composable
    fun DownloadsProgressShortcut(tint: Color) {
        Column(
            modifier = Modifier.width(72.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            IconButton(onClick = { showDownloadsLibrary = true },
                modifier = Modifier.size(38.dp)) {
                Icon(Icons.Filled.FolderOpen,
                    contentDescription = "Загрузки — посмотреть ход скачивания",
                    tint = tint)
            }
            Text("Загрузки", color = tint,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1)
            Text("прогресс", color = tint.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp),
                maxLines = 1)
        }
    }

    // Download settings are independent of the current video player's quality override:
    // Media3's playback track index is not a valid HLS/DASH offline StreamKey.
    LaunchedEffect(showVideoDownloadQuality, streamUrl) {
        if (!showVideoDownloadQuality) return@LaunchedEffect
        downloadInspecting = true
        downloadHlsOptions = emptyList()
        downloadDashOptions = emptyList()
        downloadSelectedHls = null
        downloadSelectedDash = null
        downloadMessage = ""
        try {
            when (downloadType) {
                OfflineTransfer.ADAPTIVE_HLS ->
                    downloadHlsOptions = kotlinx.coroutines.withContext(
                        kotlinx.coroutines.Dispatchers.IO
                    ) {
                        HlsQualityInspector.inspect(streamUrl)
                    }
                OfflineTransfer.ADAPTIVE_DASH ->
                    downloadDashOptions = kotlinx.coroutines.withContext(
                        kotlinx.coroutines.Dispatchers.IO
                    ) {
                        DashVideoQualityInspector.inspect(streamUrl)
                    }
                OfflineTransfer.DIRECT_FILE ->
                    downloadDirectSize = kotlinx.coroutines.withContext(
                        kotlinx.coroutines.Dispatchers.IO
                    ) {
                        runCatching {
                            DirectFileSizeInspector.contentLength(streamUrl,
                                DownloadHttpHeaders.validated(pageUrl.orEmpty(), ""))
                        }.getOrNull()
                    }
                else -> Unit
            }
            downloadMessage = if (
                downloadType == OfflineTransfer.ADAPTIVE_HLS && downloadHlsOptions.isEmpty() ||
                downloadType == OfflineTransfer.ADAPTIVE_DASH && downloadDashOptions.isEmpty()
            ) "В потоке нет доступного выбора качества. Будет скачан исходный вариант."
            else CinemaDownloadQualityPolicy.notice(downloadType)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            downloadMessage = "Не удалось получить список качеств: " +
                (failure.message ?: "сеть недоступна") +
                ". Можно оставить «Авто»."
        } finally {
            downloadInspecting = false
        }
    }

    @Composable
    fun SubtitleToggle(remote: Boolean = false) {
        val available = remember(player, tracksVersion) {
            player.currentTracks.groups.any { group ->
                group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any { group.isTrackSupported(it) }
            }
        }
        if (!available) return
        val toggle = {
            subtitlesEnabled = !subtitlesEnabled
            TorrentPreferences.setSubtitlesEnabled(context, subtitlesEnabled)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled).build()
        }
        if (remote) {
            RemoteButton("Субтитры", toggle, highlighted = subtitlesEnabled,
                selection = if (subtitlesEnabled) "Включены" else "Выключены")
        } else {
            TextButton(onClick = toggle) {
                Text(if (subtitlesEnabled) "Субтитры: вкл." else "Субтитры: выкл.", color = Color(0xFFBCA2FF))
            }
        }
    }

    @Composable
    fun TorrentAudioControls() {
        val duration = player.duration.takeIf { it > 0 } ?: 0L
        var dragging by remember(player) { mutableStateOf<Float?>(null) }
        Column(Modifier.fillMaxWidth()) {
            Text("Аудиозапись", color = Color(0xFFBCA2FF), style = MaterialTheme.typography.labelMedium)
            Slider(
                value = dragging ?: (if (duration > 0) position.toFloat() / duration else 0f).coerceIn(0f,1f),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { if (duration > 0) player.seekTo((duration * it).toLong()) }
                    dragging = null
                },
                enabled = duration > 0,
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text((position / 1000).toString() + " сек.", color = Color.White)
                IconButton(onClick = {
                    if (playbackRequested) player.pause() else {
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.play()
                    }
                }) { Icon(if (playbackRequested) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (playbackRequested) "Пауза" else "Воспроизвести", tint = Color.White) }
                Text(if (duration > 0) (duration / 1000).toString() + " сек." else "—", color = Color.White)
            }
        }
    }

    fun downloadCurrentMovie() {
        // The same choice dialog is used from both compact and fullscreen cinema.
        if (torrentFactory != null || localFile) return
        showDownloadsLibrary = false
        showVideoDownloadQuality = true
    }

    @Composable
    fun VideoHeading(modifier: Modifier = Modifier) {
        Column(modifier) {
            Text(displayTitle, color = Color.White,
                style = MaterialTheme.typography.titleMedium, maxLines = if (fullScreen) 1 else 3)
            episodeSubtitle?.let {
                Text(it, color = Color(0xFFBCA2FF), style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    @Composable
    fun QualityMenu() {
        DropdownMenu(expanded = qualityOpen, onDismissRequest = { qualityOpen = false }) {
            DropdownMenuItem(text = { Text("Автоматически") }, onClick = { selectQuality(null) })
            qualityOptions.forEach { option ->
                DropdownMenuItem(
                    text = { Text(DownloadSizeEstimate.choice(option.label, option.estimatedBytes)) },
                    onClick = { selectQuality(option) }
                )
            }
        }
    }

    @Composable
    fun Retry() {
        errorText?.let { message ->
            Text(message, color = Color(0xFFFFB9B8), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                errorText = null
                player.prepare()
                player.play()
            }) { Text("Повторить") }
        }
    }

    @Composable
    fun VideoControls(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VideoHeading(Modifier.fillMaxWidth().padding(horizontal = 5.dp))
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                if (seriesShow != null) {
                    IconButton(onClick = { seriesOpen = true }) {
                        Icon(Icons.Filled.List, "Сезоны и серии", tint = Color.White)
                    }
                }
                if (torrentFactory == null && !localFile) {
                    IconButton(onClick = ::downloadCurrentMovie) {
                        Icon(Icons.Filled.Download, "Скачать фильм", tint = Color.White)
                    }
                    DownloadsProgressShortcut(Color.White)
                } else if (onTorrentDownload != null) {
                    IconButton(onClick = onTorrentDownload) { Icon(Icons.Filled.Download, "Скачать файл раздачи", tint = Color.White) }
                }
                if (!torrentAudioOnly) IconButton(onClick = { fullScreen = true }) {
                    Icon(Icons.Filled.Fullscreen, "На весь экран", tint = Color.White)
                }
                IconButton(onClick = ::closeVideo) {
                    Icon(Icons.Filled.Close, "Закрыть плеер", tint = Color.White)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                if (!torrentAudioOnly && (torrentFactory == null || qualityOptions.size > 1)) Box {
                    TextButton(onClick = { qualityOpen = true }) {
                        Text("Качество: " + selectedQuality, color = Color(0xFFBCA2FF))
                    }
                    QualityMenu()
                }
                if (!torrentAudioOnly) AudioPicker()
                PlayerEqualizerButton(tint = Color(0xFFBCA2FF))
                SubtitleToggle()
            }
            if (torrentAudioOnly) TorrentAudioControls() else CinemaPlayerView(player, keepVideoScreenAwake,
                Modifier.fillMaxWidth().height(218.dp)) {
                controllerVisible = it
            }
            if (torrentFactory != null) TextButton(onClick = {
                errorText = null
                player.seekTo(0L)
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }) { Text("С начала") }
            Retry()
            Text(
                "Позиция: " + position / 1000L + " сек. • " +
                    (if (qualityOptions.isEmpty()) "Качество определяется потоком"
                     else "Доступно: " + qualityOptions.joinToString { it.label }),
                color = Color(0xFFB1A8BC),
                style = MaterialTheme.typography.labelSmall)
        }
    }

    val adjacent = remember(seriesCurrent, navigationEpisodes) {
        seriesCurrent?.let { CinemaEpisodeNavigation.neighbors(CinemaSeriesSearch.enrich(it), navigationEpisodes) }
    }
    @Composable
    fun SeriesButtons(modifier: Modifier) {
        EpisodeControls(
            label = "Сезоны и серии", onList = { seriesOpen = true },
            previous = adjacent?.previous?.let { target -> { onEpisodeSelected(target) } },
            next = adjacent?.next?.let { target -> { onEpisodeSelected(target) } },
            modifier = modifier, switching = episodeSwitching
        )
    }

    val hasQuality = if (torrentVideo != null) qualityOptions.size > 1
        else CinemaTransport.showQuality(localFile, qualityOptions.size)
    if (tv) {
        val liveScope = rememberCoroutineScope()
        LaunchedEffect(player, tvLive) { tvLive?.watch(player) }
        val qualityKey = if (tvLive == null) "movie_quality" else "live_quality"
        val desired = tvPrefs.getString(qualityKey, "Авто")
        LaunchedEffect(player, qualityOptions, desired) {
            qualityOptions.firstOrNull { it.label == desired }?.let { selectQuality(it) }
        }
        key(player) {
            TvVideoWindow(player, listOfNotNull(displayTitle,episodeSubtitle).joinToString(" · "),
                tvLive, resume, onStart = { start ->
                    resume = 0L
                    player.seekTo(start)
                    if (start == 0L) CinemaLabSources.saveProgress(context,sourceKey,0L)
                    player.play()
                },
                failure = if (tvLive != null) tvLive.failure else errorText?.let { "Не удалось открыть видео" },
                onRetry = {
                    when {
                        tvLive != null -> tvLive.repeat(player,liveScope)
                        torrentVideo != null -> torrentVideo.onRetry()
                        else -> { errorText = null; player.prepare(); if (resume == 0L) player.play() }
                    }
                }, onClose = onClose,
                qualities = qualityOptions.map { it.label }, quality = selectedQuality,
                onQuality = { label ->
                    tvPrefs.edit().putString(qualityKey,label).apply()
                    selectQuality(qualityOptions.firstOrNull { it.label == label })
                },
                audio = audioOptions.map { it.label }, selectedAudio = selectedAudio,
                onAudio = { label -> selectAudio(audioOptions.firstOrNull { it.label == label }) }
            ) {
                if (seriesShow != null) SeriesButtons(Modifier.width(360.dp))
                if (episodeError != null) Text(episodeError, color = Color.White, modifier = Modifier.widthIn(max = 300.dp))
                if (torrentVideo?.series == true) TorrentEpisodeControls(torrentVideo, Modifier.width(345.dp))
                SubtitleToggle()
                PlayerEqualizerButton(tint = Color.White)
                if (tvLive == null && offlineItem == null) {
                    if (torrentFactory == null && !localFile) TvControl("Скачать", onClick = ::downloadCurrentMovie)
                    if (onTorrentDownload != null) TvControl("Скачать", onClick = onTorrentDownload)
                    if (torrentVideo != null) TvControl("О раздаче") { torrentVideo.show(TorrentSheet.INFO) }
                    TvControl("Загрузки") { showDownloadsLibrary = true }
                }
            }
        }
    } else if (!fullScreen && torrentVideo != null) {
        TorrentPortraitPlayer(
            model = torrentVideo, modifier = modifier, player = player, playing = playbackRequested,
            failed = errorText != null, wasReady = readyOnce,
            onFullscreen = { controllerVisible = true; fullScreen = true },
            video = {
                CinemaPlayerView(player, keepVideoScreenAwake, Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    controls = false) {}
            },
            settings = {
                if (hasQuality) Box {
                    RemoteButton("Качество: " + selectedQuality, { qualityOpen = true })
                    QualityMenu()
                }
                AudioPicker(remote = true)
                SubtitleToggle(remote = true)
            }
        )
    } else if (!fullScreen && expanded && torrentFactory == null) {
        CinemaPortraitPlayer(
            modifier = modifier, title = displayTitle,
            subtitle = listOfNotNull(genre?.trim()?.takeIf { it.isNotBlank() }, episodeSubtitle)
                .joinToString(" • "),
            player = player, playbackRequested = playbackRequested,
            onCatalog = { if (localFile) closeVideo() else onExpandedChange(false) },
            onFullscreen = { controllerVisible = true; fullScreen = true },
            onDownload = if (CinemaTransport.canDownload(localFile, downloadType != OfflineTransfer.UNSUPPORTED))
                ::downloadCurrentMovie else null,
            onDownloads = { showDownloadsLibrary = true },
            video = {
                CinemaPlayerView(player, keepVideoScreenAwake, Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    controls = false) {}
                Retry()
            },
            settings = {
                if (hasQuality) Box {
                    RemoteButton("Качество: " + selectedQuality, { qualityOpen = true })
                    QualityMenu()
                }
                AudioPicker(remote = true)
                SubtitleToggle(remote = true)
            },
            episodes = if (seriesShow != null) ({ SeriesButtons(Modifier.fillMaxWidth()) }) else null
        )
    } else if (!fullScreen) {
        Surface(color = Color(0xFF11131D),
            shape = RoundedCornerShape(17.dp),
            modifier = modifier.fillMaxWidth().padding(horizontal = if (torrentFactory != null) 0.dp else 10.dp)
        ) {
            if (expanded) {
                Column(Modifier.fillMaxSize()) {
                    TextButton(onClick = { onExpandedChange(false) },
                        modifier = Modifier.padding(horizontal = 7.dp)) {
                        Icon(Icons.Filled.ArrowBack, null)
                        Spacer(Modifier.width(6.dp))
                        Text("К каталогу")
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        VideoControls(Modifier.padding(7.dp))
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { onExpandedChange(true) }
                        .padding(vertical = 7.dp, horizontal = 5.dp)) {
                        Text(displayTitle, color = Color.White, maxLines = 1,
                            style = MaterialTheme.typography.titleSmall)
                        Text(episodeSubtitle ?: "Открыть плеер", color = Color(0xFFBCA2FF),
                            maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = {
                        if (playbackRequested) player.pause()
                        else {
                            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                            player.play()
                        }
                    }) {
                        Icon(if (playbackRequested) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playbackRequested) "Пауза видео" else "Продолжить видео", tint = Color.White)
                    }
                    IconButton(onClick = { onExpandedChange(true) }) {
                        Icon(Icons.Filled.Fullscreen, "Открыть плеер", tint = Color.White)
                    }
                    IconButton(onClick = ::closeVideo) {
                        Icon(Icons.Filled.Close, "Закрыть плеер", tint = Color.White)
                    }
                }
            }
        }
    }

    if (!tv && fullScreen) {
        LaunchedEffect(controllerVisible,qualityOpen,audioOpen,seriesOpen,scale,playbackRequested) {
            if (playbackRequested && !seriesOpen) {
                delay(5000L)
                qualityOpen = false
                audioOpen = false
                controllerVisible = false
            }
        }
        Dialog(
            onDismissRequest = ::collapseVideo,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            // Dialog has its own Window: Activity-only immersive flags are insufficient.
            val dialogView = LocalView.current
            val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
            DisposableEffect(dialogWindow) {
                dialogWindow?.let(::hideCinemaSystemBars)
                onDispose {
                    dialogWindow?.let(::showCinemaSystemBars)
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val size = pictureSize
                    val original = if (scale == TvScale.Original) tvOriginal(size.width, size.height,
                        size.pixelWidthHeightRatio, constraints.maxWidth, constraints.maxHeight) else null
                    val frame = if (original == null) Modifier.fillMaxSize()
                        else with(androidx.compose.ui.platform.LocalDensity.current) {
                            Modifier.size(original.first.toDp(), original.second.toDp())
                        }
                    CinemaPlayerView(player, keepVideoScreenAwake, frame, scale = scale) {
                        controllerVisible = it
                    }
                }
                if (controllerVisible || qualityOpen || audioOpen || seriesOpen || episodeSwitching || episodeError != null) {
                    Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.85f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        VideoHeading(Modifier.weight(1f))
                        if (seriesShow != null) SeriesButtons(Modifier.fillMaxWidth(0.52f).widthIn(max = 360.dp))
                        else if (torrentVideo?.series == true) {
                            TorrentEpisodeControls(torrentVideo, Modifier.fillMaxWidth(0.52f).widthIn(max = 360.dp))
                        }
                    }
                    if (episodeError != null && seriesShow != null) {
                        Text(episodeError, color = MaterialTheme.colorScheme.error, maxLines = 2)
                    }
                    Row(
                        modifier = Modifier.align(Alignment.End).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            scale = TvScale.entries[(scale.ordinal + 1) % TvScale.entries.size]
                            tvPrefs.edit().putString("movie_scale", scale.name).apply()
                        }) { Text(scale.label, color = Color.White) }
                        if (hasQuality) Box {
                            IconButton(onClick = { qualityOpen = true }) {
                                Icon(Icons.Filled.Settings, "Выбор качества", tint = Color.White)
                            }
                            QualityMenu()
                        }
                        AudioPicker()
                        SubtitleToggle()
                        PlayerEqualizerButton(tint = Color.White)
                        if (torrentFactory == null && !localFile) {
                            IconButton(onClick = ::downloadCurrentMovie) {
                                Icon(Icons.Filled.Download, "Скачать фильм", tint = Color.White)
                            }
                            DownloadsProgressShortcut(Color.White)
                        } else if (onTorrentDownload != null) {
                            IconButton(onClick = onTorrentDownload) { Icon(Icons.Filled.Download, "Скачать файл раздачи", tint = Color.White) }
                        }
                        IconButton(onClick = ::collapseVideo) {
                            Icon(Icons.Filled.FullscreenExit, "Мини-плеер",
                                tint = Color.White)
                        }
                        IconButton(onClick = ::closeVideo) {
                            Icon(Icons.Filled.Close, "Закрыть видео",
                                tint = Color.White)
                        }
                    }
                    }
                }
            }
        }
    }

    if (showVideoDownloadQuality) {
        AlertDialog(
            onDismissRequest = { showVideoDownloadQuality = false },
            title = { Text("Качество скачивания видео") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (downloadInspecting) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        if (downloadMessage.isNotBlank()) downloadMessage
                        else CinemaDownloadQualityPolicy.notice(downloadType),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (downloadType == OfflineTransfer.ADAPTIVE_HLS &&
                        downloadHlsOptions.isNotEmpty()) {
                        FilterChip(
                            selected = downloadSelectedHls == null,
                            onClick = { downloadSelectedHls = null },
                            label = { Text("Авто") }
                        )
                        downloadHlsOptions.forEach { option ->
                            FilterChip(
                                selected = downloadSelectedHls == option.index,
                                onClick = { downloadSelectedHls = option.index },
                                enabled = !downloadInspecting && !option.externalAudio,
                                label = { Text(DownloadSizeEstimate.choice(
                                    option.label, option.estimatedBytes) +
                                    if (option.externalAudio) " · отдельное аудио — Авто" else "") }
                            )
                        }
                    }
                    if (downloadType == OfflineTransfer.ADAPTIVE_DASH &&
                        downloadDashOptions.isNotEmpty()) {
                        FilterChip(
                            selected = downloadSelectedDash == null,
                            onClick = { downloadSelectedDash = null },
                            label = { Text("Авто") }
                        )
                        downloadDashOptions.forEachIndexed { index, option ->
                            FilterChip(
                                selected = downloadSelectedDash == index,
                                onClick = { downloadSelectedDash = index },
                                enabled = !downloadInspecting,
                                label = { Text(DownloadSizeEstimate.choice(
                                    option.label, option.estimatedBytes)) }
                            )
                        }
                    }
                    if (downloadType == OfflineTransfer.ADAPTIVE_HLS ||
                        downloadType == OfflineTransfer.ADAPTIVE_DASH) {
                        Text("≈ — расчёт по длительности и битрейту. " +
                            "При потоковой загрузке окончательный размер может отличаться.",
                            style = MaterialTheme.typography.labelSmall)
                    }
                    if (downloadType == OfflineTransfer.DIRECT_FILE) {
                        Text("Размер файла по данным сервера: " +
                            DownloadSizeEstimate.format(downloadDirectSize, false),
                            style = MaterialTheme.typography.bodySmall)
                        Text("Прямой MP4/MKV уже закодирован в одном качестве. " +
                            "Выбор 360p/720p/1080p возможен только при наличии " +
                            "вариантов HLS/DASH или отдельных файлов.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !downloadInspecting,
                    onClick = {
                        val hlsIndex = if (downloadType == OfflineTransfer.ADAPTIVE_HLS)
                            CinemaDownloadQualityPolicy.hlsIndex(
                                downloadHlsOptions, downloadSelectedHls
                            ) else null
                        val dashKeys = if (downloadType == OfflineTransfer.ADAPTIVE_DASH)
                            downloadSelectedDash?.let { downloadDashOptions.getOrNull(it)?.streamKeys }
                        else null
                        val outcome = MediaDownloads.enqueue(
                            context, streamUrl, title, DownloadMediaKind.VIDEO,
                            referer = pageUrl, hlsVariantIndex = hlsIndex,
                            dashStreamKeys = dashKeys
                        )
                        MediaDownloads.showResult(context, outcome)
                        if (outcome is DownloadPlanResult.Accepted)
                            showVideoDownloadQuality = false
                    }
                ) { Text("Скачать") }
            },
            dismissButton = {
                TextButton(onClick = { showVideoDownloadQuality = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showDownloadsLibrary || torrentDownloadsOpen) {
        PlaybackDownloadsDialog(torrentVideo, {
            showDownloadsLibrary = false
            dismissTorrentDownloads()
        }) { player.pause() }
    }

    val episodeMemory = remember(seriesShow, sourceKey) { EpisodeScrollMemory() }
    if (seriesOpen && seriesShow != null) {
        CinemaPlayerSeasonsDialog(
            show = seriesShow, current = seriesCurrent, memory = episodeMemory,
            season = seriesSeason,
            episodes = seriesEpisodes,
            loading = seriesLoading,
            expected = seriesExpected,
            guideUrl = seriesGuideUrl,
            auditMessage = seriesAuditMessage,
            watchedKeys = watchedKeys,
            immersive = fullScreen,
            onSeason = onSeasonSelected,
            onEpisode = { episode ->
                seriesOpen = false
                onEpisodeSelected(episode)
            },
            onDismiss = { seriesOpen = false }
        )
    }
}

@Composable
internal fun CinemaPlayerSeasonsDialog(
    show: CinemaTvShow, current: CinemaTitle?, memory: EpisodeScrollMemory,
    season: Int,
    episodes: List<CinemaTitle>,
    loading: Boolean,
    expected: List<CinemaExpectedEpisode>,
    guideUrl: String?,
    auditMessage: String,
    watchedKeys: Set<String>,
    immersive: Boolean,
    onSeason: (Int) -> Unit,
    onEpisode: (CinemaTitle) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val known = remember(episodes) { episodes.mapNotNull { it.episodeNumber }.toSet() }
    val authoritative = expected.isNotEmpty()
    val displayed = remember(episodes, season, expected) {
        val index = expected.ifEmpty { CinemaEpisodeAudit.coverage(null, season, episodes).expected }
        CinemaEpisodeVariantsPolicy.rows(episodes, season, index.map { it.number }.filterNot { it in known })
    }
    val episodeGroups = remember(displayed) { displayed.filter { it.variants.isNotEmpty() } }
    val playing = remember(current) { current?.let(CinemaSeriesSearch::enrich) }
    val activeKey = remember(displayed, playing, season) {
        displayed.firstOrNull { row -> row.variants.any { it.key == playing?.key } }?.key
            ?: playing?.takeIf { it.seasonNumber == season && it.episodeNumber != null }
                ?.let { "episode:$season:" + it.episodeNumber }
    }
    val keys = remember(displayed) { listOf("summary") + displayed.map { it.key } }
    val listState = rememberEpisodeListState(memory, season.toString(), keys, activeKey)
    val activeIndex = activeKey?.let { keys.indexOf(it) } ?: -1
    val playingSeason = playing?.seasonNumber
    Dialog(onDismissRequest = onDismiss) {
        val dialogView = LocalView.current
        val window = (dialogView.parent as? DialogWindowProvider)?.window
        DisposableEffect(window, immersive) {
            if (immersive) window?.let(::hideCinemaSystemBars)
            onDispose {
                if (immersive) window?.let(::showCinemaSystemBars)
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = 565.dp),
            color = Color(0xFF1F2430), shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(show.name, style = MaterialTheme.typography.titleMedium,
                        color = Color.White, modifier = Modifier.weight(1f),
                        maxLines = 2)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, "Закрыть список",
                            tint = Color.White)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { CinemaSeasonStrip(show.seasons, season, onSeason) }
                    if (activeIndex >= 0 || (playingSeason != null && playingSeason != season)) {
                        TextButton(onClick = {
                            if (playingSeason != null && playingSeason != season) {
                                memory.forget(playingSeason.toString())
                                onSeason(playingSeason)
                            } else if (activeIndex >= 0) {
                                scope.launch { listState.animateScrollToItem(activeIndex) }
                            }
                        }) { Text("К текущей", color = LocalMusicFlowPalette.current.accent) }
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).testTag("cinema-episodes"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "summary") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Просмотрено из найденных: " +
                                CinemaEpisodeVariantsPolicy.countWatched(episodeGroups, watchedKeys) +
                                " / " + episodeGroups.count { it.number != null },
                                color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                            Text(
                                if (authoritative) {
                                    "По TVmaze: " + expected.size +
                                        " серий. Найдено: " + expected.count { it.number in known }
                                } else {
                                    "Полное количество не подтверждено. Найдено записей: " +
                                        episodes.size
                                },
                                color = Color.LightGray,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (guideUrl != null) {
                                TextButton(onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW,
                                            Uri.parse(guideUrl)))
                                    }
                                }) { Text("Источник сведений: TVmaze") }
                            }
                            if (auditMessage.isNotBlank()) {
                                Text(auditMessage, color = Color.LightGray,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            if (displayed.isEmpty() && !loading) {
                                Text("Серии этого сезона не найдены.", color = Color.LightGray)
                            }
                        }
                    }
                    items(displayed, key = { it.key }) { episode ->
                        CinemaEpisodeVariantCard(episode, watchedKeys, loading, onEpisode,
                            current = episode.key == activeKey)
                    }
                }
            }
        }
    }
}

@Composable
private fun CinemaPlayerView(
    player: ExoPlayer,
    keepScreenOn: Boolean,
    modifier: Modifier,
    controls: Boolean = true,
    scale: TvScale = TvScale.Fit,
    onControlsVisible: (Boolean) -> Unit
) {
    val callback by rememberUpdatedState(onControlsVisible)
    val gestureWindow = videoGestureWindow()
    AndroidView(
        factory = { ctx ->
            val video = PlayerView(ctx).apply {
                this.player = player
                this.keepScreenOn = keepScreenOn
                useController = controls
                controllerShowTimeoutMs = 5000
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(if (controls) PlayerView.SHOW_BUFFERING_WHEN_PLAYING else PlayerView.SHOW_BUFFERING_NEVER)
                setControllerVisibilityListener(
                    PlayerView.ControllerVisibilityListener { visibility ->
                        callback(visibility == View.VISIBLE)
                    }
                )
            }
            VideoGestureFrame(ctx, gestureWindow).apply { install(video) }
        },
        update = { frame ->
            val view = frame.getChildAt(0) as PlayerView
            view.resizeMode = if (scale == TvScale.Fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                else AspectRatioFrameLayout.RESIZE_MODE_FIT
            view.useController = controls
            view.player = player
            view.keepScreenOn = keepScreenOn
        },
        onRelease = { frame ->
            val view = frame.getChildAt(0) as PlayerView
            view.keepScreenOn = false
            view.player = null
            frame.releaseGestures()
        },
        modifier = modifier.background(Color.Black)
    )
}

/** Owned by the video screen, so replacing a torrent session cannot reset orientation. */
@Composable
internal fun CinemaScreenOrientation(fullScreen: Boolean) {
    val activity = LocalContext.current as? Activity
    if (fullScreen && activity != null) {
        DisposableEffect(activity) {
            hideCinemaSystemBars(activity.window)
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose {
                showCinemaSystemBars(activity.window)
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }
}

/** An immersive video hides OS status and navigation bars, not merely app labels. */
internal fun hideCinemaSystemBars(window: Window) {
    WindowInsetsControllerCompat(window, window.decorView).apply {
        systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

internal fun showCinemaSystemBars(window: Window) {
    WindowInsetsControllerCompat(window, window.decorView).show(
        WindowInsetsCompat.Type.systemBars()
    )
}
