package com.musicflow.app

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal enum class TorrentSheet { FILES, INFO, DOWNLOADS }

@Composable
internal fun TorrentDownloadProgress() {
    val status by TorrentDownloads.status.collectAsState()
    status?.let {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Text(it.message, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (it.running) {
                LinearProgressIndicator(progress = { it.fraction }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = TorrentDownloads::cancel) { Text("Отменить загрузку") }
            }
        }
    }
}

@Composable
internal fun PlaybackDownloadsDialog(torrent: TorrentVideoUi?, dismiss: () -> Unit, beforePlayback: () -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.88f),
            color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                    if (torrent != null) Text("Загрузки торрентов", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = dismiss) { Icon(Icons.Filled.Close, "Вернуться к фильму") }
                }
                if (torrent != null) {
                    val status by TorrentDownloads.status.collectAsState()
                    if (status == null && !torrent.saved) {
                        Text("Нет активных загрузок", Modifier.padding(horizontal = 12.dp))
                    } else if (status?.running == true || !torrent.saved) {
                        TorrentDownloadProgress()
                    }
                    if (torrent.saved) {
                        val palette = LocalMusicFlowPalette.current
                        Column(Modifier.fillMaxWidth().padding(12.dp)
                            .background(palette.accent.copy(alpha = 0.1f), RoundedCornerShape(14.dp)).padding(12.dp)) {
                            Text("Файл сохранён", color = palette.accent, style = MaterialTheme.typography.titleMedium)
                            Text(torrent.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("Загрузки/Кино/" + torrent.file.path, style = MaterialTheme.typography.bodySmall,
                                maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
                VideoDownloadsScreen(modifier = Modifier.fillMaxWidth().weight(1f), belowTorrent = torrent != null,
                    onBeforePlayback = beforePlayback)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TorrentDetails(sheet: TorrentSheet, model: TorrentVideoUi, dismiss: () -> Unit) {
    val palette = LocalMusicFlowPalette.current
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(true),
        containerColor = palette.surface.copy(alpha = 1f), contentColor = palette.foreground) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sheet == TorrentSheet.INFO) StreamDetails(model) else FileBrowser(model, dismiss)
        }
    }
}

@Composable
private fun StreamDetails(model: TorrentVideoUi) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("О потоке", style = MaterialTheme.typography.titleLarge)
        Text(model.title, style = MaterialTheme.typography.titleMedium)
        Text(model.file.path, color = LocalMusicFlowPalette.current.muted)
        HorizontalDivider()
        val stats = model.stats
        if (stats == null) Text("Статистика пока недоступна") else {
            Text("Скорость  ·  ${size(stats.bytesPerSecond.toLong())}/с")
            Text("Подключено пиров  ·  ${stats.peers}")
            Text("Сиды  ·  ${stats.seeds}")
            Text("Получено  ·  ${size(stats.received)} из ${size(stats.total)}")
            Text("Движок  ·  ${stats.engine}")
        }
    }
}

@Composable
private fun FileBrowser(model: TorrentVideoUi, dismiss: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalMusicFlowPalette.current
    val paths = remember(model.videos) { model.videos.map { it.path } }
    val root = paths.first().substringBefore('/')
    var folder by remember { mutableStateOf(TorrentVideoPolicy.parent(model.file.path)) }
    Text("Серии и файлы", style = MaterialTheme.typography.titleLarge)
    if (folder != root && folder.isNotEmpty()) TextButton(
        onClick = { folder = TorrentVideoPolicy.parent(folder) }) {
        Icon(Icons.Filled.ArrowUpward, "На уровень выше")
        Text(folder.removePrefix("$root/"))
    }
    key(folder) {
        val folders = remember { TorrentVideoPolicy.folders(paths, folder) }
        val files = remember { model.videos.filter { TorrentVideoPolicy.parent(it.path) == folder } }
        val first = files.indexOf(model.file).let { if (it < 0) 0 else folders.size + it }
        LazyColumn(state = rememberLazyListState(first), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(folders) { path ->
                RemoteButton(path.substringAfterLast('/'), { folder = path }, Modifier.fillMaxWidth(), Icons.Filled.FolderOpen)
            }
            items(files, key = { it.index }) { file ->
                val current = file == model.file
                val tint = if (current) palette.accent else palette.foreground
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .background(tint.copy(alpha = if (current) 0.13f else 0.03f), RoundedCornerShape(12.dp))
                    .semantics { selected = current }.clickable {
                        dismiss()
                        if (!current) model.onSelect(file)
                    }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (current) Icon(Icons.Filled.Check, "Текущий файл", tint = tint)
                    Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(file.name, color = tint)
                        if (file.size > 0) Text(Formatter.formatShortFileSize(context, file.size),
                            color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
