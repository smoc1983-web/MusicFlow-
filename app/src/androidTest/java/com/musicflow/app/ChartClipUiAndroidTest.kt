package com.musicflow.app

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** The actual artwork/toggle components, local image and synthetic video. */
@OptIn(UnstableApi::class)
class ChartClipUiAndroidTest {
    @get:Rule val ui = createComposeRule()

    @Test fun coverAndClipAreExclusiveAndUnavailableHidesToggle() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val video = File.createTempFile("chart-ui-", ".mp4", context.cacheDir)
        val cover = File.createTempFile("chart-ui-", ".jpg", context.cacheDir)
        instrumentation.context.assets.open("cinema-pass.mp4").use { input ->
            video.outputStream().use { input.copyTo(it) }
        }
        instrumentation.context.assets.open("vinyl-cover.jpg").use { input ->
            cover.outputStream().use { input.copyTo(it) }
        }
        val mode = mutableStateOf(ChartClipUi(available = true))
        val playerRef = AtomicReference<ExoPlayer>()
        val rendered = AtomicInteger()
        ui.setContent {
            val local = LocalContext.current
            val player = remember { ExoPlayer.Builder(local).build() }
            val angle = remember { mutableFloatStateOf(0f) }
            DisposableEffect(player) {
                playerRef.set(player)
                player.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { rendered.incrementAndGet() }
                })
                player.volume = 0f
                player.repeatMode = Player.REPEAT_MODE_ONE
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(video)))
                player.prepare()
                player.play()
                onDispose { player.release() }
            }
            MaterialTheme {
                CompositionLocalProvider(LocalMusicFlowPalette provides musicFlowPalette(MusicFlowStyle.CHRISTMAS_FIREPLACE)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        ChartClipArtwork(player, mode.value, Uri.fromFile(cover).toString(), angle, 150.dp, false)
                        ChartClipToggle(mode.value) { mode.value = mode.value.copy(enabled = it) }
                    }
                }
            }
        }
        try {
            ui.onNodeWithTag("chart-clip-cover").assertIsDisplayed()
            ui.onNodeWithTag("chart-clip-video").assertDoesNotExist()
            ui.onNodeWithTag("chart-clip-toggle").assertIsOff()
            ui.waitUntil(20_000) {
                ui.runOnIdle { playerRef.get()?.isPlaying == true }
            }
            ui.onNodeWithTag("chart-clip-toggle").performClick()
            ui.onNodeWithTag("chart-clip-video").assertIsDisplayed()
            ui.onNodeWithTag("chart-clip-cover").assertDoesNotExist()
            ui.waitUntil(20_000) { rendered.get() > 0 }
            ui.onNodeWithTag("chart-clip-toggle").performClick()
            ui.onNodeWithTag("chart-clip-cover").assertIsDisplayed()
            ui.onNodeWithTag("chart-clip-video").assertDoesNotExist()
            ui.runOnIdle {
                assertEquals(Uri.fromFile(video), playerRef.get().currentMediaItem?.localConfiguration?.uri)
                assertTrue(playerRef.get().playWhenReady)
                mode.value = ChartClipUi()
            }
            ui.onNodeWithTag("chart-clip-toggle").assertDoesNotExist()
            ui.runOnIdle { mode.value = ChartClipUi(canSearch = true) }
            ui.onNodeWithTag("chart-clip-toggle").assertIsOff()
        } finally {
            // The composable owns the player. Release it before deleting fixtures.
            ui.runOnIdle { playerRef.get()?.stop() }
            video.delete()
            cover.delete()
        }
    }
}
