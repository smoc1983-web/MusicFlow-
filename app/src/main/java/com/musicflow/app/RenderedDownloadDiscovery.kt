package com.musicflow.app

import org.json.JSONArray

/** Read-only, bounded scan of explicitly designated, visible file links.
 * Does not inspect playback requests, scripts, cookies or protected media. */
internal object RenderedDownloadDiscovery {
    val script = """
        (() => {
          const result = [];
          for (const a of document.querySelectorAll('a[download][href]')) {
            if (a.hasAttribute('disabled') || a.getAttribute('aria-disabled') === 'true') continue;
            const r = a.getBoundingClientRect();
            if (r.width < 1 || r.height < 1 || r.left < 0 || r.top < 0 ||
                r.right > innerWidth || r.bottom > innerHeight) continue;
            const hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
            if (!hit || !a.contains(hit)) continue;
            if (a.href.length <= 2048) result.push(a.href);
            if (result.length >= 12) break;
          }
          return result;
        })()
    """.trimIndent()

    fun parse(json: String?): List<String> {
        if (json.isNullOrBlank() || json.length > 30_000) return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until minOf(array.length(), 12)).mapNotNull { i ->
            (array.opt(i) as? String)?.takeIf { url ->
                url.length <= 2048 && OfficialWebDownloadPolicy.publicAddress(url) &&
                    (MusicDownloadChoicePolicy.eligible(url, "Zaycev.net")?.isAdaptive == false ||
                        VerifiedAudioAttachment.canProbe(url))
            }
        }.distinct()
    }
}
