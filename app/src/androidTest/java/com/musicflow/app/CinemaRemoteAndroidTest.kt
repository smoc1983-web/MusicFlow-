package com.musicflow.app

import android.app.DownloadManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Only synthetic films. Exercise the real inline player, Android video surface and download library. */
class CinemaRemoteAndroidTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val title = "Последний свет за перевалом"
    private val large = mutableStateOf(false)
    private val closed = mutableStateOf(false)

    private fun open(url: String, local: Boolean, episodes: List<CinemaTitle> = emptyList()) {
        ui.runOnIdle {
            ui.activity.setContent {
                val palette = musicFlowPalette(MusicFlowStyle.CHRISTMAS_FIREPLACE)
                val density = LocalDensity.current
                MaterialTheme(colorScheme = darkColorScheme(primary = palette.accent)) {
                    CompositionLocalProvider(
                        LocalMusicFlowPalette provides palette,
                        LocalDensity provides Density(density.density, if (large.value) 1.5f else 1f)
                    ) {
                        Box(Modifier.fillMaxSize().background(palette.background).statusBarsPadding().navigationBarsPadding()) {
                            ChristmasRoomBackground()
                            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                                var current by remember { mutableStateOf(episodes.firstOrNull()) }
                                if (!closed.value) CinemaNativeInlinePlayer(
                                    title = title,
                                    displayTitle = if (large.value) "$title. Долгая дорога через северные горы к далёкому озеру" else title,
                                    genre = if (local) null else "Драма  •  Приключения",
                                    sourceKey = current?.key ?: ("remote-test-" + url.hashCode()),
                                    streamUrl = current?.streamUrl ?: url, localFile = local, modifier = Modifier.weight(1f),
                                    seriesShow = current?.let { CinemaTvShow(7, title, "", 1, null) },
                                    seriesCurrent = current, seriesEpisodes = episodes,
                                    episodeSubtitle = current?.let(CinemaEpisodeVariantsPolicy::playerSubtitle),
                                    onEpisodeSelected = { current = it },
                                    onClose = { closed.value = true }
                                )
                                CompositionLocalProvider(LocalDensity provides cinemaNavigationDensity(true)) {
                                    MusicFlowPrimaryNavigation(7) {}
                                }
                            }
                        }
                    }
                }
            }
        }
        await(hasText("К каталогу"))
        ui.waitUntil(45_000) { position() >= 1 }
        ui.onNodeWithContentDescription("Пауза видео").performClick()
        await(hasContentDescription("Воспроизвести видео"))
        if (episodes.isEmpty()) {
            ui.onNodeWithContentDescription("Следующая серия").assertDoesNotExist()
            ui.onNodeWithContentDescription("Предыдущая серия").assertDoesNotExist()
        }
        ui.onNodeWithContentDescription("Закрыть плеер").assertDoesNotExist()
        ui.onNodeWithText("Позиция:", substring = true).assertDoesNotExist()
    }

    private fun await(matcher: SemanticsMatcher) {
        ui.waitUntil(30_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun position(): Int {
        val label = ui.onNodeWithTag("cinema-position").fetchSemanticsNode()
            .config[SemanticsProperties.Text].first().text
        return label.split(":").fold(0) { n, part -> 60 * n + part.toInt() }
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        SystemClock.sleep(450)
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.cacheDir, "cinema-$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        image.recycle()
    }

    private fun belowNavigationCheck() {
        val nav = ui.onNodeWithTag("primary-navigation").fetchSemanticsNode().boundsInRoot
        val downloads = ui.onNodeWithText("Загрузки").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(downloads.bottom <= nav.top)
    }

    @Test fun twoTracksPlayOverHttpWithoutExternalNetwork() {
        val content = instrumentation.context.assets.open("cinema-pass.mp4").use { it.readBytes() }
        okhttp3.mockwebserver.MockWebServer().use { server ->
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                    val range = request.getHeader("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull()
                    val offset = range ?: 0
                    if (offset !in content.indices) return okhttp3.mockwebserver.MockResponse().setResponseCode(416)
                    val response = okhttp3.mockwebserver.MockResponse().setHeader("Content-Type","video/mp4")
                        .setHeader("Accept-Ranges","bytes")
                    if (range != null) response.setResponseCode(206)
                        .setHeader("Content-Range", "bytes $offset-${content.lastIndex}/${content.size}")
                    return response.setBody(okio.Buffer().write(content,offset,content.size-offset))
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            open("http://127.0.0.1:${server.port}/cinema-pass.mp4", false)
            await(hasText("Озвучка"))
            ui.onNodeWithText("Субтитры").assertIsDisplayed()
            assertTrue(server.requestCount > 0)
        }
    }

    @Test fun onlineTwoTracksAndDownload() {
        val revision = requireNotNull(InstrumentationRegistry.getArguments().getString("fixtureRevision"))
        require(revision.matches(Regex("[a-f0-9]{40}")))
        val url = "https://raw.githubusercontent.com/smoc1983-web/MusicFlow-/$revision/app/src/androidTest/assets/cinema-pass.mp4"
        open(url, false)
        await(hasText("Озвучка"))
        ui.onNodeWithText("Субтитры").assertIsDisplayed()
        belowNavigationCheck()
        shot("remote")
        val paused = position()
        SystemClock.sleep(1150)
        assertEquals(paused, position())
        ui.onNodeWithText("+15 с").performClick()
        assertEquals(paused + 15, position())
        ui.onNodeWithText("−5 с").performClick()
        assertEquals(paused + 10, position())
        ui.onNodeWithTag("cinema-scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(0.4f) }
        assertTrue(position() in 17..19)
        ui.onNodeWithText("Качество: Авто").performClick()
        ui.onNodeWithText("540p", substring = true).performClick()
        ui.onNodeWithText("Озвучка").performClick()
        ui.onNodeWithText("English").performClick()
        ui.onNodeWithText("Субтитры").performClick()
        fun subtitleState() = ui.onNodeWithText("Субтитры").fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        val subtitles = subtitleState()
        val before = position()
        ui.onNodeWithContentDescription("На весь экран").performClick()
        await(hasContentDescription("Мини-плеер"))
        ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        ui.onNodeWithContentDescription("Мини-плеер").performClick()
        ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        await(hasText("Качество: 540p"))
        assertEquals(before, position())
        assertEquals(subtitles, subtitleState())
        assertEquals("English", ui.onNodeWithText("Озвучка").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        ui.onNodeWithText("Скачать").performScrollTo().performClick()
        await(hasText("Качество скачивания видео"))
        ui.waitUntil(30_000) {
            ui.onAllNodes(hasText("Скачать") and hasAnyAncestor(isDialog()) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(hasText("Скачать") and hasAnyAncestor(isDialog())).performClick()
        ui.waitUntil(15_000) { ui.onAllNodesWithText("Качество скачивания видео").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Загрузки").performScrollTo().performClick()
        await(hasText("Загрузки · ход скачивания"))
        val manager = context.getSystemService(DownloadManager::class.java)
        ui.waitUntil(60_000) {
            manager.query(DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL)).use { cursor ->
                var found = false
                while (cursor.moveToNext()) {
                    if (cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)) == url) found = true
                }
                found
            }
        }
        await(hasText("Файл в папке Загрузки/MusicFlow", substring = true))
        shot("downloads")
        ui.onNodeWithContentDescription("Вернуться к фильму").performClick()
        ui.runOnIdle { large.value = true }
        ui.onNodeWithText("Загрузки").performScrollTo()
        belowNavigationCheck()
        val actions = listOf("Озвучка", "Субтитры", "Качество: 540p", "Скачать", "Загрузки")
            .map { ui.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        actions.forEachIndexed { index, a ->
            actions.drop(index + 1).forEach { b -> assertFalse("Overlapping controls", a.overlaps(b)) }
        }
        shot("large")
    }

    @Test fun switchEpisodesWithoutOpeningList() {
        fun clip(name: String): String {
            val file = File(context.cacheDir, name)
            instrumentation.context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
            return android.net.Uri.fromFile(file).toString()
        }
        val single = clip("cinema-single.mp4")
        val twoTracks = clip("cinema-pass.mp4")
        val episodes = (1..3).map { n ->
            CinemaTitle("part$n", "episode-test", title, CinemaKind.SERIES, null, "", null, "",
                if (n == 2) twoTracks else single, emptyList(), "", tvShowId = 7,
                seasonNumber = 1, episodeNumber = n)
        }
        open(single, false, episodes)
        fun next() = ui.onNodeWithContentDescription("Следующая серия")
        fun previous() = ui.onNodeWithContentDescription("Предыдущая серия")
        previous().assertIsNotEnabled()
        val before = position()
        ui.onNodeWithText("+15 с").performClick()
        assertEquals(before + 15, position())
        ui.onNodeWithText("1 сезон • 1 серия", substring = true).assertExists()
        next().assertIsDisplayed().performClick()
        await(hasText("1 сезон • 2 серия", substring = true))
        await(hasText("Озвучка"))
        ui.waitUntil(20_000) { position() >= 1 }
        ui.onNodeWithContentDescription("Пауза видео").performClick()
        await(hasContentDescription("Воспроизвести видео"))
        ui.onNodeWithText("Выберите сезон").assertDoesNotExist()
        ui.onNodeWithContentDescription("Закрыть список").assertDoesNotExist()
        shot("episodes")
        ui.onNodeWithContentDescription("На весь экран").performClick()
        ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        await(hasContentDescription("Мини-плеер"))
        shot("episodes-wide")
        next().performClick()
        await(hasText("1 сезон • 3 серия", substring = true))
        next().assertIsNotEnabled()
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, context.resources.configuration.orientation)
        ui.onNodeWithContentDescription("Мини-плеер").performClick()
        ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        await(hasText("00:25"))
        ui.onNodeWithText("Озвучка").assertDoesNotExist()
        ui.runOnIdle { large.value = true }
        previous().performScrollTo().assertIsDisplayed().performClick()
        await(hasText("Озвучка"))
        ui.onNodeWithText("1 сезон • 2 серия", substring = true).assertExists()
        ui.onNodeWithText("Сезоны и серии").performScrollTo().performClick()
        await(hasContentDescription("Закрыть список"))
    }

    @Test fun localSingleTrackAndLongTitle() {
        val file = File(context.cacheDir, "cinema-single.mp4")
        instrumentation.context.assets.open(file.name).use { input -> file.outputStream().use { input.copyTo(it) } }
        open(android.net.Uri.fromFile(file).toString(), true)
        ui.onNodeWithText("Скачать").assertDoesNotExist()
        ui.onNodeWithText("Озвучка").assertDoesNotExist()
        ui.onNodeWithText("Субтитры").assertDoesNotExist()
        ui.onNodeWithText("Качество:", substring = true).assertDoesNotExist()
        ui.runOnIdle { large.value = true }
        ui.onNodeWithText("Долгая дорога", substring = true).assertIsDisplayed()
        shot("local")
        ui.onNodeWithText("Загрузки").performScrollTo()
        belowNavigationCheck()
        ui.onNodeWithText("К каталогу").performClick()
        ui.runOnIdle { assertTrue(closed.value) }
    }
}
