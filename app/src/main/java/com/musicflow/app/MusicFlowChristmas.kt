package com.musicflow.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
internal fun seasonalColor(regular: Color, christmas: Color): Color =
    if (LocalMusicFlowPalette.current.isFestive) christmas else regular

/** Decorative artwork only; all UI stays native, interactive and accessible. */
@Composable
internal fun ChristmasBackdrop(modifier: Modifier = Modifier) {
    val background = LocalMusicFlowPalette.current.background
    Box(modifier.fillMaxWidth().height(190.dp)) {
        Image(painterResource(R.drawable.musicflow_christmas_header), contentDescription = null,
            modifier = Modifier.fillMaxWidth().height(190.dp), contentScale = ContentScale.Crop,
            alignment = Alignment.CenterEnd)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to background.copy(alpha = .99f),
            .33f to background.copy(alpha = .83f),
            .61f to background.copy(alpha = .16f),
            1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to background.copy(alpha = .20f), .46f to Color.Transparent,
            .80f to background.copy(alpha = .70f), 1f to background)))
    }
}

/** The gradient is below every interactive child, and does not intercept gestures. */
@Composable
internal fun ChristmasRoomBackground(modifier: Modifier = Modifier) {
    val palette = LocalMusicFlowPalette.current
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to palette.background, .34f to Color(0xFF21140F),
        .72f to Color(0xFF170E0B), 1f to palette.background))) {
        ChristmasBackdrop(Modifier.align(Alignment.TopEnd))
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(
                colors = listOf(Color(0x197F421F), Color.Transparent),
                center = Offset(size.width * .82f, size.height * .76f),
                radius = size.width * .9f))
        })
    }
}

@Composable
internal fun ChristmasGarland(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(24.dp)) {
        Image(painterResource(R.drawable.musicflow_christmas_garland), contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .75f to Color.Transparent,
            1f to Color(0xFF291B14).copy(alpha = .8f))))
    }
}

/** Opt-in decoration for surfaces which otherwise use plain Material3 fills. */
@Composable
internal fun Modifier.seasonalGlass(radius: Dp = 14.dp, active: Boolean = false): Modifier {
    val palette = LocalMusicFlowPalette.current
    return if (palette.isFestive) musicFlowGlass(palette, radius, active) else this
}

internal fun Modifier.christmasGlass(radius: Dp, active: Boolean): Modifier {
    val shape = RoundedCornerShape(radius)
    return this.clip(shape)
        .background(Brush.verticalGradient(
            0f to Color(if (active) 0xFF70401E else 0xFF3B2A22),
            .23f to Color(if (active) 0xFF4A2512 else 0xFF2C1E19),
            .70f to Color(0xFF211612),
            1f to Color(if (active) 0xFF754018 else 0xFF3C2417)))
        .drawBehind {
            val rim = if (active) Color(0xFFFFB45E) else Color(0xFFD8BCA2)
            val h = size.height
            val w = size.width
            // Restrict highlights to the edges; no moving particles or obscured content.
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, rim.copy(alpha=.65f), Color.Transparent)),
                Offset(w*.08f, 1.dp.toPx()), Offset(w*.92f, 1.dp.toPx()), strokeWidth=1.dp.toPx())
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFFFA34C).copy(alpha=if(active) .9f else .45f), Color.Transparent)),
                Offset(w*.07f, h-1.dp.toPx()), Offset(w*.93f, h-1.dp.toPx()), strokeWidth=1.dp.toPx())
            if (h > 32.dp.toPx() && w > 90.dp.toPx()) {
                val snow = Color(0xFFE7E6EB).copy(alpha = if(active) .77f else .53f)
                val depth = 2.5.dp.toPx()
                val span = minOf(w*.19f, 45.dp.toPx())
                drawPath(Path().apply {
                    moveTo(w-span, 0f); lineTo(w,0f); lineTo(w,depth*2)
                    cubicTo(w-span*.15f,depth*.7f,w-span*.28f,depth*2,w-span*.40f,depth)
                    cubicTo(w-span*.58f,depth*.15f,w-span*.77f,depth*.6f,w-span,0f)
                    close()
                }, snow)
            }
        }
        .border(1.dp, Brush.linearGradient(listOf(
            Color(0xFFFFDBB4).copy(alpha=if(active) .92f else .62f),
            Color(0xFF704022), Color(0xFFFFB45E).copy(alpha=if(active) .95f else .50f)
        )), shape)
}


@Composable
internal fun ChristmasHat(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawPath(Path().apply {
            moveTo(w*.08f,h*.65f)
            cubicTo(w*.10f,h*.10f,w*.72f,-h*.02f,w*.88f,h*.38f)
            lineTo(w*.98f,h*.68f)
            lineTo(w*.67f,h*.48f)
            lineTo(w*.65f,h*.73f)
            close()
        }, Color(0xFFC52D25))
        drawLine(Color(0xFFFFF6E8), Offset(w*.08f,h*.70f), Offset(w*.68f,h*.74f),
            strokeWidth = h*.20f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(Color(0xFFFFF6E8), radius=h*.13f, center=Offset(w*.91f,h*.66f))
    }
}
