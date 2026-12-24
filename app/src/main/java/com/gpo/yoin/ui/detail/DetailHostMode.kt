package com.gpo.yoin.ui.detail

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp

/**
 * Where a detail page is composed (adaptive principle 3: a split is columns
 * of one window). The SAME screen composables serve both hosts; only the
 * infrastructure they call branches on this.
 */
enum class DetailHostMode {
    /**
     * Its own Activity window (Compact / Medium / short windows): the page
     * draws the persistent bottom bar, plays the in-window predictive-back
     * replica (Pattern B) and the 96dp enter slide.
     */
    Window,

    /**
     * A column of the shell window (Wide + tall, `hasDetailPane`): no bar —
     * the shell's one bar spans both columns and carries the page's Play
     * actions — no window back replica (the pane's NavDisplay pops entries
     * and the shell closes the column), and the page mounts at once because
     * the pane itself animates.
     */
    Pane,

    /**
     * A full-screen route pushed onto the shell window's Navigation 3
     * `NavDisplay` (`DetailNav3Transitions.enabled`): draws its own bottom bar
     * (like [Window]), but skips the Activity enter intro and in-window
     * back-collapse handler so `NavDisplay` owns the horizontal slide push,
     * pop, and 1:1 finger-tracking predictive back.
     */
    Nav3,
}

val LocalDetailHostMode = staticCompositionLocalOf { DetailHostMode.Window }

/** The status bar's room above an album page's header on the tip page's phone. Null, always so in the app: the window's. */
internal val LocalDetailStatusStrip = staticCompositionLocalOf<Dp?> { null }
