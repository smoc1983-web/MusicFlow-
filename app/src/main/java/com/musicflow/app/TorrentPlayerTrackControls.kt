package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

internal data class TorrentPlayerNavigation(
    val index: Int, val count: Int,
    val onPrevious: (() -> Unit)?,
    val onNext: (() -> Unit)?,
    val onList: () -> Unit,
    val onEnded: (() -> Unit)?
)

@Composable
internal fun TorrentPlayerTrackControls(navigation: TorrentPlayerNavigation, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { navigation.onPrevious?.invoke() }, enabled = navigation.onPrevious != null) {
            Icon(Icons.Filled.SkipPrevious, "Предыдущий файл", tint = if (navigation.onPrevious == null) Color.Gray else Color.White)
        }
        TextButton(onClick = navigation.onList) {
            Icon(Icons.Filled.List, "Список файлов", tint = Color.White)
            Text(" " + (navigation.index + 1) + "/" + navigation.count, color = Color.White)
        }
        IconButton(onClick = { navigation.onNext?.invoke() }, enabled = navigation.onNext != null) {
            Icon(Icons.Filled.SkipNext, "Следующий файл", tint = if (navigation.onNext == null) Color.Gray else Color.White)
        }
    }
}
