package com.musicflow.app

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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TorrentRemoteAndroidTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val opens = AtomicInteger()
    private val large = mutableStateOf(false)
    private val selected = mutableStateOf<TorrentMediaFile?>(null)
    private val mutex = Mutex()

    private fun launch(catalog: TorrentCatalog, failFirst: Boolean = false, stall: java.util.concurrent.CountDownLatch? = null) {
        ui.runOnIdle {
            selected.value = catalog.files.first()
            ui.activity.setContent {
                val palette = musicFlowPalette(if (catalog.multiFile) MusicFlowStyle.CHRISTMAS_FIREPLACE
                    else MusicFlowStyle.OBSIDIAN_GLASS)
                val density = LocalDensity.current
                MaterialTheme(colorScheme = darkColorScheme(primary = palette.accent)) {
                    CompositionLocalProvider(LocalMusicFlowPalette provides palette,
                        LocalDensity provides Density(density.density, if (large.value) 1.5f else 1f)) {
                        Box(Modifier.fillMaxSize().background(palette.background).statusBarsPadding().navigationBarsPadding()) {
                            if (palette.isFestive) ChristmasRoomBackground()
                            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                                selected.value?.let { file ->
                                    TorrentVideoHost(catalog, file, mutex,
                                        onSelect = { selected.value = it }, onCatalog = { selected.value = null },
                                        onDownload = { TorrentDownloads.start(context, catalog, listOf(file)) },
                                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                        open = {
                                            if (opens.incrementAndGet() == 1 && failFirst) error("Controlled failure")
                                            val session = GoTorrentPlaybackSession.start(context.cacheDir, catalog, it, localOnly = true)
                                            if (stall == null) session else StalledRead(session, stall)
                                        })
                                }
                                CompositionLocalProvider(LocalDensity provides cinemaNavigationDensity(true)) {
                                    MusicFlowPrimaryNavigation(9) {}
                                }
                            }
                        }
                    }
                }
            }
        }
        await(hasText("К каталогу"))
    }

    private fun await(matcher: SemanticsMatcher) {
        ui.waitUntil(45_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun position(): Int {
        val node = ui.onAllNodesWithTag("cinema-position").fetchSemanticsNodes().firstOrNull() ?: return -1
        return node.config[SemanticsProperties.Text].first().text.split(":").fold(0) { n, part -> 60 * n + part.toInt() }
    }
    private fun pause() {
        await(hasText("Идёт просмотр"))
        ui.waitUntil(20_000) { position() >= 1 }
        ui.onNodeWithContentDescription("Пауза видео").performClick()
        await(hasText("Пауза"))
    }
    private fun shot(name: String) {
        ui.waitForIdle()
        SystemClock.sleep(500)
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.cacheDir, "torrent-$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        image.recycle()
    }
    private fun press(label: String) { ui.onNodeWithText(label).performScrollTo().performClick() }
    private fun back() {
        androidx.test.uiautomator.UiDevice.getInstance(instrumentation).pressBack()
        ui.waitForIdle()
    }

    @Test fun seriesWithRealPeerAndSave(): Unit = TorrentVideoFixture(true).use { fixture ->
        val catalog = fixture.catalog
        fixture.share()
        val consent = TorrentPreferences.hasConsent(context)
        val resume = TrackResumeSettings.enabled(context)
        try {
            TorrentPreferences.setConsent(context, true)
            TrackResumeSettings.setEnabled(context, true)
            launch(catalog)
            pause()
            ui.onNodeWithText("Пред.").assertIsNotEnabled()
            ui.onNodeWithText("Субтитры").assertExists()
            ui.onNodeWithText("Озвучка").assertExists()
            ui.onNodeWithText("Качество:", substring = true).assertDoesNotExist()
            shot("series")
            ui.onNodeWithText("Загрузки").performScrollTo()
            shot("actions")
            val start = position()
            press("+15 с")
            val saved = position()
            assertEquals(start + 15, saved)
            await(hasText("Пауза"))
            press("О потоке")
            await(hasText("Движок", substring = true))
            shot("info")
            back()
            press("Серии 1 из 4")
            await(hasContentDescription("Текущий файл"))
            shot("files")
            ui.onNodeWithContentDescription("На уровень выше").performClick()
            ui.onNodeWithText("Spring").performClick()
            ui.onNodeWithText("S02E02.mp4").assertExists()
            back()
            assertEquals(1, opens.get())
            assertEquals(saved, position())
            ui.onNodeWithContentDescription("На весь экран").performClick()
            await(hasContentDescription("Мини-плеер"))
            ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            ui.onNodeWithContentDescription("Мини-плеер").performClick()
            ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            await(hasText("Пауза"))
            assertEquals(saved, position())
            assertEquals(1, opens.get())
            press("След.")
            await(hasText("Серии 2 из 4"))
            pause()
            press("Серии 2 из 4")
            ui.onNodeWithContentDescription("На уровень выше").performClick()
            ui.onNodeWithText("Spring").performClick()
            ui.onNodeWithText("S02E02.mp4").performClick()
            await(hasText("Серии 4 из 4"))
            ui.onNodeWithText("След.").assertIsNotEnabled()
            pause()
            press("Пред.")
            await(hasText("Серии 3 из 4"))
            pause()
            ui.onNodeWithText("К каталогу").performClick()
            ui.runOnIdle { assertNull(selected.value); selected.value = catalog.files.first() }
            pause()
            assertTrue(position() >= saved)
            val transfer = fixture.holdNextAnnounce()
            try {
                press("Скачать серию")
                press("Загрузки")
                await(hasText("Загрузки торрентов"))
                await(hasText("Отменить загрузку"))
                shot("transfer")
            } finally { transfer.countDown() }
            ui.waitUntil(65_000) { TorrentDownloads.status.value?.running == false }
            await(hasText("Файл сохранён"))
            ui.onNodeWithText("Здесь пока нет загруженных файлов.").assertDoesNotExist()
            shot("downloads")
            assertTrue(TorrentDownloads.status.value?.message, savedTorrentVideo(context, catalog, catalog.files.first()))
            ui.onNodeWithContentDescription("Вернуться к фильму").performClick()
            await(hasText("Скачано"))
            ui.onNodeWithText("Скачать серию").assertDoesNotExist()
            back()
            ui.waitUntil(10_000) { selected.value == null }
            TrackResumeSettings.setEnabled(context, false)
            ui.runOnIdle { selected.value = catalog.files.first() }
            pause()
            assertTrue(position() < saved)
            ui.onNodeWithText("Скачать серию").assertDoesNotExist()
            ui.onNodeWithText("К каталогу").performClick()
        } finally {
            TorrentPreferences.setConsent(context, consent)
            TrackResumeSettings.setEnabled(context, resume)
        }
    }

    @Test fun fullscreenSeriesSwitchKeepsLandscape(): Unit = TorrentVideoFixture(true).use { fixture ->
        fixture.share()
        launch(fixture.catalog)
        pause()
        ui.onNodeWithContentDescription("На весь экран").performClick()
        ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        await(hasContentDescription("Мини-плеер"))
        ui.onNodeWithContentDescription("Предыдущая серия").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Следующая серия").performClick()
        await(hasText("Серии 2 из 4"))
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, context.resources.configuration.orientation)
        assertEquals(2, opens.get())
        ui.onNodeWithContentDescription("Мини-плеер").performClick()
        ui.waitUntil(15_000) { context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        pause()
        ui.onNodeWithText("Серии 2 из 4").assertIsDisplayed()
        ui.onNodeWithContentDescription("Предыдущая серия").performClick()
        await(hasText("Серии 1 из 4"))
        pause()
        ui.onNodeWithText("К каталогу").performClick()
    }

    @Test fun singleFileFailureAndRetry(): Unit = TorrentVideoFixture(false).use { fixture ->
        fixture.share()
        launch(fixture.catalog, failFirst = true)
        await(hasText("Не удалось запустить"))
        ui.onNodeWithTag("cinema-scrubber").assertIsNotEnabled()
        ui.onNodeWithTag("cinema-duration").assertTextEquals("—:—")
        shot("failure")
        press("Повторить")
        pause()
        assertEquals(2, opens.get())
        listOf("Пред.", "След.", "Озвучка", "Субтитры").forEach { ui.onNodeWithText(it).assertDoesNotExist() }
        ui.onNodeWithText("Скачать фильм").assertExists()
        shot("single")
        ui.runOnIdle { large.value = true }
        ui.onNodeWithText("Загрузки").performScrollTo()
        val nav = ui.onNodeWithTag("primary-navigation").fetchSemanticsNode().boundsInRoot
        val buttons = listOf("Скачать фильм", "Загрузки").map {
            ui.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertFalse(buttons[0].overlaps(buttons[1]))
        assertTrue(buttons.last().bottom <= nav.top)
        shot("large")
        ui.onNodeWithText("К каталогу").performClick()
    }

    // Stall a real Media3 read after the first few seconds. Progress at the peer
    // can already be 100% while the decoder is still waiting for the next block.
    private class StalledRead(val inner: TorrentMediaSession, val gate: java.util.concurrent.CountDownLatch) :
        TorrentMediaSession {
        override val media = inner.media
        override val uri = inner.uri
        override val sourceKey = inner.sourceKey
        override fun stats() = inner.stats()
        override fun close() { gate.countDown(); inner.close() }
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= 170_000L) gate.await(35, java.util.concurrent.TimeUnit.SECONDS)
            return inner.read(position, buffer, offset, length)
        }
    }

    @Test fun rebufferAndRecover() = TorrentVideoFixture(true).use { fixture ->
        fixture.share()
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            launch(fixture.catalog, stall = gate)
            await(hasText("Идёт просмотр"))
            await(hasText("Буферизация"))
            shot("buffer")
        } finally { gate.countDown() }
        await(hasText("Идёт просмотр"))
        assertEquals(1, opens.get())
        ui.onNodeWithText("К каталогу").performClick()
        Unit
    }

    @Test fun noPeersOffersRetry(): Unit = TorrentVideoFixture(false).use { fixture ->
        launch(fixture.catalog)
        await(hasText("Ищем источники"))
        await(hasText("Повторить"))
        ui.onNodeWithText("+15 с").assertIsNotEnabled()
        shot("waiting")
        ui.onNodeWithText("К каталогу").performClick()
    }
}
