package com.gpo.yoin.ui.nowplaying.focusink

/**
 * The background's own clock (owner, 2026-12: 「墨迹（背景）本身不需要120帧，30帧都行，歌词和其他 UI 保持满帧」).
 *
 * The texture route draws Focus in three layers: the base (the pool's ink, the paper's grain and pulp, the
 * entry's wet fronts, the ripples' density) and the cover each in a cached offscreen layer, the lyric lines
 * over them. The lines are re-recorded on every composite frame — at the display's full rate while anything
 * glides — and the cover too while it moves (entering, leaving, a track change, its edge gliding, the like).
 * The base, and the settled cover whose only motion is its edge drifting with the pool, are re-recorded at
 * most every [FocusBackgroundFrameNs] of frame time: 30 Hz on a 60, 90 or 120 Hz panel alike. Every other
 * frame HWUI composites their cached textures, and whatever moves the whole stage (the predictive-back
 * preview, the pull-down fade) is applied to those layers per frame by the layout. The quality governor
 * counts the frame loop's vsyncs, not draws, so a frame that only composites the cached background is no miss;
 * a re-recording frame that overruns its vsync still is.
 */
internal class FocusInkBackgroundClock(private val periodNs: Long = FocusBackgroundFrameNs) {
    private var lastNs = 0L

    /**
     * A composite frame left the base (and the settled cover) behind: they still owe it its state, so the next
     * due frame draws even if nothing else changed (a reduced-motion fade must not end on a stale base).
     */
    var owed = false
        private set

    /** The background may be re-recorded on the frame at [nowNs]. */
    fun due(nowNs: Long): Boolean = focusBackgroundDue(nowNs, lastNs, periodNs)

    /** A composite frame was issued at [nowNs]; [background]: the base and the cover took it too. */
    fun drew(nowNs: Long, background: Boolean) {
        if (background) lastNs = nowNs
        owed = !background
    }

    /** The stage stopped drawing: the next frame it draws takes the background at once. */
    fun reset() {
        lastNs = 0L
        owed = false
    }
}

/**
 * Time-based, not frame-counted: due once [periodNs] has passed since [lastNs], less a slack of a few ms so a
 * vsync landing a hair early (33.32 ms after the last on a 60 Hz panel) isn't pushed to the next one (which
 * would make it 20 Hz). [lastNs] 0: never drawn, due now.
 */
internal fun focusBackgroundDue(nowNs: Long, lastNs: Long, periodNs: Long = FocusBackgroundFrameNs): Boolean =
    lastNs == 0L || nowNs - lastNs >= periodNs - FocusBackgroundSlackNs

/** The background's frame: 30 Hz. */
internal const val FocusBackgroundFrameNs = 33_333_333L

/** How early a vsync may land and still take the background's frame. */
internal const val FocusBackgroundSlackNs = 4_000_000L
