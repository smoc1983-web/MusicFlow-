package com.musicflow.app

import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class IptvM3uAndroidTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun urlImportFromMainTvTabAndInvalidSourceIsNotSaved() {
        val prior = loadIptvSources(context)
        val priorSelected = selectedIptvSource(context, prior)
        try {
            MockWebServer().use { server ->
                server.start(InetAddress.getByName("127.0.0.1"), 0)
                val origin = "http://127.0.0.1:" + server.port
                server.enqueue(MockResponse().setBody("<html>Not a playlist</html>"))
                server.enqueue(MockResponse().setBody("""
                    #EXTM3U
                    #EXTINF:-1 group-title="Тестовая категория",Тестовый эфир
                    https://example.org/live.m3u8
                """.trimIndent()))
                ui.onNodeWithText("ТВ").performClick()
                ui.onNodeWithText("Файл M3U").assertIsDisplayed()
                ui.onNodeWithText("Ссылка M3U").performClick()
                ui.onNode(hasSetTextAction() and hasText("Название")).performTextInput("Тестовый IPTV")
                val field = hasSetTextAction() and hasText("Прямая ссылка на M3U")
                ui.onNode(field).performTextReplacement(origin + "/first.m3u")
                ui.onNodeWithText("Добавить").performClick()
                assertEquals("invalid playlist URL must be fetched", "/first.m3u",
                    server.takeRequest(12, TimeUnit.SECONDS)?.path)
                ui.waitUntil(15_000) {
                    ui.onAllNodesWithText("Нужен список каналов", substring = true)
                        .fetchSemanticsNodes().isNotEmpty()
                }
                assertEquals(prior, loadIptvSources(context))
                ui.onNode(field).performTextReplacement(origin + "/second.m3u")
                ui.onNodeWithText("Добавить").performClick()
                assertEquals("valid playlist URL must be fetched", "/second.m3u",
                    server.takeRequest(12, TimeUnit.SECONDS)?.path)
                ui.waitUntil(15_000) {
                    loadIptvSources(context).any { it.name == "Тестовый IPTV" }
                }
                val category = ui.onAllNodesWithText("Тестовая категория")
                assertTrue("imported category must be visible",
                    category.fetchSemanticsNodes().indices.any { category[it].isDisplayed() })
            }
        } finally {
            saveIptvSources(context, prior)
            saveSelectedIptvSource(context, priorSelected)
        }
    }

    @Test fun localM3uIsCopiedToPrivateStorageAndDoesNotNeedOriginal() = runBlocking {
        val file = File.createTempFile("iptv", ".m3u", context.cacheDir)
        try {
            file.writeText("#EXTM3U\n#EXTINF:-1,Открытый эфир\nhttps://example.org/live.m3u8")
            val source = importLocalIptvPlaylist(context, Uri.fromFile(file))
            try {
                assertTrue(file.delete())
                assertEquals(IptvSourceKind.FILE, source.kind)
                assertEquals("Открытый эфир", fetchIptvSource(source).single().title)
            } finally {
                deleteLocalIptvSource(context, source)
            }
        } finally {
            file.delete()
        }
        Unit
    }
}
