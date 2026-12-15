package com.musicflow.app

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.first

/** Resolve once per visit. Never pull the list back while the viewer browses incoming results. */
@Composable
internal fun rememberEpisodeListState(
    memory: EpisodeScrollMemory, section: String, keys: List<String>, playing: String?
): LazyListState = key(memory, section) {
    val target = remember(keys, playing) { memory.resolve(section, keys, playing) }
    val list = remember { LazyListState(target?.index ?: 0, target?.offset ?: 0) }
    var positioned by remember { mutableStateOf(target != null) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.first { it }
        positioned = true
    }
    LaunchedEffect(target) {
        if (!positioned && target != null && !list.isScrollInProgress) {
            positioned = true
            list.scrollToItem(target.index, target.offset)
        }
    }
    DisposableEffect(list) {
        onDispose {
            val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
            if (positioned && first?.key is String) {
                memory.save(section, first.key as String, list.firstVisibleItemScrollOffset)
            }
        }
    }
    list
}
