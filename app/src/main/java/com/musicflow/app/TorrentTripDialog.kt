package com.musicflow.app

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Query completed rows in the same directories that TorrentDownloads writes. */
@RequiresApi(29)
private fun savedAudioFiles(context: Context, queue: TorrentAudioQueue): Set<Int> {
    val catalog = queue.catalog
    val paths = queue.files.groupBy { TorrentDownloadPolicy.relativeDirectory(catalog.name, catalog.multiFile, it) }
    val complete = mutableSetOf<Int>()
    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val fields = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.SIZE)
    for (batch in paths.keys.chunked(80)) {
        val wanted = batch.flatMap { folder ->
            paths.getValue(folder).map { Triple(folder, it.name, it.size) to it.index }
        }.toMap()
        val placeholders = batch.joinToString(",") { "?" }
        val selection = "relative_path IN ($placeholders) AND is_pending = 0"
        val rows = context.contentResolver.query(collection, fields, selection, batch.toTypedArray(), null)
            ?: error("MediaStore unavailable")
        rows.use {
            while (it.moveToNext()) {
                wanted[Triple(it.getString(0), it.getString(1), it.getLong(2))]?.let(complete::add)
            }
        }
    }
    return complete
}

@Composable
internal fun TorrentTripDialog(queue: TorrentAudioQueue, index: Int, position: Long,
    duration: Long, speed: Float, dismiss: () -> Unit, request: (List<TorrentMediaFile>) -> Unit) {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 29 || queue.localOnly) return
    var choice by remember(queue) { mutableIntStateOf(60) }
    var saved by remember(queue) { mutableStateOf<Set<Int>?>(null) }
    var times by remember(queue) { mutableStateOf(emptyList<Long>()) }
    var failed by remember(queue) { mutableStateOf(false) }
    LaunchedEffect(queue) {
        try {
            val (lengths, complete) = withContext(Dispatchers.IO) {
                val lengths = queue.files.map {
                    TrackResumeSettings.knownLength(context, "torrent:" + queue.catalog.key + ":" + it.index)
                }
                lengths to savedAudioFiles(context, queue)
            }
            times = lengths
            saved = complete
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
    }
    val actual = remember(times, index, duration) {
        times.mapIndexed { i, cached -> if (i == index && duration > 0) duration else cached }
    }
    val plan = saved?.let { torrentTrip(queue.files, actual, it, index, position, speed, choice.takeIf { it > 0 }) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("В дорогу") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("С трека ${index + 1} · ${tvTime(position)} · ${speed}×")
            when {
                failed -> Text("Не удалось проверить сохранённые файлы. Откройте список заново.")
                plan == null -> Text("Проверяем загрузки…")
                else -> {
                    Text("Уже сохранено подряд · " + tvTime(plan.availableMs))
                    for (value in listOf(60, 120, 0)) {
                        FilterChip(selected = choice == value, onClick = { choice = value },
                            label = { Text(if (value == 0) "До конца списка" else "$value минут") })
                    }
                    if (plan.unknown) Text(if (choice == 0) "Длительность части треков неизвестна."
                        else "Расчёт остановлен на треке с неизвестной длительностью.")
                    if (plan.files.isEmpty()) Text("Новых файлов для загрузки нет.")
                    else Text("Файлов к загрузке · ${plan.files.size} · ${plan.files.sumOf { it.size } / 1048576} МБ")
                }
            }
        }
    }, confirmButton = {
        if (plan != null && plan.files.isNotEmpty()) TextButton(onClick = {
            if (queue.player.currentMediaItemIndex == index) {
                request(plan.files)
                dismiss()
            }
        }) { Text("К подтверждению") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Закрыть") } })
}
