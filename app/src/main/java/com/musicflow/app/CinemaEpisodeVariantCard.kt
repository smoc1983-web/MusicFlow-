package com.musicflow.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext

/** One row per episode number; every distinct upload remains individually playable. */
@Composable
internal fun CinemaEpisodeVariantCard(
    episode: CinemaEpisodeVariants,
    watchedKeys: Set<String>,
    loading: Boolean,
    onPlay: (CinemaTitle) -> Unit,
    current: Boolean = false
) {
    val context = LocalContext.current
    var expanded by rememberSaveable(episode.key) { mutableStateOf(false) }
    val variants = episode.variants
    val label = episode.number?.let { "Серия $it" } ?: "Номер серии не определён"
    val accent = LocalMusicFlowPalette.current.accent
    Surface(modifier = Modifier.fillMaxWidth().semantics { selected = current },
        border = if (current) BorderStroke(1.dp, accent) else null, color = Color(0xFF30374A),
        shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(10.dp)) {
            if (current) Text("Текущая серия", color = accent, style = MaterialTheme.typography.labelMedium)
            if (variants.isEmpty()) {
                Text(label + " · " + if (loading) "идёт поиск"
                    else "не найдена в подключённых источниках", color = Color.LightGray)
            } else {
                Row(Modifier.fillMaxWidth().clickable {
                    if (variants.size == 1) onPlay(variants.first()) else expanded = !expanded
                }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label, color = Color.White, style = MaterialTheme.typography.titleSmall)
                        CinemaWatchedLabel(episode.watched(watchedKeys))
                        if (variants.size > 1) {
                            Text("Вариантов: " + variants.size +
                                if (expanded) " · Свернуть" else " · Выбрать",
                                color = Color(0xFFBCA2FF), style = MaterialTheme.typography.labelMedium)
                        } else {
                            Text(variants.first().title, color = Color.LightGray,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (variants.size == 1) {
                        Icon(Icons.Filled.PlayArrow, "Смотреть", tint = Color(0xFFBCA2FF))
                    } else Text(if (expanded) "▴" else "▾", color = Color(0xFFBCA2FF))
                }
                if (variants.size == 1) {
                    val item = variants.first()
                    TextButton(onClick = {
                        CinemaLabSources.setWatched(context, item.key, item.key !in watchedKeys)
                    }) { Text(if (item.key in watchedKeys) "Снять отметку" else "Отметить просмотренной") }
                } else if (expanded) {
                    variants.forEachIndexed { index, item ->
                        key(item.key) {
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth().clickable { onPlay(item) }
                                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Вариант " + (index + 1), color = Color(0xFFBCA2FF),
                                        style = MaterialTheme.typography.labelMedium)
                                    Text(item.title, color = Color.White,
                                        style = MaterialTheme.typography.bodySmall)
                                    CinemaWatchedLabel(item.key in watchedKeys)
                                }
                                Icon(Icons.Filled.PlayArrow, "Смотреть вариант " + (index + 1),
                                    tint = Color(0xFFBCA2FF))
                            }
                            TextButton(onClick = {
                                CinemaLabSources.setWatched(context, item.key, item.key !in watchedKeys)
                            }) { Text(if (item.key in watchedKeys) "Снять отметку" else "Отметить просмотренной") }
                        }
                    }
                }
            }
        }
    }
}
