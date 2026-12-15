package com.musicflow.app

import android.content.ComponentName
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TelevisionAndroidTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext
    private fun capture(name: String) {
        SystemClock.sleep(350)
        assertTrue(device.takeScreenshot(File(app.cacheDir,"tv-$name.png")))
    }
    private fun await(check: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 20000
        while (SystemClock.elapsedRealtime() < end) {
            if (ui.runOnUiThread(check)) return
            SystemClock.sleep(100)
        }
        assertTrue(ui.runOnUiThread(check))
    }
    @Test fun armPackageExplainsIncompatibleX86Bridge() {
        ui.waitForIdle()
        ui.onAllNodesWithText("Торренты").onFirst().performClick()
        ui.onNodeWithText("для x86", substring = true).assertIsDisplayed()
        capture("compatibility")
        device.pressBack()
        ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
    }

    @Test fun compressedEngineReadsPrivateVideo() {
        val expected = instrumentation.context.assets.open("cinema-single.mp4").use { it.readBytes() }
        TorrentVideoFixture(series = false).use { fixture ->
            fixture.share()
            val catalog = fixture.catalog
            GoTorrentPlaybackSession.start(app.cacheDir, catalog, catalog.files.single(), localOnly = true).use { session ->
                val data = ByteArray(expected.size)
                var position = 0
                while (position < data.size) {
                    val read = session.read(position.toLong(), data, position, data.size - position)
                    assertTrue(read > 0)
                    position += read
                }
                assertArrayEquals(expected, data)
            }
        }
    }

    @Test fun remoteAndMediaSession() {
        assertTrue(app.packageManager.hasSystemFeature("android.software.leanback"))
        ui.waitForIdle()
        capture("home")
        ui.onNodeWithText("Открыть чарт").assertIsFocused()
        device.pressDPadCenter()
        ui.waitForIdle()
        ui.onNodeWithText("Россия  ·  За неделю").assertIsDisplayed()
        ui.waitUntil(timeoutMillis = 18000) {
            ui.onAllNodesWithText("Загружаем чарт…").fetchSemanticsNodes().isEmpty()
        }
        capture("chart")
        device.pressBack()
        ui.waitForIdle()
        device.pressDPadRight()
        ui.onNodeWithText("Жанры").assertIsFocused()
        device.pressDPadCenter()
        ui.onNodeWithText("Поп").assertIsDisplayed()
        device.pressBack()
        ui.onNodeWithText("Моя музыка").assertIsDisplayed()
        device.pressBack()
        ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
        val file = File(app.cacheDir,"tv.wav")
        val n = 16000 * 60
        file.writeBytes(ByteBuffer.allocate(n+44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(n+36); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8000); putInt(16000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(n)
            repeat(n/2) { putShort((if (it%32 < 16) 500 else -500).toShort()) }
        }.array())
        val future = ui.runOnUiThread {
            MediaController.Builder(app,SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync()
        }
        val controller = future.get(15,TimeUnit.SECONDS)
        try {
            // The vinyl has a continuous frame clock while audio plays. Drive
            // Compose explicitly and wait on the real MediaSession separately.
            ui.mainClock.autoAdvance = false
            fun frames() {
                ui.mainClock.advanceTimeBy(300)
                ui.waitForIdle()
            }
            ui.runOnUiThread {
                controller.setMediaItem(MediaItem.Builder().setMediaId("local:tv")
                    .setUri(Uri.fromFile(file)).setMediaMetadata(MediaMetadata.Builder()
                        .setTitle("Северный свет").setArtist("Тест MusicFlow").build()).build())
                controller.prepare()
                controller.play()
            }
            await { controller.isPlaying && controller.currentPosition > 500 }
            frames()
            ui.onNodeWithText("Северный свет", substring = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            frames()
            device.pressDPadCenter()
            frames()
            capture("player")
            ui.onNodeWithContentDescription("Пауза").assertIsFocused()
            device.pressDPadCenter()
            await { !controller.playWhenReady }
            frames()
            val before = ui.runOnUiThread { controller.currentPosition }
            device.pressDPadUp()
            frames()
            device.pressDPadRight()
            await { controller.currentPosition >= before + 9500 }
            frames()
            device.pressDPadDown()
            frames()
            device.pressDPadCenter()
            await { controller.isPlaying }
            device.pressBack()
            frames()
            ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
        } finally {
            ui.runOnUiThread { controller.stop(); MediaController.releaseFuture(future) }
            ui.mainClock.advanceTimeBy(350)
            ui.mainClock.autoAdvance = true
            file.delete()
        }
    }
}
