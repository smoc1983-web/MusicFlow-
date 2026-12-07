package com.musicflow.app

import android.content.ContentValues
import android.net.Uri
import android.graphics.SurfaceTexture
import android.view.Surface
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class LocalMediaLibraryAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver

    private fun fixture(name: String, asset: String, mime: String, folder: String, ready: Boolean): Uri {
        check(Build.VERSION.SDK_INT >= 29)
        val uri = requireNotNull(resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME,name)
                put(MediaStore.MediaColumns.MIME_TYPE,mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH,folder)
                put(MediaStore.MediaColumns.IS_PENDING,1)
            }))
        try {
            instrumentation.context.assets.open("torrent-fixtures/$asset").use { input ->
                requireNotNull(resolver.openOutputStream(uri,"w")).use { output -> input.copyTo(output) }
            }
            if (ready) assertEquals(1,resolver.update(uri,ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING,0)
            },null,null))
            return uri
        } catch (e: Throwable) {
            resolver.delete(uri,null,null)
            throw e
        }
    }

    private fun <T> main(block: () -> T): T {
        val result = java.util.concurrent.atomic.AtomicReference<T>()
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable>()
        instrumentation.runOnMainSync { try { result.set(block()) } catch (t: Throwable) { failure.set(t) } }
        failure.get()?.let { throw AssertionError(it) }
        return result.get()
    }

    private fun verifyPlayback(entry: LocalMediaEntry, music: Boolean) {
        val rendered = AtomicBoolean(false)
        val texture = if (music) null else main { SurfaceTexture(0).apply { detachFromGLContext() } }
        val surface = texture?.let { Surface(it) }
        val player = main {
            ExoPlayer.Builder(context).setMediaSourceFactory(
                if (music) musicPlaybackSourceFactory(context)
                else DefaultMediaSourceFactory(DefaultDataSource.Factory(context))
            ).build().apply {
                if (surface != null) {
                    setVideoSurface(surface)
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() { rendered.set(true) }
                    })
                }
                val item = if (music) {
                    val track = entry.track()
                    MediaItem.Builder().setMediaId(track.id).setUri(track.stream).build()
                } else MediaItem.fromUri(entry.uri)
                setMediaItem(item)
                prepare()
                play()
            }
        }
        try {
            val deadline = SystemClock.elapsedRealtime()+30000
            while (SystemClock.elapsedRealtime()<deadline) {
                val passed = main {
                    player.playerError?.let { throw AssertionError(it) }
                    player.isPlaying && player.currentPosition >= 500 &&
                        (music || (rendered.get() && player.videoSize.width > 0 && player.videoSize.height > 0))
                }
                if (passed) return
                SystemClock.sleep(100)
            }
            fail("Local content URI did not play: " + entry.name)
        } finally {
            main {
                player.clearVideoSurface()
                player.release()
                surface?.release()
                texture?.release()
            }
        }
    }

    @Test fun completedTorrentDownloadsAreSeparatedAndPlayableOffline() {
        val token = SystemClock.elapsedRealtime().toString()
        val audioName = "mf-local-$token.mp3"
        val videoName = "mf-local-$token.mp4"
        val pendingName = "mf-pending-$token.mp3"
        val uris = mutableListOf<Uri>()
        try {
            uris += fixture(audioName,"audio-cover.mp3","audio/mpeg","Download/Музыка/ProofAlbum/",true)
            uris += fixture(videoName,"video.mp4","video/mp4","Download/Кино/ProofMovie/",true)
            uris += fixture(pendingName,"audio-cover.mp3","audio/mpeg","Download/Музыка/ProofAlbum/",false)
            val audio = LocalMediaLibrary.load(context,LocalMediaKind.AUDIO)
            val video = LocalMediaLibrary.load(context,LocalMediaKind.VIDEO)
            val song = audio.single { it.name == audioName }
            val movie = video.single { it.name == videoName }
            assertTrue(song.downloaded)
            assertTrue(movie.downloaded)
            assertFalse(audio.any { it.name == videoName || it.name == pendingName })
            assertFalse(video.any { it.name == audioName })
            assertTrue(song.folder.contains("ProofAlbum"))
            assertTrue(movie.folder.contains("ProofMovie"))
            verifyPlayback(song,true)
            verifyPlayback(movie,false)
        } finally {
            uris.forEach { runCatching { resolver.delete(it,null,null) } }
        }
    }
}
