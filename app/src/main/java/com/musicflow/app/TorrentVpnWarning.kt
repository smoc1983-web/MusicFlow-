package com.musicflow.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
internal fun TorrentVpnWarning(onCancel: () -> Unit, onContinue: () -> Unit, onRemember: () -> Unit = {}) {
    var rememberChoice by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("TORRENT — внимание") },
        containerColor = androidx.compose.ui.graphics.Color(0xFF202633),
        text = {
            Column {
                Text("Для воспроизведения торрентов может потребоваться VPN. При включённом VPN музыка и фильмы из обычных источников могут не работать. В настройках торрентов можно включить отдельный SSH-туннель. Он не меняет правила системного VPN.")
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { rememberChoice = !rememberChoice }) {
                    Checkbox(checked = rememberChoice, onCheckedChange = null)
                    Text("Не предупреждать в следующий раз")
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            if (rememberChoice) onRemember()
            onContinue()
        }) { Text("Продолжить") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Отмена") } }
    )
}
