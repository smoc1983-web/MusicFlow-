package com.musicflow.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs

/** Prepare-only verifier: never plays sound, requests audio focus or owns a MediaSession. */
@OptIn(UnstableApi::class)
internal object ChartClipVerifier {
    suspend fun ready(context: Context, clip: ChartClipSource.Candidate, expectedDurationMs: Long = 0L): Boolean {
        return try {
            val stream = ChartClipSource.resolve(clip, refresh = true, tv = context.isMusicFlowTv) ?: return false
            withContext(Dispatchers.Main.immediate) {
                val http = DefaultHttpDataSource.Factory()
                    .setConnectTimeoutMs(TvPlaybackTuning.CONNECT_TIMEOUT_MS)
                    .setReadTimeoutMs(TvPlaybackTuning.READ_TIMEOUT_MS)
                    .setDefaultRequestProperties(mapOf("Referer" to "https://rutube.ru/video/${clip.id}/"))
                val verifier = ExoPlayer.Builder(context.applicationContext)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
                    .apply {
                        if (context.isMusicFlowTv) setLoadControl(
                            androidx.media3.exoplayer.DefaultLoadControl.Builder()
                                .setBufferDurationsMs(2_000,5_000,400,1_000).build()
                        )
                    }.build()
                try {
                    verifier.volume = 0f
                    verifier.playWhenReady = false
                    withTimeoutOrNull(12_000L) {
                        suspendCancellableCoroutine<Boolean> { continuation ->
                            verifier.addListener(object : Player.Listener {
                                override fun onPlaybackStateChanged(state: Int) {
                                    if (state == Player.STATE_READY && continuation.isActive) {
                                        val duration = verifier.duration
                                        val compatible = expectedDurationMs <= 0L || duration <= 0L ||
                                            abs(expectedDurationMs - duration) <= 8_000L
                                        continuation.resume(compatible &&
                                            verifier.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO) &&
                                            verifier.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO))
                                    }
                                }
                                override fun onPlayerError(error: PlaybackException) {
                                    if (continuation.isActive) continuation.resume(false)
                                }
                            })
                            verifier.setMediaItem(MediaItem.Builder().setUri(stream)
                                .setMimeType(MimeTypes.APPLICATION_M3U8).build())
                            verifier.prepare()
                        }
                    } == true
                } finally {
                    verifier.release()
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            false
        }
    }
}
