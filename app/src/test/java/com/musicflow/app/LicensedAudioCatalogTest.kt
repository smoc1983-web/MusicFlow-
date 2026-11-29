package com.musicflow.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LicensedAudioCatalogTest {
    private val url = "https://upload.wikimedia.org/wikipedia/commons/d/d0/Moonlight_Sonata.ogg"
    private fun item(): JSONObject = JSONObject().put("id", "test").put("title", "Song")
        .put("creator", "Artist").put("duration", 120000).put("category", "music").put("mature", false)
        .put("license", "pdm").put("license_url", "https://creativecommons.org/publicdomain/mark/1.0/")
        .put("url", url)
    private fun parse(vararg entries: JSONObject) = LicensedAudioCatalog.parse(
        JSONObject().put("results", JSONArray(entries.toList())).toString(), "Artist", "Song", 120)

    @Test fun onlyExactPublicDomainFileMatches() {
        val choices = parse(item(), item().put("title", "Other"), item().put("creator", "Other"),
            item().put("duration", 190000), item().put("license", "by"),
            item().put("license_url", "https://example.org/license"),
            item().put("url", "https://example.org/song.ogg"),
            item().put("url", url + "?token=abc"), item().put("mature", true))
        assertEquals(listOf(url), choices.map { it.url })
        assertEquals("Openverse · PDM", choices.single().source)
    }
    @Test fun rejectsMissingMetadataAndMalformedCatalog() {
        assertTrue(parse(item().put("duration", 0), item().put("category", "sound"),
            item().apply { remove("mature") }).isEmpty())
        assertTrue(LicensedAudioCatalog.parse("not json", "Artist", "Song", 120).isEmpty())
    }
}
