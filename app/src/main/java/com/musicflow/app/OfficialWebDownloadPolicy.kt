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

    fun attachmentEvent(url: String, disposition: String?, mime: String?): Boolean =
        publicAddress(url) && disposition?.substringBefore(';')?.trim().equals("attachment", true) &&
            mime?.substringBefore(';')?.trim()?.startsWith("audio/", true) == true &&
            (MediaDownloadPolicy.plan(url, "Audio", DownloadMediaKind.MUSIC) is DownloadPlanResult.Accepted ||
                VerifiedAudioAttachment.canProbe(url))
}
