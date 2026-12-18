package com.musicflow.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun rememberSearchHistory(section: SearchSection): SearchHistoryStore {
    val context = LocalContext.current
    return remember(context, section) { SearchHistoryStore(context, section) }
}

@Composable
internal fun SearchHistoryButton(
    section: SearchSection, beforeOpen: () -> Unit = {}, onSearch: (String) -> Unit
) {
    val tv = LocalContext.current.isMusicFlowTv
    val focus = LocalFocusManager.current
    val store = rememberSearchHistory(section)
    var open by remember(section) { mutableStateOf(false) }
    IconButton(onClick = {
        if (!tv) focus.clearFocus()
        beforeOpen()
        open = true
    }) {
        Icon(Icons.Filled.History, "История поиска", tint = LocalMusicFlowPalette.current.accent)
    }
    if (open) SearchHistoryDialog(section, store, onClose = { open = false }, onSearch = onSearch)
}

@Composable
private fun SearchHistoryDialog(
    section: SearchSection, store: SearchHistoryStore, onClose: () -> Unit, onSearch: (String) -> Unit
) {
    var rows by remember(store) { mutableStateOf(store.read()) }
    var clearing by remember { mutableStateOf(false) }
    val palette = LocalMusicFlowPalette.current
    AlertDialog(
        onDismissRequest = { if (clearing) clearing = false else onClose() },
        title = {
            Column {
                Text(if (clearing) "Очистить историю?" else "История поиска")
                Text(section.label, color = palette.accent, style = MaterialTheme.typography.labelLarge)
            }
        },
        text = {
            when {
                clearing -> Text("Все запросы этого раздела будут удалены с устройства.")
                rows.isEmpty() -> Text("Здесь появятся ваши последние запросы.")
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(rows, key = { it }) { query ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.weight(1f).heightIn(min = 48.dp)
                                    .clickable { onClose(); onSearch(query) }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.History, null, Modifier.size(19.dp), tint = palette.muted)
                                Spacer(Modifier.width(10.dp))
                                Text(query, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                            }
                            IconButton(onClick = { store.remove(query); rows = store.read() }) {
                                Icon(Icons.Filled.Close, "Удалить запрос $query", tint = palette.muted)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (clearing) TextButton(onClick = {
                store.clear()
                rows = emptyList()
                clearing = false
            }) { Text("Удалить все") }
            else TextButton(onClick = onClose) { Text("Закрыть") }
        },
        dismissButton = {
            if (clearing) TextButton(onClick = { clearing = false }) { Text("Отмена") }
            else if (rows.isNotEmpty()) TextButton(onClick = { clearing = true }) { Text("Очистить") }
        }
    )
}

/** A live filter applies each keystroke. Keep only the last edit when the user finishes. */
internal class LiveSearch(val section: SearchSection, private val history: SearchHistoryStore) {
    private var pending: String? = null
    fun edit(query: String) { pending = query }
    fun finish() {
        pending?.let(history::record)
        pending = null
    }
}

@Composable
internal fun rememberLiveSearch(section: SearchSection): LiveSearch {
    val history = rememberSearchHistory(section)
    val search = remember(history) { LiveSearch(section, history) }
    DisposableEffect(search) { onDispose { search.finish() } }
    return search
}

@Composable
internal fun LiveSearchField(
    search: LiveSearch, value: String, onChange: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(), limit: Int = Int.MAX_VALUE,
    onRepeat: () -> Unit = {},
    label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null, shape: Shape = OutlinedTextFieldDefaults.shape
) {
    val focus = LocalFocusManager.current
    val tv = LocalContext.current.isMusicFlowTv
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun applyQuery(text: String) {
        val query = text.take(limit)
        search.edit(query)
        onChange(query)
    }
    CatalogField(
        value = value, onValueChange = ::applyQuery,
        modifier = modifier.onFocusChanged { if (!it.isFocused) search.finish() },
        singleLine = true, label = label, placeholder = placeholder, leadingIcon = leadingIcon, shape = shape,
        trailingIcon = {
            SearchHistoryButton(search.section, beforeOpen = search::finish) {
                if (it == value) onRepeat()
                applyQuery(it)
                search.finish()
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search.finish(); if (tv) keyboard?.hide() else focus.clearFocus() })
    )
}
