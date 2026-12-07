package com.gpo.yoin.ui.navigation.zoom

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.detail.DetailPageKind

/** The zoom's numbers, in one place (no magic numbers at the call sites). */
internal object DetailZoomTokens {
    /** A tap reaches the push in the same event; a claim later than this is another navigation. */
    const val ClaimWindowMs = 1_500L

    /** A card less visible than this (scrolled off its shelf) is not flown to: the page fades instead. */
    const val MinVisibleFraction = 0.5f

    /** A hero narrower than this share of the page (an album pulled up to its stamp) does not anchor the zoom. */
    const val MinHeroWidthFraction = 0.2f

    /** The card's picture is gone by this share of the way (back: it returns over the last stretch). */
    const val SnapshotFadeEnd = 0.3f

    /** The page is opaque under the card's picture by this share of the way (back: it fades last). */
    const val PageFadeInEnd = 0.15f

    /** The page beneath dims this much under a page at rest (iOS's zoom keeps the source in view). */
    const val ScrimAlpha = 0.16f

    /** No card: the page grows from this scale about its middle… */
    const val FallbackScale = 0.86f

    /** …and is opaque by this share of the way. */
    const val FallbackFadeEnd = 0.6f

    /**
     * The transition's length while the back gesture runs (NavDisplay seeks it). The page ignores
     * it: the finger previews (the page shrinks in place, DetailZoomGeometry.previewFrame), and a
     * committed release is taken over (DetailZoomController.takeOverPop) — the page keeps its route
     * and flies home on its own clock, then pops itself.
     */
    const val PredictiveDurationMs = 450


    /** The page's own bottom bar is gone by this much of the eased gesture (the shell's bar is the one bar). */
    const val BarYieldEnd = 0.25f

    /** A back gesture begun while the page is still zooming open blends into the shrink over this. */
    const val GestureCatchUpMs = 220

    /** A left-edge swipe parks the shrunk page's far edge this far from the screen's edge (AOSP displayBoundsMargin). */
    val PreviewEdgeMargin: Dp = 8.dp

    /** On a pop the card has this share of the way (from rest) to turn up before the page commits to a fade. */
    const val PopLatchProgress = 0.9f

    /** On a push the card has until this share of the way to be measured (a fade is still invisible). */
    const val PushLatchProgress = 0.12f

    /** Frames a page waits for its card to report in before it settles for the fade. */
    const val SourceGraceFrames = 3

    /** Corner of the album / playlist / song covers on the cards (YoinArtworkShapes.Thumb). */
    val CardCoverCorner: Dp = YoinTokens.Shape.THUMB.dp
}

/**
 * One card a page can zoom out of: the tapped [surface] (a Home section, Library's
 * collection…) and the page it opens. The surface keeps two cards of one album apart
 * (Activities and Jump Back In): only the one tapped flies (iOS `ZoomTile`).
 */
@Immutable
internal data class DetailZoomKey(val surface: String, val kind: DetailPageKind, val id: String) {
    val value: String get() = "$surface|${kind.name}|$id"
}

/**
 * What the card already showed, for the page to draw while its own data loads: the zoom
 * then carries a cover and a title from its first frame even on a cold page.
 */
@Immutable
internal data class DetailZoomSeed(val coverModel: String?, val title: String?, val subtitle: String?)

/** The surfaces cards zoom from. */
internal object DetailZoomSurface {
    const val HomeActivities = "home.activities"
    const val HomeJumpBackIn = "home.jbi"
    const val HomeRecentlyAdded = "home.recentlyAdded"
    const val HomeRecentlyPlayed = "home.recentlyPlayed"
    const val HomeEchoes = "home.echoes"
    const val HomeYourPlaylists = "home.yourPlaylists"
    const val HomeMadeForYou = "home.madeForYou"
    const val HomeMemories = "home.memories"
    const val LibraryCollection = "library.collection"
    const val LibraryRecents = "library.recents"

    /**
     * An artist page's releases. Per page ([page], the page's own identity): the same release on two
     * artist pages in one stack is two cards (Home → album → artist → album → artist).
     */
    fun artistReleases(page: String): String = "artist.releases@$page"
}

/**
 * The page (in-window detail page) a card sits on, for a surface of its own per page; null on the
 * shell and in the detail Activities.
 */
internal val LocalDetailZoomPageScope = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

/**
 * The card's half of a zoom, written by the card (only the card whose key is active)
 * and read by the page while it draws. Plain fields: nothing recomposes on them.
 */
internal class DetailZoomSourceRecord {
    var container: Rect? = null
    var cover: Rect? = null
    var visibleFraction: Float = 0f
    var coverCornerPx: Float = 0f
    var circularCover: Boolean = false
    var layer: GraphicsLayer? = null

    fun rects(): DetailZoomSourceRects? {
        val box = container ?: return null
        val art = cover ?: box
        return DetailZoomSourceRects(
            container = box,
            cover = art,
            coverCornerPx = if (circularCover) art.width / 2f else coverCornerPx,
            visibleFraction = visibleFraction,
        )
    }

    /** The card's last picture, while it can still be drawn. */
    fun liveLayer(): GraphicsLayer? = layer?.takeUnless { it.isReleased }
}

/**
 * Hands a tapped card to the page it opens and keeps the pair together until the page
 * has gone back into it. One per shell window (YoinNavHost).
 *
 * The key never gets lost because it never lives in a card: the tap notes it here
 * ([noteTap]), the push claims it into the route itself ([claim] → `YoinRoute.zoomKey`,
 * saved with the back stack), and the page keeps it [active] for as long as it is
 * composed (exit animation included). A card attaches its zoom modifiers only while
 * its key is active — so a list of a hundred covers carries no per-item zoom work,
 * a recomposed or refreshed list finds the key again by value, and a card that is gone
 * simply isn't there: the page falls back to a fade ([DetailZoomGeometry.fallbackFrame]).
 */
@Stable
internal class DetailZoomController(
    private val clock: () -> Long = { SystemClock.uptimeMillis() },
) {
    private class Pending(val key: DetailZoomKey, val atMs: Long)

    private var pending: Pending? = null

    // key → holders (the tap's pending claim, each composed page). Snapshot state: a card
    // recomposes to attach / drop its zoom modifiers when its key comes and goes.
    private val holds = mutableStateMapOf<String, Int>()

    // key → a page is up over its card (the card hides; the page draws its picture).
    private val presented = mutableStateMapOf<String, Boolean>()

    private val sources = HashMap<String, DetailZoomSourceRecord>()

    // Bumped when a card first reports where it is: a page waiting for its card (a pop's first
    // frames, a finger held still) draws again then. Read where the page draws.
    private val sourceArrivals = mutableIntStateOf(0)

    internal val sourceVersion: Int get() = sourceArrivals.intValue

    internal fun noteSourceArrived() {
        sourceArrivals.intValue++
    }
    private val seeds = HashMap<String, DetailZoomSeed>()

    /**
     * The zoom key of the page the current NavDisplay transition moves (null: a slide or
     * no detail), and whether that transition is a predictive back. Written by the
     * transition specs as AnimatedContent computes them, read by the pages as they
     * compose for that transition.
     */
    @Volatile
    internal var transitionKey: String? = null
        private set

    @Volatile
    internal var predictiveBack: Boolean = false
        private set

    /**
     * The page the current NavDisplay transition moves ([DetailZoomTransitions.pageKeyOf]): the one
     * pushed, or the one leaving. Every other page in the stack holds still under it.
     */
    @Volatile
    internal var movingPage: String? = null
        private set

    /** The last zoom frame a page drew: its progress and whether it flew to / from a card (tests, QA). */
    internal var lastDrawnProgress: Float = 1f
    internal var lastDrawnFromCard: Boolean = false
    internal var lastDrawnOnHero: Boolean = false
    internal var lastDrawnPhase: String = "rest"
    internal var lastDrawnScale: Float = 1f
    internal var lastDrawnAlpha: Float = 1f

    /**
     * A card was tapped: it is the zoom source if the page it opens is pushed now. [coverModel],
     * [title] and [subtitle] are what the card shows: the page's seed while it loads.
     */
    fun noteTap(key: DetailZoomKey, coverModel: String?, title: String? = null, subtitle: String? = null) {
        pending?.let { release(it.key.value) }
        pending = Pending(key, clock())
        hold(key.value)
        seeds[key.value] = DetailZoomSeed(coverModel?.takeIf { it.isNotBlank() }, title, subtitle)
    }

    /**
     * The key for a page of [kind] / [id] being pushed now: the card just tapped for it,
     * or null (the page was opened some other way and pushes without a zoom).
     */
    fun claim(kind: DetailPageKind, id: String): String? {
        val tap = pending ?: return null
        val fresh = clock() - tap.atMs <= DetailZoomTokens.ClaimWindowMs
        if (!fresh || tap.key.kind != kind || tap.key.id != id) return null
        // The hold stays until the page attaches (attachPage drops it), so the card is
        // already active in the frame the push composes.
        return tap.key.value
    }

    /** Whether the card with [key] has to attach its zoom modifiers. */
    fun isActive(key: String): Boolean = holds.containsKey(key)

    /** The cover the card showed, for the page's hero to show at once while its own loads. */
    fun coverModel(key: String): String? = seeds[key]?.coverModel

    /** What the card showed (cover, title, subtitle); null after process death (no tap to remember). */
    fun seed(key: String): DetailZoomSeed? = seeds[key]

    internal fun attachPage(key: String) {
        hold(key)
        val tap = pending
        if (tap != null && tap.key.value == key) {
            pending = null
            release(key)
        }
    }

    internal fun detachPage(key: String) {
        presented.remove(key)
        committed.remove(key)
        release(key)
        if (!holds.containsKey(key)) seeds.remove(key)
    }

    internal fun setPresented(key: String, value: Boolean) {
        if (value) presented[key] = true else presented.remove(key)
    }

    /** A page is up over this card: the card hides (a snapshot read: read it where it is drawn). */
    internal fun isPresented(key: String): Boolean = presented[key] == true

    internal fun registerSource(key: String, record: DetailZoomSourceRecord) {
        sources[key] = record
    }

    internal fun unregisterSource(key: String, record: DetailZoomSourceRecord) {
        if (sources[key] === record) sources.remove(key)
    }

    internal fun source(key: String): DetailZoomSourceRecord? = sources[key]

    private val committed = HashSet<String>()
    private var gestureKey: String? = null

    /** The page under a back gesture right now (finger down), if a zoom page. */
    internal fun beginGesture(key: String) {
        gestureKey = key
    }

    internal fun endGesture(key: String) {
        if (gestureKey == key) gestureKey = null
    }

    /**
     * NavDisplay's onBack for the page with [zoomKey]. A committed back GESTURE on a zoom page is
     * taken over (true): the route stays while the page flies into its card, and [landed] pops it
     * once it is there — so the flight never races NavDisplay's transition. Anything else (a button,
     * the arrow, 3-button back) pops at once (false).
     */
    fun takeOverPop(zoomKey: String?): Boolean {
        val takeOver = zoomKey != null && gestureKey == zoomKey
        ZoomBackLog.d { "takeOverPop key=$zoomKey gestureKey=$gestureKey -> ${if (takeOver) "TAKEN OVER (route stays)" else "normal pop"}" }
        if (!takeOver) return false
        committed += zoomKey!!
        return true
    }

    internal fun consumeCommitted(zoomKey: String): Boolean = committed.remove(zoomKey)

    /** Pops the route of a page that has landed in its card (set by the host's back stack). */
    var onLanded: (zoomKey: String) -> Unit = {}

    internal fun landed(zoomKey: String) {
        ZoomBackLog.d { "landed key=$zoomKey -> onLanded (pop)" }
        onLanded(zoomKey)
    }

    /** A page flying home after a committed gesture: the shell under it must keep drawing. */
    var flying by mutableStateOf<String?>(null)
        internal set

    /** Lands the flying page at once (set by it while it flies). */
    internal var finishFlight: (() -> Unit)? = null

    /**
     * A page opens while another flies home (Home takes touches as soon as the back is committed):
     * the flying page lands now, in this call — its route is gone before the new page is pushed.
     */
    fun finishFlightNow(): Boolean {
        val finish = finishFlight ?: return false
        finishFlight = null
        finish()
        return true
    }

    private var backChromeKey: String? = null
    private var backChrome by mutableStateOf<(() -> Float)?>(null)

    /**
     * A page going back ([zoomKey], from gesture start until it is gone or springs back) hands its
     * own bar's alpha here: the shell's bar draws over the pages with the rest, so the two cross
     * where they sit and the shell's bar stays on top of the shrinking page and its flight.
     */
    internal fun beginBackChrome(zoomKey: String, pageChromeAlpha: () -> Float) {
        backChromeKey = zoomKey
        backChrome = pageChromeAlpha
        ZoomBackLog.d { "shell bar over pages ON key=$zoomKey" }
    }

    internal fun endBackChrome(zoomKey: String) {
        if (backChromeKey != zoomKey) return
        backChromeKey = null
        backChrome = null
        ZoomBackLog.d { "shell bar over pages OFF key=$zoomKey" }
    }

    private var slidePage by mutableStateOf<String?>(null)
    private var slideProgress: () -> Float = { 0f }

    /** A sliding page ([page]) reports its progress (1 = in place): the page beneath shifts with it. */
    internal fun noteSlide(page: String, progress: () -> Float) {
        slidePage = page
        slideProgress = progress
    }

    internal fun endSlide(page: String) {
        if (slidePage == page) slidePage = null
    }

    /**
     * How far in the sliding page on top is (0..1; 0 when the top page does not slide): the page
     * beneath it shifts toward the start edge by that much of the parallax (iOS). A snapshot read.
     */
    fun slideOverProgress(): Float {
        val page = slidePage ?: return 0f
        return if (page == movingPage) slideProgress().coerceIn(0f, 1f) else 0f
    }

    /** The alpha of the shell's bar drawn over the pages: 0 when no page is going back. A snapshot read. */
    fun shellChromeOverPages(): Float = backChrome?.let { 1f - it() }?.coerceIn(0f, 1f) ?: 0f

    /** Whether the page the current transition moves sits directly on the shell. */
    @Volatile
    internal var movingAboveShell: Boolean = false
        private set

    internal fun onTransition(zoomKey: String?, predictive: Boolean, page: String? = null, aboveShell: Boolean = false) {
        ZoomBackLog.d { "transitionSpec zoomKey=$zoomKey predictive=$predictive page=$page aboveShell=$aboveShell" }
        transitionKey = zoomKey
        predictiveBack = predictive
        movingPage = page
        movingAboveShell = aboveShell
    }

    /** As [slideOverProgress], for the shell: only a page sliding directly over it moves it. */
    fun slideOverShell(): Float = if (movingAboveShell) slideOverProgress() else 0f

    private fun hold(key: String) {
        holds[key] = (holds[key] ?: 0) + 1
    }

    private fun release(key: String) {
        val count = holds[key] ?: return
        if (count <= 1) holds.remove(key) else holds[key] = count - 1
    }
}

/** The shell window's zoom controller; null outside one (previews, Activities). */
internal val LocalDetailZoom = staticCompositionLocalOf<DetailZoomController?> { null }

/**
 * Notes [key] as the zoom source — with what the card shows ([coverModel], [title],
 * [subtitle]) for the page to draw while it loads — then runs [onClick] (the navigation).
 */
internal fun DetailZoomController?.tapThen(
    key: DetailZoomKey?,
    coverModel: String?,
    title: String? = null,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    if (this != null && key != null) noteTap(key, coverModel, title, subtitle)
    onClick()
}

/**
 * A card's zoom modifiers: [container] on the whole artwork (backdrop shape included),
 * [cover] on the cover inside it (the same node for a bare cover).
 */
@Immutable
internal class DetailZoomSourceModifiers(val container: Modifier, val cover: Modifier) {
    companion object {
        val None = DetailZoomSourceModifiers(Modifier, Modifier)
    }
}

/**
 * The zoom modifiers for the card with [key] — [DetailZoomSourceModifiers.None] (no work
 * at all) unless a page is opening from, showing over, or going back into this card. While
 * active the card records its picture into a layer the page draws over itself, reports
 * where it is, and hides while the page is up.
 */
@Composable
internal fun rememberDetailZoomSource(
    key: DetailZoomKey?,
    circularCover: Boolean = false,
    coverCorner: Dp = DetailZoomTokens.CardCoverCorner,
): DetailZoomSourceModifiers {
    val controller = LocalDetailZoom.current
    if (key == null || controller == null) return DetailZoomSourceModifiers.None
    val value = key.value
    // Derived: a tap anywhere changes the active keys, but only the card whose own answer
    // flips recomposes — never every cover on the screen.
    val active by remember(controller, value) { derivedStateOf { controller.isActive(value) } }
    if (!active) return DetailZoomSourceModifiers.None
    val layer = rememberGraphicsLayer()
    val cornerPx = with(LocalDensity.current) { coverCorner.toPx() }
    val record = remember(value) { DetailZoomSourceRecord() }
    SideEffect {
        record.layer = layer
        record.coverCornerPx = cornerPx
        record.circularCover = circularCover
    }
    DisposableEffect(controller, value, record) {
        controller.registerSource(value, record)
        onDispose {
            controller.unregisterSource(value, record)
            record.layer = null
        }
    }
    return remember(controller, value, record, layer) {
        DetailZoomSourceModifiers(
            container = Modifier
                .onGloballyPositioned { coordinates ->
                    val full = coordinates.windowRect()
                    val arrived = record.container == null
                    record.container = full
                    record.visibleFraction = DetailZoomGeometry.visibleFraction(full, coordinates.boundsInWindow())
                    if (arrived) controller.noteSourceArrived()
                }
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    // Hidden while its page is up: the page draws this picture where the card
                    // is going (and landed). Fully off screen it would not be flown to anyway.
                    val hidden = controller.isPresented(value) && record.visibleFraction >= DetailZoomTokens.MinVisibleFraction
                    if (!hidden) drawLayer(layer)
                },
            cover = Modifier.onGloballyPositioned { coordinates -> record.cover = coordinates.windowRect() },
        )
    }
}

/** This node's bounds in the window, its layers' transforms (a pressed card's scale) included. */
internal fun LayoutCoordinates.windowRect(): Rect {
    val topLeft = localToWindow(Offset.Zero)
    val bottomRight = localToWindow(Offset(size.width.toFloat(), size.height.toFloat()))
    return Rect(topLeft, bottomRight)
}
