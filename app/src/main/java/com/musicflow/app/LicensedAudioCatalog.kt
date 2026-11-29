package com.musicflow.app

import org.json.JSONObject
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/** Independent file catalog, not a playback URL resolver. Only clearly
 * identified public-domain/CC0 audio on supported public hosts is accepted. */
internal object LicensedAudioCatalog {
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun allowedUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme.equals("https", true) &&
            uri.host?.lowercase(java.util.Locale.ROOT) == "upload.wikimedia.org" &&
            uri.rawPath.orEmpty().startsWith("/wikipedia/commons/") &&
            uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
            (uri.port == -1 || uri.port == 443)
    }

    fun parse(json: String, artist: String, title: String, durationSec: Long): List<MusicDownloadChoice> {
        if (artist.isBlank() || title.isBlank() || json.length > 1_500_000) return emptyList()
        val items = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull() ?: return emptyList()
        return (0 until minOf(items.length(), 20)).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val license = item.optString("license")
            val licenseUrl = item.optString("license_url").trimEnd('/')
            val validLicense = when (license) {
                "cc0" -> licenseUrl == "https://creativecommons.org/publicdomain/zero/1.0"
                "pdm" -> licenseUrl == "https://creativecommons.org/publicdomain/mark/1.0"
                else -> false
            }
            if (!validLicense || item.optString("category") != "music" ||
                item.optBoolean("mature", true)) return@mapNotNull null
            val url = item.optString("url")
            if (!allowedUrl(url)) return@mapNotNull null
            val seconds = item.optLong("duration", 0L) / 1000L
            if (seconds <= 0) return@mapNotNull null
            val recording = Track("openverse:" + item.optString("id"), item.optString("title"),
                item.optString("creator"), null, url, seconds)
            if (!recordingMatches(recording, artist, title, durationSec)) return@mapNotNull null
            MusicDownloadChoicePolicy.eligible(url, "Openverse · " + license.uppercase(java.util.Locale.ROOT))
                ?.takeUnless { it.isAdaptive }
        }.distinctBy { it.url }.take(6)
    }

    fun search(artist: String, title: String, durationSec: Long): List<MusicDownloadChoice> {
        if (artist.isBlank() || title.isBlank()) return emptyList()
        val address = "https://api.openverse.org/v1/audio/?creator=" + encode(artist) +
            "&title=" + encode(title) + "&category=music&license=cc0,pdm&mature=false&page_size=20"
        val connection = (URL(address).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 6500
            readTimeout = 6500
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "MusicFlow/0.7.73")
        }
        return try {
            if (connection.responseCode != 200) return emptyList()
            val json = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(8192)
                val out = StringBuilder()
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    if (out.length + count > 1_500_000) return emptyList()
                    out.append(buffer, 0, count)
                }
                out.toString()
            }
            parse(json, artist, title, durationSec)
        } finally {
            connection.disconnect()
        }
    }
}
