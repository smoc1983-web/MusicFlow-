package com.musicflow.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private const val KEY = "chart_clip_mode"

internal fun Context.chartClipMode() = ChartClipPolicy.read(
    getSharedPreferences("musicflow",Context.MODE_PRIVATE).getString(KEY,null),isMusicFlowTv
)

internal fun Context.saveChartClipMode(value: ChartClipPolicy) {
    getSharedPreferences("musicflow",Context.MODE_PRIVATE).edit().putString(KEY,value.name).apply()
}

@Composable
internal fun ChartClipSettings(
    mode: ChartClipPolicy, select: (ChartClipPolicy) -> Unit, close: () -> Unit
) {
    AlertDialog(onDismissRequest = close, title = { Text("Клипы в ТОПе песен") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (choice in ChartClipPolicy.entries) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .selectable(choice == mode,role = Role.RadioButton) { select(choice) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = choice == mode,onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(when (choice) {
                            ChartClipPolicy.MANUAL -> "Клипы только вручную"
                            ChartClipPolicy.AUTO -> "Искать клип, если нет аудио"
                            ChartClipPolicy.AUDIO -> "Только аудио"
                        })
                    }
                }
                Text(when (mode) {
                    ChartClipPolicy.MANUAL -> "В очереди недоступная песня пропускается. При выборе песни можно запросить клип."
                    ChartClipPolicy.AUTO -> "Поиск клипа может задержать переключение на следующую песню."
                    ChartClipPolicy.AUDIO -> "Новые клипы не ищутся. Кнопка выбора клипа скрыта."
                }, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Готово") } })
}
