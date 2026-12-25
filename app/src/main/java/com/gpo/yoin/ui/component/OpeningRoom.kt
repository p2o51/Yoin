package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout

/**
 * How far an [AnimatedVisibility] that expands or shrinks has opened: it clips what is in it at that edge, and this
 * lets the content end there without a cut. [measuresRoom] goes on the visibility, [endsSoftly] or [growsWithRoom]
 * on what is in it. Written in layout and read in draw, so no frame of it recomposes anything; fully open, nothing
 * is added.
 */
@Stable
internal class OpeningRoom {
    var width by mutableIntStateOf(Int.MAX_VALUE)
    var height by mutableIntStateOf(Int.MAX_VALUE)
}

@Composable
internal fun rememberOpeningRoom(): OpeningRoom = remember { OpeningRoom() }

internal fun Modifier.measuresRoom(room: OpeningRoom): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (!isLookingAhead) {
        room.width = placeable.width
        room.height = placeable.height
    }
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Lines in a room that opens downward: they go out in the About text's soft edge where the room ends. */
internal fun Modifier.endsSoftly(room: OpeningRoom): Modifier = drawWithContent {
    val below = size.height - room.height
    if (below <= 0f) {
        drawContent()
        return@drawWithContent
    }
    val end = room.height.toFloat()
    // Its own layer, no larger than what shows, so the edge touches nothing but these lines.
    drawContext.canvas.saveLayer(Rect(Offset.Zero, Size(size.width, end)), Paint())
    drawContent()
    drawCutEdge(end = end, below = below, edge = AboutMotion.RevealEdge.toPx())
    drawContext.canvas.restore()
}

/** One small piece in a room that opens sideways: as large as the room, its gap included, so it is never cut. */
internal fun Modifier.growsWithRoom(room: OpeningRoom): Modifier = graphicsLayer {
    val share = if (size.width > 0f) (room.width / size.width).coerceIn(0f, 1f) else 1f
    scaleX = share
    scaleY = share
    // The visibility pins its content to the left in either layout direction.
    transformOrigin = TransformOrigin(0f, 0.5f)
}
