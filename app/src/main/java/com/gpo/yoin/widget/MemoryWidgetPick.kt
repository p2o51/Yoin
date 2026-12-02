package com.gpo.yoin.widget

import kotlin.math.hypot
import kotlin.random.Random

/**
 * Which memory the Memories widget shows: one a day, plus Shuffle (换一张).
 *
 * The pool is put in a fixed order first ([dailyOrder]: by session id, then a seeded shuffle), so the day's memory
 * doesn't jump when a play reorders "recently heard". The day's memory is `order[(epochDay + offset) mod n]`: it
 * moves on by one every day and walks the whole pool before one comes back. Shuffle and a tap on the 4×4 timeline
 * only change the widget's own [offset] (kept per widget in Glance state), so two widgets can show two memories.
 */
internal object MemoryWidgetPick {
    private const val ORDER_SEED = 0x59_4F_49_4E // "YOIN"

    fun <T> dailyOrder(pool: List<T>, sessionId: (T) -> Long): List<T> =
        pool.sortedBy(sessionId).shuffled(Random(ORDER_SEED))

    /** Index into [dailyOrder]'s list; -1 for an empty pool. */
    fun index(count: Int, epochDay: Long, offset: Int): Int {
        if (count <= 0) return -1
        return Math.floorMod(epochDay + offset, count.toLong()).toInt()
    }

    /** The offset Shuffle stores: the next memory in the order (never the same one while there are two). */
    fun shuffled(offset: Int): Int = offset + 1

    /** The offset that shows the memory at [target] in the order today (a tap on the timeline). */
    fun offsetFor(target: Int, count: Int, epochDay: Long): Int {
        if (count <= 0) return 0
        return Math.floorMod(target - epochDay, count.toLong()).toInt()
    }
}

/**
 * Spotify's artwork rules: nothing may be drawn over a Spotify cover (no badge, no emblem, no text). Every other
 * service's cover may carry the score emblem on its corner.
 */
internal fun widgetCoverTakesOverlay(provider: String): Boolean = provider != com.gpo.yoin.data.model.MediaId.PROVIDER_SPOTIFY

/** A rect / circle in the Memories 2×2's 184-unit design grid. */
internal data class AnchorRect(val left: Float, val top: Float, val size: Float) {
    val right: Float get() = left + size
    val bottom: Float get() = top + size
}

/**
 * The Memories 2×2 (transparent, owner decision kept), in a square already inset from the launcher's corner clip
 * ([widgetCornerClearance]): the cover bottom-left, the score emblem top-right. On a cover that takes an overlay
 * the emblem bites the cover's top-right corner, as the app's Memories card pins it; on a Spotify cover both are
 * smaller and stay apart, at least [MEMORY_ANCHOR_GAP] units between the emblem's disc and the cover.
 */
internal data class MemoryAnchorLayout(val cover: AnchorRect, val emblem: AnchorRect) {
    /** Shortest distance from the emblem's disc to the cover's square (negative = they overlap). */
    val gap: Float
        get() {
            val r = emblem.size / 2f
            val cx = emblem.left + r
            val cy = emblem.top + r
            val dx = maxOf(cover.left - cx, 0f, cx - cover.right)
            val dy = maxOf(cover.top - cy, 0f, cy - cover.bottom)
            return hypot(dx, dy) - r
        }

    companion object {
        const val GRID = 184f

        /**
         * On a cover that takes an overlay: exactly the 2×2 as it shipped (owner, 2026-11-29: keep it as it is) —
         * cover 120 at the bottom-left, the badge (now the ScoreEmblem) 110 at the top-right. On a Spotify cover
         * the two are smaller and apart.
         */
        fun of(overlayAllowed: Boolean): MemoryAnchorLayout = if (overlayAllowed) {
            MemoryAnchorLayout(cover = AnchorRect(0f, 64f, 120f), emblem = AnchorRect(74f, 0f, 110f))
        } else {
            MemoryAnchorLayout(cover = AnchorRect(0f, 66f, 118f), emblem = AnchorRect(112f, 0f, 72f))
        }
    }
}

internal const val MEMORY_ANCHOR_GAP = 4f
