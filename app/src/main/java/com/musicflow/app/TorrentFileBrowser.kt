package com.musicflow.app

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal class TorrentFileBrowserState(val current: TorrentMediaFile) {
    val playingFolder = TorrentVideoPolicy.parent(current.path)
    var folder by mutableStateOf(playingFolder)
    val positions = EpisodeScrollMemory()
}

@Composable
internal fun FileBrowser(model: TorrentVideoUi, browser: TorrentFileBrowserState, dismiss: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalMusicFlowPalette.current
    val scope = rememberCoroutineScope()
    val paths = remember(model.videos) { model.videos.map { it.path } }
    val root = paths.first().substringBefore('/')
    val folder = browser.folder
    val folders = remember(paths, folder) { TorrentVideoPolicy.folders(paths, folder) }
    val files = remember(model.videos, folder) {
        model.videos.filter { TorrentVideoPolicy.parent(it.path) == folder }
    }
    val keys = remember(folders, files) { folders + files.map { it.path } }
    val state = rememberEpisodeListState(browser.positions, folder, keys, model.file.path)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Серии и файлы", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = {
            if (folder == browser.playingFolder) {
                val index = keys.indexOf(model.file.path)
                if (index >= 0) scope.launch { state.animateScrollToItem(index) }
            } else {
                browser.positions.forget(browser.playingFolder)
                browser.folder = browser.playingFolder
            }
        }) { Text("К текущей", color = palette.accent) }
    }
    if (folder != root && folder.isNotEmpty()) TextButton(
        onClick = { browser.folder = TorrentVideoPolicy.parent(folder) }) {
        Icon(Icons.Filled.ArrowUpward, "На уровень выше")
        Text(folder.removePrefix("$root/"), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().testTag("torrent-episodes"),
        verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
        items(folders, key = { it }) { path ->
            RemoteButton(path.substringAfterLast('/'), { browser.folder = path },
                Modifier.fillMaxWidth(), Icons.Filled.FolderOpen)
        }
        items(files, key = { it.path }) { file ->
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
