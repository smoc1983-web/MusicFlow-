package com.musicflow.app

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class MusicRecoveryAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val first = MusicStream("mailru:1", "https://moosic.my.mail.ru/test.wav")
    private val second = MusicStream("zaycev:2", "zaycev://track/2")

    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<Result<T>>()
        instrumentation.runOnMainSync { result.set(runCatching { block() }) }
        return result.get().getOrThrow()
    }

    private fun item() = MediaItem.Builder().setMediaId(first.id).setUri(first.uri)
        .setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply {
            putString(MUSIC_STREAMS, encodeStreams(listOf(first, second)))
            putString(MUSIC_SOURCE, first.source)
        }).build()).build()

    private fun withPlayer(
        simulateStall: Boolean = false,
        check: (ExoPlayer, MusicPlaybackRecovery, AtomicInteger) -> Unit
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val opens = AtomicInteger()
        val wave = createTestWave(context.cacheDir)
        val factory = ResolvingDataSource.Factory(DefaultDataSource.Factory(context)) { spec ->
            if (opens.incrementAndGet() == 1 && simulateStall) {
                try { Thread.sleep(35_000) }
                catch (_: InterruptedException) { throw InterruptedIOException() }
            }
            spec.withUri(Uri.fromFile(wave))
        }
        val player = main {
            ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(factory))
                .build().apply { volume = 0f }
        }
        val recovery = MusicPlaybackRecovery(player, scope, context)
        try {
            main {
                player.addListener(recovery)
                player.setMediaItem(item())
                player.playWhenReady = true
            }
            check(player, recovery, opens)
        } finally {
            main {
                recovery.cancelRecovery()
                scope.cancel()
                player.release()
            }
            wave.delete()
        }
    }

    private fun awaitPlayback(player: Player) {
        val until = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < until) {
            if (main { player.isPlaying && player.currentPosition > 250L }) return
            Thread.sleep(100)
        }
        fail("No playback progress after recovery")
    }

    @Test fun stalledLoadActuallyReopens() = withPlayer(simulateStall = true) { player, _, opens ->
        main { player.prepare() }
        awaitPlayback(player)
        assertTrue(opens.get() >= 2)
        assertEquals(first.id, main { player.currentMediaItem?.mediaId })
    }

    @Test fun pauseCancelsDelayedRetry() = withPlayer { player, recovery, opens ->
        main {
            recovery.onPlayerError(PlaybackException("timeout", null,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
            player.pause()
        }
        Thread.sleep(1_200)
        assertFalse(main { player.playWhenReady })
        assertEquals(0, opens.get())
        assertNull(MusicPlaybackRecovery.message.value)
    }

    @Test fun chartFailureUsesOtherAudioBeforeVideo() = withPlayer { player, recovery, _ ->
        main {
            val current = item()
            val extras = Bundle(current.mediaMetadata.extras!!).apply { putBoolean(MUSIC_CHART_PLAYLIST, true) }
            player.setMediaItem(current.buildUpon().setMediaMetadata(current.mediaMetadata.buildUpon()
                .setArtist("ICEGERGERT, A-THIS 52").setTitle("Не виновен").setExtras(extras).build()).build())
            recovery.onPlayerError(PlaybackException("unavailable", null,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        }
        awaitPlayback(player)
        assertEquals(second.uri, main { player.currentMediaItem?.localConfiguration?.uri.toString() })
    }

    @Test fun restartAfterViewingClipPrefersOriginalMusicStream() = withPlayer { player, _, _ ->
        val clip = requireNotNull(ChartClipSource.candidate("ICEGERGERT, A-THIS 52", "Не виновен"))
        main {
            val current = item()
            val extras = Bundle(current.mediaMetadata.extras!!).apply { putBoolean(MUSIC_CHART_PLAYLIST, true) }
            player.setMediaItem(current.buildUpon().setUri(clip.uri)
                .setMediaMetadata(current.mediaMetadata.buildUpon().setTitle(clip.title)
                    .setArtist(clip.artist).setExtras(extras).build()).build())
            PlaybackJournal(context, player).persist()
            player.stop()
            player.clearMediaItems()
            PlaybackJournal(context, player).restore()
            assertEquals(first.uri, player.currentMediaItem?.localConfiguration?.uri.toString())
        }
    }

    @Test fun alternateStreamKeepsIdentityAndRestoresAfterRestart() = withPlayer { player, recovery, _ ->
        main {
            recovery.onPlayerError(PlaybackException("unavailable", null,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        }
        awaitPlayback(player)
        main {
            assertEquals(first.id, player.currentMediaItem?.mediaId)
            assertEquals(second.uri, player.currentMediaItem?.localConfiguration?.uri.toString())
            PlaybackJournal(context, player).persist()
            player.stop()
            player.clearMediaItems()
            PlaybackJournal(context, player).restore()
            assertEquals(first.id, player.currentMediaItem?.mediaId)
            assertEquals(second.uri, player.currentMediaItem?.localConfiguration?.uri.toString())
        }
    }
}
