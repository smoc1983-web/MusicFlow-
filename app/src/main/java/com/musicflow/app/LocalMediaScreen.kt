package com.musicflow.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

@Composable
internal fun LocalMediaScreen(kind: LocalMediaKind, modifier: Modifier = Modifier,
    onPlay: (List<LocalMediaEntry>,Int) -> Unit, onDownloads: (() -> Unit)? = null,
    visible: Boolean = true) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val liveSearch = rememberLiveSearch(
        if (kind == LocalMediaKind.AUDIO) SearchSection.LOCAL_MUSIC else SearchSection.LOCAL_VIDEO
    )
    var query by rememberSaveable(kind) { mutableStateOf("") }
    var filter by rememberSaveable(kind) { mutableStateOf(LocalMediaFilter.ALL) }
    var entries by remember(kind) { mutableStateOf<List<LocalMediaEntry>>(emptyList()) }
    var temporary by remember(kind) { mutableStateOf<List<LocalMediaEntry>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching { LocalMediaLibrary.picked(context,uri,kind) }.getOrNull()?.also {
                        LocalMediaLibrary.keepGrant(context,uri)
                    }
                }
            }
            temporary = LocalMediaPolicy.merge(temporary + result)
            message = if (result.isEmpty() && uris.isNotEmpty()) "Нет подходящих файлов" else null
            refresh++
        }
    }
    LaunchedEffect(kind,refresh) {
        busy = true
        try { entries = withContext(Dispatchers.IO) { LocalMediaLibrary.load(context,kind) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "Не удалось обновить медиатеку" }
        finally { busy = false }
    }
    val all = remember(entries,temporary) { LocalMediaPolicy.merge(entries+temporary) }
    val shown = remember(all,kind,filter,query) { LocalMediaPolicy.visible(all,kind,filter,query) }
    val groups = remember(shown, filter) { shown.groupBy { LocalMediaPolicy.group(it,filter) } }
    val granted = LocalMediaLibrary.hasPermission(context,kind)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Keep filters, picked files and the scroll anchor while watching a local film.
    if (!visible) return
    LazyColumn(modifier.fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 8.dp)) {
        item {
            Text(if (kind == LocalMediaKind.AUDIO) "Моя музыка" else "Мои фильмы",
                style = MaterialTheme.typography.titleLarge)
            Text("Файлы телефона и готовые загрузки · без интернета", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!granted) TextButton(onClick = { permission.launch(LocalMediaLibrary.permissions(kind)) }) {
                    Text("Доступ к медиатеке")
                }
                TextButton(onClick = { picker.launch(arrayOf(if (kind == LocalMediaKind.AUDIO) "audio/*" else "video/*",
                    "application/octet-stream")) }) { Text("Выбрать файлы") }
                TextButton(onClick = { refresh++ }) { Text("Обновить") }
                if (onDownloads != null) TextButton(onClick = onDownloads) { Text("Загрузки HLS/DASH") }
            }
            LiveSearchField(liveSearch, query, { query = it },
                label={ Text("Поиск по файлам") })
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val filters = if (kind == LocalMediaKind.AUDIO) LocalMediaFilter.entries else
                    listOf(LocalMediaFilter.ALL,LocalMediaFilter.FOLDERS,LocalMediaFilter.DOWNLOADS)
                filters.forEach { f -> FilterChip(selected = filter == f,onClick = { filter=f },label = { Text(f.label) }) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            if (!busy && shown.isEmpty()) Text("Файлы не найдены. Разрешите доступ или выберите файлы вручную.")
        }
        groups.forEach { (group,rows) ->
            if (group.isNotBlank()) item(key="group:$group") {
                val label = if (filter == LocalMediaFilter.ALBUMS)
                    LocalMediaPolicy.albumLabel(rows.first()) else group
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
            items(rows,key={it.key}) { entry ->
                ListItem(headlineContent={ Text(entry.name) },
                    supportingContent={ Text(listOf(entry.artist,entry.album,entry.folder,
                        if (entry.downloaded) "Скачано" else "").filter { it.isNotBlank() }.distinct().joinToString(" · ")) },
                    leadingContent={
                        if (context.isMusicFlowTv && kind == LocalMediaKind.AUDIO)
                            TvCover("local:" + entry.uri,entry.artist,entry.name,entry.artwork)
                        else Icon(Icons.Filled.PlayArrow,contentDescription=null)
                    },
                    modifier=Modifier.tvHighlight().clickable {
                        liveSearch.finish()
                        val queue = if (group.isBlank()) shown else rows
                        onPlay(queue,queue.indexOf(entry))
                    })
            }
        }
    }
}
