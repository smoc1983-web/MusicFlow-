package com.musicflow.app

import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MobileParityAndroidTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private fun capture(name: String) {
        SystemClock.sleep(350)
        assertTrue(UiDevice.getInstance(instrumentation).takeScreenshot(File(app.cacheDir,"phone-$name.png")))
    }
    private fun videoFile() = File(app.cacheDir,"phone-fixture.mp4").apply {
        writeBytes(instrumentation.context.assets.open("cinema-single.mp4").use { it.readBytes() })
    }
    private fun await(condition: () -> Boolean) {
        ui.waitUntil(20000) { ui.runOnUiThread(condition) }
    }
    @Test fun galleryPreviewsBeforeApplyingAndCancels() {
        val prefs = app.getSharedPreferences("musicflow",0)
        fun openPicker() {
            ui.onNodeWithContentDescription("Настройки").performClick()
            ui.onNodeWithText("Оформление").performClick()
        }
        fun picture(tag: String) = ui.waitUntil(10000) {
            ui.onAllNodesWithTag(tag,useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        picture("mobile-scene")
        val old = prefs.getString("ui_theme",null)
        val styles = MusicFlowStyle.entries
        for (style in styles) {
            openPicker()
            val before = prefs.getString("ui_theme",null)
            ui.onNodeWithTag("choice-" + style.scene).performScrollTo().performClick()
            picture("preview-" + style.scene)
            assertEquals(before,prefs.getString("ui_theme",null))
            if (style == styles.first()) {
                capture("picker")
                ui.onNodeWithText("Отмена").performClick()
                assertEquals(old,prefs.getString("ui_theme",null))
                openPicker()
                ui.onNodeWithTag("choice-" + style.scene).performScrollTo().performClick()
            }
            ui.onNodeWithText("Применить").performClick()
            ui.waitUntil(5000) { prefs.getString("ui_theme",null) == style.name }
            picture("mobile-scene")
            capture(style.scene)
        }
    }

    @Test fun expiredLiveUsesOnlyMatchingBackupAndReleasesOnMusic() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val file = videoFile()
        val expired = TvChannel("1","Канал","",null,"https://invalid.invalid/a?expire=1","one")
        val unrelated = expired.copy(id="2",epgId="different",streamUrl="https://invalid.invalid/b")
        val backup = expired.copy(id="3",streamUrl=Uri.fromFile(file).toString())
        val player = ui.runOnUiThread { ExoPlayer.Builder(app).build() }
        val recovery = MobileLivePlayback(app,player,scope)
        try {
            ui.runOnUiThread {
                TvPlaybackHandoff.set(listOf(expired,unrelated,backup),expired,"mock")
                player.addListener(recovery)
                player.setMediaItem(MediaItem.Builder().setMediaId("ruvideo:1").setUri(expired.streamUrl).build())
            }
            await { player.isPlaying }
            ui.runOnUiThread {
                assertEquals(backup.streamUrl,player.currentMediaItem?.localConfiguration?.uri.toString())
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                assertNull(MobileLivePlayback.current)
            }
        } finally {
            ui.runOnUiThread { TvPlaybackHandoff.clear(); recovery.close(); player.release() }
            scope.cancel()
            file.delete()
        }
    }
    @Test fun missingAudioReachesClipOnceAndSkipsSafely() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
        val audio = java.util.concurrent.atomic.AtomicInteger()
        val clips = java.util.concurrent.atomic.AtomicInteger()
        val file = videoFile()
        val songs = TvSongLookup(scope) { _,_ -> audio.incrementAndGet() }
        val uri = ChartPlaylistQueue.uri(TopSong("Song","Artist",0))
        val failed = MediaItem.Builder().setMediaId("chart:fixture").setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Song").setArtist("Artist")
                .setExtras(android.os.Bundle().apply {
                    putBoolean(MUSIC_CHART_PLAYLIST,true)
                    putString(MUSIC_STREAMS,encodeStreams(listOf(MusicStream("chart:fixture",uri))))
                }).build()).build()
        val next = MediaItem.Builder().setMediaId("local:next").setUri(Uri.fromFile(file)).build()
        val player = ui.runOnUiThread {
            androidx.media3.exoplayer.ExoPlayer.Builder(app)
                .setMediaSourceFactory(musicPlaybackSourceFactory(app,scope,songs)).build()
        }
        try {
            ui.runOnUiThread {
                player.addListener(MusicPlaybackRecovery(player,scope,app,songs) { _,_,_ ->
                    clips.incrementAndGet()
                    null
                })
                player.setMediaItems(listOf(failed,next))
                player.prepare()
                player.play()
            }
            await { player.currentMediaItemIndex == 1 && player.isPlaying }
            assertEquals(1,audio.get())
            assertEquals(1,clips.get())
        } finally {
            ui.runOnUiThread { player.release() }
            scope.cancel()
            file.delete()
        }
    }
}
