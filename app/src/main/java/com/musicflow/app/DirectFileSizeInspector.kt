package com.musicflow.app

import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** HEAD only: never download media while calculating its declared file size. */
internal object DirectFileSizeInspector {
    fun contentLength(url: String, headers: Map<String, String> = emptyMap()): Long? =
        inspect(url, headers).bytes

    fun inspect(url: String, headers: Map<String, String> = emptyMap(),
        allowAudioAttachmentProbe: Boolean = false): DirectTransferInfo {
        require(OfflineDownloadRoute.classify(url) == OfflineTransfer.DIRECT_FILE ||
            (allowAudioAttachmentProbe && headers.isEmpty() && VerifiedAudioAttachment.canProbe(url))) {
            "Ожидается прямая HTTPS-ссылка на файл"
        }
        val connection = (URL(url).openConnection() as HttpsURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 6_000
            readTimeout = 6_000
            instanceFollowRedirects = false
            setRequestProperty("Accept-Encoding", "identity")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        return try {
            DirectTransferInfo.fromHeaders(connection.responseCode, connection.contentLengthLong,
                connection.getHeaderField("Content-Type"), connection.getHeaderField("Accept-Ranges"),
                connection.getHeaderField("ETag"), connection.getHeaderField("Last-Modified"),
                connection.getHeaderField("Content-Disposition"))
        } finally {
            connection.disconnect()
        }
    }
}
