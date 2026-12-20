package com.musicflow.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal val LocalMobileScene = staticCompositionLocalOf<ImageBitmap?> { null }

@Composable
internal fun MobileBackdrop() {
    val palette = LocalMusicFlowPalette.current
    val scene = LocalMobileScene.current
    if (scene == null) {
        if (palette.isFestive) ChristmasRoomBackground()
        return
    }
    val base = palette.background
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(base, palette.gradientBottom)))) {
        // Keep the landscape in the top half in portrait. The subjects sit on the right.
        Box(Modifier.fillMaxWidth().fillMaxHeight(.60f)) {
            Image(scene, null, Modifier.fillMaxSize().testTag("mobile-scene"),
                alignment = Alignment.CenterEnd, contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to base.copy(.78f), .22f to base.copy(.34f), .63f to base.copy(.54f), 1f to base
            )).background(Brush.horizontalGradient(listOf(base.copy(.44f),base.copy(.06f)))))
        }
    }
}

@Composable
internal fun MobileThemePicker(current: MusicFlowStyle, apply: (MusicFlowStyle) -> Unit, close: () -> Unit) {
    var preview by rememberSaveable(current) { mutableStateOf(current) }
    val shape = RoundedCornerShape(14.dp)
    AlertDialog(
        onDismissRequest = close,
        containerColor = LocalMusicFlowPalette.current.background,
        title = { Text("Оформление") },
        text = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val height = minOf(maxWidth * 9f / 16f, maxHeight * .35f)
                Column {
                    Box(Modifier.fillMaxWidth().height(height).clip(shape)
                        .background(musicFlowPalette(preview).background)) {
                        rememberTvScene(preview, 2)?.let {
                            Image(it, preview.title, Modifier.fillMaxSize().testTag("preview-" + preview.scene),
                                contentScale = ContentScale.Crop)
                        }
                    }
                    Column(Modifier.weight(1f,fill = false).verticalScroll(rememberScrollState())) {
                        MusicFlowStyle.entries.forEach { style ->
                            val colors = musicFlowPalette(style)
                            val chosen = style == preview
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp).clip(shape)
                                .background(colors.surface.copy(alpha = 1f))
                                .then(if (chosen) Modifier.border(2.dp, colors.accent, shape) else Modifier)
                                .testTag("choice-" + style.scene)
                                .selectable(chosen, role = Role.RadioButton) { preview = style }
                                .heightIn(min = 52.dp).padding(7.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(58.dp,38.dp).clip(RoundedCornerShape(9.dp))) {
                                    rememberTvScene(style,8)?.let { Image(it,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop) }
                                }
                                Text(style.title, Modifier.weight(1f).padding(horizontal = 8.dp),
                                    fontWeight = FontWeight.SemiBold, color = colors.foreground)
                                if (chosen) Text("✓",color = colors.accent)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { apply(preview); close() }) { Text("Применить") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } }
    )
}
