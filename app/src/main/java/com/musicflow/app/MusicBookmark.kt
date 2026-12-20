package com.musicflow.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

@Composable
internal fun MusicBookmarkDialog(player: Player, key: String, onSeek: (Long) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("musicflow_points", Context.MODE_PRIVATE) }
    val first = remember { FocusRequester() }
    val point = remember(key) { prefs.getLong(key, -1) }
    val seekable = validBookmark(point, player.duration)
    val tv = context.isMusicFlowTv
    fun stillCurrent(): Boolean {
        val item = player.currentMediaItem ?: return false
        return player.isCurrentMediaItemSeekable && !player.isCurrentMediaItemLive &&
            key == musicBookmarkKey(item.mediaId, item.mediaMetadata.artist?.toString().orEmpty(),
                item.mediaMetadata.title?.toString().orEmpty())
    }
    AlertDialog(onDismissRequest = close, modifier = if (tv) Modifier.tvFocusRing() else Modifier,
        title = { Text("Закладка трека") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (seekable != null) {
                    Button(onClick = {
                        if (stillCurrent() && validBookmark(seekable, player.duration) != null) onSeek(seekable)
                        close()
                    }, modifier = Modifier.fillMaxWidth().focusRequester(first)) {
                        Text("Перейти к " + tvTime(seekable))
                    }
                }
                OutlinedButton(onClick = {
                    if (stillCurrent()) validBookmark(player.currentPosition, player.duration)?.let {
                        prefs.edit().putLong(key, it).apply()
                    }
                    close()
                }, modifier = Modifier.fillMaxWidth().then(if (seekable == null) Modifier.focusRequester(first) else Modifier)) {
                    Text(if (point < 0) "Сохранить текущий момент" else "Заменить текущей позицией")
                }
                if (point >= 0) TextButton(onClick = { prefs.edit().remove(key).apply(); close() }) {
                    Text("Удалить закладку")
                }
            }
            if (tv) TvWindowFocus(first, key)
        }, confirmButton = { TextButton(onClick = close) { Text("Закрыть") } })
}
