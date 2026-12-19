package com.musicflow.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI

/** Only built-in entries have a provider-issued video id. Do not send a
 * user's playlist, signed link, channel name or credentials to a directory. */
internal suspend fun refreshTvChannel(channel: TvChannel): TvChannel? {
    retrieveChannels(replacing = channel).firstOrNull()?.let { return it }
    if (!channel.id.matches(Regex("[a-fA-F0-9]{32}"))) return null
    return withContext(Dispatchers.IO) {
        val options = CinemaRutubeCatalog.get(CinemaRutubeSource.apiUrl(channel.id))
        tvPublishedLive(channel,options)
    }
}

internal fun tvPublishedLive(channel: TvChannel, raw: String): TvChannel? {
    val data = JSONObject(raw)
    val videoId = data.optString("video_id").ifBlank { data.optString("id") }
    if (videoId.isNotBlank() && !videoId.equals(channel.id,ignoreCase = true)) return null
    if (data.has("is_live") && !data.optBoolean("is_live")) return null
    if (data.optBoolean("is_private") || data.optBoolean("is_blocked") ||
        data.optBoolean("is_drm") || data.optBoolean("is_deleted")) return null
    val original = CinemaTitle(channel.id,"ruvideohub",channel.title,CinemaKind.MOVIE,
        null,"",null,"",null,emptyList(),"RUTUBE")
    val url = CinemaRutubeSource.fromPlayOptions(original,raw).streamUrl ?: return null
    val uri = URI(url)
    if (!uri.host.equals("bl.rutube.ru",true) || !uri.path.endsWith(".m3u8",true) ||
        url == channel.streamUrl || tvLinkExpired(url)) return null
    return channel.copy(streamUrl = url)
}
