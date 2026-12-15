package com.musicflow.app

import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.os.Build
import androidx.compose.ui.Alignment
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import java.io.ByteArrayOutputStream

/** Media-only home and explicitly selected torrent file playback. */
@Composable
internal fun TorrentStreamLab(onDismiss: () -> Unit, modifier: Modifier = Modifier, embedded: Boolean = false,
    selection: MutableState<TorrentMediaFile?> = remember { mutableStateOf(null) }) {
    val context = LocalContext.current
    var catalog by remember { mutableStateOf<TorrentCatalog?>(null) }
    var selected by selection
    var input by remember { mutableStateOf<Uri?>(null) }
    var importGeneration by remember { mutableIntStateOf(0) }
    val sessionMutex = remember { Mutex() }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(TorrentPreferences.hasConsent(context)) }
    var siteSearchOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var downloadRequestedFromHome by remember { mutableStateOf(false) }
    var downloadSelection by remember { mutableStateOf<List<TorrentMediaFile>?>(null) }
    var downloadCatalog by remember { mutableStateOf<TorrentCatalog?>(null) }
    val audioQueue by TorrentAudioPlayback.queue.collectAsState()
    var showAudioPlayer by remember { mutableStateOf(TorrentAudioPlayback.queue.value != null) }
    val route by TorrentTunnel.status.collectAsState()
    val download by TorrentDownloads.status.collectAsState()
    val canDownload = consent && Build.VERSION.SDK_INT >= 29 && download?.running != true
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<TorrentMediaKind?>(null) }
    var home by remember { mutableStateOf<List<TorrentHomeEntry>>(emptyList()) }
    var homeLoading by remember { mutableStateOf(false) }
    var loadedQuery by remember { mutableStateOf<String?>(null) }
    var remoteFailed by remember { mutableStateOf(false) }
    var retryStage by remember { mutableStateOf<String?>(null) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var remote by remember { mutableStateOf<TorrentHomeEntry?>(null) }
    var remoteGeneration by remember { mutableIntStateOf(0) }
    var homeQuery by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var homeKind by remember { mutableStateOf<TorrentMediaKind?>(null) }
    // Same state lifetime as Cinema: keep scroll outside player visibility.
    val homeScroll = key(submittedQuery, homeKind, refresh) { rememberLazyListState() }
    val fileScroll = key(catalog?.key, query.trim(), kind) { rememberLazyListState() }
    LaunchedEffect(consent, refresh, submittedQuery, route) {
        if (!consent || route !in setOf("off", "connected")) return@LaunchedEffect
        homeLoading = true
        homeError = null
        val requested = submittedQuery
        if (loadedQuery != requested) home = emptyList()
        try {
            home = withContext(Dispatchers.IO) { if (requested.isBlank()) TorrentHomeCatalog.load() else TorrentHomeCatalog.search(requested) }
            loadedQuery = requested
        }
        catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) { homeError = failure.message ?: "Каталог недоступен" }
        finally { homeLoading = false }
    }
    LaunchedEffect(remote, remoteGeneration) {
        val item = remote ?: return@LaunchedEffect
        loading = true
        error = null
        remoteFailed = false
        retryStage = null
        try {
            catalog = withContext(Dispatchers.IO) {
                TorrentHomeCatalog.open(item) { stage ->
                    // This callback runs on IO; switch to Compose's main dispatcher through a state-safe snapshot.
                    androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot { retryStage = stage }
                }
            }
            query = ""; kind = null
            if (downloadRequestedFromHome) {
                downloadCatalog = catalog
                downloadSelection = catalog?.files
                downloadRequestedFromHome = false
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            remoteFailed = true
            error = failure.message ?: "Не удалось открыть раздачу"
        }
        finally { loading = false; retryStage = null }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selected = null; remote = null; input = uri; importGeneration++; catalog = null; error = null; query = ""; kind = null; downloadRequestedFromHome = false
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
        if (file.kind == TorrentMediaKind.AUDIO) {
            try {
                TorrentAudioPlayback.start(context, current, file)
                showAudioPlayer = true
                selected = null
            } catch (failure: Exception) {
                error = failure.message ?: "Не удалось запустить фоновый плеер"
                selected = null
            }
            return@LaunchedEffect
        }
        TorrentAudioPlayback.stop(context)
        showAudioPlayer = false
        error = null
    }

    val siteHistory = rememberSearchHistory(SearchSection.TORRENTS)
    fun submitSiteSearch() {
        val term = homeQuery.trim()
        if (!consent || term.length < 3) return
        siteHistory.record(term)
        selected = null; catalog = null; remote = null; input = null
        query = ""; kind = null; error = null; remoteFailed = false; downloadRequestedFromHome = false
        submittedQuery = term; refresh++; siteSearchOpen = false; showAudioPlayer = false
    }

    @Composable
    fun SiteSearchField(label: String) {
        OutlinedTextField(homeQuery, { homeQuery = it.take(100) },
            singleLine = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                SearchHistoryButton(SearchSection.TORRENTS) {
                    homeQuery = it
                    submitSiteSearch()
                }
            },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { submitSiteSearch() })
        )
    }

    fun requestDownload(current: TorrentCatalog, files: List<TorrentMediaFile>) {
        if (!canDownload || files.isEmpty()) return
        downloadCatalog = current
        downloadSelection = files
    }

    fun back() {
        if (showAudioPlayer && audioQueue != null) showAudioPlayer = false
        else if (selected != null) selected = null
        else if (catalog != null) { catalog = null; remote = null; input = null }
        else onDismiss()
    }
    BackHandler(enabled = embedded) { back() }
    @Composable fun Content() {
        Surface(modifier = Modifier.fillMaxSize(), color = seasonalColor(MaterialTheme.colorScheme.background, androidx.compose.ui.graphics.Color.Transparent)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 4.dp,
                vertical = if (selected?.kind == TorrentMediaKind.VIDEO) 0.dp else 6.dp)) {
                val current = catalog
                val video = selected?.takeIf { it.kind == TorrentMediaKind.VIDEO }
                if (video != null && current != null && consent && routeReason(route) == null) {
                    TorrentVideoHost(current, video, sessionMutex,
                        onSelect = { selected = it }, onCatalog = { selected = null },
                        onDownload = if (canDownload) ({ requestDownload(current, listOf(video)) }) else null,
                        modifier = Modifier.weight(1f))
                    return@Column
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Торренты", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = { siteSearchOpen = true }, enabled = consent) {
                        Icon(Icons.Filled.Search, "Поиск по сайту")
                    }
                    IconButton(onClick = { settingsOpen = true }) { Icon(Icons.Filled.Settings, "Настройки торрентов") }
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Закрыть торренты") }
                }
                routeReason(route)?.let { reason ->
                    TextButton(onClick = { settingsOpen = true }) { Text("Торренты остановлены. $reason") }
                }
                val playingAudio = audioQueue
                if (showAudioPlayer && playingAudio != null && consent) {
                    TorrentDownloadProgress()
                    TorrentBackgroundAudioPlayer(playingAudio,
                        onList = { catalog = playingAudio.catalog; query = ""; kind = null; showAudioPlayer = false },
                        onStop = { TorrentAudioPlayback.stop(context); showAudioPlayer = false },
                        onDownload = if (canDownload) ({ file -> requestDownload(playingAudio.catalog, listOf(file)) }) else null,
                        modifier = Modifier.weight(1f))
                } else {
                    val list = catalog
                    @Composable
                    fun CommonHeader() {
                        TorrentDownloadProgress()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            if (catalog != null) TextButton(onClick = {
                                catalog = null; remote = null; input = null; error = null; query = ""; kind = null
                            }) { Text("← К результатам") }
                            TextButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = consent && !loading) {
                                Text("Открыть .torrent")
                            }
                        }
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        retryStage?.let { Text("Повторное подключение: " + it, style = MaterialTheme.typography.labelMedium) }
                        if (!remoteFailed || remote == null) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                    if (list != null) {
                        TorrentCatalogList(
                            modifier = Modifier.weight(1f),
                            state = fileScroll,
                            header = {
                                CommonHeader()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TorrentCover(list.coverEntry, modifier = Modifier.size(78.dp),
                                        audio = list.files.firstOrNull()?.kind == TorrentMediaKind.AUDIO)
                                    Spacer(Modifier.width(10.dp))
                                    Text(list.name, style = MaterialTheme.typography.titleMedium, maxLines = 3)
                                }
                                if (list.files.size > 1) TextButton(enabled = canDownload, onClick = {
                                    requestDownload(list, list.files)
                                }) { Text("Скачать все медиафайлы") }
                                OutlinedTextField(query, { query = it.take(100) }, singleLine = true,
                                    label = { Text("Фильтр файлов этой раздачи") }, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilterChip(kind == null, { kind = null }, label = { Text("Все") })
                                    FilterChip(kind == TorrentMediaKind.VIDEO, { kind = TorrentMediaKind.VIDEO }, label = { Text("Видео") })
                                    FilterChip(kind == TorrentMediaKind.AUDIO, { kind = TorrentMediaKind.AUDIO }, label = { Text("Музыка") })
                                }
                            }
                        ) {
                            items(TorrentStreamPolicy.filter(list.files,query,kind), key = { it.index }) { file ->
                                ListItem(headlineContent = { Text(file.name) },
                                    supportingContent = { Text(file.badge + " · " + file.size / (1024*1024) + " МБ") },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(enabled = consent && !loading, onClick = { selected = file }) { Text("Открыть") }
                                            IconButton(enabled = canDownload, onClick = { requestDownload(list, listOf(file)) }) {
                                                Icon(Icons.Filled.Download, "Скачать файл")
                                            }
                                        }
                                    })
                                HorizontalDivider()
                            }
                        }
                    } else {
                        val visible = home.filter { homeKind == null || it.kind == homeKind }
                        TorrentCatalogList(
                            modifier = Modifier.weight(1f),
                            state = homeScroll,
                            header = {
                                CommonHeader()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(if (submittedQuery.isBlank()) "Топ раздач · Rutor" else "Результаты · Rutor", style = MaterialTheme.typography.titleMedium)
                                    TextButton(enabled = !homeLoading, onClick = { refresh++ }) { Text("Обновить") }
                                }
                                SiteSearchField("Поиск по сайту Rutor")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(enabled = consent && !homeLoading && homeQuery.trim().length >= 3, onClick = ::submitSiteSearch) { Text("Найти") }
                                    TextButton(enabled = !homeLoading && submittedQuery.isNotBlank(), onClick = {
                                        homeQuery = ""; submittedQuery = ""; remote = null; remoteFailed = false; error = null; refresh++
                                    }) { Text("Главная") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilterChip(homeKind == null, { homeKind = null }, label = { Text("Все") })
                                    FilterChip(homeKind == TorrentMediaKind.VIDEO, { homeKind = TorrentMediaKind.VIDEO }, label = { Text("Видео") })
                                    FilterChip(homeKind == TorrentMediaKind.AUDIO, { homeKind = TorrentMediaKind.AUDIO }, label = { Text("Музыка") })
                                }
                                if (homeLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                                homeError?.let {
                                    Text(if (home.isNotEmpty()) "Не удалось обновить. Показан предыдущий список." else it,
                                        color = MaterialTheme.colorScheme.error)
                                    TextButton(enabled = !homeLoading, onClick = { refresh++ }) { Text("Повторить обновление") }
                                }
                                if (!homeLoading && homeError == null && visible.isEmpty()) Text("Ничего не найдено")
                            }
                        ) {
                            items(visible, key = { it.url }) { entry ->
                                ListItem(
                                    leadingContent = { TorrentCover(entry, modifier = Modifier.width(72.dp)
                                        .height(if (entry.kind == TorrentMediaKind.AUDIO) 72.dp else 100.dp)) },
                                    colors = ListItemDefaults.colors(containerColor = seasonalColor(MaterialTheme.colorScheme.surface, androidx.compose.ui.graphics.Color.Transparent)),
                                    modifier = Modifier.padding(vertical = 2.dp).seasonalGlass(12.dp),
                                    headlineContent = { Text(entry.title, style = MaterialTheme.typography.bodyMedium) },
                                    supportingContent = {
                                        Column {
                                            Text("TORRENT · " +
                                                (if (entry.kind == TorrentMediaKind.VIDEO) "Видео" else "Музыка") +
                                                " · " + entry.size + " · Сиды/личи сайта: " + entry.swarm)
                                            if (remoteFailed && remote == entry) {
                                                Text(error ?: "Не удалось открыть раздачу", color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.labelMedium)
                                            }
                                            if (loading && remote == entry) {
                                                Text(if (retryStage == null) "Загрузка метаданных…" else "Повторное подключение…",
                                                    style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    },
                                    trailingContent = {
                                        Column {
                                            if (remoteFailed && remote == entry) {
                                                TextButton(enabled = consent && !loading &&
                                                    (!downloadRequestedFromHome || canDownload), onClick = { remoteGeneration++ }) {
                                                    Text("Повторить")
                                                }
                                            }
                                            TextButton(enabled = consent && !loading, onClick = {
                                                downloadRequestedFromHome = false
                                                input = null; catalog = null; selected = null; remote = entry; remoteGeneration++
                                            }) { Text("Файлы") }
                                            TextButton(enabled = canDownload && !loading, onClick = {
                                                downloadRequestedFromHome = true
                                                input = null; catalog = null; selected = null; remote = entry; remoteGeneration++
                                            }) { Text("Скачать") }
                                        }
                                    })
                                HorizontalDivider()
                            }
                        }
                    }
                }
                if (!showAudioPlayer && playingAudio != null && consent) {
                    TorrentAudioMiniPlayer(playingAudio, onExpand = { showAudioPlayer = true },
                        onStop = { TorrentAudioPlayback.stop(context) })
                }
            }
        }
    }
    if (embedded) Box(modifier) { Content() }
    else Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) { Content() }

    if (!consent) AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Разрешение на использование BitTorrent") },
        text = { Text("Используйте только раздачи, на получение и распространение которых у вас есть разрешение. BitTorrent может отдавать блоки другим пирам и раскрывать ваш IP. Подтверждение сохраняется на этом устройстве.") },
        confirmButton = { TextButton(onClick = {
            TorrentPreferences.setConsent(context, true); consent = true
        }) { Text("У меня есть разрешение") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
    if (siteSearchOpen) AlertDialog(
        onDismissRequest = { siteSearchOpen = false },
        title = { Text("Поиск по сайту Rutor") },
        text = { SiteSearchField("Название") },
        confirmButton = { TextButton(enabled = homeQuery.trim().length >= 3, onClick = ::submitSiteSearch) { Text("Найти") } },
        dismissButton = { TextButton(onClick = { siteSearchOpen = false }) { Text("Отмена") } }
    )
    if (settingsOpen) AlertDialog(
        onDismissRequest = { settingsOpen = false },
        title = { Text("Настройки торрентов") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TorrentTunnelSettings()
                var skip by remember { mutableStateOf(TorrentPreferences.skipVpnWarning(context)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(skip, { skip = it; TorrentPreferences.setSkipVpnWarning(context, it) })
                    Text("Не предупреждать о VPN")
                }
                TextButton(onClick = {
                    TorrentPreferences.setConsent(context, false)
                    consent = false; selected = null; settingsOpen = false
                    TorrentDownloads.cancel()
                    TorrentAudioPlayback.stop(context)
                    showAudioPlayer = false
                }) { Text("Сбросить подтверждение разрешения") }
            }
        },
        confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("Готово") } }
    )
    val chosen = downloadSelection
    val chosenCatalog = downloadCatalog
    if (chosen != null && chosenCatalog != null) AlertDialog(
        onDismissRequest = { downloadSelection = null; downloadCatalog = null },
        title = { Text("Скачать медиафайлы") },
        text = { Text("Файлов: " + chosen.size + " • " + chosen.sumOf { it.size } / 1048576 + " МБ. Сохранение: Загрузки/Музыка или Загрузки/Кино. Для альбомов и сериалов сохраняется структура папок. Только при наличии разрешения.") },
        confirmButton = { TextButton(enabled = canDownload, onClick = {
            TorrentDownloads.start(context.applicationContext, chosenCatalog, chosen)
            downloadSelection = null; downloadCatalog = null
        }) { Text("Скачать") } },
        dismissButton = { TextButton(onClick = { downloadSelection = null; downloadCatalog = null }) { Text("Отмена") } }
    )
}
