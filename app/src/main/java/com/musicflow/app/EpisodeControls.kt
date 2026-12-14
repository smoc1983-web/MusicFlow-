package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Separate episode actions from the time-based transport. */
@Composable
internal fun EpisodeControls(
    label: String, onList: () -> Unit, previous: (() -> Unit)?, next: (() -> Unit)?,
    modifier: Modifier = Modifier, switching: Boolean = false
) {
    val palette = LocalMusicFlowPalette.current
    BoxWithConstraints(modifier) {
        val compact = maxWidth.value / LocalDensity.current.fontScale < 300f
        @Composable fun adjacent(forward: Boolean, action: (() -> Unit)?) {
            TextButton(
                enabled = !switching && action != null,
                onClick = { action?.invoke() },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                    contentDescription = if (forward) "Следующая серия" else "Предыдущая серия"
                },
                contentPadding = PaddingValues(horizontal = 2.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = palette.foreground)
            ) {
                if (!forward) Icon(Icons.Filled.SkipPrevious, null)
                if (!compact) Text(if (forward) "След." else "Пред.", fontSize = 14.sp)
                if (forward) Icon(Icons.Filled.SkipNext, null)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            adjacent(false, previous)
            if (switching) {
                Box(Modifier.weight(1f).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp).semantics {
                        contentDescription = "Открываем серию"
                    }, strokeWidth = 2.dp, color = palette.accent)
                }
            } else {
                RemoteButton(label, onList, Modifier.weight(1f), highlighted = true)
            }
            adjacent(true, next)
        }
    }
}

@Composable
internal fun TorrentEpisodeControls(model: TorrentVideoUi, modifier: Modifier) {
    EpisodeControls(
        label = "Серии ${model.index + 1} из ${model.videos.size}",
        onList = { model.show(TorrentSheet.FILES) },
        previous = model.videos.getOrNull(model.index - 1)?.let { { model.onSelect(it) } },
        next = model.videos.getOrNull(model.index + 1)?.let { { model.onSelect(it) } },
        modifier = modifier
    )
}
