package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

internal val musicFlowPrimarySections = listOf(0 to "Музыка", 6 to "Радио",
    7 to "Кино", 3 to "ТВ", 9 to "Торренты")

@Composable
internal fun MusicFlowPrimaryNavigation(tab: Int, onSelect: (Int) -> Unit) {
    val active = if (tab in listOf(1, 2, 5)) 0 else tab
    val palette = LocalMusicFlowPalette.current
    Box(Modifier.fillMaxWidth().height(64.dp)) {
    if (palette.isFestive) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(Color(0xFF483020), Color(0xFF160F0D)))))
    NavigationBar(modifier = Modifier.fillMaxWidth().height(64.dp).testTag("primary-navigation"),
        containerColor = if (palette.isFestive) Color.Transparent else MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets(0, 0, 0, 0)) {
        musicFlowPrimarySections.forEach { (id, name) ->
            NavigationBarItem(selected = active == id, onClick = { onSelect(id) },
                icon = { Icon(when (id) {
                    0 -> Icons.Filled.MusicNote
                    6 -> Icons.Filled.Radio
                    7 -> Icons.Filled.Movie
                    3 -> Icons.Filled.Tv
                    else -> Icons.Filled.Download
                }, contentDescription = null, modifier = Modifier.size(21.dp)) },
                label = { Text(name, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                colors = if (palette.isFestive) NavigationBarItemDefaults.colors(
                    selectedIconColor = Color(0xFFFFDAA2),
                    selectedTextColor = palette.accent,
                    indicatorColor = Color(0xFF824919),
                    unselectedIconColor = palette.foreground,
                    unselectedTextColor = palette.foreground
                ) else NavigationBarItemDefaults.colors(),
                alwaysShowLabel = true)
        }
    }
    if (palette.isFestive) ChristmasGarland(Modifier.align(Alignment.TopCenter))
    }
}
