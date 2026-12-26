package com.gpo.yoin.ui.navigation

import android.content.Context
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.navigation3.scene.Scene
import com.gpo.yoin.ui.theme.YoinMotion

/**
 * Opt-in prototype flag + iOS-style horizontal slide transitions for full-screen
 * Navigation 3 detail routes (`Album`, `Artist`, `Playlist`) inside `YoinNavHost`
 * (and stacked pushes inside `DetailPaneHost`).
 *
 * Default OFF: when off, detail pages keep their existing standalone Activity
 * launches unchanged. When on, full-screen detail routes push onto the shell's
 * Navigation 3 `NavDisplay` so push, pop, and predictive back all run inside one
 * window with 1:1 finger tracking, mid-drag cancel, and preserved ViewModel /
 * scroll state.
 */
object DetailNav3Transitions {
    private const val PREFS_NAME = "yoin_ui_preferences"
    const val KEY_ENABLED = "nav3_detail_slide_transitions"

    /** How far the covered page shifts toward the start edge during a push/pop (iOS ~30%). */
    const val UnderlayParallaxFraction = 0.30f

    /** Alpha the covered page dims to against the black NavDisplay backing while beneath a pushed page. */
    const val UnderlayDimAlpha = 0.82f

    /** Linear tween duration used by Nav3's SeekableTransitionState during predictive back. */
    const val PredictivePopDurationMs = 320

    /** By then a page popped off the stack has slid out, even after a slow first frame. */
    const val PageGoneMs = 1_000L

    private val enabledState = mutableStateOf(false)

    @Volatile
    private var loaded = false

    val enabled: Boolean get() = enabledState.value

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val app = context.applicationContext
        val stored = prefs(app).getBoolean(KEY_ENABLED, false)
        Snapshot.global { enabledState.value = stored }
        loaded = true
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        loaded = true
        enabledState.value = enabled
        prefs(context.applicationContext).edit { putBoolean(KEY_ENABLED, enabled) }
    }

    /** Test-only helper for overriding the in-memory toggle without touching disk. */
    internal fun resetForTest(enabled: Boolean = false) {
        loaded = true
        enabledState.value = enabled
    }

    /** Test-only: forget the loaded value so the next [ensureLoaded] reads the preferences again. */
    internal fun resetLoadedForTest() {
        loaded = false
        enabledState.value = false
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Target z-index matching stack depth so pushed pages always draw above underlays on both push and pop. */
    fun stackZIndex(targetStackSize: Int): Float = targetStackSize.coerceAtLeast(1).toFloat()

    /** Push: incoming detail slides in from trailing edge while underlay shifts 30% left and dims. */
    fun pushTransform(targetStackSize: Int): ContentTransform = YoinMotion.nav3SlidePushTransform(
        targetStackSize = targetStackSize,
        underlayParallaxFraction = UnderlayParallaxFraction,
        underlayDimAlpha = UnderlayDimAlpha,
    )

    /** Programmatic / button pop: leaving detail slides out to trailing edge while underlay returns. */
    fun popTransform(targetStackSize: Int): ContentTransform = YoinMotion.nav3SlidePopTransform(
        targetStackSize = targetStackSize,
        underlayParallaxFraction = UnderlayParallaxFraction,
        underlayDimAlpha = UnderlayDimAlpha,
    )

    /**
     * The shell's own stack ([YoinRoute]): its pages slide over the shell and over each other. A scene holds only the
     * page it shows; how deep that lies is in what is beneath it. With motion [reduced] they only change places, unless
     * the slide was asked for in Settings ([enabled]).
     */
    internal fun stackPush(from: Scene<*>, to: Scene<*>, reduced: Boolean): ContentTransform =
        if (slides(from, to, reduced)) pushTransform(to.stackDepth) else still()

    internal fun stackPop(from: Scene<*>, to: Scene<*>, reduced: Boolean): ContentTransform =
        if (slides(from, to, reduced)) popTransform(to.stackDepth) else still()

    internal fun stackPredictivePop(from: Scene<*>, to: Scene<*>, reduced: Boolean): ContentTransform =
        if (slides(from, to, reduced)) predictivePopTransform(to.stackDepth) else still()

    private val Scene<*>.stackDepth: Int get() = previousEntries.size + entries.size

    private fun slides(from: Scene<*>, to: Scene<*>, reduced: Boolean) =
        (enabled || !reduced) && (from.stackDepth > 1 || to.stackDepth > 1)

    private fun still(): ContentTransform = YoinMotion.navHostStableEnter togetherWith YoinMotion.navHostStableExit

    /** Predictive back: linear 1:1 seeked version of [popTransform] for finger-tracking + mid-drag cancel. */
    fun predictivePopTransform(targetStackSize: Int): ContentTransform = YoinMotion.nav3SlidePredictivePopTransform(
        targetStackSize = targetStackSize,
        underlayParallaxFraction = UnderlayParallaxFraction,
        underlayDimAlpha = UnderlayDimAlpha,
        durationMillis = PredictivePopDurationMs,
    )
}

/**
 * Draws a subtle soft drop shadow just outside the left edge of a sliding Nav3 page
 * (matching iOS UINavigationController's leading edge separation over the dimmed underlay).
 * The page itself stops at that edge: at rest the window cuts off what reaches past it (the shape behind an
 * album's cover), so a sliding page would otherwise drag that over the page beneath.
 */
internal fun Modifier.nav3SlideEdgeShadow(): Modifier = drawWithContent {
    clipRect { this@drawWithContent.drawContent() }
    val shadowWidthPx = 16.dp.toPx()
    // The left edge in either reading direction: pages come and go by the right edge of the window in both.
    val left = -shadowWidthPx
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f)),
            startX = left,
            endX = left + shadowWidthPx,
        ),
        topLeft = Offset(left, 0f),
        size = Size(shadowWidthPx, size.height),
    )
}
