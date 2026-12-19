package com.gpo.yoin.ui.nowplaying

import android.content.Context
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.shared.nowplaying.NowPlayingStage
import java.time.LocalDate

/**
 * How Now Playing lays itself out in the current window (断点交接 §3.4 / §14.1).
 * Orthogonal to [NowPlayingStageMode] like LayoutMode is — this only picks the
 * frame the one stage machine renders into.
 *
 * Now Playing only ever opens full window (51, YOI-146: the side panel / half-screen state is gone): two
 * columns where the window is side by side (layout v4), else the enlarged phone from 600dp wide, else the
 * phone. Every form rises from the bottom like the phone's.
 */
enum class NowPlayingPresentation {
    /** Handsets, short windows, panes < 600: the single-column player, full window. */
    Phone,

    /** A stacked window from 600dp wide: the phone column enlarged and centred (tablet portrait, a split half). */
    Enlarged,

    /**
     * A tall side-by-side window: the two-column TabletNP (every foldable inner screen both ways up,
     * tablet landscape, desktop).
     */
    DualPane,

    /**
     * A short, wide window — a landscape handset: the two-column player in
     * its dense form (cover and controls left, the page right), at every
     * width (no wide / narrow cliff since 2026-11-27).
     */
    Landscape,

    /** Horizontal-hinge half fold. */
    Tabletop,
}

/**
 * The frames that show the page (Lyrics / About / Note) at all times — the
 * two-column player in its three forms. They have no Expanded stage: the host
 * turns a stale one back to Compact (and restores it on the way back to one
 * column), and Sing opens the lyrics in place.
 */
val NowPlayingPresentation.showsPageAtRest: Boolean
    get() = this == NowPlayingPresentation.DualPane ||
        this == NowPlayingPresentation.Landscape ||
        this == NowPlayingPresentation.Tabletop

/** What of the bar's pill grows into Now Playing as it opens (and shrinks back as it closes). */
enum class PillMorph {
    /** Nothing: the player has no shared cover. */
    None,

    /** The cover alone: the player sets its title where no pill text can travel to. */
    Cover,

    /** Cover, title and artist. */
    CoverAndText,
}

/**
 * The pill → player morph for a player shown in this presentation. Both ends
 * read this — a shared element left on one side only has no peer, and the
 * shared-transition lookahead measures a lone one with degenerate constraints.
 *
 * - [NowPlayingPresentation.Phone], [NowPlayingPresentation.Enlarged]: the
 *   phone column.
 * - [NowPlayingPresentation.DualPane]: its title sits at the foot of the left
 *   column, so only the cover travels.
 * - [NowPlayingPresentation.Landscape]: the edge capsule's upright pill turns
 *   its text sideways, so only the cover travels.
 * - [NowPlayingPresentation.Tabletop]: the hinge layout keeps no shared cover
 *   (posture swaps resize mid-measure).
 */
val NowPlayingPresentation.pillMorph: PillMorph
    get() = when (this) {
        NowPlayingPresentation.Phone,
        NowPlayingPresentation.Enlarged,
        -> PillMorph.CoverAndText
        NowPlayingPresentation.DualPane,
        NowPlayingPresentation.Landscape,
        -> PillMorph.Cover
        NowPlayingPresentation.Tabletop -> PillMorph.None
    }

/**
 * Holds the presentation Now Playing last opened or closed in, so the pill
 * morphs only when the player itself enters or leaves — never when a resize
 * (a rotation, a fold) moves the bar while the player stays open. The
 * player's shared elements are live only during its own enter/exit
 * (active-only config), so a bar re-laid for another presentation would
 * otherwise carry a shared pill with no peer.
 *
 * Both ends keep one, fed the same open flag and the same SHOWN presentation
 * ([rememberShownNowPlayingFrame]), so they agree through every open and
 * close: a presentation change after the flip turns the morph off on both.
 * The bar reads it always (its pill only exists while the bar shows); the
 * player reads it only while it enters or leaves, and at rest keeps the
 * shown presentation's morph, so its cover's shared element is already in
 * place (idle) when a close begins — added in the close's first frame, it
 * would have no bounds to animate from.
 */
internal class PillMorphLatch(expanded: Boolean, presentation: NowPlayingPresentation) {
    private var lastExpanded = expanded
    private var latched = presentation

    fun morphFor(expanded: Boolean, presentation: NowPlayingPresentation): PillMorph {
        if (expanded != lastExpanded) {
            lastExpanded = expanded
            latched = presentation
        }
        return if (presentation == latched) presentation.pillMorph else PillMorph.None
    }
}

/** The pill morph for Now Playing's current open or close; see [PillMorphLatch]. */
@Composable
internal fun rememberPillMorph(expanded: Boolean, presentation: NowPlayingPresentation): PillMorph {
    val latch = remember { PillMorphLatch(expanded, presentation) }
    return latch.morphFor(expanded, presentation)
}

/**
 * The frame Now Playing is SHOWN in: [liveFrame] while open; while closing
 * (and closed), the frame it was last shown in. A resize can land mid-exit —
 * re-resolving would swap the closing player's layout under its exit. The
 * host lays out with this, and the bar's morph gate reads it too, so both
 * ends of the morph follow one presentation.
 */
@Composable
internal fun rememberShownNowPlayingFrame(expanded: Boolean, liveFrame: NowPlayingFrame): NowPlayingFrame {
    val shown = remember { arrayOfNulls<NowPlayingFrame>(1) }
    if (expanded) shown[0] = liveFrame
    return if (expanded) liveFrame else shown[0] ?: liveFrame
}

/**
 * The window's player: two columns where the window is side by side
 * ([NowPlayingStage.sideBySide]; the dense form under 480dp tall), else the enlarged phone from 600dp
 * wide, else the phone column. The hinge keeps its own.
 */
fun nowPlayingFullPresentation(layoutMode: LayoutMode, windowWidth: Dp, windowHeight: Dp): NowPlayingPresentation =
    when {
        layoutMode == LayoutMode.Tabletop -> NowPlayingPresentation.Tabletop
        NowPlayingStage.sideBySide(windowWidth.value, windowHeight.value) ->
            if (windowHeight.value < NowPlayingStage.SHORT_HEIGHT) {
                NowPlayingPresentation.Landscape
            } else {
                NowPlayingPresentation.DualPane
            }
        layoutMode == LayoutMode.Medium || layoutMode == LayoutMode.Wide -> NowPlayingPresentation.Enlarged
        else -> NowPlayingPresentation.Phone
    }

/**
 * Whether the player enters and leaves by the END edge rather than rising from the bottom: the full
 * window on a tall window from [NowPlayingStage.WIDE_MIN_WIDTH] (tablet landscape, desktop), as it did
 * when it shared the old side panel's container. Kept as it was on purpose (YOI-146 removed only the
 * half-screen state; the open motion is redone separately).
 */
fun nowPlayingEntersFromEnd(
    presentation: NowPlayingPresentation,
    layoutMode: LayoutMode,
    heightAtLeastMedium: Boolean,
    windowWidth: Dp,
): Boolean = (presentation == NowPlayingPresentation.Enlarged || presentation == NowPlayingPresentation.DualPane) &&
    layoutMode == LayoutMode.Wide &&
    NowPlayingStage.isWide(windowWidth.value) &&
    heightAtLeastMedium

/** The live window width in dp (never `LocalConfiguration.screenWidthDp`). */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun rememberWindowWidthDp(): Dp = currentWindowDpSize().width

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun rememberWindowHeightDp(): Dp = currentWindowDpSize().height

/**
 * Now Playing's frame in this window, from the one set of inputs every
 * party reads — the overlay host and the bar's morph gate must never disagree.
 */
@Immutable
data class NowPlayingFrame(
    val presentation: NowPlayingPresentation,
    val windowWidth: Dp,
)

@Composable
fun rememberNowPlayingFrame(): NowPlayingFrame {
    val windowInfo = LocalYoinWindowInfo.current
    val windowWidth = rememberWindowWidthDp()
    val windowHeight = rememberWindowHeightDp()
    return NowPlayingFrame(
        presentation = nowPlayingFullPresentation(windowInfo.layoutMode, windowWidth, windowHeight),
        windowWidth = windowWidth,
    )
}

/**
 * The enlarged phone column's width: the window less its margins, which grow
 * from 80dp together at 600 to 160 at 760 ([NowPlayingStage.enlargedMargins]:
 * a split half keeps more column), capped at 640 (tablet portrait 800 → 640).
 * A short window narrows it further inside the stage, where the cover is also
 * height-limited.
 */
fun nowPlayingEnlargedColumnWidth(windowWidth: Dp): Dp =
    (windowWidth - NowPlayingStage.enlargedMargins(windowWidth.value).dp).coerceIn(EnlargedMinColumn, EnlargedMaxColumn)

private val EnlargedMinColumn = 360.dp
private val EnlargedMaxColumn = 640.dp

/** The phone column the enlarged one scales from. */
private val PhoneColumnWidth = 400.dp

/** The rating column on every enlarged column: the phone's own. */
private val EnlargedRatingColumn = 56.dp

/**
 * Sizes of the enlarged phone column: the controls grow with the column
 * (tablet 640 → 60); the rating column keeps the phone's 56dp at every size
 * (owner 2026-11-27: a 104dp bar over the 44dp heart read out of proportion,
 * and a card's insides don't scale with the window).
 */
@Immutable
data class NowPlayingEnlargedSpec(
    val columnWidth: Dp,
    val ratingColumn: Dp,
    val controlSize: Dp,
)

fun nowPlayingEnlargedSpec(windowWidth: Dp): NowPlayingEnlargedSpec {
    val column = nowPlayingEnlargedColumnWidth(windowWidth)
    val scale = column / PhoneColumnWidth
    return NowPlayingEnlargedSpec(
        columnWidth = column,
        ratingColumn = EnlargedRatingColumn,
        controlSize = if (scale >= 1.4f) 60.dp else 56.dp,
    )
}

// ---------------------------------------------------------------------------
// "Tap to expand" hint — at most once a day (断点交接 §3.1)
// ---------------------------------------------------------------------------

/** Remembers the local day the lyric-idle hint last showed. */
interface LyricHintStore {
    fun lastShownEpochDay(): Long?
    fun markShown(epochDay: Long)

    /** Process-local fallback for previews and tests. */
    class InMemory : LyricHintStore {
        private var day: Long? = null
        override fun lastShownEpochDay(): Long? = day
        override fun markShown(epochDay: Long) {
            day = epochDay
        }
    }
}

class SharedPrefsLyricHintStore(context: Context) : LyricHintStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun lastShownEpochDay(): Long? =
        prefs.getLong(KEY_LYRIC_IDLE_HINT_DAY, NONE).takeIf { it != NONE }

    override fun markShown(epochDay: Long) {
        prefs.edit { putLong(KEY_LYRIC_IDLE_HINT_DAY, epochDay) }
    }

    private companion object {
        const val PREFS_NAME = "yoin_ui_hints"
        const val KEY_LYRIC_IDLE_HINT_DAY = "lyric_idle_hint_day"
        const val NONE = Long.MIN_VALUE
    }
}

/** True when the hint has not shown yet on [today] (local date). */
fun lyricIdleHintAllowed(lastShownEpochDay: Long?, today: LocalDate): Boolean =
    lastShownEpochDay != today.toEpochDay()

/** A lyric line held at least this long counts as "stopped" (intro / break / long note). */
const val LyricIdleHintDelayMs = 8_000L
