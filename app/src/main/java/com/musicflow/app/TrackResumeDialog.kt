package com.musicflow.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun TrackResumeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var resume by remember { mutableStateOf(TrackResumeSettings.enabled(context)) }
    AlertDialog(onDismissRequest = onDismiss,title = { Text("Начало воспроизведения") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to "С последней остановки",false to "Всегда с начала").forEach { (value,label) ->
                    val choose = { resume=value; TrackResumeSettings.setEnabled(context,value) }
                    Row(Modifier.fillMaxWidth().clickable(onClick=choose),verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(selected=resume==value,onClick=choose)
                        Text(label)
                    }
                }
                Text("Для повторного выбора музыкального трека. Пауза продолжает текущую позицию. Радио и фильмы не меняются.",
                    style=MaterialTheme.typography.bodySmall)
            }
        },confirmButton={ TextButton(onClick=onDismiss) { Text("Готово") } })
}
