package com.gpo.yoin.ui.experience

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp

// androidx.window's WindowSizeClass breakpoints, written out: that library has no build outside Android and the JVM
// (AGENTS.md, "Shared UI", rule 4). YoinWindowInfoBreakpointsTest in :app holds the two equal.
const val WidthMediumDp = 600
const val WidthExpandedDp = 840
const val HeightMediumDp = 480

/**
 * The renderer-geometry dimension, ORTHOGONAL to [com.gpo.yoin.ui.nowplaying.NowPlayingStageMode].
 *
 * Stage mode (Compact / Expanded / Immersive) is the one-and-only interaction
 * state machine and is NEVER forked per size. [LayoutMode] only chooses WHICH
 * set of render targets a screen draws into, derived purely from window
 * WIDTH + fold posture. A handset (or a folded outer screen) is [Compact] and
 * must look/behave exactly as before this dimension existed.
 *
 * Height is a separate reading ([ShellChromeForm]): a landscape handset is
 * Medium/Wide by width but short, so every page checks
 * [YoinWindowInfo.isCompactHeight] BEFORE it looks at [LayoutMode]
 * (断点交接 §14.6 —— 844 宽的手机横屏不能落到桌面档).
 */
enum class LayoutMode {
    /** Phones, outer screens, split-screen narrow (< 600dp) — single-column UI. */
    Compact,

    /**
     * 600–840dp：折叠屏内屏、平板竖屏、分屏半窗。页面层面只做密度/留白调整
     * （限宽、多一列网格）；Now Playing 在这一档是「先开手机宽侧栏、再全屏成
     * 放大的手机」（Spotify 式，2026-09-30 断点交接 §3.4），不再是双栏。
     */
    Medium,

    /** >= 840dp（Expanded）：整窗或窗格本身 >= 840 —— 双栏播放器 / 桌面档。 */
    Wide,

    /** Horizontal-hinge half-fold (kickstand) — top/bottom split on the hinge. */
    Tabletop,
}

/**
 * Where the shell's Button Group lives (断点交接 §1). ONE source for the shell,
 * every detail Activity and every page — nobody re-derives it from dp.
 *
 * Height is judged FIRST: a window shorter than 480dp is a landscape handset
 * (or a short split half) whatever its width, and gets [EdgeSplit].
 */
enum class ShellChromeForm {
    /** Width < 600 and height ≥ 480, plus Tabletop: the portrait bottom bar, unchanged. */
    PortraitBar,

    /**
     * Height < 480: the group splits into two 64dp capsules on the left screen
     * edge, living in the camera-cutout band — navigation / Play above the
     * cutout, now playing below it (§2.2).
     */
    EdgeSplit,

    /** Width ≥ 600 and height ≥ 480: the portrait bar, centred and capped at 600dp (§2.3). */
    CenteredBar,
}

/** Pure mapping behind [ShellChromeForm] — see the enum. */
fun resolveShellChromeForm(
    isTabletop: Boolean,
    widthAtLeastMedium: Boolean,
    heightAtLeastMedium: Boolean,
): ShellChromeForm = when {
    isTabletop -> ShellChromeForm.PortraitBar
    !heightAtLeastMedium -> ShellChromeForm.EdgeSplit
    widthAtLeastMedium -> ShellChromeForm.CenteredBar
    else -> ShellChromeForm.PortraitBar
}

/**
 * Window configuration snapshot. Recomposes on fold / rotate / split-screen
 * because [rememberYoinWindowInfo] observes the window size and fold state.
 *
 * @param hingeBounds the horizontal hinge rectangle in WINDOW coordinates when
 *   in [LayoutMode.Tabletop]; null otherwise. Used to split the kickstand layout.
 * @param chromeForm where the Button Group lives; see [ShellChromeForm].
 * @param feedUnits the Home feed's discrete width class N ([feedUnitsFor]),
 *   computed from the CONTAINER's resting width by [rememberYoinWindowInfo] /
 *   [forPaneWidth]; a directly-constructed instance defaults from [layoutMode]
 *   ([representativeFeedUnits]).
 * @param feedCoverColumns how many phone-sized cover columns the feed seats
 *   ([feedCoverColumnsFor]) — Jump Back In's column count; same sourcing as
 *   [feedUnits] ([representativeFeedCoverColumns] by default).
 */
@Immutable
data class YoinWindowInfo(
    val layoutMode: LayoutMode,
    val isWidthAtLeastMedium: Boolean,
    val isHeightAtLeastMedium: Boolean,
    val hingeBounds: Rect?,
    val chromeForm: ShellChromeForm = ShellChromeForm.PortraitBar,
    val feedUnits: Int = representativeFeedUnits(layoutMode),
    val feedCoverColumns: Int = representativeFeedCoverColumns(layoutMode),
) {
    /** Shorter than 480dp — a landscape handset. Pages check this before [layoutMode]. */
    val isCompactHeight: Boolean get() = chromeForm == ShellChromeForm.EdgeSplit
}

/**
 * Injected once per Activity in `YoinActivityRoot` (next to [LocalMotionProfile]).
 * Default is [LayoutMode.Compact] so any composable read outside a provider — and
 * previews/tests — behaves like a handset.
 */
val LocalYoinWindowInfo = staticCompositionLocalOf {
    YoinWindowInfo(
        layoutMode = LayoutMode.Compact,
        isWidthAtLeastMedium = false,
        isHeightAtLeastMedium = true,
        hingeBounds = null,
    )
}

/**
 * The pure window rules behind [rememberYoinWindowInfo] (and
 * [previewYoinWindowInfo]): Medium ≥ 600dp wide, Wide ≥ 840dp, a medium
 * height ≥ 480dp — the WindowSizeClass breakpoints — then the chrome form and
 * the feed's column counts from the live width.
 */
fun resolveYoinWindowInfo(
    width: Dp,
    height: Dp,
    isTabletop: Boolean,
    hingeBounds: Rect?,
): YoinWindowInfo {
    val widthAtLeastMedium = width.value >= WidthMediumDp
    val widthAtLeastExpanded = width.value >= WidthExpandedDp
    val heightAtLeastMedium = height.value >= HeightMediumDp
    val layoutMode = when {
        isTabletop -> LayoutMode.Tabletop
        widthAtLeastExpanded -> LayoutMode.Wide
        widthAtLeastMedium -> LayoutMode.Medium
        else -> LayoutMode.Compact
    }
    val chromeForm = resolveShellChromeForm(
        isTabletop = isTabletop,
        widthAtLeastMedium = widthAtLeastMedium,
        heightAtLeastMedium = heightAtLeastMedium,
    )
    return YoinWindowInfo(
        layoutMode = layoutMode,
        isWidthAtLeastMedium = widthAtLeastMedium,
        isHeightAtLeastMedium = heightAtLeastMedium,
        hingeBounds = hingeBounds,
        chromeForm = chromeForm,
        feedUnits = feedUnitsForContainer(width, layoutMode, chromeForm),
        feedCoverColumns = feedCoverColumnsForContainer(width, layoutMode, chromeForm),
    )
}

/**
 * Whether a shell → detail launch can hand the Button Group across windows
 * (DetailLaunchMode.FullChoreography): both windows must draw the SAME group
 * geometry — the portrait bar on a Compact (non-Tabletop) window, or the
 * edge-split capsules. The centred bar's detail pose re-lays the bar (extras
 * + a fixed pill), so it launches as a plain push.
 */
val YoinWindowInfo.hasChromeHandoff: Boolean
    get() = when (chromeForm) {
        ShellChromeForm.EdgeSplit -> true
        ShellChromeForm.PortraitBar -> layoutMode == LayoutMode.Compact
        ShellChromeForm.CenteredBar -> false
    }

/**
 * The window info a COLUMN of this window reads (adaptive principle 1 / 5:
 * content reads its own container, and any container that gives width away
 * — the Now Playing side panel, the detail pane — re-provides this for the
 * subtree it narrows). Pure: the same breakpoints as [rememberYoinWindowInfo]
 * applied to [widthDp]; height, hinge and the height-first chrome judgement
 * are the window's. A Tabletop window keeps its posture whatever the column.
 * [YoinWindowInfo.feedUnits] is re-read from [widthDp] with the column's own
 * mode and chrome form (a Tabletop column stays in the 1–4 range).
 */
fun YoinWindowInfo.forPaneWidth(widthDp: Dp): YoinWindowInfo {
    // Column widths are float sums (region − (pane + gutter)); an ulp must not
    // drop a 600dp column a tier. 0.01dp is far below a pixel.
    val width = widthDp.value + 0.01f
    val widthAtLeastMedium = width >= WidthMediumDp
    val widthAtLeastExpanded = width >= WidthExpandedDp
    val isTabletop = layoutMode == LayoutMode.Tabletop
    val columnMode = when {
        isTabletop -> LayoutMode.Tabletop
        widthAtLeastExpanded -> LayoutMode.Wide
        widthAtLeastMedium -> LayoutMode.Medium
        else -> LayoutMode.Compact
    }
    val columnChromeForm = resolveShellChromeForm(
        isTabletop = isTabletop,
        widthAtLeastMedium = widthAtLeastMedium,
        heightAtLeastMedium = isHeightAtLeastMedium,
    )
    return copy(
        layoutMode = columnMode,
        isWidthAtLeastMedium = widthAtLeastMedium,
        chromeForm = columnChromeForm,
        // feedUnitsFor carries the same 0.01dp guard, so the raw width goes in.
        feedUnits = feedUnitsForContainer(widthDp, columnMode, columnChromeForm),
        feedCoverColumns = feedCoverColumnsForContainer(widthDp, columnMode, columnChromeForm),
    )
}

/**
 * Whether this window lays its detail pages out as a second COLUMN beside the
 * shell (adaptive principle 3: a split is columns of one window, never a
 * second window). Wide and tall — the same line the two-column player uses;
 * a Wide-but-short window (a landscape handset at 844dp) keeps pushing pages.
 */
val YoinWindowInfo.hasDetailPane: Boolean
    get() = layoutMode == LayoutMode.Wide && isHeightAtLeastMedium

/**
 * Whether content sizes its cells to the column instead of the phone's fixed
 * dp (Home's Jump Back In covers). Height first (principle 1): a landscape
 * handset reads Wide by width but keeps the phone grid. Then the feed's width
 * class, not the mode: N ≥ 3 ([feedUnits]) — Medium, Tabletop and Wide, and
 * a Compact container from 480dp (phone composition stops at N = 2).
 */
val YoinWindowInfo.contentFollowsColumns: Boolean
    get() = !isCompactHeight && feedUnits >= 3
