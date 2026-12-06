package com.musicflow.app

import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

internal data class TorrentHomeEntry(val title: String, val url: String,
    val kind: TorrentMediaKind, val size: String, val swarm: String)

/** Read-only metadata catalogue. Transfers require explicit user selection and permission. */
internal object TorrentHomeCatalog {
    private const val HOME = "https://rutor.info/"
    private const val HTML_LIMIT = 4 * 1024 * 1024
    private val video = Regex("""(?i)\b(?:WEB[- .]?DL(?:Rip)?|WEB[- .]?Rip|BDRip|BDRemux|Blu[- ]?ray|HDRip|HDTV(?:Rip)?|IPTV(?:Rip)?|DVDRip|SATRip|TVRip|VHSRip|CAMRip|DVD[59]|MKV|MP4|2160p|1080[pi]|720p)\b""")
    private val audio = Regex("""(?i)\b(?:MP3|FLAC|AAC|M4A|WAV|OGG|OPUS)\b""")
    private val excluded = Regex("""(?i)\b(?:RePack|Portable|aPC|PC|APK|FB2|EPUB|PDF|DJVU|Windows|Android)\b""")
    private val sizePattern = Regex("""(?i)\d+(?:[.,]\d+)?\s*(?:GB|MB|TB|KB)""")
    private val detailPath = Regex("""/torrent/\d+(?:/[^/]*)?/?""")
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()

    private fun allowed(raw: String, hosts: Set<String>): String? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.scheme !in setOf("https", "http") || uri.host !in hosts ||
            uri.userInfo != null || (uri.port != -1 && uri.port != 443 && uri.port != 80)) return null
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        return "https://" + uri.host + path + (uri.rawQuery?.let { "?" + it } ?: "")
    }

    private fun get(url: String, hosts: Set<String>, max: Int): ByteArray {
        val safe = allowed(url, hosts) ?: throw IOException("Недопустимый адрес")
        val request = Request.Builder().url(safe).header("User-Agent", "MusicFlow/0.7.81").build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Каталог: HTTP " + response.code)
            val body = response.body ?: throw IOException("Пустой ответ")
            require(body.contentLength() <= max.toLong()) { "Ответ слишком большой" }
            body.byteStream().use { input ->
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
                val u = allowed(it.absUrl("href"), setOf("rutor.info"))
                u != null && URI(u).path.matches(detailPath) && it.text().isNotBlank()
            } ?: return@mapNotNull null
            val title = link.text()
            val kind = classify(title) ?: return@mapNotNull null
            val cells = row.children().filter { it.tagName() == "td" }
            val size = cells.asSequence().mapNotNull { sizePattern.find(it.text())?.value }.firstOrNull().orEmpty()
            val swarm = cells.lastOrNull()?.text().orEmpty()
            val url = allowed(link.absUrl("href"), setOf("rutor.info")) ?: return@mapNotNull null
            TorrentHomeEntry(title, url, kind, size, swarm)
        }.distinctBy { it.url }.take(200)
    }

    fun load(): List<TorrentHomeEntry> {
        val bytes = get(HOME, setOf("rutor.info"), HTML_LIMIT)
        return parseHome(bytes.toString(Charsets.UTF_8)).also {
            if (it.isEmpty()) throw IOException("Нет распознанных аудио и видео в каталоге")
        }
    }

    fun metadataLink(html: String, page: String): String? =
        Jsoup.parse(html, page).select("a[href]").firstNotNullOfOrNull { link ->
            if (link.text().contains("Скачать", true) && link.text().contains(".torrent", true))
                allowed(link.absUrl("href"), setOf("d.rutor.info", "rutor.info"))
            else null
        }

    /** Fetch only the .torrent metadata after deliberate, authorized selection. */
    fun open(entry: TorrentHomeEntry): TorrentCatalog {
        val page = allowed(entry.url, setOf("rutor.info")) ?: error("Недопустимая раздача")
        require(URI(page).path.matches(detailPath))
        val html = get(page, setOf("rutor.info"), HTML_LIMIT).toString(Charsets.UTF_8)
        val download = metadataLink(html, page) ?: throw IOException("Ссылка на метаданные не найдена")
        return TorrentCatalog.parse(get(download, setOf("d.rutor.info", "rutor.info"),
            TorrentStreamPolicy.MAX_METADATA_BYTES))
    }
}
