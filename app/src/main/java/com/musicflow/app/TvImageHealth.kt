package com.musicflow.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.decode.SvgDecoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Some TV firmware reports offline while the catalogue and player have a route.
 * Try the actual request. Keep TLS checks and never downgrade redirects to HTTP. */
internal fun tvImageLoader(context: Context, client: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(7,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS)
    .callTimeout(15,TimeUnit.SECONDS).followSslRedirects(false).build()): ImageLoader =
    ImageLoader.Builder(context.applicationContext)
        .networkObserverEnabled(false)
        .allowHardware(false)
        .okHttpClient(client)
        .components { add(SvgDecoder.Factory()) }
        .build()

internal enum class TvArt(val title: String) {
    Music("Музыка"), Local("Локальные файлы"), Movies("Кино"),
    Radio("Радио"), Channels("ТВ"), Torrents("Торренты")
}

internal data class TvImageCount(val shown: Int = 0, val failed: Int = 0, val reason: String? = null)

/** In-memory counters only. No addresses, station names or exception messages. */
internal object TvImageHealth {
    val totals = MutableStateFlow<Map<TvArt,TvImageCount>>(emptyMap())
    val refresh = MutableStateFlow(0)
    fun report(group: TvArt, problem: String? = null) {
        totals.update { old ->
            val count = old[group] ?: TvImageCount()
            old + (group to if (problem == null) count.copy(shown = count.shown + 1)
                else count.copy(failed = count.failed + 1, reason = problem))
        }
    }
    @Volatile var lastRetry = 0L
        private set
    fun retry() {
        lastRetry = System.currentTimeMillis()
        refresh.update { it + 1 }
    }
}

@Composable
internal fun WatchTvImageConnection() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val listener = object : ConnectivityManager.NetworkCallback() {
            private var last: Network? = runCatching { manager?.activeNetwork }.getOrNull()
            override fun onAvailable(network: Network) {
                if (network != last) TvImageHealth.retry()
                last = network
            }
            override fun onLost(network: Network) { if (network == last) last = null }
        }
        runCatching { manager?.registerDefaultNetworkCallback(listener) }
        onDispose { runCatching { manager?.unregisterNetworkCallback(listener) } }
    }
}

@Composable
internal fun TvImageDiagnostics(close: () -> Unit) {
    val counts by TvImageHealth.totals.collectAsState()
    AlertDialog(
        modifier = Modifier.tvFocusRing(), onDismissRequest = close,
        title = { Text("Обложки за этот запуск") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Показано / ошибок загрузки · последняя причина")
                for (group in TvArt.entries) {
                    val value = counts[group]
                    val summary = if (value == null) "нет данных" else
                        "${value.shown} / ${value.failed}" + (value.reason?.let { " · $it" } ?: "")
                    Text(group.title + "    " + summary, color = if (value?.reason == null) cream else honey)
                }
                Text("Учитываются и неудачные попытки до успешной загрузки. После повтора откройте нужный раздел снова.",color = quiet)
            }
        },
        confirmButton = { TvControl("Повторить загрузку") { TvImageHealth.retry(); close() } },
        dismissButton = { TvControl("Закрыть",onClick = close) }
    )
}
