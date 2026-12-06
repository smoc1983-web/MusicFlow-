package com.musicflow.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
internal fun TorrentVpnWarning(onCancel: () -> Unit, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("TORRENT — внимание") },
        text = { Text("Для воспроизведения торрентов может потребоваться VPN. При включённом VPN музыка и фильмы из обычных источников могут не работать. После просмотра или прослушивания торрента верните прежние настройки VPN.") },
        confirmButton = { TextButton(onClick = onContinue) { Text("Продолжить") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Отмена") } }
    )
}
