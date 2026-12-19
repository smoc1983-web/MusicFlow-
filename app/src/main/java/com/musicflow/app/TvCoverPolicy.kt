package com.musicflow.app

import java.net.URI

internal fun tvCovers(id: String, provided: String?, lookup: String?): List<String> {
    val local = id.startsWith("local:")
    val candidates = if (local || id.startsWith("radio:")) listOfNotNull(provided)
        else listOfNotNull(provided, lookup)
    if (!local) return candidates.mapNotNull(::tvImageAddress).distinct()
    return candidates.map(String::trim).distinct().filter {
        val uri = runCatching { URI(it) }.getOrNull() ?: return@filter false
        uri.scheme == "content" && uri.authority == "media"
    }
}

internal fun tvImageAddress(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.length in 1..4096 } ?: return null
    val https = if (value.startsWith("//")) "https:$value" else value
    val uri = runCatching { URI(https) }.getOrNull() ?: return null
    return https.takeIf { uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null }
}

internal fun tvRetryImage(http: Int?, attempt: Int): Boolean =
    attempt == 0 && (http == null || http == 408 || http in 500..599)

internal fun tvImageProblem(error: Throwable, http: Int?): String {
    if (http != null) return "HTTP $http"
    for (cause in generateSequence(error) { it.cause }.take(6)) {
        when (cause) {
            is java.net.UnknownHostException -> return "DNS"
            is javax.net.ssl.SSLException -> return "TLS"
            is java.io.InterruptedIOException -> return "Тайм-аут"
            is java.net.ConnectException -> return "Нет соединения"
            is SecurityException -> return "Нет разрешения"
            is java.io.FileNotFoundException -> return "Файл не найден"
        }
    }
    return if (error is java.io.IOException) "Ошибка чтения" else "Ошибка декодирования"
}
