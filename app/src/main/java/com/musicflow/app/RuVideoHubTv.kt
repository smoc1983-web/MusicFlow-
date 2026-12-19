package com.musicflow.app

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import coil.compose.rememberAsyncImagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

private const val PLAYLIST_URL =
    "https://raw.githubusercontent.com/ByteBudda/RuVideoHub/main/playlist_iptv.m3u8"
private const val PLAYLIST_FALLBACK =
    "https://cdn.jsdelivr.net/gh/ByteBudda/RuVideoHub@main/playlist_iptv.m3u8"
private const val PROJECT_URL = "https://github.com/ByteBudda/RuVideoHub/"
private val TV_PANEL = Color(0xFF211A2C)
private val TV_ACCENT = Color(0xFFAC80FF)

internal data class TvChannel(
    val id: String,
    val title: String,
    val group: String,
    val logo: String?,
    val streamUrl: String,
    val epgId: String? = null
) {
    val isMusic: Boolean
        get() = title.contains("муз", ignoreCase = true) ||
            title.contains("радио", ignoreCase = true) ||
            title.contains("music", ignoreCase = true) ||
            title.contains("хит", ignoreCase = true)
    val isExpired: Boolean get() = tvLinkExpired(streamUrl)
}

internal suspend fun retrieveChannels(replacing: TvChannel? = null): List<TvChannel> = withContext(Dispatchers.IO) {
    val failures = mutableListOf<String>()
    for (url in listOf(PLAYLIST_URL, PLAYLIST_FALLBACK)) {
        try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = if (replacing == null) 12_000 else 3_000
                readTimeout = if (replacing == null) 15_000 else 4_000
                if (replacing != null) {
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                }
                instanceFollowRedirects = true
                setRequestProperty("Accept", "text/plain, application/vnd.apple.mpegurl")
                setRequestProperty("User-Agent", "MusicFlowAndroid/0.5.0")
            }
            val raw = try {
                if (connection.responseCode !in 200..299) {
                    error("HTTP " + connection.responseCode)
                }
                // Do not permit excessive response sizes from remote playlists.
                connection.inputStream.bufferedReader().use { it.readText().take(800_000) }
            } finally {
                connection.disconnect()
            }
            val channels = parseRuVideoHubPlaylist(raw)
            if (replacing != null) {
                val matching = channels.filter {
                    it.id == replacing.id && it.streamUrl != replacing.streamUrl && !it.isExpired &&
                        tvSameChannel(replacing.title,replacing.epgId,it.title,it.epgId)
                }
                if (matching.isNotEmpty()) return@withContext matching
            } else if (channels.isNotEmpty()) return@withContext channels
            failures.add("Плейлист не содержит доступных HTTPS-потоков")
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) {
            failures.add(e.message ?: "Ошибка соединения")
        }
    }
    if (replacing != null) return@withContext emptyList()
    error("Не удалось получить IPTV-плейлист. " + failures.take(2).joinToString(" / "))
}

private fun parseRuVideoHubPlaylist(text: String): List<TvChannel> {
    val result = mutableListOf<TvChannel>()
    var pendingInfo: String? = null
    var groupFallback = "Другие"
    var pendingGroup = "Другие"
    for (original in text.lineSequence()) {
        val line = original.trim()
        when {
            line.startsWith("#EXTINF:", ignoreCase = true) -> {
                pendingInfo = line
                pendingGroup = m3uAttribute(line, "group-title") ?: groupFallback
            }
            line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                pendingGroup = line.substringAfter(':').trim().ifBlank { pendingGroup }
            }
            line.startsWith("#") -> {
                // Comments and headings are ignored.
            }
            line.isBlank() -> Unit
            pendingInfo != null -> {
                val info = pendingInfo ?: continue
                pendingInfo = null
                if (!line.startsWith("https://", ignoreCase = true)) continue
                val uri = Uri.parse(line)
                // This integration accepts only the stream origin listed by RuVideoHub.
                if (!uri.host.equals("bl.rutube.ru", ignoreCase = true)) continue
                val title = (m3uAttribute(info, "tvg-name")
                    ?: info.substringAfter(",", "").trim()).ifBlank { "Без названия" }
                val sourceId = m3uAttribute(info, "rutube-id")
                    ?: "channel-" + result.size.toString()
                val logo = m3uAttribute(info, "tvg-logo")
                    ?.takeIf { it.startsWith("https://") }
                result.add(TvChannel(sourceId, title, pendingGroup, logo, line,
                    m3uAttribute(info, "tvg-id")))
            }
        }
    }
    return result.distinctBy { it.id }
}

private fun m3uAttribute(line: String, key: String): String? {
    val match = Regex(Regex.escape(key) + "=\"([^\"]*)\"")
        .find(line) ?: return null
    return match.groupValues[1].takeIf { it.isNotBlank() }
}

@Composable
internal fun RuVideoHubTvScreen(
    player: MediaController?,
    modifier: Modifier = Modifier
) {
    val palette = LocalMusicFlowPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var channels by remember { mutableStateOf<List<TvChannel>>(emptyList()) }
    var programmes by remember { mutableStateOf<List<TvProgramme>>(emptyList()) }
    var tvMode by remember { mutableStateOf(TvHubLibrary.mode(context)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val liveSearch = rememberLiveSearch(SearchSection.TV)
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("Все") }
    var selected by remember { mutableStateOf<TvChannel?>(null) }
    var streamRefreshing by remember { mutableStateOf(false) }
    var streamRefreshError by remember { mutableStateOf<String?>(null) }
    val userSources = remember(context) {
        IptvStorage.initialize(context)
        mutableStateListOf<IptvSource>().also { it.addAll(loadIptvSources(context)) }
    }
    var activeSourceId by remember(context) { mutableStateOf(selectedIptvSource(context, userSources)) }
    val loadSequence = remember { AtomicInteger(0) }
    var showAddSource by remember { mutableStateOf(false) }
    var showDeleteSource by remember { mutableStateOf(false) }
    var addName by remember { mutableStateOf("") }
    var addUrl by remember { mutableStateOf("") }
    var addKind by remember { mutableStateOf(IptvSourceKind.PLAYLIST) }
    var sourceInputError by remember { mutableStateOf<String?>(null) }
    var checkingPlaylist by remember { mutableStateOf(false) }

    LaunchedEffect(activeSourceId) { saveSelectedIptvSource(context, activeSourceId) }


    fun refresh(sourceId: String = activeSourceId) {
        val request = loadSequence.incrementAndGet()
        scope.launch {
            loading = true
            error = null
            val type = if (sourceId == "ruvideohub") "RuVideoHub" else "custom"
            AppDiagnostics.info("IPTV", "loading " + type)
            try {
                val items = if (sourceId == "ruvideohub") retrieveChannels()
                    else {
                        val custom = userSources.firstOrNull { it.id == sourceId }
                            ?: throw IllegalStateException("Этот источник больше не существует")
                        fetchIptvSource(custom)
                    }
                if (request == loadSequence.get()) {
                    channels = items
                    programmes = emptyList()
                    group = "Все"
                    AppDiagnostics.info("IPTV", "loaded " + type + "; channels=" + items.size)
                    val plugin = userSources.firstOrNull {
                        it.id == sourceId && it.kind == IptvSourceKind.PLUGIN
                    }
                    if (plugin != null) {
                        scope.launch {
                            try {
                                val manifest = TvPluginManager.load(plugin.address)
                                val epg = manifest.epgUrl?.let { TvPluginManager.loadEpg(it) }
                                    .orEmpty()
                                if (request == loadSequence.get()) {
                                    programmes = epg
                                    AppDiagnostics.info("TV", "plugin XMLTV: " + epg.size +
                                        " programmes")
                                }
                            } catch (failure: Exception) {
                                AppDiagnostics.failure("TV", "plugin EPG", failure)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (request == loadSequence.get()) {
                    channels = emptyList()
                    programmes = emptyList()
                    error = e.message ?: "Не удалось загрузить каналы"
                    AppDiagnostics.failure("IPTV", "source " + type, e)
                }
            } finally {
                if (request == loadSequence.get()) loading = false
            }
        }
    }
    val importFile = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { importLocalIptvPlaylist(context, uri) }
                    .onSuccess { src ->
                        if (userSources.size >= 40) {
                            deleteLocalIptvSource(context, src)
                            sourceInputError = "Максимум 40 источников."
                            if (!showAddSource) error = sourceInputError
                        } else {
                            userSources.add(src)
                            saveIptvSources(context, userSources.toList())
                            activeSourceId = src.id
                            showAddSource = false
                            sourceInputError = null
                            refresh(src.id)
                        }
                    }.onFailure { e ->
                        sourceInputError = e.message ?: "Не удалось прочитать IPTV-файл"
                        if (!showAddSource) error = sourceInputError
                    }
            }
        }
    }


    LaunchedEffect(Unit) { refresh() }

    val groups = listOf("Все", "Музыка") + channels
        .map { it.group }
        .filter { it != "Все" && it != "Музыка" }
        .distinct()
    val filtered = channels.filter { channel ->
        (group == "Все" || (group == "Музыка" && channel.isMusic) ||
            channel.group == group) &&
            (query.isBlank() ||
                channel.title.contains(query.trim(), ignoreCase = true) ||
                channel.group.contains(query.trim(), ignoreCase = true))
    }

    val tvStopAudio = LocalTvStopAudio.current
    fun playChannel(channel: TvChannel) {
        if (context.isMusicFlowTv) {
            selected = channel
            return
        }
        val controller = player
        if (controller == null) {
            error = "Плеер пока подключается. Попробуйте ещё раз."
            AppDiagnostics.warning("IPTV", "play requested before connection")
            return
        }
        streamRefreshError = null
        AppDiagnostics.info("IPTV", "channel selected; source=" +
            (if (activeSourceId == "ruvideohub") "RuVideoHub" else "custom"))
        selected = channel
        TvPlaybackHandoff.set(channels, channel, activeSourceId)
        val path = Uri.parse(channel.streamUrl).path.orEmpty().lowercase()
        val mediaBuilder = MediaItem.Builder()
            .setMediaId("ruvideo:" + channel.id)
            .setUri(channel.streamUrl)
        when {
            path.endsWith(".m3u8") -> mediaBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            path.endsWith(".mpd") -> mediaBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            path.endsWith(".ism") -> mediaBuilder.setMimeType(MimeTypes.APPLICATION_SS)
        }
        val media = mediaBuilder.setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(channel.title)
                    .setArtist("RuVideoHub · IPTV")
                    .setArtworkUri(channel.logo?.let(Uri::parse))
                    .build()
            ).build()
        controller.setMediaItem(media)
        controller.prepare()
        controller.play()
        // The inline TV player stays visible. Tap it or rotate for fullscreen.
    }

    fun refreshPlayingChannel() {
        val channel = selected ?: return
        scope.launch {
            streamRefreshing = true
            streamRefreshError = null
            try {
                val reloaded = if (activeSourceId == "ruvideohub") retrieveChannels()
                    else {
                        val custom = userSources.firstOrNull { it.id == activeSourceId }
                            ?: throw IllegalStateException("Источник удалён")
                        fetchIptvSource(custom)
                    }
                channels = reloaded
                AppDiagnostics.info("IPTV", "stream refresh; channels=" + reloaded.size)
                val replacement = reloaded.firstOrNull { it.id == channel.id }
                if (replacement == null) {
                    streamRefreshError = "Канал исчез из обновлённого плейлиста."
                } else {
                    playChannel(replacement)
                }
            } catch (e: Exception) {
                streamRefreshError = "Не удалось обновить эфир: " + (e.message ?: "ошибка сети")
                AppDiagnostics.failure("IPTV", "stream refresh", e)
            } finally {
                streamRefreshing = false
            }
        }
    }

    if (context.isMusicFlowTv) selected?.let { channel ->
        key(channel.id, channel.streamUrl) {
            val live = remember {
                val builtIn = activeSourceId == "ruvideohub"
                TvLiveSession(channel, channels, change = { selected = it }, close = { selected = null }, builtIn = builtIn) {
                    if (builtIn) {
                        val fresh = refreshTvChannel(channel)
                        if (fresh != null) channels = channels.map { if (it.id == channel.id) fresh else it }
                        listOfNotNull(fresh)
                    }
                    else userSources.firstOrNull { it.id == activeSourceId }?.let { fetchIptvSource(it) }.orEmpty()
                }
            }
            CinemaNativeInlinePlayer(title = channel.title, sourceKey = "tv:" + channel.id,
                streamUrl = channel.streamUrl, tvLive = live, onClose = live.close)
        }
    }

    Column(modifier = modifier) {
        TvHubModeTabs(mode = tvMode, onSelect = { next ->
            tvMode = next
            TvHubLibrary.saveMode(context, next)
        })
        Spacer(Modifier.height(6.dp))
        if (tvMode != TvHubMode.CLASSIC) {
            TvModernHub(
                mode = tvMode,
                channels = channels,
                selected = selected,
                programmes = programmes,
                sourceId = activeSourceId,
                sourceName = if (activeSourceId == "ruvideohub") "RuVideoHub"
                    else userSources.firstOrNull { it.id == activeSourceId }?.name
                        ?: "Мой IPTV",
                sources = userSources.toList(),
                loading = loading,
                error = error,
                onPlay = { playChannel(it) },
                onSource = { id ->
                    selected = null
                    channels = emptyList()
                    programmes = emptyList()
                    activeSourceId = id
                    refresh(id)
                },
                onAddPlaylist = {
                    sourceInputError = null
                    addName = ""
                    addUrl = ""
                    addKind = IptvSourceKind.PLAYLIST
                    showAddSource = true
                },
                onImportFile = { importFile.launch(arrayOf("*/*")) },
                onRemoveSource = { showDeleteSource = true },
                onRefresh = { refresh() },
                onExternal = { channel ->
                    if (context.isMusicFlowTv) tvStopAudio() else player?.pause()
                    openTvExternal(context, channel)?.let { error = it }
                },
                modifier = Modifier.weight(1f)
            )
        } else {
            Column(Modifier.weight(1f)) {
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Источники IPTV", style = MaterialTheme.typography.titleMedium,
                 modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = {
                sourceInputError = null
                addName = ""
                addUrl = ""
                addKind = IptvSourceKind.PLAYLIST
                showAddSource = true
            }) { Text("Ссылка M3U") }
            TextButton(onClick = {
                sourceInputError = null
                importFile.launch(arrayOf("*/*"))
            }) { Text("Файл M3U") }
            if (activeSourceId != "ruvideohub") {
                TextButton(onClick = { showDeleteSource = true }) { Text("Удалить") }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = activeSourceId == "ruvideohub",
                onClick = {
                    activeSourceId = "ruvideohub"
                    refresh("ruvideohub")
                },
                label = { Text("RuVideoHub") }
            )
            userSources.forEach { item ->
                FilterChip(
                    selected = activeSourceId == item.id,
                    onClick = {
                        activeSourceId = item.id
                        refresh(item.id)
                    },
                    label = { Text(item.name, maxLines = 1) }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Прямой эфир", style = MaterialTheme.typography.titleLarge,
                     fontWeight = FontWeight.SemiBold)
                Text(
                    (if (activeSourceId == "ruvideohub") "RuVideoHub"
                     else userSources.firstOrNull { it.id == activeSourceId }?.name ?: "Мой IPTV") +
                        " · " + channels.size + " каналов",
                     color = palette.muted, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { refresh() }, enabled = !loading) { Text("Обновить") }
        }
        Spacer(Modifier.height(8.dp))
        LiveSearchField(liveSearch, query, { query = it },
            label = { Text("Найти телеканал или радио") })
        Spacer(Modifier.height(7.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            groups.forEach { candidate ->
                FilterChip(
                    selected = group == candidate,
                    onClick = { group = candidate },
                    label = { Text(candidate) }
                )
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let {
            Text(it, color = Color(0xFFFFB3A8), style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "В списке: " + filtered.size + ". Некоторые ссылки могут устареть или быть недоступны в вашей сети.",
            color = palette.muted,
            style = MaterialTheme.typography.labelSmall
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { it.id }) { channel ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .musicFlowGlass(palette, 12.dp)
                        .tvHighlight().clickable { liveSearch.finish(); playChannel(channel) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (context.isMusicFlowTv) TvLogo(channel,54.dp)
                    else Image(
                        painter = rememberAsyncImagePainter(channel.logo),
                        contentDescription = channel.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(54.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFF312A3B))
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(channel.title, maxLines = 1,
                             overflow = TextOverflow.Ellipsis,
                             fontWeight = FontWeight.SemiBold)
                        Text(channel.group, color = palette.muted,
                             style = MaterialTheme.typography.bodySmall)
                        if (channel.isExpired) {
                            Text("Ссылка в плейлисте устарела",
                                 color = Color(0xFFFFB3A8),
                                 style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text("▶", color = palette.accent, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = {
                        if (context.isMusicFlowTv) tvStopAudio() else player?.pause()
                        openTvExternal(context, channel)?.let { error = it }
                    }) { Text("Внешний") }
                }
            }
            if (filtered.isEmpty() && !loading && error == null) {
                item {
                    Text("Каналы не найдены", color = palette.muted,
                         modifier = Modifier.padding(12.dp))
                }
            }
        }
        TextButton(
            onClick = {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_URL))
                )
            },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("Источник: ByteBudda / RuVideoHub")
        }
    }
        }
    }

    if (showAddSource) {
        AlertDialog(
            onDismissRequest = { if (!checkingPlaylist) showAddSource = false },
            title = { Text("Добавить IPTV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Добавьте URL или выберите M3U/M3U8 на телефоне:",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !checkingPlaylist, onClick = { importFile.launch(arrayOf("*/*")) }) {
                        Text("Выбрать файл M3U / M3U8")
                    }
                    Text("Тип ссылки:", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = addKind == IptvSourceKind.PLAYLIST,
                            enabled = !checkingPlaylist,
                            onClick = { addKind = IptvSourceKind.PLAYLIST },
                            label = { Text("M3U-плейлист") }
                        )
                        FilterChip(
                            selected = addKind == IptvSourceKind.CHANNEL,
                            enabled = !checkingPlaylist,
                            onClick = { addKind = IptvSourceKind.CHANNEL },
                            label = { Text("Один канал") }
                        )
                    }
                    CatalogField(
                        enabled = !checkingPlaylist,
                        value = addName,
                        onValueChange = { addName = it },
                        label = { Text("Название") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    CatalogField(
                        enabled = !checkingPlaylist,
                        value = addUrl,
                        onValueChange = { addUrl = it },
                        label = { Text(when (addKind) {
                            IptvSourceKind.CHANNEL -> "Ссылка на поток M3U8 / MP4 / TS"
                            else -> "Прямая ссылка на M3U"
                        }) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Добавляйте только плейлисты, к которым у вас есть доступ. HTTPS предпочтительнее HTTP.",
                        color = palette.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    sourceInputError?.let {
                        Text(it, color = Color(0xFFFFB3A8),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !checkingPlaylist, onClick = {
                    if (userSources.size >= 40) {
                        sourceInputError = "Максимум 40 источников."
                    } else {
                        val attempt = runCatching { newIptvSource(addName, addUrl, addKind) }
                        attempt.onSuccess { item ->
                            sourceInputError = null
                            checkingPlaylist = true
                            scope.launch {
                                try {
                                    val imported = fetchIptvSource(item)
                                    loadSequence.incrementAndGet()
                                    userSources.add(item)
                                    saveIptvSources(context, userSources.toList())
                                    activeSourceId = item.id
                                    selected = null
                                    programmes = emptyList()
                                    channels = imported
                                    group = "Все"
                                    error = null
                                    loading = false
                                    showAddSource = false
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    sourceInputError = if (failure is IllegalArgumentException ||
                                        failure is IllegalStateException)
                                        failure.message ?: "Не удалось открыть список"
                                    else "Не удалось загрузить M3U. Проверьте ссылку и подключение."
                                } finally {
                                    checkingPlaylist = false
                                }
                            }
                        }.onFailure { sourceInputError = it.message ?: "Неверная ссылка" }
                    }
                }) { Text(if (checkingPlaylist) "Проверяем…" else "Добавить") }
            },
            dismissButton = {
                TextButton(enabled = !checkingPlaylist, onClick = { showAddSource = false }) {
                    Text("Отмена")
                }
            }
        )
    }
    if (showDeleteSource) {
        val current = userSources.firstOrNull { it.id == activeSourceId }
        AlertDialog(
            onDismissRequest = { showDeleteSource = false },
            title = { Text("Удалить источник?") },
            text = { Text(current?.name ?: "Выбранный источник") },
            confirmButton = {
                TextButton(onClick = {
                    current?.let { deleteLocalIptvSource(context, it) }
                    userSources.removeAll { it.id == activeSourceId }
                    saveIptvSources(context, userSources.toList())
                    showDeleteSource = false
                    activeSourceId = "ruvideohub"
                    refresh("ruvideohub")
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { showDeleteSource = false }) { Text("Отмена") } }
        )
    }

}
