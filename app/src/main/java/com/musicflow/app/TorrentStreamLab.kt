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

/** First-stage test lab, not a public torrent-index search or downloader. */
@Composable
internal fun TorrentStreamLab(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var catalog by remember { mutableStateOf<TorrentCatalog?>(null) }
    var selected by remember { mutableStateOf<TorrentMediaFile?>(null) }
    var input by remember { mutableStateOf<Uri?>(null) }
    var importGeneration by remember { mutableIntStateOf(0) }
    val sessionMutex = remember { Mutex() }
    val networkPrefs = remember(context) { context.getSharedPreferences("torrent-network-v1", 0) }
    var route by remember {
        val saved = networkPrefs.getString("local_socks5_port", null)
        mutableStateOf(if (saved == null) TorrentNetworkRoute.SYSTEM
            else runCatching { TorrentNetworkRoute.localSocks5(saved) }.getOrDefault(TorrentNetworkRoute.SYSTEM))
    }
    var networkDialog by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<TorrentPlaybackSession?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<TorrentMediaKind?>(null) }
    var stats by remember { mutableStateOf<TorrentStreamStats?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selected = null; input = uri; importGeneration++; catalog = null; error = null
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

    LaunchedEffect(catalog, selected, route) {
        val current = catalog ?: return@LaunchedEffect
        val file = selected ?: return@LaunchedEffect
        sessionMutex.withLock {
            var opened: TorrentPlaybackSession? = null
            loading = true
            error = null
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    opened = TorrentPlaybackSession.start(context.cacheDir, current, file, route = route)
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
                error = failure.message ?: "Не удалось открыть торрент"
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
        if (selected != null) selected = null else onDismiss()
    }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.90f)) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TORRENT · тест", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
                val active = session
                if (active != null && selected == active.media) {
                    val factory = remember(active) { active.dataSourceFactory() }
                    val status = stats?.let { "TORRENT · " + active.route.label + " · Пиры: " +
                        it.peers + " · Сиды: " + it.seeds + " · " + it.bytesPerSecond / 1024 +
                        " КБ/с · " + (100L * it.received / it.total.coerceAtLeast(1)).coerceIn(0,100) + "%" +
                        (if (it.nativeError != 0) " · Код: " + it.nativeError else "")
                    } ?: "TORRENT · " + active.route.label + " · Подключение"
                    key(active) {
                        CinemaNativeInlinePlayer(
                            title = active.media.name, sourceKey = active.sourceKey,
                            streamUrl = active.uri.toString(), torrentFactory = factory,
                            torrentStatus = status, modifier = Modifier.weight(1f),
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
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = consent && !loading) {
                            Text("Открыть .torrent")
                        }
                        TextButton(onClick = { networkDialog = true }, enabled = !loading) {
                            Text("Сеть: " + route.label)
                        }
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    val list = catalog
                    if (list != null) {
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
                    }
                }
            }
        }
    }
    if (networkDialog) {
        var useProxy by remember { mutableStateOf(route.usesProxy) }
        var port by remember { mutableStateOf(route.proxyPort?.toString().orEmpty()) }
        var validation by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { networkDialog = false },
            title = { Text("Сеть торрентов") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row {
                        RadioButton(selected = !useProxy, onClick = { useProxy = false })
                        Text("Системная сеть", modifier = Modifier.padding(top = 12.dp))
                    }
                    Row {
                        RadioButton(selected = useProxy, onClick = { useProxy = true })
                        Text("Локальный SOCKS5", modifier = Modifier.padding(top = 12.dp))
                    }
                    if (useProxy) {
                        Text("Запустите SOCKS5 в VPN-клиенте. В VPN исключите MusicFlow из общего туннеля. Порт берётся из настроек VPN, адрес 127.0.0.1.")
                        OutlinedTextField(port, { port = it.take(5); validation = null },
                            singleLine = true, label = { Text("Порт SOCKS5") })
                        Text("Только SOCKS5 без пароля; DHT и uTP отключены. Нужен доступный трекер/пир. Это не встроенный VPN.")
                    }
                    validation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        val next = if (useProxy) TorrentNetworkRoute.localSocks5(port) else TorrentNetworkRoute.SYSTEM
                        route = next
                        networkPrefs.edit().putString("local_socks5_port", next.proxyPort?.toString()).apply()
                        networkDialog = false
                    } catch (failure: IllegalArgumentException) { validation = failure.message }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { networkDialog = false }) { Text("Отмена") } }
        )
    }
}
