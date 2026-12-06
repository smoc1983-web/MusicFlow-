package com.musicflow.app

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicReference

internal data class TorrentDownloadStatus(val message: String, val running: Boolean, val fraction: Float = 0f)

/** Process-scoped one-at-a-time transfer; independent of the currently displayed player.
 * Public MediaStore rows remain pending until all bytes of the individual file are verified.
 * This is not yet a persistent foreground service or a resumable queue.
 */
internal object TorrentDownloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableStatus = MutableStateFlow<TorrentDownloadStatus?>(null)
    val status = mutableStatus.asStateFlow()
    private val active = AtomicReference<TorrentMediaSession?>(null)
    private var job: Job? = null

    @Synchronized
    fun start(context: Context, catalog: TorrentCatalog, files: List<TorrentMediaFile>) {
        if (Build.VERSION.SDK_INT < 29 || !TorrentPreferences.hasConsent(context) || job?.isCompleted == false ||
            files.isEmpty() || files.any { it !in catalog.files }) return
        val chosen = files.distinctBy { it.index }
        mutableStatus.value = TorrentDownloadStatus("Подготовка загрузки…", true)
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val total = chosen.sumOf { it.size }
                var completed = 0L
                for ((index, file) in chosen.withIndex()) {
                    ensureActive()
                    require(context.cacheDir.usableSpace > 2L * file.size + 64L * 1024 * 1024) {
                        "Недостаточно места для загрузки и временного буфера"
                    }
                    mutableStatus.value = TorrentDownloadStatus("Файл " + (index + 1) + "/" + chosen.size + ": " + file.name,
                        true, completed.toFloat() / total)
                    val session = GoTorrentPlaybackSession.start(context.cacheDir, catalog, file)
                    active.set(session)
                    try {
                        ensureActive()
                        saveFile(context, catalog, file, session) { done ->
                            ensureActive()
                            mutableStatus.value = TorrentDownloadStatus(
                                "Загрузка " + (index + 1) + "/" + chosen.size + " • " + (completed + done) / 1048576 + " МБ",
                                true, ((completed + done).toDouble() / total).toFloat().coerceIn(0f,1f))
                        }
                    } finally {
                        active.compareAndSet(session, null)
                        session.close()
                    }
                    completed += file.size
                }
                mutableStatus.value = TorrentDownloadStatus("Скачано: " + chosen.size + " • Загрузки", false, 1f)
            } catch (cancel: CancellationException) {
                mutableStatus.value = TorrentDownloadStatus("Загрузка отменена; готовые файлы сохранены", false)
                throw cancel
            } catch (failure: Exception) {
                ensureActive()
                mutableStatus.value = TorrentDownloadStatus("Загрузка: " + (failure.message ?: "ошибка"), false)
            }
        }
        job = task
        task.invokeOnCompletion { cause ->
            if (cause is CancellationException && mutableStatus.value?.running == true) {
                mutableStatus.value = TorrentDownloadStatus("Загрузка отменена", false)
            }
        }
        task.start()
    }

    @Synchronized
    fun cancel() {
        job?.cancel()
        val session = active.get()
        if (session != null) scope.launch { runCatching { session.close() } }
    }

    @RequiresApi(29)
    private fun saveFile(context: Context, catalog: TorrentCatalog, file: TorrentMediaFile,
        session: TorrentMediaSession, progress: (Long) -> Unit) {
        val resolver = context.contentResolver
        val path = TorrentDownloadPolicy.relativeDirectory(catalog.name, catalog.info.numFiles() > 1, file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.name.substringAfterLast('.').lowercase())
            ?: if (file.kind == TorrentMediaKind.AUDIO) "audio/mpeg" else "video/mp4"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("Не удалось создать файл в Загрузках")
        var saved = false
        try {
            val output = resolver.openOutputStream(uri, "w") ?: error("Не удалось открыть файл")
            output.use { TorrentDownloadPolicy.copyVerified(file.size, it,
                read = { position, buffer, length -> session.read(position, buffer, 0, length) },
                progress = progress) }
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1) {
                "Не удалось завершить сохранение файла"
            }
            saved = true
        } finally {
            if (!saved) runCatching { resolver.delete(uri, null, null) }
        }
    }
}
