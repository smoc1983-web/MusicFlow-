package com.musicflow.app

import java.net.URI
import java.util.Locale

/**
 * A manually supplied HTTPS download endpoint may have no filename suffix.
 * Only an ordinary successful, finite, explicitly offered audio attachment
 * is recognized. A playable stream or an HTTP 200 alone is not enough.
 */
internal data class VerifiedAudioAttachment private constructor(
    val url: String, val extension: String, val mimeType: String, val bytes: Long
) {
    companion object {
        private val formats = mapOf(
            "audio/mpeg" to "mp3", "audio/mp3" to "mp3",
            "audio/mp4" to "m4a", "audio/aac" to "aac",
            "audio/flac" to "flac", "audio/x-flac" to "flac",
            "audio/ogg" to "ogg", "audio/opus" to "opus",
            "audio/wav" to "wav", "audio/x-wav" to "wav"
        )

        fun canProbe(url: String): Boolean {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
            return uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.rawFragment == null &&
                uri.rawQuery == null &&
                OfflineDownloadRoute.classify(url) == OfflineTransfer.UNSUPPORTED &&
                uri.path.orEmpty().substringAfterLast('/').isNotBlank() &&
                '.' !in uri.path.orEmpty().substringAfterLast('/')
        }

        fun from(url: String, info: DirectTransferInfo): VerifiedAudioAttachment? {
            if (!canProbe(url) || info.status != 200 || !info.isAttachment) return null
            val mime = info.mimeType?.lowercase(Locale.ROOT) ?: return null
            val extension = formats[mime] ?: return null
            val size = info.bytes?.takeIf { it > 0 } ?: return null
            return VerifiedAudioAttachment(url.trim(), extension, mime, size)
        }
    }
}
