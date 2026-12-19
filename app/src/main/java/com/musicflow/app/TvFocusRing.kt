package com.musicflow.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** A common two-tone outline, including controls in embedded Material screens.
 * Only draw the visible part and never participate in focus traversal. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.tvFocusRing(): Modifier = composed {
    if (!LocalContext.current.isMusicFlowTv) return@composed this
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val host = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { host[0] = it }.onFocusedBoundsChanged { target ->
        val root = host[0]
        bounds = if (root?.isAttached == true && target?.isAttached == true)
            root.localBoundingBoxOf(target) else null
    }.drawWithContent {
        drawContent()
        val rect = bounds ?: return@drawWithContent
        if (rect.width < 12.dp.toPx() || rect.height < 12.dp.toPx()) return@drawWithContent
        val radius = CornerRadius(10.dp.toPx())
        drawRoundRect(Color.Black,rect.topLeft,rect.size,radius,style = Stroke(6.dp.toPx()))
        drawRoundRect(Color.White,rect.topLeft,rect.size,radius,style = Stroke(3.dp.toPx()))
    }
}
