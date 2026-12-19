package com.musicflow.app

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    companion object {
        internal var tvSongs: TvSongLookup? = null
            private set
    }
    private val recoveryScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: MediaSession? = null
    private var audioEqualizer: PcmEqAudioProcessor? = null
    private var eqPreferences: SharedPreferences? = null
    private var eqPreferenceListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var musicRecovery: MusicPlaybackRecovery? = null
    private var livePlayback: MobileLivePlayback? = null
    private var journal: PlaybackJournal? = null
    private var chartClips: ChartClipPlayback? = null

    override fun onCreate() {
        super.onCreate()
        AppDiagnostics.initialize(this)
        AppDiagnostics.info("PlaybackService", "service started")
        // HLS segments from slow IPTV providers need longer connect/read windows.
        // DefaultDataSource retains Android local/content asset support.
        val songs = TvSongLookup(recoveryScope) { request, emit ->
            val start = android.os.SystemClock.elapsedRealtime()
            var first = true
            var failed = false
            searchMusic(
                "${request.artist} ${request.title}",alternateQuery = request.title,
                accept = { recordingMatches(it,request.artist,request.title,request.durationSec) },
                tvPlayback = true
            ) { source, matches, error ->
                if (error != null) {
                    failed = true
                    AppDiagnostics.failure("TV Music","lookup source=$source",error)
                }
                if (!matches.isNullOrEmpty()) {
                    if (first) AppDiagnostics.info("TV Music","audio match ms=" +
                        (android.os.SystemClock.elapsedRealtime() - start))
                    first = false
                    emit(matches)
                }
            }
            // Only reuse a negative result if both services actually answered.
            if (first && failed) throw java.io.IOException("Incomplete audio search")
        }
        tvSongs = songs
        val mediaSourceFactory = musicPlaybackSourceFactory(this, recoveryScope, songs)
        val pcmEq = PcmEqAudioProcessor(AudioEqSettings.load(this))
        audioEqualizer = pcmEq
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf<AudioProcessor>(pcmEq))
                .setEnableFloatOutput(false)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
        val eqPrefs = getSharedPreferences(AudioEqSettings.PREFS, MODE_PRIVATE)
        val eqListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "enabled" || key == "preset" ||
                key?.startsWith("gain_") == true ||
                key == "boost_enabled" || key == "boost_db") {
                // Atomic parameter update; never pause, seek or rebuild player.
                pcmEq.update(AudioEqSettings.load(this))
            }
        }
        eqPrefs.registerOnSharedPreferenceChangeListener(eqListener)
        eqPreferences = eqPrefs
        eqPreferenceListener = eqListener
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(musicLoadControl(true))
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            // External audio effects must work on the decoded PCM path.
            // Hardware offload can bypass Equalizer/LoudnessEnhancer when routing
            // audio to Bluetooth headphones and cause sound to disappear.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setAudioOffloadPreferences(
                    TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(
                            TrackSelectionParameters.AudioOffloadPreferences
                                .AUDIO_OFFLOAD_MODE_DISABLED
                        ).build()
                ).build()
            // ExoPlayer retains wake and Wi-Fi locks while background audio is active.
            // Do not hold either lock after pause or playback stops.
            setWakeMode(C.WAKE_MODE_NETWORK)
            setHandleAudioBecomingNoisy(true)
        }
        TvOwnership.audio(player)
        val playbackJournal = PlaybackJournal(this, player)
        journal = playbackJournal
        playbackJournal.restore()
        player.addListener(playbackJournal)
        recoveryScope.launch {
            while (isActive) {
                delay(5_000L)
                playbackJournal.persist()
            }
        }
        // Only this playback service acts on the sleep deadline.
        recoveryScope.launch {
            while (isActive) {
                val deadline = MusicFlowSleepTimerStore.deadlineMs(this@PlaybackService)
                if (SleepTimerPolicy.isExpired(deadline, System.currentTimeMillis())) {
                    MusicFlowSleepTimerStore.cancel(this@PlaybackService)
                    player.pause()
                    playbackJournal.persist()
                    AppDiagnostics.info("SleepTimer", "Playback paused at deadline")
                }
                delay(1_000L)
            }
        }
        player.addListener(TvMusicQueue(recoveryScope,songs))
        val recovery = MusicPlaybackRecovery(player, recoveryScope, this, songs)
        musicRecovery = recovery
        player.addListener(recovery)
        // Live TV needs its own bounded recovery; audio/music rules are unrelated.
        if (isMusicFlowTv) player.addListener(TvStreamRecovery(player, recoveryScope))
        else livePlayback = MobileLivePlayback(this, player, recoveryScope).also { player.addListener(it) }
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val kind = player.currentMediaItem?.let(::playbackSource) ?: "other"
                val http = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()?.responseCode
                AppDiagnostics.failure(
                    "Playback", "Media3 " + error.errorCodeName +
                        " source=" + kind + (http?.let { " HTTP " + it } ?: ""), error
                )
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val kind = mediaItem?.let(::playbackSource) ?: "other"
                AppDiagnostics.info("Playback", "media item changed; source=" + kind +
                    "; reason=" + reason)
            }
            override fun onPlaybackStateChanged(state: Int) {
                val name = when (state) {
                    Player.STATE_IDLE -> "IDLE"
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> "READY"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "UNKNOWN"
                }
                AppDiagnostics.info("Playback", "state=" + name)
            }
        })
        session = MediaSession.Builder(this, player).build()
        chartClips = ChartClipPlayback(this, player, recoveryScope).also { it.attach() }
    }

    private fun playbackSource(item: MediaItem): String {
        val source = item.mediaMetadata.extras?.getString(MUSIC_SOURCE)
            ?: item.mediaId.substringBefore(':')
        return when (source) {
            "zaycev", "mailru", "chart", "local", "radio", "ruvideo" -> source
            else -> "other"
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        journal?.persist()
        chartClips?.detach()
        chartClips = null
        journal = null
        musicRecovery?.cancelRecovery()
        musicRecovery = null
        tvSongs = null
        recoveryScope.cancel()
        eqPreferenceListener?.let { eqPreferences?.unregisterOnSharedPreferenceChangeListener(it) }
        eqPreferenceListener = null
        eqPreferences = null
        audioEqualizer = null
        livePlayback?.close()
        session?.let {
            TvOwnership.release(it.player)
            it.player.release()
            it.release()
        }
        session = null
        AppDiagnostics.info("PlaybackService", "service stopped")
        super.onDestroy()
    }
}

@OptIn(UnstableApi::class)
internal fun musicLoadControl(fastStart: Boolean) = DefaultLoadControl.Builder()
    .setBufferDurationsMs(
        TvPlaybackTuning.MIN_BUFFER_MS,
        TvPlaybackTuning.MAX_BUFFER_MS,
        // TV video and IPTV use their own players. Keep the larger
        // rebuffer threshold if playback actually stalls.
        if (fastStart) 1_200 else TvPlaybackTuning.START_BUFFER_MS,
        TvPlaybackTuning.REBUFFER_MS
    )
    .setTargetBufferBytes(TvPlaybackTuning.TARGET_BUFFER_BYTES)
    .build()
