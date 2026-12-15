package com.musicflow.app

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real PlaybackService + media-session transport, display-off for at least 30 seconds. */
@RunWith(AndroidJUnit4::class)
class ChartClipServiceBackgroundAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<Result<T>>()
        instrumentation.runOnMainSync { result.set(runCatching { block() }) }
        return result.get().getOrThrow()
    }
    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 25_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (main(condition)) return
            SystemClock.sleep(150)
        }
        assertTrue("MediaSession state did not change", main(condition))
    }

    @Test fun chartAudioSurvivesLockAndMediaSessionCommands() {
        MusicFlowSleepTimerStore.cancel(app)
        val wave = createTestWave(app.cacheDir)
        val future = main { MediaController.Builder(app,
            SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync() }
        val device = UiDevice.getInstance(instrumentation)
        try {
            val controller = future.get(30L, TimeUnit.SECONDS)
            val activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            // Single-letter artist is deliberately unsearchable: stable local audio, no external traffic.
            fun item(id: String, title: String) = MediaItem.Builder().setMediaId(id)
                .setUri(Uri.fromFile(wave))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("X")
                    .setExtras(Bundle().apply { putBoolean(MUSIC_CHART_PLAYLIST, true) }).build()).build()
            main {
                controller.setMediaItems(listOf(item("chart:lock-a", "Fixture A"),
                    item("chart:lock-b", "Fixture B")), 0, 0L)
                controller.prepare()
                controller.play()
            }
            await { controller.isPlaying }
            moveActivityToBackground(activity, instrumentation, device)
            val before = main { controller.currentPosition }
            device.sleep()
            try {
                verifyDisplayOff(app)
                Thread.sleep(32_000L)
                assertTrue(main { controller.isPlaying && controller.currentPosition >= before + 25_000L })
                assertNull(main { controller.playerError })
            } finally { device.wakeUp() }
            device.executeShellCommand("cmd media_session dispatch pause")
            await { !controller.playWhenReady }
            device.executeShellCommand("cmd media_session dispatch next")
            await { controller.currentMediaItemIndex == 1 }
            device.executeShellCommand("cmd media_session dispatch play")
            await { controller.isPlaying }
            assertFalse(main { ChartClipPlayback.ui.value.enabled })
            assertFalse(main { ChartClipPlayback.ui.value.available })
        } finally {
            runCatching { val controller = future.get(2L, TimeUnit.SECONDS); main {
                controller.stop(); controller.clearMediaItems()
            } }
            main { MediaController.releaseFuture(future) }
            wave.delete()
        }
    }
}
