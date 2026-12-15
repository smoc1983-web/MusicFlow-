package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class GenrePagingAndroidTest {
    @get:Rule val ui = createComposeRule()
    private val checks = AtomicInteger()
    private val second = AtomicInteger()

    private fun fixture(url: String, card: Boolean): Document {
        if (card) {
            val id = url.substringAfterLast('/').substringBefore('.').toInt()
            checks.incrementAndGet()
            val genre = if (id in 4..24) "pop" else "rock"
            return Jsoup.parse("""<link rel="canonical" href="$url"><main><article>
                <div>Жанр: <a href="/genres/$genre/index.html">$genre</a></div></article></main>""")
        }
        if (!url.contains("/genres/rock/")) return Jsoup.parse("<main></main>")
        val first = !url.endsWith("?page=2")
        if (!first) second.incrementAndGet()
        val numbers = if (first) 1..36 else 36..48
        val rows = numbers.joinToString("") { id ->
            """<article itemtype="MusicRecording"><link itemprop="url" href="/pages/10/$id.shtml">
                <meta itemprop="name" content="Песня $id">
                <meta itemprop="thumbnailUrl" content="https://art.invalid/mzstatic.com/1200x1200.jpg">
                <span itemprop="byArtist"><meta itemprop="name" content="Группа"></span></article>"""
        }
        val next = if (first) """<a href="/genres/rock/index.html?page=2">2</a>""" else ""
        return Jsoup.parse("""<link rel="canonical" href="${GenrePage.url("rock",1)}">
            <main><h2>Треки в жанре</h2><section>$rows</section>$next</main>""")
    }

    @Test fun buttonThenForwardScrollAppendWithoutDuplicatesOrReturningToTop() {
        var played = emptyList<HomeSong>()
        ui.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                MusicHomeScreen({}, { _, queue -> played = queue }, { _, _ -> }, null, null,
                    Modifier.fillMaxWidth().height(580.dp), loadPage = { url, card -> fixture(url, card) })
            }
        }
        ui.onNodeWithText("Жанры").performClick()
        ui.onNodeWithText("Рок").performClick()
        ui.waitUntil(15_000) {
            ui.onAllNodesWithText("Загрузить ещё треки").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(24, checks.get())
        ui.onNodeWithText("Песня 1").assertIsDisplayed()
        ui.onNodeWithText("Загрузить ещё треки").performClick()
        ui.waitUntil(15_000) { checks.get() == 36 }
        ui.waitForIdle()
        assertEquals(0, second.get())
        val list = ui.onNodeWithTag("music-home-list")
        repeat(4) {
            if (second.get() == 0) list.performTouchInput { swipeUp() }
        }
        ui.waitUntil(15_000) { checks.get() == 48 }
        ui.waitForIdle()
        assertEquals(1, second.get())
        ui.onNodeWithText("Песня 1").assertIsNotDisplayed()
        list.performScrollToNode(hasText("Все треки загружены"))
        ui.onNodeWithText("Песня 48").performClick()
        ui.runOnIdle {
            assertEquals((1..3).toList() + (25..48).toList(),
                played.map { it.title.substringAfter(" ").toInt() })
        }
    }
}
