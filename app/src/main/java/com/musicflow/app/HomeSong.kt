package com.musicflow.app

import org.jsoup.nodes.Element
import java.time.Duration

/** Public Zaycev editorial metadata; audio is only played from verified MusicFlow streams. */
internal data class HomeSong(
    val id: String,
    val title: String,
    val artist: String,
    val image: String?,
    val durationSec: Long
)

internal fun parseHomeSongs(document: Element): List<HomeSong> {
    val results = mutableListOf<HomeSong>()
    // Semantic metadata is published by Zaycev in list and genre pages.
    for (article in document.select("article[itemtype*=MusicRecording]")) {
        val link = article.selectFirst("link[itemprop=url]")?.attr("href").orEmpty()
        if (!link.startsWith("/pages/")) continue
        val title = article.selectFirst("meta[itemprop=name]")?.attr("content").orEmpty().trim()
        val artist = article.selectFirst("[itemprop=byArtist] meta[itemprop=name]")
            ?.attr("content").orEmpty().trim()
        if (title.isBlank() || artist.isBlank()) continue
        val image = article.selectFirst("meta[itemprop=thumbnailUrl]")
            ?.attr("content")?.takeIf { it.startsWith("https://") }
        val duration = article.selectFirst("meta[itemprop=duration]")
            ?.attr("content").orEmpty()
        val seconds = runCatching { Duration.parse(duration).seconds }.getOrDefault(0L)
        results.add(HomeSong(link, title, artist, image, seconds))
        if (results.size >= 50) break
    }
    // Some featured cards use accessible links rather than structured metadata.
    if (results.isEmpty()) {
        for (link in document.select("a[data-qa=track-link]")) {
            val title = link.text().trim()
            val artist = link.parent()?.selectFirst("a[data-qa=artist-link]")?.text().orEmpty().trim()
            val path = link.attr("href")
            if (title.isBlank() || artist.isBlank() || !path.startsWith("/pages/")) continue
            results.add(HomeSong(path, title, artist, null, 0))
            if (results.size >= 40) break
        }
    }
    return results.distinctBy { it.id }
}
