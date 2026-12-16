package com.gpo.yoin.ui.inbox.image

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope

/**
 * 选词搜索's slide: a finger that starts on a tile and moves sideways picks every tile from there to the one under
 * it (or lets them all go, when the first was picked), following it across rows. A vertical move is left to the
 * scroll; a tap, to the tile.
 */
internal suspend fun PointerInputScope.detectTileSlide(
    tileAt: (Offset) -> Int?,
    isPicked: (Int) -> Boolean,
    onRange: (from: Int, to: Int, adding: Boolean) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val anchor = tileAt(down.position) ?: return@awaitEachGesture
        val adding = !isPicked(anchor)
        var over = -1
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
        fun reach(position: Offset) {
            val tile = tileAt(position) ?: return
            if (tile == over) return
            over = tile
            onRange(anchor, tile, adding)
        }
        reach(start.position)
        drag(start.id) { change ->
            reach(change.position)
            change.consume()
        }
    }
}
