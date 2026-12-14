package com.musicflow.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun CinemaSeasonStrip(
    count: Int, season: Int, onSeason: (Int) -> Unit, suffix: (Int) -> String = { "" }
) {
    if (count < 1) return
    val current = (season - 1).coerceIn(0, count - 1)
    val state = rememberLazyListState(current)
    LaunchedEffect(current, count) {
        val layout = state.layoutInfo
        val chip = layout.visibleItemsInfo.firstOrNull { it.index == current }
        if (chip == null || chip.offset < layout.viewportStartOffset ||
            chip.offset + chip.size > layout.viewportEndOffset) {
            state.scrollToItem(current)
        }
    }
    LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(count, key = { it + 1 }) { index ->
            val number = index + 1
            FilterChip(selected = season == number, onClick = { onSeason(number) },
                label = { Text("Сезон $number" + suffix(number)) })
        }
    }
}
