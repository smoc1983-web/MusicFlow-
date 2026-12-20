package com.musicflow.app

import android.content.Context
import androidx.compose.runtime.*
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.*

/** A single recovery budget survives the switch between the floating player,
 * fullscreen Activity and background. An old request cannot start a new queue. */
internal class MobileLivePlayback(
    private val context: Context,
    private val player: Player,
    private val service: CoroutineScope
) : Player.Listener {
    companion object {
        var current by mutableStateOf<MobileLivePlayback?>(null)
            private set
    }
    private var handoff: TvHandoff? = null
    private var sessionScope: CoroutineScope? = null
    private var live by mutableStateOf<TvLiveSession?>(null)
    val error get() = live?.failure
    val status get() = live?.status.orEmpty()

    fun repeat() { sessionScope?.let { live?.repeat(player,it) } }
    fun switch() { sessionScope?.let { live?.switch(player,it) } }

    fun close() {
        sessionScope?.cancel()
        sessionScope = null
        live = null
        handoff = null
        if (current === this) current = null
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val route = TvPlaybackHandoff.snapshot()
        if (route == null || mediaItem?.mediaId != "ruvideo:" + route.selectedId) {
            close()
            return
        }
        // TvLiveSession replaces the URI of the same recording during recovery.
        if (route === handoff) return
        close()
        val channel = route.channels.firstOrNull { it.id == route.selectedId } ?: return
        val builtIn = route.sourceId == "ruvideohub"
        val session = TvLiveSession(channel, route.channels, change = {}, close = {}, builtIn = builtIn) {
            if (builtIn) listOfNotNull(refreshTvChannel(channel))
            else {
                IptvStorage.initialize(context)
                val source = loadIptvSources(context).firstOrNull { it.id == route.sourceId }
                if (source == null) emptyList() else fetchIptvSource(source)
            }
        }
        handoff = route
        live = session
        val scope = CoroutineScope(service.coroutineContext + SupervisorJob(service.coroutineContext[Job]))
        sessionScope = scope
        current = this
        scope.launch { session.watch(player) }
    }
}
