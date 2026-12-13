package com.musicflow.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The expanded player owns the viewport, while a compact player shares it
 * with the weighted, scrollable catalogue. The player stays at one call site
 * so minimizing it does not dispose its playback session. */
@Composable
internal fun CinemaPlayerCatalogLayout(
    modifier: Modifier = Modifier,
    playerExpanded: Boolean,
    player: @Composable ColumnScope.() -> Unit,
    catalog: @Composable ColumnScope.() -> Unit
) {
    val state = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Column(modifier.fillMaxSize()) {
        player()
        if (!playerExpanded) state.SaveableStateProvider("catalog") { catalog() }
    }
}
