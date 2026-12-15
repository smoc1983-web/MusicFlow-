package com.musicflow.app

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Real Media3 switching with local synthetic WAV/MP4; no external provider. */
@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class ChartClipPlaybackAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val candidate = ChartClipSource.candidate("ICEGERGERT, A-THIS 52", "Не виновен")!!

    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<Result<T>>()
        instrumentation.runOnMainSync { result.set(runCatching { block() }) }
        return result.get().getOrThrow()
    }

    private fun await(condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < end) {
            if (main(condition)) return
            SystemClock.sleep(100)
        }
        assertTrue("Timed out waiting for clip playback", main(condition))
    }

    private fun withPlayer(clipExists: Boolean = true, probe: suspend (ChartClipSource.Candidate) -> Boolean = { true },
        check: (ExoPlayer, String, String) -> Unit) {
        val wave = createTestWave(context.cacheDir)
        val video = File.createTempFile("chart-proof-", ".mp4", context.cacheDir)
        if (clipExists) instrumentation.context.assets.open("cinema-pass.mp4").use { input ->
            video.outputStream().use { input.copyTo(it) }
        } else video.delete()
        val audioUri = Uri.fromFile(wave).toString()
        val clipUri = Uri.fromFile(video).toString()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val player = main { ExoPlayer.Builder(context).build().apply { volume = 0f } }
        val modes = ChartClipPlayback(context, player, scope,
            discoverOverride = { artist, title -> ChartClipSource.candidate(artist, title) },
            probeOverride = probe, uriFor = { clipUri }, clipMimeType = MimeTypes.VIDEO_MP4)
        fun item(id: String, artist: String, title: String) = MediaItem.Builder()
            .setMediaId(id).setUri(audioUri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist)
                .setExtras(Bundle().apply { putBoolean(MUSIC_CHART_PLAYLIST, true) }).build()).build()
        try {
            main {
                modes.attach()
                player.setMediaItems(listOf(
                    item("chart:fixture-a", candidate.artist, candidate.title),
                    item("chart:fixture-b", "Другой", "Без клипа")), 0, 0L)
                player.prepare()
                player.play()
            }
            await { player.isPlaying && ChartClipPlayback.ui.value.available }
            check(player, audioUri, clipUri)
        } finally {
            main { modes.detach(); scope.cancel(); player.release() }
            wave.delete()
            video.delete()
        }
    }

    @Test fun audioStartsThenClipContinuesFromSeekAndNextResetsMode() = withPlayer { player, audioUri, clipUri ->
        assertFalse(main { ChartClipPlayback.ui.value.enabled })
        assertEquals(audioUri, main { player.currentMediaItem?.localConfiguration?.uri.toString() })
        main { player.seekTo(1_500L) }
        await { player.isPlaying && player.currentPosition >= 1_500L }
        main { ChartClipPlayback.toggle(true) }
        await { ChartClipPlayback.ui.value.enabled && !ChartClipPlayback.ui.value.checking &&
            player.isPlaying && player.currentMediaItem?.localConfiguration?.uri.toString() == clipUri }
        assertTrue(main { player.currentPosition >= 1_300L })
        val before = main { player.currentPosition }
        main { ChartClipPlayback.toggle(false) }
        await { player.currentPosition > before && player.isPlaying &&
            player.currentMediaItem?.localConfiguration?.uri.toString() == audioUri }
        assertFalse(main { ChartClipPlayback.ui.value.enabled })
        assertTrue(main { ChartClipPlayback.ui.value.available })
        main { player.seekToNextMediaItem() }
        await { player.currentMediaItemIndex == 1 && player.isPlaying }
        assertFalse(main { ChartClipPlayback.ui.value.available })
        assertFalse(main { ChartClipPlayback.ui.value.enabled })
    }

    @Test fun nextWhileViewingClipRestoresAudioWhenGoingBack() = withPlayer { player, audioUri, clipUri ->
        main { ChartClipPlayback.toggle(true) }
        await { player.isPlaying && !ChartClipPlayback.ui.value.checking &&
            player.currentMediaItem?.localConfiguration?.uri.toString() == clipUri }
        main { player.seekToNextMediaItem() }
        await { player.currentMediaItemIndex == 1 && player.isPlaying }
        main { player.seekToPreviousMediaItem() }
        await { player.currentMediaItemIndex == 0 && player.isPlaying }
        assertEquals(audioUri, main { player.currentMediaItem?.localConfiguration?.uri.toString() })
        assertFalse(main { ChartClipPlayback.ui.value.enabled })
    }

    @Test fun failedFreshProbeDoesNotReplacePlayingAudio() {
        val probes = AtomicInteger()
        withPlayer(probe = { probes.incrementAndGet() == 1 }) { player, audioUri, _ ->
            main { player.seekTo(4_000L) }
            await { player.isPlaying && player.currentPosition >= 4_000L }
            val before = main { player.currentPosition }
            main { ChartClipPlayback.toggle(true) }
            await { ChartClipPlayback.ui.value.message != null && player.currentPosition > before }
            assertEquals(audioUri, main { player.currentMediaItem?.localConfiguration?.uri.toString() })
            assertTrue(main { player.isPlaying })
            assertFalse(main { ChartClipPlayback.ui.value.enabled })
        }
    }

    @Test fun playbackErrorRestoresOriginalAudioAndPosition() = withPlayer(clipExists = false) { player, audioUri, _ ->
        main { player.seekTo(4_000L) }
        await { player.isPlaying && player.currentPosition >= 4_000L }
        val before = main { player.currentPosition }
        main { ChartClipPlayback.toggle(true) }
        await { ChartClipPlayback.ui.value.message != null && player.isPlaying &&
            player.currentMediaItem?.localConfiguration?.uri.toString() == audioUri }
        assertTrue(main { player.currentPosition >= before - 500L })
        assertFalse(main { ChartClipPlayback.ui.value.enabled })
        assertNull(main { player.playerError })
    }
}
