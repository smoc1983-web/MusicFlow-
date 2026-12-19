package com.musicflow.app

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class TorrentHomeEntry(val title: String, val url: String,
    val kind: TorrentMediaKind, val size: String, val swarm: String)

/** Read-only metadata catalogue. Transfers require explicit user selection and permission. */
internal object TorrentHomeCatalog {
    private const val HOME = "https://rutor.info/"
    const val TOP_URL = "https://rutor.info/top"
    private val pageHosts = setOf("rutor.info", "www.rutor.info")
    private val metadataHosts = pageHosts + "d.rutor.info"
    private const val COVER_LIMIT = 1024 * 1024
    private val coverSlots = Semaphore(2)
    private val covers = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 32
    }
    private val imageHost = Regex("""(?:i\d+\.)?fastpic\.(?:org|ru)""")
    private const val HTML_LIMIT = 4 * 1024 * 1024
    private val video = Regex("""(?i)\b(?:WEB[- .]?DL(?:Rip)?|WEB[- .]?Rip|BDRip|BDRemux|Blu[- ]?ray|HDRip|HDTV(?:Rip)?|IPTV(?:Rip)?|DVDRip|SATRip|TVRip|VHSRip|CAMRip|DVD[59]|MKV|MP4|2160p|1080[pi]|720p)\b""")
    private val audio = Regex("""(?i)\b(?:MP3|МР3|FLAC|AAC|M4A|WAV|OGG|OPUS)\b""")
    private val excluded = Regex("""(?i)\b(?:RePack|Portable|aPC|PC|APK|FB2|EPUB|PDF|DJVU|Windows|Android)\b""")
    private val sizePattern = Regex("""(?i)\d+(?:[.,]\d+)?\s*(?:GB|MB|TB|KB)""")
    private val detailPath = Regex("""/torrent/\d+(?:/[^/]*)?/?""")
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private val coverClient = client.newBuilder().connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()

    private fun allowed(raw: String, hosts: Set<String>): String? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.scheme !in setOf("https", "http") || uri.host !in hosts ||
            uri.userInfo != null || (uri.port != -1 && uri.port != 443 && uri.port != 80)) return null
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        return "https://" + uri.host + path + (uri.rawQuery?.let { "?" + it } ?: "")
    }

    private fun get(url: String, hosts: Set<String>, max: Int, transport: OkHttpClient = client): ByteArray {
        var safe = allowed(url, hosts) ?: throw IOException("Недопустимый адрес")
        repeat(5) {
            val request = Request.Builder().url(safe).header("User-Agent", "MusicFlow/0.7.82").build()
            transport.newCall(request).execute().use { response ->
                if (response.code in setOf(301, 302, 303, 307, 308)) {
                    val location = response.header("Location") ?: throw IOException("Пустое перенаправление")
                    val target = runCatching { URI(safe).resolve(location).toString() }.getOrNull()
                        ?: throw IOException("Некорректное перенаправление")
                    safe = allowed(target, hosts) ?: throw IOException("Перенаправление на посторонний сайт")
                } else {
                    if (!response.isSuccessful) throw TorrentHttpFailure(response.code)
                    val body = response.body ?: throw IOException("Пустой ответ")
                    require(body.contentLength() <= max.toLong()) { "Ответ слишком большой" }
                    return body.byteStream().use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(out.size() + count <= max) { "Ответ слишком большой" }
                            out.write(buffer, 0, count)
                        }
                        out.toByteArray()
                    }
                }
            }
        }
        throw IOException("Слишком много перенаправлений")
    }

    fun searchUrl(query: String): String {
        val text = query.trim()
        require(text.length in 3..100) { "Введите от 3 до 100 символов" }
        return HOME + "search/0/0/000/0/" + URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    }

    fun search(query: String): List<TorrentHomeEntry> =
        parseHome(get(searchUrl(query), pageHosts, HTML_LIMIT).toString(Charsets.UTF_8))


    fun classify(title: String): TorrentMediaKind? = when {
        excluded.containsMatchIn(title) -> null
        video.containsMatchIn(title) -> TorrentMediaKind.VIDEO
        audio.containsMatchIn(title) -> TorrentMediaKind.AUDIO
        else -> null
    }

    fun parseHome(html: String): List<TorrentHomeEntry> {
        val doc = Jsoup.parse(html, HOME)
        return doc.select("tr").mapNotNull { row ->
            val link = row.select("a[href]").firstOrNull {
                val u = allowed(it.absUrl("href"), pageHosts)
                u != null && URI(u).path.matches(detailPath) && it.text().isNotBlank()
            } ?: return@mapNotNull null
            val title = link.text()
            val kind = classify(title) ?: return@mapNotNull null
            val cells = row.children().filter { it.tagName() == "td" }
            val size = cells.asSequence().mapNotNull { sizePattern.find(it.text())?.value }.firstOrNull().orEmpty()
            val swarm = cells.lastOrNull()?.text().orEmpty()
            val url = allowed(link.absUrl("href"), pageHosts) ?: return@mapNotNull null
            TorrentHomeEntry(title, url, kind, size, swarm)
        }.distinctBy { it.url }.take(400)
    }

    fun load(): List<TorrentHomeEntry> {
        val bytes = get(TOP_URL, pageHosts, HTML_LIMIT)
        return parseHome(bytes.toString(Charsets.UTF_8)).also {
            if (it.isEmpty()) throw IOException("Нет распознанных аудио и видео в каталоге")
        }
    }

    /** Prefer explicit poster metadata, then the first supported image in the description.
     * Ignore navigation icons, ads, SVG and unknown hosts. No arbitrary redirect targets.
     */
    fun coverLink(html: String, page: String): String? {
        val doc = Jsoup.parse(html, page)
        val candidates = doc.select("meta[property=og:image], meta[name=twitter:image]").map { it.absUrl("content") } +
            doc.select("img[src], img[data-src], img[data-original], img[data-lazy-src]").flatMap {
                listOf(it.absUrl("data-original"), it.absUrl("data-lazy-src"), it.absUrl("data-src"), it.absUrl("src"))
            }
        return candidates.firstNotNullOfOrNull { candidate ->
            val uri = runCatching { URI(candidate) }.getOrNull() ?: return@firstNotNullOfOrNull null
            val host = uri.host ?: return@firstNotNullOfOrNull null
            if (!imageHost.matches(host) || !uri.path.orEmpty().matches(Regex("""(?i).+\.(?:jpe?g|png|webp)""")))
                return@firstNotNullOfOrNull null
            allowed(candidate, setOf(host))
        }
    }

    fun cachedCover(entry: TorrentHomeEntry?): ByteArray? =
        synchronized(covers) { entry?.let { covers[it.url] } }

    suspend fun cover(entry: TorrentHomeEntry): ByteArray? = withContext(Dispatchers.IO) {
        coverSlots.withPermit {
            synchronized(covers) { covers[entry.url] }?.let { return@withPermit it }
            val result = try {
                val page = allowed(entry.url, pageHosts) ?: return@withPermit null
                if (!URI(page).path.matches(detailPath)) return@withPermit null
                val html = get(page, pageHosts, HTML_LIMIT, coverClient).toString(Charsets.UTF_8)
                val image = coverLink(html, page) ?: return@withPermit null
                val bytes = get(image, setOf(URI(image).host), COVER_LIMIT, coverClient)
                bytes.takeIf { RadioArtworkCatalog.isSupportedImage(it,it.size) }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
              catch (_: Exception) { null }
            if (result != null) synchronized(covers) { covers[entry.url] = result }
            result
        }
    }

    fun metadataLink(html: String, page: String): String? =
        Jsoup.parse(html, page).select("a[href]").firstNotNullOfOrNull { link ->
            val url = allowed(link.absUrl("href"), metadataHosts)
                ?: return@firstNotNullOfOrNull null
            val path = URI(url).path.orEmpty()
            val download = path.matches(Regex("""/download/\d+/?""")) ||
                path.endsWith(".torrent", ignoreCase = true)
            if (download || (link.text().contains("Скачать", true) &&
                link.text().contains(".torrent", true))) url else null
        }

    /** Fetch only the .torrent metadata after deliberate, authorized selection. */
    suspend fun open(entry: TorrentHomeEntry, onRetry: (String) -> Unit = {}): TorrentCatalog {
        val page = allowed(entry.url, pageHosts) ?: error("Недопустимая раздача")
        require(URI(page).path.matches(detailPath))
        val html = metadataStage("страница раздачи", onRetry) {
            get(page, pageHosts, HTML_LIMIT).toString(Charsets.UTF_8)
        }
        val download = metadataLink(html, page) ?: throw IOException("Ссылка на метаданные не найдена")
        val bytes = metadataStage("файл .torrent", onRetry) {
            get(download, metadataHosts, TorrentStreamPolicy.MAX_METADATA_BYTES)
        }
        return TorrentCatalog.parse(bytes).withCoverEntry(entry)
    }
}

internal class TorrentHttpFailure(val status: Int) : IOException("HTTP " + status)

internal fun torrentTransientFailure(error: IOException): Boolean = when (error) {
    is TorrentHttpFailure -> error.status in setOf(408, 502, 503, 504)
    is SocketTimeoutException, is ConnectException, is UnknownHostException -> true
    is InterruptedIOException -> error.message?.contains("timeout", ignoreCase = true) == true
    else -> false
}

/** Exactly two attempts per idempotent metadata GET; never retry parsing/unsafe redirects/404. */
internal suspend fun <T> retryTorrentMetadata(
    onRetry: () -> Unit = {}, pause: suspend () -> Unit = { delay(600) },
    request: suspend () -> T
): T {
    try { return request() }
    catch (failure: IOException) {
        currentCoroutineContext().ensureActive()
        if (!torrentTransientFailure(failure)) throw failure
        onRetry()
        pause()
        currentCoroutineContext().ensureActive()
        return request()
    }
}

private suspend fun <T> metadataStage(stage: String, onRetry: (String) -> Unit, request: suspend () -> T): T {
    try { return retryTorrentMetadata(onRetry = { onRetry(stage) }, request = request) }
    catch (failure: IOException) {
        val reason = when {
            failure is SocketTimeoutException || failure is InterruptedIOException && torrentTransientFailure(failure) ->
                "Сервер не ответил вовремя"
            failure is TorrentHttpFailure -> "Сервер вернул HTTP " + failure.status
            failure is UnknownHostException || failure is ConnectException -> "Нет соединения с сервером"
            else -> failure.message ?: "Не удалось получить данные"
        }
        throw IOException("$reason ($stage)", failure)
    }
}
