package com.gpo.yoin.desktop.shell

/**
 * When Focus shows its keys (YOI-250; the HarmonyOS twin reads the same rules). Focus opens with nothing but the song.
 * Each group of keys belongs to an edge — the bar to the bottom, the lyric tools to the top — and comes when the pointer
 * is there, stays while it is used, and goes [STAY_MS] after.
 */
object FocusEdges {
    enum class Edge { TOP, BOTTOM }

    /** How long keys stay once the pointer (or the keyboard) has left them. */
    const val STAY_MS = 3_000L

    /**
     * Movement this soon after Focus opened brings nothing back: the pointer is still on its way off the key that opened
     * it, in the very place where the bar comes up.
     */
    const val ENTRY_MS = 1_000L

    /** The bottom edge's depth: the bar with its frame. */
    const val BOTTOM = ShellLayout.BAR_BAND

    /** The top edge's depth: the tools (48) with 10 above and as much below. */
    const val TOP = 68f

    /** The edge a pointer [y] dp down a window [height] dp tall is at, if any. */
    fun at(y: Float, height: Float): Edge? = when {
        y >= height - BOTTOM -> Edge.BOTTOM
        y <= TOP -> Edge.TOP
        else -> null
    }
}

/** Title and artist share a line only when both fit it whole, [GAP] apart; else the artist stands over the title (51, YOI-250 7 and 8). */
object FocusTitleRule {
    const val GAP = 20f

    fun oneLine(title: Float, artist: Float, room: Float): Boolean = title + GAP + artist <= room

    /** What stands under the cover, for levelling the lyrics with it: 20 above, the line or lines, 8 below. */
    fun height(oneLine: Boolean): Float = if (oneLine) 64f else 92f
}
