package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
 *    its place in the distance fade has on a dark cover, and the current line stays well above it.
 *
 * Light theme needs none of it: its room never leaves the scheme's own light tones.
 */

/** Artist, time stamps, spine facts. */
internal const val RestingTextContrast = 4.5

/** The title and the current line's neighbours: large type. */
internal const val RestingLargeContrast = 3.0

/** The current lyric line, over what its neighbours have. */
private const val CurrentLineLead = 1.5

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

internal fun restingFadedLine(line: Rgb, ground: List<Rgb>, side: Int, fade: Float): FadedInk {
    // One ink for every line (the neighbours' own reach), the fade in its strength, as ever.
    val shift = if (side > 0 && worstContrast(line, ground) >= RestingLargeContrast) {
        0f
    } else {
        shiftToward(line, ground, RestingLargeContrast, side)
    }
    val ink = shifted(line, shift)
    val target = fadeContrast(fade)
    // (over the line as a whole, as a fade is seen; not its poorest corner)
    return FadedInk(Color(ink.toArgb()), strengthFor(ink, listOf(meanOf(ground)), target).toFloat())
}

/** The line being sung, in a pale room. */
internal fun restingCurrentLine(line: Rgb, ground: List<Rgb>, side: Int): Color {
    val target = RestingLargeContrast * CurrentLineLead
    if (side > 0 && worstContrast(line, ground) >= target) return Color(line.toArgb())
    return Color(shifted(line, shiftToward(line, ground, target, side)).toArgb())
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
private fun rememberShifted(base: Color, shift: Float?): Color {
    val shown = remember { Animatable(shift ?: 0f) }
    val placed = remember { booleanArrayOf(shift != null) }
    val spec = YoinMotion.defaultEffectsSpec<Float>()
    LaunchedEffect(shift) {
        val to = shift ?: 0f
        // The first place it is given is where it starts, not a change to show.
        if (!placed[0] && shift != null) shown.snapTo(to) else if (shown.value != to) shown.animateTo(to, spec)
        if (shift != null) placed[0] = true
    }
    val s = shown.value
    return if (s == 0f) base else Color(shifted(argbToRgb(base.toArgb()), s).toArgb())
}

/** The lyric list over the room: the side its lines are taken to (0: as they always were) and what lies behind it. */
internal class LyricRoom(val side: Int, val ground: List<Rgb>)

/** The [LyricRoom] of the list around these rows; null where the lines aren't the resting player's. */
internal val LocalLyricRoom = compositionLocalOf<LyricRoom?> { null }

/** A list that stays as it always was. */
private val PlainLyrics = LyricRoom(side = 0, ground = emptyList())

@Composable
internal fun rememberLyricRoom(list: InkSpot, line: Color): LyricRoom {
    val host = LocalRestingInk.current
    val lyrics by remember(host, list, line) {
        val ink = argbToRgb(line.toArgb())
        derivedStateOf {
            val room = host?.room ?: return@derivedStateOf PlainLyrics
            val cells = list.cells ?: return@derivedStateOf PlainLyrics
            val ground = room.behind(cells)
            val lead = room.behind(cells.copy(bottom = cells.top + (cells.bottom - cells.top + 1) / 2))
            val side = restingLyricSide(ink, ground, lead)
            if (side == 0) PlainLyrics else LyricRoom(side, ground)
        }
    }
    return lyrics
}

/** A line of the list, in a pale room: null anywhere else. [fade] is its strength in the distance fade. */
@Composable
internal fun rememberFadedLine(row: InkSpot, line: Color, fade: Float): FadedInk? {
    val host = LocalRestingInk.current
    val list = LocalLyricRoom.current?.takeIf { it.side != 0 } ?: return null
    val faded by remember(host, list, row, line, fade) {
        val ink = argbToRgb(line.toArgb())
        derivedStateOf { restingFadedLine(ink, host.groundAt(row) ?: list.ground, list.side, fade) }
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
        derivedStateOf { restingCurrentLine(ink, host.groundAt(row) ?: list.ground, list.side) }
    }
    return sung
}
