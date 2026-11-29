package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class OfficialTrackPageTest {
    @Test fun keepsCatalogTrackPage() {
        assertEquals("https://zaycev.net/pages/123/123456.shtml",
            OfficialTrackPage.zaycev("/pages/123/123456.shtml"))
    }
    @Test fun rejectsExternalAndMalformedPages() {
        for (path in listOf(null, "https://other.example/pages/123/123456.shtml",
            "//other.example/pages/123/123456.shtml", "/pages/123/123456.shtml?token=a",
            "/pages/../123456.shtml")) assertNull(OfficialTrackPage.zaycev(path))
    }
}
