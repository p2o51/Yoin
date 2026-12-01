package com.gpo.yoin.ui.nowplaying

import android.content.Context
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalWindowChromeInfo
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.forPaneWidth
import com.gpo.yoin.shared.nowplaying.NowPlayingStage
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * How Now Playing lays itself out in the current window (断点交接 §3.4 / §14.1).
 * Orthogonal to [NowPlayingStageMode] like LayoutMode is — this only picks the
 * frame the one stage machine renders into.
 *
 * ONE state chain for every window size: Closed → [Panel] → Full, where "Full"
 * is the window's own player ([nowPlayingFullPresentation]): two columns where
 * the window is side by side (layout v4), else the enlarged phone from 600dp
 * wide, else the phone. The panel's corner toggle switches Panel ⇄ Full and
 * back steps Full → Panel → Closed.
 */
enum class NowPlayingPresentation {
    /** Handsets, short windows, panes < 600: the single-column player, full window. */
    Phone,

    /**
     * A tall window from 1104dp wide (tablet landscape, desktop): the phone
     * page in a phone-width panel sliding in from the right, the host content
     * still usable beside it. Off by default (layout v4): a pill tap opens it
     * only where the user switched to it with the corner toggle.
     */
    Panel,

    /**
     * A stacked window from 600dp wide, Full state: the phone column enlarged
     * and centred (tablet portrait, a split half). Reached from [Panel] with
     * its corner toggle — or directly where no panel fits.
     */
    Enlarged,

    /**
     * A tall side-by-side window, Full state: the two-column TabletNP (every
     * foldable inner screen both ways up, tablet landscape, desktop). Reached
     * from [Panel] with its corner toggle, or directly when no panel fits.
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

/**
 * Whether Now Playing opening in [presentation] covers Home. Only the side
 * panel leaves Home usable beside it; every other frame hides it.
 */
fun nowPlayingCoversHome(presentation: NowPlayingPresentation): Boolean = presentation != NowPlayingPresentation.Panel

/** What of the bar's pill grows into Now Playing as it opens (and shrinks back as it closes). */
enum class PillMorph {
    /** Nothing: the player opens beside the bar, or has no shared cover. */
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
 *   phone column (the enlarged phone is the Medium window's full state, met
 *   by opening where no panel fits or by closing from it).
 * - [NowPlayingPresentation.DualPane]: the Wide window's full state; its title
 *   sits at the foot of the right column, so only the cover travels.
 * - [NowPlayingPresentation.Landscape]: the edge capsule's upright pill turns
 *   its text sideways, so only the cover travels.
 * - [NowPlayingPresentation.Panel]: the panel opens beside the bar, which keeps
 *   its place and folds the pill away. [NowPlayingPresentation.Tabletop]: the
 *   hinge layout keeps no shared cover (posture swaps resize mid-measure).
 */
val NowPlayingPresentation.pillMorph: PillMorph
    get() = when (this) {
        NowPlayingPresentation.Phone,
        NowPlayingPresentation.Enlarged,
        -> PillMorph.CoverAndText
        NowPlayingPresentation.DualPane,
        NowPlayingPresentation.Landscape,
        -> PillMorph.Cover
        NowPlayingPresentation.Panel,
        NowPlayingPresentation.Tabletop,
        -> PillMorph.None
    }

/**
 * Holds the presentation Now Playing last opened or closed in, so the pill
 * morphs only when the player itself enters or leaves — never when the
 * panel's corner toggle (or a resize) moves the bar while the player stays
 * open. The player's shared elements are live only during its own enter/exit
 * (active-only config), so a bar hiding for panel → Full, or returning for
 * Full → panel, would otherwise carry a shared pill with no peer.
 *
 * Both ends keep one, fed the same open flag and the same SHOWN presentation
 * ([rememberShownNowPlayingFrame]), so they agree through every open and
 * close: a presentation change after the flip turns the morph off on both.
 * The bar reads it always (its pill only exists while the bar shows); the
 * player reads it only while it enters or leaves, and at rest keeps the
 * shown presentation's morph, so its cover's shared element is already in
 * place (idle) when a close from a toggled full state begins — added in the
 * close's first frame, it would have no bounds to animate from.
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
 * (and closed), the frame it was last shown in. The shell can raise the panel
 * floor (a detail column opening) in the same event that closes the player,
 * and a resize can land mid-exit — re-resolving would turn the closing panel
 * into the full-window player. The host lays out with this, and the bar's
 * morph gate reads it too, so both ends of the morph follow one presentation.
 */
@Composable
internal fun rememberShownNowPlayingFrame(expanded: Boolean, liveFrame: NowPlayingFrame): NowPlayingFrame {
    val shown = remember { arrayOfNulls<NowPlayingFrame>(1) }
    if (expanded) shown[0] = liveFrame
    return if (expanded) liveFrame else shown[0] ?: liveFrame
}

/**
 * Panel width: what the window has beyond two phone columns and their gutter (744), clamped to phone
 * widths, so the panel exists from [NowPlayingStage.WIDE_MIN_WIDTH] (1104 = 360 + 744) and reaches 420
 * by 1164.
 */
fun nowPlayingPanelWidth(windowWidth: Dp): Dp = (windowWidth - PanelStageMinWidth).coerceIn(PanelMinWidth, PanelMaxWidth)

/**
 * The content beside the panel must keep at least a phone column: 360, the
 * shell's own column floor (iPad round 2, owner 2026-11-27: the same line as
 * iPad, where 320 left Home's cards a letter a line beside the panel). A host
 * that lays out more than one column beside the panel (the Wide shell with
 * its detail column open) passes its own, larger floor.
 */
val NowPlayingPanelMinContentWidth = 360.dp
private val PanelMinWidth = 360.dp
private val PanelMaxWidth = 420.dp
private val PanelStageMinWidth = 744.dp

/**
 * Whether a side panel can open at all here: a tall window from
 * [NowPlayingStage.WIDE_MIN_WIDTH] (layout v4: never on a foldable or a
 * tablet in portrait) that keeps at least [minContentWidth] beside the panel
 * (a phone column; two phone columns + gutter while the Wide shell shows its
 * detail column). Else Now Playing goes straight to its Full state.
 */
fun canOpenNowPlayingPanel(
    layoutMode: LayoutMode,
    heightAtLeastMedium: Boolean,
    windowWidth: Dp,
    minContentWidth: Dp = NowPlayingPanelMinContentWidth,
): Boolean = layoutMode == LayoutMode.Wide &&
    NowPlayingStage.isWide(windowWidth.value) &&
    heightAtLeastMedium &&
    windowWidth - nowPlayingPanelWidth(windowWidth) >= maxOf(minContentWidth, NowPlayingPanelMinContentWidth)

/**
 * The window's own player, what Full and Focus show: two columns where the window is side by side
 * ([NowPlayingStage.sideBySide]; the dense form under 480dp tall), else the enlarged phone from
 * 600dp wide, else the phone column. The hinge keeps its own.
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

fun resolveNowPlayingPresentation(
    layoutMode: LayoutMode,
    heightAtLeastMedium: Boolean,
    windowWidth: Dp,
    windowHeight: Dp,
    fullscreen: Boolean,
    minContentWidth: Dp = NowPlayingPanelMinContentWidth,
): NowPlayingPresentation =
    if (!fullscreen && canOpenNowPlayingPanel(layoutMode, heightAtLeastMedium, windowWidth, minContentWidth)) {
        NowPlayingPresentation.Panel
    } else {
        nowPlayingFullPresentation(layoutMode, windowWidth, windowHeight)
    }

/** The live window width in dp (never `LocalConfiguration.screenWidthDp`). */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun rememberWindowWidthDp(): Dp = currentWindowDpSize().width

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun rememberWindowHeightDp(): Dp = currentWindowDpSize().height

/**
 * Now Playing's frame in this window, from the one set of inputs every
 * party reads — the overlay host and the host content beside a side panel
 * must never disagree (both pass the same [minContentWidth]).
 */
@Immutable
data class NowPlayingFrame(
    val presentation: NowPlayingPresentation,
    /** A window where the panel ⇄ Full pair exists (and its corner toggle): [canOpenNowPlayingPanel]. */
    val panelAvailable: Boolean,
    val windowWidth: Dp,
    /** The Full state, and Focus wherever it is entered from ([nowPlayingFullPresentation]). */
    val fullPresentation: NowPlayingPresentation = presentation,
) {
    val panelWidth: Dp get() = nowPlayingPanelWidth(windowWidth)
}

@Composable
fun rememberNowPlayingFrame(
    viewModel: NowPlayingViewModel,
    minContentWidth: Dp = NowPlayingPanelMinContentWidth,
): NowPlayingFrame {
    val windowInfo = LocalYoinWindowInfo.current
    val windowWidth = rememberWindowWidthDp()
    val windowHeight = rememberWindowHeightDp()
    val fullscreen by viewModel.mediumFullscreen.collectAsState()
    return NowPlayingFrame(
        presentation = resolveNowPlayingPresentation(
            layoutMode = windowInfo.layoutMode,
            heightAtLeastMedium = windowInfo.isHeightAtLeastMedium,
            windowWidth = windowWidth,
            windowHeight = windowHeight,
            fullscreen = fullscreen,
            minContentWidth = minContentWidth,
        ),
        panelAvailable = canOpenNowPlayingPanel(
            layoutMode = windowInfo.layoutMode,
            heightAtLeastMedium = windowInfo.isHeightAtLeastMedium,
            windowWidth = windowWidth,
            minContentWidth = minContentWidth,
        ),
        windowWidth = windowWidth,
        fullPresentation = nowPlayingFullPresentation(windowInfo.layoutMode, windowWidth, windowHeight),
    )
}

/**
 * The panel's live horizontal travel (px, ≥ 0) while a back gesture or a
 * drag carries it toward the right edge. [NowPlayingOverlayHost] installs a
 * READER once (it captures the host's gesture states); the content beside
 * the panel calls it only in its layout pass, so a drag frame re-lays the
 * column without recomposing the host or the shell. One per window; create
 * it with [rememberNowPlayingPanelMotion] and hand it to both.
 */
@Stable
class NowPlayingPanelMotion {
    internal var travelReader: () -> Float by mutableStateOf(NoTravel)

    /** This frame's travel in px. Call from layout / draw only. */
    fun travelPx(): Float = travelReader()
}

private val NoTravel: () -> Float = { 0f }

@Composable
fun rememberNowPlayingPanelMotion(): NowPlayingPanelMotion = remember { NowPlayingPanelMotion() }

/**
 * The host side of the side panel (断点交接 §3.4 / §14.3): while it is open the
 * host's own content gives up the panel's width — on the SAME spatial spring
 * the panel slides with — and reads its own remaining width. [panelOpen] flips
 * at the start so the content re-lays for the narrower column while it
 * narrows; [panelWidth] is the resting width it gives up.
 *
 * The live inset (spring + gesture travel) is resolved in the layout phase
 * only ([insetPx], [besideNowPlayingPanel]): the instance itself changes only
 * when [panelOpen] / [panelWidth] do, so callers recompose on those alone.
 */
@Stable
class NowPlayingPanelInset internal constructor(
    val panelOpen: Boolean,
    val panelWidth: Dp,
    private val base: State<Dp>,
    private val motion: NowPlayingPanelMotion?,
    private val frozenTravelFraction: FloatArray,
    private val baseTarget: Dp = 0.dp,
) {
    /** The open/close spring is running (for a High frame-rate vote; snapshot read). */
    val isMoving: Boolean get() = base.value != baseTarget

    /**
     * A gesture is carrying the open panel (back preview, swipe-to-close), so
     * the content beside it is widening frame by frame. Snapshot read.
     */
    val isCarried: Boolean get() = panelOpen && (motion?.travelPx() ?: 0f) > 0f
    /**
     * The end inset this frame, px. While the panel is carried right (back
     * preview, swipe-to-close) the content takes the vacated width back 1:1
     * — the panel's resting width minus its travel. On commit the last
     * travel is frozen and scaled down with the base spring, so the column
     * widens monotonically instead of snapping back as the two springs cross.
     * Layout / draw phase only.
     */
    fun insetPx(density: Density): Float = with(density) {
        val basePx = base.value.toPx()
        if (panelOpen) {
            val travel = (motion?.travelPx() ?: 0f).coerceAtLeast(0f)
            val widthPx = panelWidth.toPx()
            if (widthPx > 0f) frozenTravelFraction[0] = (travel / widthPx).coerceIn(0f, 1f)
            (basePx - travel).coerceAtLeast(0f)
        } else {
            basePx * (1f - frozenTravelFraction[0])
        }
    }
}

@Composable
fun rememberNowPlayingPanelInset(
    frame: NowPlayingFrame,
    expanded: Boolean,
    motion: NowPlayingPanelMotion? = null,
): NowPlayingPanelInset {
    val panelOpen = expanded && frame.presentation == NowPlayingPresentation.Panel
    // Pinned to the Standard role: the panel slides on exactly this spring
    // (OverlayPlayerVisibility), and an ambient role must never split them.
    val base = animateDpAsState(
        targetValue = if (panelOpen) frame.panelWidth else 0.dp,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "nowPlayingPanelInset",
    )
    val frozen = remember { FloatArray(1) }
    return remember(panelOpen, frame.panelWidth, base, motion, frozen) {
        NowPlayingPanelInset(
            panelOpen = panelOpen,
            panelWidth = frame.panelWidth,
            base = base,
            motion = motion,
            frozenTravelFraction = frozen,
            baseTarget = if (panelOpen) frame.panelWidth else 0.dp,
        )
    }
}

/**
 * Host content beside the panel: narrowed by the live panel inset, read in
 * the layout pass (an end inset, like `padding(end = …)`).
 */
fun Modifier.besideNowPlayingPanel(panel: NowPlayingPanelInset): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
    val inset = panel.insetPx(this).roundToInt().coerceIn(0, constraints.maxWidth)
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = (constraints.minWidth - inset).coerceAtLeast(0),
            maxWidth = constraints.maxWidth - inset,
        ),
    )
    layout(placeable.width + inset, placeable.height) { placeable.placeRelative(0, 0) }
}

/**
 * Left corners of the side panel (FoldNPPanel): the screen's corner
 * (ScreenCorners, owner 2026-11-08), so the panel's edge echoes the glass it
 * slides in from. A snapshot read.
 */
internal val NowPlayingPanelCornerRadius: Dp get() = ScreenCorners.radius

/**
 * [besideNowPlayingPanel] for the PAGE beside the panel: it also fills what
 * shows through the panel's rounded left corners with the page's own edge —
 * its last pixel column, stretched across the corner. One fixed fill can't
 * match every page there: the album's dark spectrum bar sits above its light
 * list, covers tint the wash, and a scroll swaps the hero for the bar, so the
 * corners showed the window or shell behind instead (51, 10-29, tablet).
 * [fillCorners] (read at draw) lets a host skip the fill while its edge is
 * content that bleeds under the panel — Home's full-bleed rows, stretched,
 * streak the corner — and show its own background there instead.
 */
fun Modifier.pageBesideNowPlayingPanel(
    panel: NowPlayingPanelInset,
    fillCorners: () -> Boolean = { true },
): Modifier =
    drawWithCache {
        val layer = obtainGraphicsLayer()
        val cornerPx = NowPlayingPanelCornerRadius.toPx()
        onDrawWithContent {
            // The same edge besideNowPlayingPanel places the page against:
            // the panel takes the end side, so in RTL the page starts at inset.
            val inset = panel.insetPx(this).roundToInt().coerceIn(0, size.width.toInt())
            if (inset == 0 || size.width - inset < 1f || !fillCorners()) {
                drawContent()
                return@onDrawWithContent
            }
            layer.record { this@onDrawWithContent.drawContent() }
            drawLayer(layer)
            val rtl = layoutDirection == LayoutDirection.Rtl
            val pageEdge = if (rtl) inset.toFloat() else size.width - inset
            val stripWidth = minOf(cornerPx, inset.toFloat())
            val stripHeight = minOf(cornerPx, size.height / 2f)
            // The page's last column, and the strip behind the corners it fills.
            val columnLeft = if (rtl) pageEdge else pageEdge - 1f
            val stripLeft = if (rtl) pageEdge - stripWidth else pageEdge
            for (stripTop in floatArrayOf(0f, size.height - stripHeight)) {
                clipRect(stripLeft, stripTop, stripLeft + stripWidth, stripTop + stripHeight) {
                    // Map [columnLeft, columnLeft + 1] onto the strip.
                    withTransform({
                        translate(left = stripLeft)
                        scale(scaleX = stripWidth, scaleY = 1f, pivot = Offset.Zero)
                        translate(left = -columnLeft)
                    }) {
                        drawLayer(layer)
                    }
                }
            }
        }
    }.besideNowPlayingPanel(panel)

/**
 * True while the Now Playing side panel (Panel — not Full, not closed) sits
 * beside this content. The album page reads it to drop its hero cover when the
 * panel is showing the same album's cover (no two identical covers side by
 * side, owner 2026-11-03). Provided by [ProvideBesidePanelWindowInfo] (detail
 * Activities) and around the shell's detail column.
 */
val LocalNowPlayingPanelBeside = compositionLocalOf { false }

/**
 * Host content beside the open panel reads its OWN remaining width (window −
 * panel: Compact beside a tablet-portrait panel, 800 − 400; still Wide beside
 * a tablet-landscape one, 1280 − 420 = 860), not the window's. Chrome that
 * belongs to the window (the bar) keeps reading the window
 * ([LocalWindowChromeInfo]). The provider is ALWAYS in the tree: toggling a
 * wrapper in and out would re-create the page — resetting its scroll and
 * re-registering its back callback above Now Playing's (LIFO), which then
 * stole the panel's back.
 */
@Composable
fun ProvideBesidePanelWindowInfo(panel: NowPlayingPanelInset, content: @Composable () -> Unit) {
    val windowInfo = LocalYoinWindowInfo.current
    val windowWidth = rememberWindowWidthDp()
    // Remembered so an unchanged column keeps the SAME instance: a static
    // local re-provided with a fresh copy would recompose every reader.
    val besideInfo = remember(windowInfo, windowWidth, panel.panelOpen, panel.panelWidth) {
        if (panel.panelOpen) windowInfo.forPaneWidth(windowWidth - panel.panelWidth) else windowInfo
    }
    CompositionLocalProvider(
        LocalYoinWindowInfo provides besideInfo,
        // The page's bar still belongs to the window (principle 2).
        LocalWindowChromeInfo provides (LocalWindowChromeInfo.current ?: windowInfo),
        LocalNowPlayingPanelBeside provides panel.panelOpen,
        content = content,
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
    (windowWidth - NowPlayingStage.enlargedMargins(windowWidth.value).dp).coerceIn(PanelMinWidth, EnlargedMaxColumn)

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

/**
 * Size switches while Now Playing is open (断点交接 §3.4), for the two
 * panel-capable tiers (Medium and Wide): unfolding a phone / growing a window
 * out of Compact lands in the Full state (enlarged phone / two columns);
 * moving between Medium and Wide — rotating a tablet between portrait and
 * landscape — keeps the user's Panel / Full choice; any other arrival starts
 * as the user keeps it ([panelPreferred], off by default). Outside those
 * tiers the flag is inert and kept as it was.
 */
fun fullscreenAfterLayoutChange(
    previous: LayoutMode?,
    current: LayoutMode,
    expanded: Boolean,
    wasFullscreen: Boolean,
    panelPreferred: Boolean = false,
): Boolean = when {
    current != LayoutMode.Medium && current != LayoutMode.Wide -> wasFullscreen
    previous == LayoutMode.Compact && expanded -> true
    previous == LayoutMode.Medium || previous == LayoutMode.Wide -> wasFullscreen
    else -> !panelPreferred
}

/**
 * Whether the user keeps Now Playing in the side panel (its corner toggle; layout v4: off by
 * default, the player opens full window). Remembered across launches.
 */
interface NowPlayingPanelPreference {
    fun panelPreferred(): Boolean
    fun setPanelPreferred(preferred: Boolean)

    /** Process-local fallback for previews and tests. */
    class InMemory(private var preferred: Boolean = false) : NowPlayingPanelPreference {
        override fun panelPreferred(): Boolean = preferred
        override fun setPanelPreferred(preferred: Boolean) {
            this.preferred = preferred
        }
    }
}

class SharedPrefsNowPlayingPanelPreference(context: Context) : NowPlayingPanelPreference {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun panelPreferred(): Boolean = prefs.getBoolean(KEY_PANEL_PREFERRED, false)

    override fun setPanelPreferred(preferred: Boolean) {
        prefs.edit { putBoolean(KEY_PANEL_PREFERRED, preferred) }
    }

    private companion object {
        const val PREFS_NAME = "yoin_now_playing"
        const val KEY_PANEL_PREFERRED = "side_panel_preferred"
    }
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
