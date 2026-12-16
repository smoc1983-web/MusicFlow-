package com.musicflow.app

import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import java.io.File
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

internal enum class IptvSourceKind { PLAYLIST, CHANNEL, FILE, PLUGIN }

internal data class IptvSource(
    val id: String,
    val name: String,
    val address: String,
    val kind: IptvSourceKind
)

private const val IPTV_PREFS = "musicflow_custom_iptv_v1"
private const val IPTV_ITEMS = "sources"

internal fun selectedIptvSource(context: Context, sources: List<IptvSource>): String {
    val saved = context.getSharedPreferences(IPTV_PREFS, Context.MODE_PRIVATE)
        .getString("selected", null)
    return saved?.takeIf { id -> sources.any { it.id == id } } ?: "ruvideohub"
}

internal fun saveSelectedIptvSource(context: Context, id: String) {
    context.getSharedPreferences(IPTV_PREFS, Context.MODE_PRIVATE)
        .edit().putString("selected", id).apply()
}

internal fun isSupportedIptvUrl(text: String): Boolean {
    if (text.length > 4096 || text.any { it.isISOControl() }) return false
    val parsed = runCatching { URI(text.trim()) }.getOrNull() ?: return false
    return (parsed.scheme.equals("http", true) || parsed.scheme.equals("https", true)) &&
        !parsed.host.isNullOrBlank() && parsed.rawUserInfo == null
}

internal fun isCubPluginUrl(text: String): Boolean {
    val parsed = runCatching { Uri.parse(text.trim()) }.getOrNull() ?: return false
    val host = parsed.host?.lowercase().orEmpty()
    return (host == "cub.red" || host == "cub.best") &&
        parsed.path.orEmpty().trimEnd('/').equals("/plugin/iptv", ignoreCase = true)
}

internal fun loadIptvSources(context: Context): List<IptvSource> = runCatching {
    val text = context.getSharedPreferences(IPTV_PREFS, Context.MODE_PRIVATE)
        .getString(IPTV_ITEMS, "[]") ?: "[]"
    val array = JSONArray(text)
    buildList {
        for (i in 0 until minOf(array.length(), 40)) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val name = item.optString("name")
            val address = item.optString("address")
            val kind = runCatching {
                IptvSourceKind.valueOf(item.optString("kind"))
            }.getOrNull() ?: continue
            val good = when (kind) {
                IptvSourceKind.FILE -> address == "local://" + id &&
                    Regex("[0-9a-f-]{36}").matches(id)
                IptvSourceKind.PLUGIN -> TvPluginManager.isSafePluginUrl(address)
                else -> isSupportedIptvUrl(address)
            }
            if (id.isNotBlank() && name.isNotBlank() && good) {
                add(IptvSource(id, name, address, kind))
            }
        }
    }
}.getOrDefault(emptyList())

internal fun saveIptvSources(context: Context, sources: List<IptvSource>) {
    val array = JSONArray()
    sources.take(40).forEach { source ->
        array.put(JSONObject().apply {
            put("id", source.id)
            put("name", source.name)
            put("address", source.address)
            put("kind", source.kind.name)
        })
    }
    context.getSharedPreferences(IPTV_PREFS, Context.MODE_PRIVATE)
        .edit().putString(IPTV_ITEMS, array.toString()).apply()
}

internal fun newIptvSource(
    name: String,
    address: String,
    kind: IptvSourceKind
): IptvSource {
    require(kind != IptvSourceKind.FILE) { "Для файла воспользуйтесь кнопкой импорта." }
    val url = address.trim()
    require(if (kind == IptvSourceKind.PLUGIN) TvPluginManager.isSafePluginUrl(url)
        else isSupportedIptvUrl(url)) {
        if (kind == IptvSourceKind.PLUGIN) "Нужна публичная HTTPS-ссылка на JSON-плагин."
        else "Нужна ссылка HTTP или HTTPS."
    }
    require(!isCubPluginUrl(url)) {
        "Адрес CUB — плагин для Lampa, а не M3U-плейлист. Добавьте прямую ссылку на плейлист из CUB или от провайдера."
    }
    return IptvSource(
        id = UUID.randomUUID().toString(),
        name = name.trim().ifBlank { when (kind) {
            IptvSourceKind.CHANNEL -> "Мой канал"
            IptvSourceKind.PLUGIN -> "ТВ-плагин"
            else -> "Мой плейлист"
        } }.take(70),
        address = url,
        kind = kind
    )
}

internal suspend fun fetchIptvSource(
    source: IptvSource,
    fromPlugin: Boolean = false
): List<TvChannel> = withContext(Dispatchers.IO) {
    if (source.kind == IptvSourceKind.PLUGIN) {
        val manifest = TvPluginManager.load(source.address)
        return@withContext fetchIptvSource(source.copy(
            address = manifest.playlistUrl,
            kind = IptvSourceKind.PLAYLIST
        ), fromPlugin = true)
    }
    if (source.kind == IptvSourceKind.FILE && IptvStorage.appDir == null) {
        error("Хранилище IPTV не инициализировано")
    }
    if (source.kind == IptvSourceKind.CHANNEL) {
        return@withContext listOf(
            TvChannel(
                id = "custom:" + source.id + ":stream",
                title = source.name,
                group = "Мои каналы",
                logo = null,
                streamUrl = source.address
            )
        )
    }
    if (source.kind == IptvSourceKind.FILE) {
        val file = localIptvFileFromSource(source)
        require(file.exists() && file.length() in 1..MAX_M3U_BYTES) {
            "Локальный IPTV-файл не найден или слишком большой."
        }
        return@withContext parseUserIptvPlaylist(file.readText(Charsets.UTF_8), source)
    }
    if (fromPlugin) {
        require(TvPluginManager.isSafePluginUrl(source.address)) {
            "Ссылка плейлиста плагина не прошла проверку безопасности"
        }
    }
    val connection = (URL(source.address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12_000
        readTimeout = 20_000
        instanceFollowRedirects = !fromPlugin
        setRequestProperty("Accept", "*/*")
        setRequestProperty("User-Agent", "MusicFlowAndroid/0.6")
    }
    val (text, finalAddress) = try {
        if (connection.responseCode !in 200..299) {
            error("Сервер плейлиста: HTTP " + connection.responseCode)
        }
        connection.inputStream.use(::readIptvPlaylist) to connection.url.toExternalForm()
    } finally {
        connection.disconnect()
    }
    parseUserIptvPlaylist(text, source, finalAddress)
}

private val iptvAttributes = Regex("""(?:^|\s)([A-Za-z0-9_-]+)\s*=\s*["]([^"]*)["]""")
private val iptvHeader = Regex("""^#EXTM3U(?:\s.*)?$""", RegexOption.IGNORE_CASE)
private val hlsOnlyTags = setOf(
    "#EXT-X-TARGETDURATION", "#EXT-X-STREAM-INF", "#EXT-X-I-FRAME-STREAM-INF",
    "#EXT-X-MEDIA-SEQUENCE", "#EXT-X-PART", "#EXT-X-ENDLIST"
)

internal fun parseUserIptvPlaylist(
    raw: String,
    source: IptvSource,
    baseAddress: String = source.address
): List<TvChannel> {
    val text = raw.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
    require(iptvHeader.matches(text.lineSequence().first().trimEnd())) {
        "Нужен список каналов M3U/M3U8 с заголовком #EXTM3U."
    }
    require(text.lineSequence().none {
        it.trimStart().substringBefore(':').trimEnd().uppercase(java.util.Locale.ROOT) in hlsOnlyTags
    }) {
        "Это поток HLS, а не список каналов. Добавьте его как «Один канал»."
    }

    fun streamUrl(value: String): String? {
        val candidate = if (source.kind == IptvSourceKind.FILE) value else
            runCatching { URI(baseAddress).resolve(value).toString() }.getOrNull() ?: return null
        return candidate.takeIf(::isSupportedIptvUrl)
    }

    val result = mutableListOf<TvChannel>()
    var info: String? = null
    var overrideGroup: String? = null
    for (line in text.lineSequence().map { it.trim() }) {
        when {
            line.startsWith("#EXTINF:", true) -> {
                info = line
                overrideGroup = null
            }
            line.startsWith("#EXTGRP:", true) -> {
                overrideGroup = line.substringAfter(':').trim().ifBlank { null }
            }
            line.isBlank() || line.startsWith("#") -> Unit
            else -> {
                val lastInfo = info ?: continue
                info = null
                val stream = streamUrl(line) ?: continue
                var quoted = false
                val separator = lastInfo.indexOfFirst { character ->
                    if (character == '"') quoted = !quoted
                    character == ',' && !quoted
                }
                val meta = if (separator >= 0) lastInfo.substring(0, separator) else lastInfo
                val attrs = iptvAttributes.findAll(meta).associate {
                    it.groupValues[1].lowercase(java.util.Locale.ROOT) to it.groupValues[2].trim()
                }
                fun attr(key: String) = attrs[key]?.takeIf { it.isNotBlank() }
                val title = (if (separator >= 0) lastInfo.substring(separator + 1).trim() else "")
                    .ifBlank { attr("tvg-name") ?: "Канал " + (result.size + 1) }
                val slug = attr("tvg-id") ?: result.size.toString()
                result.add(
                    TvChannel(
                        id = "custom:" + source.id + ":" + slug + ":" + result.size,
                        title = title.take(100),
                        group = (overrideGroup ?: attr("group-title") ?: "Без категории").take(70),
                        logo = attr("tvg-logo")?.let(::streamUrl),
                        streamUrl = stream,
                        epgId = attr("tvg-id")?.take(180)
                    )
                )
                if (result.size >= 5000) break
            }
        }
    }
    require(result.isNotEmpty()) { "В M3U не найдено ни одного подходящего HTTP(S)-канала." }
    return result
}

private const val MAX_M3U_BYTES = 2_000_000

private fun readIptvPlaylist(input: java.io.InputStream): String {
    val output = java.io.ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val n = input.read(chunk)
        if (n < 0) break
        require(output.size() + n <= MAX_M3U_BYTES) { "Размер M3U-плейлиста превышает 2 МБ." }
        output.write(chunk, 0, n)
    }
    return output.toString(Charsets.UTF_8.name())
}

private fun localIptvFileFromSource(source: IptvSource): File {
    require(source.kind == IptvSourceKind.FILE &&
        source.address == "local://" + source.id &&
        Regex("[0-9a-f-]{36}").matches(source.id)
    ) { "Неверный идентификатор IPTV-файла" }
    // Only app-owned files are ever used; never interpret arbitrary user paths.
    return File(IptvStorage.appDir ?: error("IPTV storage not initialized"), source.id + ".m3u")
}

internal object IptvStorage {
    var appDir: File? = null
        private set
    fun initialize(context: Context) {
        if (appDir == null) appDir = File(context.applicationContext.filesDir, "iptv")
            .also { it.mkdirs() }
    }
}

internal suspend fun importLocalIptvPlaylist(context: Context, uri: Uri): IptvSource =
    withContext(Dispatchers.IO) {
        IptvStorage.initialize(context)
        val displayName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
        val text = context.contentResolver.openInputStream(uri)?.use(::readIptvPlaylist)
            ?: error("Не удалось прочитать выбранный файл")
        val id = UUID.randomUUID().toString()
        val src = IptvSource(
            id = id,
            name = displayName.replace(Regex("(?i)\\.m3u8?$"), "").trim()
                .ifBlank { "IPTV из файла" }.take(70),
            address = "local://" + id,
            kind = IptvSourceKind.FILE
        )
        // Validate playlist and that it actually has playable channel URLs before saving.
        val channels = parseUserIptvPlaylist(text, src)
        require(channels.isNotEmpty()) { "В файле не найдены каналы." }
        val file = localIptvFileFromSource(src)
        try {
            file.writeText(text, Charsets.UTF_8)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        AppDiagnostics.info("IPTV", "local playlist imported; channels=" + channels.size)
        src
    }

internal fun deleteLocalIptvSource(context: Context, source: IptvSource) {
    if (source.kind == IptvSourceKind.FILE) {
        IptvStorage.initialize(context)
        runCatching { localIptvFileFromSource(source).delete() }
    }
}

internal fun openTvExternal(context: Context, channel: TvChannel): String? {
    if (!isSupportedIptvUrl(channel.streamUrl)) return "Неверная ссылка на трансляцию."
    return runCatching {
        val uri = Uri.parse(channel.streamUrl)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            putExtra("title", channel.title)
            putExtra(Intent.EXTRA_TITLE, channel.title)
        }
        context.startActivity(Intent.createChooser(viewIntent, "Открыть эфир через…"))
        null
    }.getOrElse { "Не удалось открыть внешний плеер: " + (it.message ?: "нет подходящего приложения") }
}
