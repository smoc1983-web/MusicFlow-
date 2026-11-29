package com.musicflow.app

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.util.Locale

/** Public, explicitly designated download links only, not player or script URLs. */
internal object OfficialTrackPage {
    fun zaycev(path: String?): String? =
        path?.takeIf { Regex("/pages/[0-9]+/[0-9]+[.]shtml").matches(it) }
            ?.let { "https://zaycev.net" + it }

    fun downloadChoices(document: Document): List<MusicDownloadChoice> =
        document.select("a[download][href]").mapNotNull { link ->
            val address = link.absUrl("href")
            val uri = runCatching { URI(address) }.getOrNull() ?: return@mapNotNull null
            val host = uri.host?.lowercase(Locale.ROOT) ?: return@mapNotNull null
            if (host != "zaycev.net" && !host.endsWith(".zaycev.net")) return@mapNotNull null
            if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return@mapNotNull null
            if (link.hasAttr("disabled") || link.attr("aria-disabled").equals("true", true)) return@mapNotNull null
            MusicDownloadChoicePolicy.eligible(address, "Zaycev.net")?.takeUnless { it.isAdaptive }
        }.distinctBy { it.url }.take(6)

    fun findDownloads(path: String?): List<MusicDownloadChoice> {
        val page = zaycev(path) ?: return emptyList()
        val document = Jsoup.connect(page).followRedirects(false)
            .timeout(8000).maxBodySize(1_500_000).get()
        return downloadChoices(document)
    }
}
