package com.musicflow.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

internal data class TorrentAudioQueue(val catalog: TorrentCatalog, val files: List<TorrentMediaFile>,
    val player: ExoPlayer)
internal data class TorrentAudioRequest(val catalog: TorrentCatalog, val file: TorrentMediaFile, val localOnly: Boolean)

internal const val OPEN_TORRENT_AUDIO = "com.musicflow.app.OPEN_TORRENT_AUDIO"

internal fun torrentAudioActivityIntent(context: Context) =
    Intent(context, MainActivity::class.java).setAction(OPEN_TORRENT_AUDIO)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

internal object TorrentAudioPlayback {
    private val pending = AtomicReference<TorrentAudioRequest?>(null)
    private val mutableQueue = MutableStateFlow<TorrentAudioQueue?>(null)
    val queue = mutableQueue.asStateFlow()
    fun start(context: Context, catalog: TorrentCatalog, file: TorrentMediaFile, localOnly: Boolean = false) {
        require(file.kind == TorrentMediaKind.AUDIO && file in catalog.files)
        check(TorrentPreferences.hasConsent(context))
        require(!localOnly || (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
        val request = TorrentAudioRequest(catalog, file, localOnly)
        pending.set(request)
        try {
            context.startService(Intent(context, TorrentAudioService::class.java).setAction("musicflow.torrent.PLAY"))
        } catch (e: Exception) {
            pending.compareAndSet(request, null)
            throw e
        }
    }
    fun takeRequest() = pending.getAndSet(null)
    fun publish(value: TorrentAudioQueue?) { mutableQueue.value = value }
    fun stop(context: Context) {
        pending.set(null)
        if (context.isMusicFlowTv) mutableQueue.value?.player?.pause()
        context.stopService(Intent(context, TorrentAudioService::class.java))
    }
}

/** MediaSession owns audio playback independent of Compose/Activity lifetime. */
@OptIn(UnstableApi::class)
class TorrentAudioService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setLoadControl(torrentLoadControl())
            .build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                setWakeMode(C.WAKE_MODE_NETWORK)
                setHandleAudioBecomingNoisy(true)
            }
        if (isMusicFlowTv) TvOwnership.audio(player)
        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo, reason: Int) {
                TrackResumeSettings.departure(this@TorrentAudioService,oldPosition,newPosition,reason)
                TrackResumeSettings.record(this@TorrentAudioService,player)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                TrackResumeSettings.record(this@TorrentAudioService,player)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                TrackResumeSettings.record(this@TorrentAudioService,player)
            }
        })
        progressScope.launch {
            while (isActive) {
                delay(5000L)
                TrackResumeSettings.record(this@TorrentAudioService,player)
            }
        }
        val activity = PendingIntent.getActivity(this, 841, torrentAudioActivityIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        mediaSession = MediaSession.Builder(this, player)
            .setId("musicflow-torrent-audio")
            .setSessionActivity(activity)
            .build().also { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val defaultResult = super.onStartCommand(intent, flags, startId)
        if (intent?.action != "musicflow.torrent.PLAY") return defaultResult
        val request = TorrentAudioPlayback.takeRequest()
        val player = mediaSession?.player as? ExoPlayer
        if (request == null || player == null || !TorrentPreferences.hasConsent(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val files = request.catalog.files.filter { it.kind == TorrentMediaKind.AUDIO }
        val index = files.indexOf(request.file)
        if (index < 0) { stopSelf(startId); return START_NOT_STICKY }
        val sources = files.map { file ->
            val uri = Uri.Builder().scheme("torrent").authority("audio").appendPath(file.index.toString())
                .appendPath(file.name).build()
            val item = MediaItem.Builder().setUri(uri).setMediaId("torrent:" + request.catalog.key + ":" + file.index)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(file.name)
                    .setAlbumTitle(request.catalog.name).build()).build()
            ProgressiveMediaSource.Factory(DataSource.Factory {
                TorrentAudioDataSource(applicationContext, request.catalog, file, uri, request.localOnly)
            }).createMediaSource(item)
        }
        TrackResumeSettings.record(this,player)
        val id = "torrent:" + request.catalog.key + ":" + request.file.index
        player.setMediaSources(sources, index, TrackResumeSettings.position(this,id))
        TorrentAudioPlayback.publish(TorrentAudioQueue(request.catalog, files, player))
        player.prepare()
        player.play()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        progressScope.cancel()
        TorrentAudioPlayback.publish(null)
        mediaSession?.let { session ->
            TrackResumeSettings.record(this,session.player)
            removeSession(session)
            if (isMusicFlowTv) TvOwnership.release(session.player)
            session.player.release()
            session.release()
        }
        mediaSession = null
        super.onDestroy()
    }
}

/** Each actually opened media source owns its P2P session; queued tracks do not pre-open 73 sessions. */
@OptIn(UnstableApi::class)
private class TorrentAudioDataSource(private val context: Context, private val catalog: TorrentCatalog,
    private val file: TorrentMediaFile, private val uri: Uri, private val localOnly: Boolean) : BaseDataSource(true) {
    private var session: TorrentMediaSession? = null
    private var position = 0L
    private var remaining = 0L
    private var opened = false
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        if (dataSpec.uri != uri || dataSpec.position !in 0L..file.size) throw IOException("Invalid torrent range")
        val created = GoTorrentPlaybackSession.start(context.cacheDir, catalog, file, localOnly = localOnly)
        session = created
        position = dataSpec.position
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) file.size - position
            else minOf(file.size - position, dataSpec.length)
        opened = true
        transferStarted(dataSpec)
        return remaining
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0L) return C.RESULT_END_OF_INPUT
        val n = (session ?: throw IOException("Torrent closed")).read(position, buffer, offset,
            minOf(length.toLong(), remaining).toInt())
        if (n <= 0) throw IOException("Unexpected end of torrent")
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }
    override fun getUri(): Uri? = if (opened) uri else null
    override fun close() {
        try { session?.close() } finally {
            session = null
            if (opened) { opened = false; transferEnded() }
        }
    }
}
