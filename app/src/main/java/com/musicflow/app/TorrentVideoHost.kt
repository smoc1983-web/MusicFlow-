package com.musicflow.app

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class TorrentVideoUi(
    val title: String,
    val videos: List<TorrentMediaFile>,
    val index: Int,
    val stats: TorrentStreamStats?,
    val saved: Boolean,
    val onSelect: (TorrentMediaFile) -> Unit,
    val onRetry: () -> Unit,
    val onCatalog: () -> Unit,
    val show: (TorrentSheet) -> Unit,
    val onDownload: (() -> Unit)?
) {
    val file get() = videos[index]
    val series get() = videos.size > 1
    val episode get() = TorrentVideoPolicy.episode(file.name, index, videos.size)
}

// Check the same MediaStore directory used by the downloader. A buffer in the
// engine cache, a partial row or a namesake from another season is not a save.
internal fun savedTorrentVideo(context: Context, catalog: TorrentCatalog, file: TorrentMediaFile): Boolean {
    if (Build.VERSION.SDK_INT < 29) return false
    return runCatching {
        val folder = TorrentDownloadPolicy.relativeDirectory(catalog.name, catalog.multiFile, file)
        context.contentResolver.query(
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaStore.MediaColumns._ID),
            "relative_path = ? AND _display_name = ? AND _size = ? AND is_pending = 0",
            arrayOf(folder, file.name, file.size.toString()), null
        )?.use { it.moveToFirst() } == true
    }.getOrDefault(false)
}

/** The file, not the visible sheet, owns the session. Serialize teardown and opening. */
@Composable
internal fun TorrentVideoHost(
    catalog: TorrentCatalog,
    selected: TorrentMediaFile,
    mutex: Mutex,
    onSelect: (TorrentMediaFile) -> Unit,
    onCatalog: () -> Unit,
    onDownload: (() -> Unit)?,
    modifier: Modifier = Modifier,
    open: ((TorrentMediaFile) -> TorrentMediaSession)? = null
) {
    val context = LocalContext.current
    val videos = remember(catalog) { catalog.files.filter { it.kind == TorrentMediaKind.VIDEO } }
    val index = remember(videos, selected) { videos.indexOf(selected) }
    val title = remember(catalog, selected) {
        TorrentVideoPolicy.title(catalog.coverEntry?.title, catalog.name, selected.name, videos.size > 1)
    }
    val browser = remember(catalog, selected) { TorrentFileBrowserState(selected) }
    var attempt by remember(catalog, selected) { mutableIntStateOf(0) }
    val download by TorrentDownloads.status.collectAsState()
    val saved by produceState<Boolean?>(null, catalog, selected, download?.running) {
        value = null
        value = withContext(Dispatchers.IO) { savedTorrentVideo(context, catalog, selected) }
    }
    val fullscreen = remember(catalog) { mutableStateOf(false) }
    CinemaScreenOrientation(fullscreen.value)
    BackHandler { if (fullscreen.value) fullscreen.value = false else onCatalog() }
    key(catalog, selected, attempt) {
        var session by remember { mutableStateOf<TorrentMediaSession?>(null) }
        var stats by remember { mutableStateOf<TorrentStreamStats?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            mutex.withLock {
                var opened: TorrentMediaSession? = null
                try {
                    withContext(NonCancellable + Dispatchers.IO) {
                        opened = open?.invoke(selected)
                            ?: GoTorrentPlaybackSession.start(context.cacheDir, catalog, selected)
                    }
                    ensureActive()
                    val current = checkNotNull(opened)
                    session = current
                    while (isActive) {
                        stats = withContext(Dispatchers.IO) { current.stats() }
                        delay(1000)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    failed = true
                } finally {
                    session = null
                    withContext(NonCancellable + Dispatchers.IO) { opened?.close() }
                }
            }
        }
        var sheet by remember { mutableStateOf<TorrentSheet?>(null) }
        val model = TorrentVideoUi(title, videos, index, stats, saved == true, onSelect,
            onRetry = { attempt++ }, onCatalog = onCatalog, show = { sheet = it },
            onDownload = onDownload?.takeIf { saved == false && download?.running != true })
        val active = session
        if (active == null) {
            if (context.isMusicFlowTv) {
                androidx.compose.ui.window.Dialog(onDismissRequest = onCatalog,
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(Color.Black),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        if (failed) TvControl("Повторить") { attempt++ }
                        else CircularProgressIndicator()
                        TvControl("К каталогу", onClick = onCatalog)
                    }
                }
            } else if (fullscreen.value && !failed) {
                Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LaunchedEffect(failed) { if (failed) fullscreen.value = false }
                TorrentPortraitPlayer(model, modifier, failed = failed)
            }
            if (sheet == TorrentSheet.DOWNLOADS) PlaybackDownloadsDialog(model, { sheet = null }) {}
        } else {
            CinemaNativeInlinePlayer(
                title = title, sourceKey = active.sourceKey, streamUrl = active.uri.toString(),
                episodeSubtitle = model.episode,
                torrentFactory = remember(active) { active.dataSourceFactory() },
                torrentVideo = model, onTorrentDownload = model.onDownload,
                torrentFullscreen = fullscreen,
                torrentDownloadsOpen = sheet == TorrentSheet.DOWNLOADS,
                dismissTorrentDownloads = { sheet = null },
                modifier = modifier, onExpandedChange = { if (!it) onCatalog() }, onClose = onCatalog
            )
        }
        sheet?.takeUnless { it == TorrentSheet.DOWNLOADS }?.let {
            TorrentDetails(it, model, browser) { sheet = null }
        }
    }
}
