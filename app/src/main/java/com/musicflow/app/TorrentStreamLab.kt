package com.musicflow.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream

/** Media-only home and explicitly selected torrent file playback. */
@Composable
internal fun TorrentStreamLab(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var catalog by remember { mutableStateOf<TorrentCatalog?>(null) }
    var selected by remember { mutableStateOf<TorrentMediaFile?>(null) }
    var input by remember { mutableStateOf<Uri?>(null) }
    var importGeneration by remember { mutableIntStateOf(0) }
    val sessionMutex = remember { Mutex() }
    var session by remember { mutableStateOf<TorrentMediaSession?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<TorrentMediaKind?>(null) }
    var stats by remember { mutableStateOf<TorrentStreamStats?>(null) }
    var home by remember { mutableStateOf<List<TorrentHomeEntry>>(emptyList()) }
    var homeLoading by remember { mutableStateOf(false) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var remote by remember { mutableStateOf<TorrentHomeEntry?>(null) }
    var remoteGeneration by remember { mutableIntStateOf(0) }
    var homeQuery by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var homeKind by remember { mutableStateOf<TorrentMediaKind?>(null) }
    LaunchedEffect(refresh, submittedQuery) {
        homeLoading = true
        homeError = null
        home = emptyList()
        val requested = submittedQuery
        try { home = withContext(Dispatchers.IO) { if (requested.isBlank()) TorrentHomeCatalog.load() else TorrentHomeCatalog.search(requested) } }
        catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) { homeError = failure.message ?: "Каталог недоступен" }
        finally { homeLoading = false }
    }
    LaunchedEffect(remote, remoteGeneration) {
        val item = remote ?: return@LaunchedEffect
        loading = true
        error = null
        try {
            catalog = withContext(Dispatchers.IO) { TorrentHomeCatalog.open(item) }
            query = ""; kind = null
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) { error = "Метаданные: " + (failure.message ?: "Не удалось открыть раздачу") }
        finally { loading = false }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selected = null; remote = null; input = uri; importGeneration++; catalog = null; error = null; query = ""; kind = null
        }
    }

    LaunchedEffect(input, importGeneration) {
        val uri = input ?: return@LaunchedEffect
        loading = true
        try {
            catalog = withContext(Dispatchers.IO) {
                val bytes = context.contentResolver.openInputStream(uri)?.use { source ->
                    val result = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        require(result.size() + count <= TorrentStreamPolicy.MAX_METADATA_BYTES) { ".torrent слишком большой" }
                        result.write(buffer,0,count)
                    }
                    result.toByteArray()
                } ?: error("Не удалось открыть файл")
                TorrentCatalog.parse(bytes)
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Throwable) { error = failure.message ?: "Не удалось прочитать .torrent" }
        finally { loading = false }
    }

    LaunchedEffect(catalog, selected) {
        val current = catalog ?: return@LaunchedEffect
        val file = selected ?: return@LaunchedEffect
        sessionMutex.withLock {
            var opened: TorrentMediaSession? = null
            loading = true
            error = null
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    opened = GoTorrentPlaybackSession.start(context.cacheDir, current, file)
                }
                ensureActive()
                session = opened
                loading = false
                while (isActive) {
                    stats = withContext(Dispatchers.IO) { opened!!.stats() }
                    delay(1000)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Throwable) {
                error = "P2P: " + (failure.message ?: "Не удалось открыть торрент")
                selected = null
            } finally {
                session = null
                stats = null
                loading = true
                try { withContext(NonCancellable + Dispatchers.IO) { opened?.close() } }
                finally { loading = false }
            }
        }
    }

    Dialog(onDismissRequest = {
        if (selected != null) selected = null else if (catalog != null) { catalog = null; remote = null; input = null } else onDismiss()
    }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.90f)) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TORRENT", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
                val active = session
                if (active != null && selected == active.media) {
                    val factory = remember(active) { active.dataSourceFactory() }
                    val status = stats?.let { "TORRENT · " + it.engine + " · Подключено: " + it.peers +
                        (if (it.discovered >= 0) " / найдено: " + it.discovered else "") + " · Сиды: " +
                        it.seeds + " · " + it.bytesPerSecond / 1024 + " КБ/с · " +
                        (100L * it.received / it.total.coerceAtLeast(1)).coerceIn(0,100) + "%" + " · " + it.received / 1048576 + " МБ" +
                        (if (it.nativeError != 0) " · Код: " + it.nativeError else "")
                    } ?: "TORRENT · Anacrolix · Подключение"
                    val playlist = catalog?.files.orEmpty().filter { it.kind == active.media.kind }
                    val currentIndex = playlist.indexOf(active.media)
                    val previous = playlist.getOrNull(currentIndex - 1).takeIf { currentIndex >= 0 }
                    val next = playlist.getOrNull(currentIndex + 1).takeIf { currentIndex >= 0 }
                    val navigation = if (playlist.size > 1 && currentIndex >= 0) TorrentPlayerNavigation(
                        index = currentIndex, count = playlist.size,
                        onPrevious = previous?.let { item -> { selected = item } },
                        onNext = next?.let { item -> { selected = item } },
                        onList = { selected = null },
                        onEnded = next?.takeIf { active.media.kind == TorrentMediaKind.AUDIO }?.let { item -> { selected = item } }
                    ) else null
                    key(active) {
                        CinemaNativeInlinePlayer(
                            title = active.media.name, sourceKey = active.sourceKey,
                            streamUrl = active.uri.toString(), torrentFactory = factory,
                            torrentStatus = status, torrentNavigation = navigation, modifier = Modifier.weight(1f),
                            onExpandedChange = { if (!it) selected = null },
                            onClose = { selected = null }
                        )
                    }
                } else {
                    Text("Только раздачи, на получение и распространение которых у вас есть разрешение. BitTorrent может отдавать блоки другим пирам и раскрывать ваш IP.")
                    Row {
                        Checkbox(checked = consent, onCheckedChange = { consent = it })
                        Text("У меня есть разрешение", modifier = Modifier.padding(top = 12.dp))
                    }
                    Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = consent && !loading) {
                        Text("Открыть файл .torrent")
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    val list = catalog
                    if (list != null) {
                        TextButton(onClick = { catalog = null; remote = null; input = null; error = null; query = ""; kind = null }) { Text("← Главная TORRENT") }
                        Text(list.name, style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(query, { query = it.take(100) }, singleLine = true,
                            label = { Text("Поиск файлов раздачи") }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(kind == null, { kind = null }, label = { Text("Все") })
                            FilterChip(kind == TorrentMediaKind.VIDEO, { kind = TorrentMediaKind.VIDEO }, label = { Text("Видео") })
                            FilterChip(kind == TorrentMediaKind.AUDIO, { kind = TorrentMediaKind.AUDIO }, label = { Text("Музыка") })
                        }
                        LazyColumn(Modifier.weight(1f)) {
                            items(TorrentStreamPolicy.filter(list.files,query,kind), key = { it.index }) { file ->
                                ListItem(headlineContent = { Text(file.name) },
                                    supportingContent = { Text(file.badge + " · " + file.size / (1024*1024) + " МБ") },
                                    trailingContent = {
                                        TextButton(enabled = consent && !loading, onClick = { selected = file }) { Text("Слушать / смотреть") }
                                    })
                                HorizontalDivider()
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (submittedQuery.isBlank()) "Новые раздачи · Rutor" else "Результаты · Rutor", style = MaterialTheme.typography.titleMedium)
                            TextButton(enabled = !homeLoading, onClick = { refresh++ }) { Text("Обновить") }
                        }
                        OutlinedTextField(homeQuery, { homeQuery = it.take(100) },
                            singleLine = true, label = { Text("Поиск по сайту Rutor") },
                            modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !homeLoading && homeQuery.trim().length >= 3, onClick = {
                                submittedQuery = homeQuery.trim(); refresh++
                            }) { Text("Найти") }
                            TextButton(enabled = !homeLoading && submittedQuery.isNotBlank(), onClick = {
                                homeQuery = ""; submittedQuery = ""; refresh++
                            }) { Text("Главная") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(homeKind == null, { homeKind = null }, label = { Text("Все") })
                            FilterChip(homeKind == TorrentMediaKind.VIDEO, { homeKind = TorrentMediaKind.VIDEO }, label = { Text("Видео") })
                            FilterChip(homeKind == TorrentMediaKind.AUDIO, { homeKind = TorrentMediaKind.AUDIO }, label = { Text("Музыка") })
                        }
                        if (homeLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        homeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        val visible = home.filter { homeKind == null || it.kind == homeKind }
                        if (!homeLoading && homeError == null && visible.isEmpty()) Text("Ничего не найдено")
                        LazyColumn(Modifier.weight(1f)) {
                            items(visible, key = { it.url }) { entry ->
                                ListItem(headlineContent = { Text(entry.title) },
                                    supportingContent = { Text("TORRENT · " +
                                        (if (entry.kind == TorrentMediaKind.VIDEO) "Видео" else "Музыка") +
                                        " · " + entry.size + " · Сиды/личи сайта: " + entry.swarm) },
                                    trailingContent = {
                                        TextButton(enabled = consent && !loading, onClick = {
                                            input = null; catalog = null; selected = null; remote = entry; remoteGeneration++
                                        }) { Text("Файлы") }
                                    })
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
