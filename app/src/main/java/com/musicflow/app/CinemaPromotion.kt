package com.musicflow.app

import org.json.JSONObject
import org.jsoup.Jsoup

/** Reject explicit promotional material. Short episodes and short films are valid results. */
internal object CinemaPromotion {
    private val marker = Regex(
        """(?iu)(?<![\p{L}\p{N}])(?:тр[еэ]йлер(?:ы|а|ов)?|тизер(?:ы|а|ов)?|анонс(?:ы|а)?|trailers?|teasers?|tv[ -]?spot|sneak[ -]?peek)(?!\p{L})"""
    )
    private val intro = Regex(
        """(?iu)^[\s\p{P}\p{S}]*(?:(?:официальный|дублированный|русский|новый|второй|первый|финальный|official|final|new|international)\s+){0,4}(?:тр[еэ]йлер|тизер|анонс|trailer|teaser)(?!\p{L})"""
    )

    fun marked(title: String) = marker.containsMatchIn(title)

    fun isPromo(video: JSONObject): Boolean {
        if (video.optBoolean("is_trailer") || video.optBoolean("is_teaser")) return true
        if (marked(video.optString("title")) ||
            marked(video.optJSONObject("category")?.optString("name").orEmpty()) ||
            marked(video.optString("video_type")) || marked(video.optString("type"))) return true
        // Descriptions of full films often link to a trailer. Only use a lead-in on short clips.
        if (video.optInt("duration") !in 1..600) return false
        val description = video.optString("description").take(500)
        return description.isNotBlank() && intro.containsMatchIn(Jsoup.parse(description).text())
    }
}
