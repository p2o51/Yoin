package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.IntRect
import com.gpo.yoin.ui.nowplaying.focusink.Rgb
import com.gpo.yoin.ui.nowplaying.focusink.argbToRgb
import com.gpo.yoin.ui.nowplaying.focusink.relativeLuminance
import com.gpo.yoin.ui.nowplaying.focusink.toArgb
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * The resting player's text on a pale room (dark theme).
 *
 * Dark Now Playing lights its gradient with four soft points of the cover's colours ([CoverPoints]) whose reach is a
 * share of the window's WIDTH. In a tall window they stay up behind the cover; in a wide one (a phone on its side, a
 * tablet on its side, a near-square window) they fill the whole height, and a pale cover makes the room mid-grey
 * under text that is light because the theme is dark. The room is the owner's (2026-11-05) and stays; the text moves:
 *
 *  - text that reads on what really lies behind it keeps its colour, exactly;
 *  - text that doesn't is taken toward white, or where white can't reach it either toward black, by the least that
 *    reads ([restingShift]), keeping its hue on the way;
 *  - the lyric list turns as one ([restingLyricSide]), and only in a pale room: there each line gets the contrast
 *    its place in the distance fade has on a dark cover, and the current line stays well above it;
 *  - the top row, and the About / Note pages that share the lyrics' column, turn as one too, to the lyrics' side
 *    ([restingRoomShift]).
 *
 * Light theme needs none of it: its room never leaves the scheme's own light tones.
 */

/** Artist, time stamps, spine facts. */
internal const val RestingTextContrast = 4.5

/** The title and the current line's neighbours: large type. */
internal const val RestingLargeContrast = 3.0

/** The current lyric line, over what its neighbours have; the chosen tab, over what the others have. */
private const val CurrentLineLead = 1.5

/** A lyric line's ink moves in steps of this much: scrolling over the room it changes a few times on its way, not at every cell. */
private const val InkStep = 1f / 16f

/** Under this, a neighbour of the current line has lost its fade's own contrast (2.5 and up on a dark cover): a pale room. */
private const val PaleRoomContrast = 2.2

/** A neighbour's strength in the distance fade ([LyricsFullscreenPane]). */
private const val NeighbourFade = 0.62f

/** The strength of the lines far from it. */
private const val FarFade = 0.4f

/** The room is read in cells of a 48th of the window: text moving within one asks for nothing new. */
internal const val RoomCells = 48

/** The dark room as painted at rest: the gradient and the cover's four points, for a window [width] × [height]. */
internal data class RestingRoom(
    val top: Int,
    val bottom: Int,
    val k1: Int,
    val k2: Int,
    val k3: Int,
    val width: Int,
    val height: Int,
) {
    private val topRgb = argbToRgb(top)
    private val bottomRgb = argbToRgb(bottom)
    private val lights = arrayOf(argbToRgb(k1), argbToRgb(k2), argbToRgb(k3))

    /** The colour at ([x], [y]) of the window (0..1): what [drawCoverPoints] leaves there. */
    fun at(x: Float, y: Float): Rgb {
        val out = DoubleArray(3) { topRgb[it] + (bottomRgb[it] - topRgb[it]) * y }
        for (p in CoverPoints) {
            val d = hypot((x - p.x) * width, (y - p.y) * height) / (p.reach * width)
            val a = coverPointAlpha(d) * CoverPointAlphaDark
            if (a <= 0f) continue
            val c = lights[p.color]
            // (BlendMode.Screen)
            for (i in 0..2) out[i] += a * c[i] * (1.0 - out[i])
        }
        return out
    }

    /** The colours behind [cells] (in [RoomCells]ths of the window). */
    fun behind(cells: IntRect): List<Rgb> = List(GroundColumns * GroundRows) { i ->
        val u = (i % GroundColumns) / (GroundColumns - 1f)
        val v = (i / GroundColumns) / (GroundRows - 1f)
        at(
            x = ((cells.left + (cells.right - cells.left) * u) / RoomCells).coerceIn(0f, 1f),
            y = ((cells.top + (cells.bottom - cells.top) * v) / RoomCells).coerceIn(0f, 1f),
        )
    }
}

private const val GroundColumns = 5
private const val GroundRows = 4

// ── The rule ──

/** [ink] at [alpha] against the ground it reads worst on. */
internal fun worstContrast(ink: Rgb, ground: List<Rgb>, alpha: Double = 1.0): Double = ground.minOf { g ->
    val shown = DoubleArray(3) { g[it] + (ink[it] - g[it]) * alpha }
    contrastOf(relativeLuminance(shown), relativeLuminance(g))
}

private fun contrastOf(a: Double, b: Double): Double = (max(a, b) + 0.05) / (min(a, b) + 0.05)

/** [ink] taken [shift] of the way to white (above 0) or black (below 0); 0 is [ink] itself. */
internal fun shifted(ink: Rgb, shift: Float): Rgb {
    val pole = if (shift > 0f) 1.0 else 0.0
    val k = abs(shift).coerceAtMost(1f)
    return DoubleArray(3) { ink[it] + (pole - ink[it]) * k }
}

/** The least shift toward [side] (1 white, -1 black) that gives [ink] [target] on [ground]; the pole if nothing does. */
internal fun shiftToward(ink: Rgb, ground: List<Rgb>, target: Double, side: Int): Float {
    if (worstContrast(shifted(ink, side.toFloat()), ground) <= target) return side.toFloat()
    var lo = 0f
    var hi = 1f
    repeat(12) {
        val mid = (lo + hi) / 2f
        if (worstContrast(shifted(ink, side * mid), ground) >= target) hi = mid else lo = mid
    }
    return side * hi
}

/** How far [ink] has to go to read at [target] on [ground]: 0 where it does already; white before black. */
internal fun restingShift(ink: Rgb, ground: List<Rgb>, target: Double): Float {
    if (worstContrast(ink, ground) >= target) return 0f
    val white = worstContrast(White, ground)
    val side = if (white >= target || white >= worstContrast(Black, ground)) 1 else -1
    return shiftToward(ink, ground, target, side)
}

/** The title over an artist line shifted by [artistShift]: on the same side, and never the fainter of the two. */
internal fun restingTitleShift(title: Rgb, artist: Rgb, artistShift: Float, ground: List<Rgb>): Float {
    if (artistShift == 0f) return restingShift(title, ground, RestingLargeContrast)
    val target = max(RestingLargeContrast, worstContrast(shifted(artist, artistShift), ground))
    if (worstContrast(title, ground) >= target) return 0f
    return shiftToward(title, ground, target, if (artistShift > 0f) 1 else -1)
}

/**
 * The lyric list over [list]: 0 the room isn't pale and the list stays as it is, else the side its lines are taken
 * to. [lead] is the part the current line sits in.
 */
internal fun restingLyricSide(line: Rgb, list: List<Rgb>, lead: List<Rgb>): Int {
    if (worstContrast(line, listOf(meanOf(list)), NeighbourFade.toDouble()) >= PaleRoomContrast) return 0
    fun fit(pole: Rgb) = min(
        1.0,
        min(worstContrast(pole, lead) / RestingTextContrast, worstContrast(pole, list) / fadeContrast(FarFade)),
    )
    return if (fit(White) >= fit(Black)) 1 else -1
}

/** The contrast a line [fade] strong in the distance fade is given: a dark cover's 2.0 far off, a little over 3 beside the current line. */
internal fun fadeContrast(fade: Float): Double =
    (2.0 + 1.2 * (fade - FarFade) / (NeighbourFade - FarFade)).coerceIn(1.9, 3.2)

/** A line that isn't being sung, in a pale room: its colour and how strong it is set. */
internal data class FadedInk(val color: Color, val alpha: Float)

private fun meanOf(ground: List<Rgb>): Rgb = DoubleArray(3) { i -> ground.sumOf { it[i] } / ground.size }

/** The least strength that gives [ink] [target] on [ground]; 1 if nothing does. */
private fun strengthFor(ink: Rgb, ground: List<Rgb>, target: Double): Double {
    var lo = 0.0
    var hi = 1.0
    repeat(12) {
        val mid = (lo + hi) / 2
        if (worstContrast(ink, ground, mid) >= target) hi = mid else lo = mid
    }
    return hi
}

/** A line over [ground] in the list over [list]; [held] is the strength it is set at now, kept while it still does. */
internal fun restingFadedLine(
    line: Rgb,
    list: List<Rgb>,
    ground: List<Rgb>,
    side: Int,
    fade: Float,
    held: Float = 0f,
): FadedInk {
    // One ink for the whole list (what its neighbours need), the fade in its strength, as ever: a line scrolling
    // over the room is only set stronger or weaker.
    val shift = if (side > 0 && worstContrast(line, list) >= RestingLargeContrast) {
        0f
    } else {
        shiftToward(line, list, RestingLargeContrast, side)
    }
    val ink = shifted(line, shift)
    // (over the line as a whole, as a fade is seen; not its poorest corner)
    val strength = strengthFor(ink, listOf(meanOf(ground)), fadeContrast(fade)).toFloat()
    return FadedInk(Color(ink.toArgb()), if (strength in held - 1.5f * InkStep..held) held else stepped(strength))
}

/** [amount] in whole [InkStep]s, never less of it. */
private fun stepped(amount: Float): Float {
    val steps = ceil(abs(amount) / InkStep - 0.001f) * InkStep
    return min(1f, steps) * if (amount < 0f) -1 else 1
}

/** The line being sung, in a pale room. */
internal fun restingCurrentLine(line: Rgb, ground: List<Rgb>, side: Int): Color {
    val target = RestingLargeContrast * CurrentLineLead
    if (side > 0 && worstContrast(line, ground) >= target) return Color(line.toArgb())
    return Color(shifted(line, stepped(shiftToward(line, ground, target, side))).toArgb())
}

/**
 * How far a region's inks go together (a [shifted] each; all 0: they stay as they are). [rest] is how strong what
 * isn't chosen has to be set in the strong ink; [turned] is 1 where the region has turned at all.
 */
internal data class RoomShift(
    val strong: Float = 0f,
    val quiet: Float = 0f,
    val accent: Float = 0f,
    val rest: Float = 0f,
    val turned: Float = 0f,
)

/**
 * The top row's or a page's inks over [ground], all taken to one side: the lyrics' ([lyricSide]) where their room
 * is pale, unless that side can't be read here and the other can. Where the lyrics stay as they are, so do these,
 * as long as [strong] reads as text and [quiet] at [quietReads] (the top row's quiet ink is an arrow, not text).
 */
internal fun restingRoomShift(
    strong: Rgb,
    quiet: Rgb,
    accent: Rgb,
    ground: List<Rgb>,
    lyricSide: Int,
    quietReads: Double,
): RoomShift {
    val reads = worstContrast(strong, ground) >= RestingTextContrast && worstContrast(quiet, ground) >= quietReads
    if (lyricSide == 0 && reads) return RoomShift()
    val white = worstContrast(White, ground)
    val black = worstContrast(Black, ground)
    val best = if (white >= RestingTextContrast || white >= black) 1 else -1
    val side = when {
        lyricSide == 0 -> best
        (if (lyricSide > 0) white else black) >= RestingTextContrast -> lyricSide
        else -> best
    }
    fun toward(ink: Rgb, target: Double) =
        if (side > 0 && worstContrast(ink, ground) >= target) 0f else shiftToward(ink, ground, target, side)
    val strongShift = toward(strong, RestingTextContrast * CurrentLineLead)
    val chosen = shifted(strong, strongShift)
    // The chosen tab keeps its lead even where the room leaves little to share.
    val others = min(RestingTextContrast, worstContrast(chosen, ground) / CurrentLineLead)
    return RoomShift(
        strong = strongShift,
        quiet = toward(quiet, RestingTextContrast),
        accent = toward(accent, RestingTextContrast),
        rest = strengthFor(chosen, ground, others).toFloat(),
        turned = 1f,
    )
}

private val White: Rgb = doubleArrayOf(1.0, 1.0, 1.0)
private val Black: Rgb = doubleArrayOf(0.0, 0.0, 0.0)

// ── On screen ──

/** The room under the resting player's text ([room] null: nothing to correct) and the box it is painted in. */
@Stable
internal class RestingInkHost {
    /** The painted box, set as it is placed. */
    var box: LayoutCoordinates? = null

    /** Its size in px; 0 until it is laid out. */
    var width by mutableIntStateOf(0)
    var height by mutableIntStateOf(0)
    var room by mutableStateOf<RestingRoom?>(null)
}

/** The host of this screen: its room is worked out once per cover, theme and window size. */
@Composable
internal fun rememberRestingInkHost(coverField: CoverField?, resting: () -> Boolean): RestingInkHost {
    val host = remember { RestingInkHost() }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val latestResting by rememberUpdatedState(resting)
    val atRest by remember { derivedStateOf { latestResting() } }
    val room = remember(coverField, scheme, host.width, host.height, atRest) {
        if (!dark || !atRest || host.width == 0 || host.height == 0) return@remember null
        val wash = restWashColors(
            coverField,
            dark = true,
            fallback = listOf(scheme.primary, scheme.tertiary, scheme.secondary),
            aura = scheme.primary,
        )
        RestingRoom(
            top = scheme.surfaceContainer.toArgb(),
            bottom = scheme.background.toArgb(),
            k1 = wash.k1.toArgb(),
            k2 = wash.k2.toArgb(),
            k3 = wash.k3.toArgb(),
            width = host.width,
            height = host.height,
        )
    }
    SideEffect { host.room = room }
    return host
}

/** The box the room is painted in. */
internal fun Modifier.restingInkBox(host: RestingInkHost): Modifier = onPlaced { at ->
    host.box = at
    host.width = at.size.width
    host.height = at.size.height
}

internal val LocalRestingInk = compositionLocalOf<RestingInkHost?> { null }

/** Where one text stands in the room, in cells: written on layout, read where its ink is chosen. */
@Stable
internal class InkSpot {
    var cells by mutableStateOf<IntRect?>(null)
}

@Composable
internal fun rememberInkSpot(): InkSpot = remember { InkSpot() }

/** Reports this node as [spot]'s place in the room. */
internal fun Modifier.inkSpot(spot: InkSpot, host: RestingInkHost?): Modifier = if (host == null) {
    this
} else {
    onGloballyPositioned { at ->
        val box = host.box?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        if (!at.isAttached || box.size.width == 0 || box.size.height == 0) return@onGloballyPositioned
        val b = box.localBoundingBoxOf(at, clipBounds = false)
        if (b.width <= 0f || b.height <= 0f) return@onGloballyPositioned
        val x = RoomCells.toFloat() / box.size.width
        val y = RoomCells.toFloat() / box.size.height
        spot.cells = IntRect(
            floor(b.left * x).toInt(), floor(b.top * y).toInt(), ceil(b.right * x).toInt(), ceil(b.bottom * y).toInt(),
        )
    }
}

/**
 * What lies behind [spot]; null while that isn't known, or where nothing needs correcting. Read it in a derived
 * state, never in composition: the player's text moves with every stage, and only a changed ink is worth composing for.
 */
private fun RestingInkHost?.groundAt(spot: InkSpot): List<Rgb>? {
    val room = this?.room ?: return null
    return spot.cells?.let(room::behind)
}

/** [base] as it reads at [spot] ([RestingTextContrast]). */
@Composable
internal fun rememberRestingInk(spot: InkSpot, base: Color): Color {
    val host = LocalRestingInk.current
    val shift by remember(host, spot, base) {
        val ink = argbToRgb(base.toArgb())
        derivedStateOf { host.groundAt(spot)?.let { restingShift(ink, it, RestingTextContrast) } }
    }
    return rememberShifted(base, shift)
}

/** The title that stands with the artist line at [artistSpot]. */
@Composable
internal fun rememberRestingTitle(artistSpot: InkSpot, title: Color, artist: Color): Color {
    val host = LocalRestingInk.current
    val shift by remember(host, artistSpot, title, artist) {
        val small = argbToRgb(artist.toArgb())
        val large = argbToRgb(title.toArgb())
        derivedStateOf {
            host.groundAt(artistSpot)?.let {
                restingTitleShift(large, small, restingShift(small, it, RestingTextContrast), it)
            }
        }
    }
    return rememberShifted(title, shift)
}

/** The shift alone rides the effects spring: unshifted text is [base] itself, changing as it always did. */
@Composable
private fun rememberShifted(base: Color, shift: Float?): Color = base.shiftedBy(rememberSettled(shift))

private fun Color.shiftedBy(shift: Float): Color =
    if (shift == 0f) this else Color(shifted(argbToRgb(toArgb()), shift).toArgb())

/** [target] on the effects spring; 0 while it isn't known. */
@Composable
private fun rememberSettled(target: Float?): Float {
    val shown = remember { Animatable(target ?: 0f) }
    val placed = remember { booleanArrayOf(target != null) }
    val spec = YoinMotion.defaultEffectsSpec<Float>()
    LaunchedEffect(target) {
        val to = target ?: 0f
        // The first place it is given is where it starts, not a change to show.
        if (!placed[0] && target != null) shown.snapTo(to) else if (shown.value != to) shown.animateTo(to, spec)
        if (target != null) placed[0] = true
    }
    return shown.value
}

/** The lyrics' column over the room: where it is, and the side its lines are taken to (0: as they always were). */
internal data class LyricRoom(val side: Int, val column: InkSpot)

/** The [LyricRoom] these rows stand in; null where the lines aren't the resting two-column player's. */
internal val LocalLyricRoom = compositionLocalOf<LyricRoom?> { null }

@Composable
private fun rememberLyricRoom(column: InkSpot, line: Color): LyricRoom {
    val host = LocalRestingInk.current
    val side by remember(host, column, line) {
        val ink = argbToRgb(line.toArgb())
        derivedStateOf {
            val room = host?.room ?: return@derivedStateOf 0
            val cells = column.cells ?: return@derivedStateOf 0
            val lead = room.behind(cells.copy(bottom = cells.top + (cells.bottom - cells.top + 1) / 2))
            restingLyricSide(ink, room.behind(cells), lead)
        }
    }
    return remember(side, column) { LyricRoom(side, column) }
}

/** A region's inks: the scheme's own, or as far from them as the room asks ([restingRoomShift]). */
internal class RoomInk(
    /** onSurface: names, the chosen tab, icons, a page's words. */
    val strong: Color,
    /** onSurfaceVariant: the back arrow, small labels. */
    val quiet: Color,
    /** primary: headings, links, the note being played. */
    val accent: Color,
    private val rest: Float = 0f,
    private val turned: Float = 0f,
) {
    /** [quiet] for a small label inside something faded to [restAlpha]: as dark as its neighbour where that fade is all the room allows. */
    val quietInFade: Color = if (turned == 0f) quiet else lerp(quiet, strong, turned.coerceIn(0f, 1f))

    /** The strength of something set in [strong] that isn't the chosen one: [own], or more where that wouldn't read. */
    fun restAlpha(own: Float): Float = max(own, rest)

    /** The strength of a small label in [quiet]: [own], or all of it where the region has turned. */
    fun labelAlpha(own: Float): Float = max(own, turned)
}

private val LocalRoomInk = compositionLocalOf<RoomInk?> { null }

/** The inks to write with here; the scheme's own outside a [RestingInkRegion]. */
@Composable
internal fun roomInk(): RoomInk = LocalRoomInk.current ?: MaterialTheme.colorScheme.let { scheme ->
    RoomInk(strong = scheme.onSurface, quiet = scheme.onSurfaceVariant, accent = scheme.primary)
}

/**
 * A part of the two-column player that turns as one ([roomInk]), standing at [spot]: the top row, the tabs, or the
 * lyrics' [column] itself (whose rows also get their [LocalLyricRoom]). All of them follow the lyrics' side.
 */
@Composable
internal fun RestingInkRegion(
    column: InkSpot,
    spot: InkSpot,
    quietReads: Double = RestingTextContrast,
    content: @Composable () -> Unit,
) {
    val host = LocalRestingInk.current
    val scheme = MaterialTheme.colorScheme
    val lyrics = rememberLyricRoom(column, scheme.onSurfaceVariant)
    val shift by remember(host, spot, scheme, lyrics.side, quietReads) {
        val strong = argbToRgb(scheme.onSurface.toArgb())
        val quiet = argbToRgb(scheme.onSurfaceVariant.toArgb())
        val accent = argbToRgb(scheme.primary.toArgb())
        derivedStateOf {
            host.groundAt(spot)?.let { restingRoomShift(strong, quiet, accent, it, lyrics.side, quietReads) }
        }
    }
    val ink = RoomInk(
        strong = rememberShifted(scheme.onSurface, shift?.strong),
        quiet = rememberShifted(scheme.onSurfaceVariant, shift?.quiet),
        accent = rememberShifted(scheme.primary, shift?.accent),
        rest = rememberSettled(shift?.rest),
        turned = rememberSettled(shift?.turned),
    )
    CompositionLocalProvider(LocalRoomInk provides ink, LocalLyricRoom provides lyrics, content = content)
}

/** The host a lyric row reports its place to: none unless its list has turned, so ordinary scrolling costs nothing. */
@Composable
internal fun lyricRowHost(): RestingInkHost? =
    LocalRestingInk.current.takeIf { (LocalLyricRoom.current?.side ?: 0) != 0 }

/** A line of the list, in a pale room: null anywhere else. [fade] is its strength in the distance fade. */
@Composable
internal fun rememberFadedLine(row: InkSpot, line: Color, fade: Float): FadedInk? {
    val host = LocalRestingInk.current
    val list = LocalLyricRoom.current?.takeIf { it.side != 0 } ?: return null
    val faded by remember(host, list, row, line, fade) {
        val ink = argbToRgb(line.toArgb())
        var held = 0f
        derivedStateOf {
            val all = host.groundAt(list.column) ?: return@derivedStateOf null
            val own = host.groundAt(row) ?: return@derivedStateOf restingFadedLine(ink, all, all, list.side, fade)
            restingFadedLine(ink, all, own, list.side, fade, held).also { held = it.alpha }
        }
    }
    return faded
}

/** The line being sung, in a pale room; [line] anywhere else. */
@Composable
internal fun rememberCurrentLine(row: InkSpot, line: Color): Color {
    val host = LocalRestingInk.current
    val list = LocalLyricRoom.current?.takeIf { it.side != 0 } ?: return line
    val sung by remember(host, list, row, line) {
        val ink = argbToRgb(line.toArgb())
        derivedStateOf {
            (host.groundAt(row) ?: host.groundAt(list.column))?.let { restingCurrentLine(ink, it, list.side) } ?: line
        }
    }
    return sung
}
