package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** As in Cinema, the search and filters occupy a normal item, not a pinned header. */
@Composable
internal fun TorrentCatalogList(
    state: LazyListState,
    modifier: Modifier = Modifier,
    header: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(
        state = state,
        modifier = modifier.fillMaxWidth().testTag("torrent-catalog-list"),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item(key = "torrent-catalog-header") {
            Column(Modifier.fillMaxWidth(), content = header)
        }
        content()
    }
}
