package com.gpo.yoin.ui.navigation

import android.content.Context
import androidx.compose.animation.ContentTransform
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.gpo.yoin.ui.theme.YoinMotion

/**
 * How album / artist / playlist pages open on a window without the Wide detail
 * column (Settings › Appearance › Page transitions; owner 2026-12-04, YOI-41 option A).
 *
 * - [Zoom] (default): the page lives in the shell window's Navigation 3 stack and
 *   grows out of the Home / Library card that was tapped, shrinking back into it
 *   on back — iOS's `.navigationTransition(.zoom)` (`ui/navigation/zoom/`). A page
 *   opened from anywhere without a card (a page link, Now Playing, a widget)
 *   pushes with [Slide]'s motion, as iOS pushes the plain way without a tile.
 * - [Slide]: the same in-window stack, every page slides in horizontally (PR #468).
 * - [Standard]: each page is its own Activity with the AOSP-replica push and
 *   predictive back (Pattern B in the predictive-back skill) — the default until Zoom.
 */
enum class DetailTransitionStyle(internal val storage: String) {
    Zoom("zoom"),
    Slide("slide"),
    Standard("standard"),
}

/**
 * The page-transition setting plus the horizontal slide transforms for full-screen
 * Navigation 3 detail routes (`Album`, `Artist`, `Playlist`) inside `YoinNavHost`
 * (and, under [DetailTransitionStyle.Slide], stacked pushes inside `DetailPaneHost`).
 *
 * In-window styles ([enabled]) push full-screen detail routes onto the shell's
 * Navigation 3 `NavDisplay` so push, pop, and predictive back all run inside one
 * window with 1:1 finger tracking, mid-drag cancel, and preserved ViewModel /
 * scroll state. [DetailTransitionStyle.Standard] keeps the standalone Activities.
 */
object DetailNav3Transitions {
    private const val PREFS_NAME = "yoin_ui_preferences"

    /** PR #468's boolean ("Slide page transitions (Beta)"): read once to carry a user's choice over. */
    const val KEY_ENABLED = "nav3_detail_slide_transitions"
    const val KEY_STYLE = "detail_transition_style"

    /** How far the covered page shifts toward the start edge during a push/pop (iOS ~30%). */
    const val UnderlayParallaxFraction = 0.30f

    /** Alpha the covered page dims to against the black NavDisplay backing while beneath a pushed page. */
    const val UnderlayDimAlpha = 0.82f

    /** Linear tween duration used by Nav3's SeekableTransitionState during predictive back. */
    const val PredictivePopDurationMs = 320

    private val styleState = mutableStateOf(DetailTransitionStyle.Zoom)

    @Volatile
    private var loaded = false

    val style: DetailTransitionStyle get() = styleState.value

    /** Details are hosted in the shell window's Navigation 3 stack (Zoom or Slide), not as Activities. */
    val enabled: Boolean get() = style != DetailTransitionStyle.Standard

    /** Cards on Home and Library zoom into their pages. */
    val zoom: Boolean get() = style == DetailTransitionStyle.Zoom

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = prefs(context.applicationContext)
        val stored = resolveStoredStyle(
            stored = prefs.getString(KEY_STYLE, null),
            legacySlide = prefs.getBoolean(KEY_ENABLED, false),
        )
        Snapshot.global { styleState.value = stored }
        loaded = true
    }

    fun setStyle(context: Context, style: DetailTransitionStyle) {
        loaded = true
        styleState.value = style
        prefs(context.applicationContext).edit { putString(KEY_STYLE, style.storage) }
    }

    /**
     * The stored choice; before one was stored, PR #468's switch decides: on → [DetailTransitionStyle.Slide]
     * (the user picked it), off (its default) → the new default, [DetailTransitionStyle.Zoom].
     */
    internal fun resolveStoredStyle(stored: String?, legacySlide: Boolean): DetailTransitionStyle =
        DetailTransitionStyle.entries.firstOrNull { it.storage == stored }
            ?: if (legacySlide) DetailTransitionStyle.Slide else DetailTransitionStyle.Zoom

    /** Test-only helper for overriding the in-memory style without touching disk. */
    internal fun resetForTest(style: DetailTransitionStyle = DetailTransitionStyle.Zoom) {
        loaded = true
        styleState.value = style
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

    /** Predictive back: linear 1:1 seeked version of [popTransform] for finger-tracking + mid-drag cancel. */
    fun predictivePopTransform(targetStackSize: Int): ContentTransform = YoinMotion.nav3SlidePredictivePopTransform(
        targetStackSize = targetStackSize,
        underlayParallaxFraction = UnderlayParallaxFraction,
        underlayDimAlpha = UnderlayDimAlpha,
        durationMillis = PredictivePopDurationMs,
    )
}

/**
 * Draws a subtle soft drop shadow just outside the leading edge of a sliding Nav3 page
 * (matching iOS UINavigationController's leading edge separation over the dimmed underlay).
 */
internal fun Modifier.nav3SlideEdgeShadow(): Modifier = drawWithContent {
    drawContent()
    val shadowWidthPx = 16.dp.toPx()
    val rtl = layoutDirection == LayoutDirection.Rtl
    val left = if (rtl) size.width else -shadowWidthPx
    val colors = if (rtl) {
        listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent)
    } else {
        listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f))
    }
    drawRect(
        brush = Brush.horizontalGradient(
            colors = colors,
            startX = left,
            endX = left + shadowWidthPx,
        ),
        topLeft = Offset(left, 0f),
        size = Size(shadowWidthPx, size.height),
    )
}
