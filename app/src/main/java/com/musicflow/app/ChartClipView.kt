package com.musicflow.app

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** The music service owns playback; this view owns only the video surface. */
@OptIn(UnstableApi::class)
@Composable
internal fun ChartClipView(player: Player, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                keepScreenOn = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                this.player = player
            }
        },
        update = { it.player = player },
        onRelease = { it.player = null; it.keepScreenOn = false },
        modifier = modifier.background(Color.Black)
    )
}

/** Cover and clip are mutually exclusive visual representations of one player. */
@Composable
internal fun ChartClipArtwork(
    player: Player, mode: ChartClipUi, artwork: String?, angle: State<Float>,
    vinylSide: Dp, immersive: Boolean, artist: String? = null, title: String? = null, provided: String? = null
) {
    if (mode.enabled && mode.available && !mode.checking) {
        ChartClipView(player, Modifier.fillMaxWidth().aspectRatio(16f / 9f).testTag("chart-clip-video"))
    } else if (!immersive && vinylSide > 0.dp) {
        Box(Modifier.testTag("chart-clip-cover")) {
            if (artist != null && title != null) TvCover(player.currentMediaItem?.mediaId.orEmpty(),
                artist, title, artwork ?: provided, vinylSide, angle)
            else VinylArtwork(artwork, angle, vinylSide, "Обложка композиции")
        }
    }
}

@Composable
internal fun ChartClipToggle(mode: ChartClipUi, onToggle: (Boolean) -> Unit) {
    if (!mode.available && !mode.canSearch) return
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Звук")
        Switch(checked = mode.enabled, onCheckedChange = onToggle,
            enabled = !mode.checking, modifier = Modifier.testTag("chart-clip-toggle"))
        Text("Клип")
    }
}
