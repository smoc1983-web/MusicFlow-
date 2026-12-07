package com.musicflow.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
    Box(modifier.width(204.dp).height(136.dp)) {
        Image(painterResource(R.drawable.musicflow_christmas_header), contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to background, .40f to Color.Transparent, 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to background.copy(alpha = .30f), .45f to Color.Transparent,
            1f to background)))
    }
}

@Composable
internal fun ChristmasGarland(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.musicflow_christmas_garland), contentDescription = null,
        modifier = modifier.fillMaxWidth().height(8.dp),
        contentScale = ContentScale.FillBounds)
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
