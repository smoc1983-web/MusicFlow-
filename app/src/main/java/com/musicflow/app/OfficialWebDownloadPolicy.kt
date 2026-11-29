package com.musicflow.app

import java.net.URI
import java.util.Locale

/** Recognize native browser download offers, not arbitrary playback requests. */
internal object OfficialWebDownloadPolicy {
    fun publicAddress(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return uri.scheme.equals("https", true) &&
            (host == "zaycev.net" || host.endsWith(".zaycev.net")) &&
            (uri.port == -1 || uri.port == 443) &&
            uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
    }

    /** Compare track identity, not an exact serialized browser URL.
     * A query or fragment on the PAGE is not reused as a download address. */
    fun sameTrackPage(expected: String, actual: String?): Boolean {
        val original = runCatching { URI(expected) }.getOrNull() ?: return false
        val page = runCatching { URI(actual ?: return false) }.getOrNull() ?: return false
        return publicAddress(expected) && page.scheme.equals("https", true) &&
            page.host?.lowercase(Locale.ROOT) in setOf("zaycev.net", "www.zaycev.net") &&
            page.rawUserInfo == null && (page.port == -1 || page.port == 443) &&
            page.rawPath == original.rawPath
    }

    fun attachmentEvent(url: String, disposition: String?, mime: String?): Boolean {
        val type = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        // Some explicit file downloads have a generic browser MIME. This is
        // provisional only; the independent HEAD must still confirm audio.
        return publicAddress(url) &&
            disposition?.substringBefore(';')?.trim().equals("attachment", true) &&
            (type.startsWith("audio/") || type == "application/octet-stream" || type.isBlank()) &&
            (MediaDownloadPolicy.plan(url, "Audio", DownloadMediaKind.MUSIC) is DownloadPlanResult.Accepted ||
                VerifiedAudioAttachment.canProbe(url))
    }
}
