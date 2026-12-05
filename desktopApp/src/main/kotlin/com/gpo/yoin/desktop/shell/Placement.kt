package com.gpo.yoin.desktop.shell

import androidx.compose.ui.geometry.Rect

/** Which way a transient surface goes from its anchor (the popup spec's placement rules). */
enum class PopSide {
    /** A bar popover: rises [PopBounds.barTop] − gap, centred on its key. */
    ABOVE_BAR,

    /** Below the anchor (a row's "…", the avatar); flips above when there isn't room. */
    BELOW,

    /** Above the anchor (a tooltip over a bar key). */
    ABOVE,

    /** To the right of the anchor (a submenu); flips left at the window's right edge. */
    RIGHT,

    /** Its top-left corner at a point (a context menu at the pointer); flips left / up at the edges. */
    POINT,
}

enum class PopAlign { START, CENTER, END }

/**
 * The room a surface may use, in window pixels: [margin] from the window's sides, between [minTop] and [maxBottom]
 * (the top row and the bar band), and the bar room's top edge ([barTop]) that bar popovers rise from.
 */
data class PopBounds(val width: Float, val height: Float, val margin: Float, val minTop: Float, val maxBottom: Float, val barTop: Float)

/** Where the surface goes (its top-left corner) and the point it grows out of, in its own pixels. */
data class PopPlacement(val x: Float, val y: Float, val originX: Float, val originY: Float)

/**
 * Places a [w] × [h] surface next to [anchor] (window pixels; a zero-size rect for a point), flipping and clamping to
 * [b]. The origin is the anchor's point on the surface's near edge, so the open spring grows it out of the anchor —
 * a bar popover from its key's x at its bottom edge, a menu from the pointer's corner, a submenu from its row.
 * (The prototype's `place()`, mac-popups 2026-12-05.)
 */
fun placePopup(anchor: Rect, w: Float, h: Float, side: PopSide, align: PopAlign, gap: Float, b: PopBounds): PopPlacement {
    val alignedX = when (align) {
        PopAlign.START -> anchor.left
        PopAlign.END -> anchor.right - w
        PopAlign.CENTER -> anchor.center.x - w / 2
    }
    var x: Float
    var y: Float
    when (side) {
        PopSide.ABOVE_BAR -> {
            x = anchor.center.x - w / 2
            y = b.barTop - gap - h
        }
        PopSide.BELOW -> {
            x = alignedX
            y = anchor.bottom + gap
            if (y + h > b.maxBottom) y = anchor.top - gap - h
        }
        PopSide.ABOVE -> {
            x = alignedX
            y = anchor.top - gap - h
            if (y < b.minTop) y = anchor.bottom + gap
        }
        PopSide.RIGHT -> {
            x = anchor.right + gap
            y = anchor.top
            if (x + w > b.width - b.margin) x = anchor.left - gap - w
        }
        PopSide.POINT -> {
            x = anchor.left
            y = anchor.top
            if (y + h > b.maxBottom) y = anchor.top - h
            if (x + w > b.width - b.margin) x = anchor.left - w
        }
    }
    x = x.coerceAtMost(b.width - b.margin - w).coerceAtLeast(b.margin)
    y = y.coerceAtMost(b.maxBottom - h).coerceAtLeast(b.minTop)
    val ax = when (side) {
        PopSide.POINT -> anchor.left
        PopSide.RIGHT -> if (x > anchor.left) anchor.right else anchor.left
        else -> anchor.center.x
    }
    val ay = when (side) {
        PopSide.POINT -> anchor.top
        PopSide.RIGHT -> anchor.top + 16f
        else -> if (y > anchor.top) anchor.bottom else anchor.top
    }
    return PopPlacement(x, y, (ax - x).coerceIn(0f, w), (ay - y).coerceIn(0f, h))
}
