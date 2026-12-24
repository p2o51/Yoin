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
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * The resting two-column player's text over its room (dark theme).
 *
 * Dark Now Playing lights its gradient with four soft points of the cover's colours ([CoverPoints]) whose reach is a
 * share of the window's WIDTH. In a tall window they stay up behind the cover; in a wide one (a phone on its side, a
 * tablet on its side, a near-square window) they fill the whole height, and a pale cover makes the room mid-grey
 * under text that is light because the theme is dark. The page's text stays on one side, white's (51, 2026-12-24:
 * white above black lyrics read as two pages), so two things give:
 *
 *  - the room: where white itself couldn't be read on its palest spot, its lights come down by the least that lets
 *    it ([RestingRoom.light]) - one strength for the whole room, 1 for a dark cover;
 *  - the text: what reads on what really lies behind it keeps its colour, exactly; what doesn't goes toward white by
 *    the least that reads ([restingShift]), keeping its hue on the way. The lyric list goes as one, each line with
 *    the contrast its place in the distance fade has on a dark cover, and the current line stays ahead of it.
 *
 * Light theme needs none of it (its room never leaves the scheme's own light tones), nor do the single-column forms.
 */

/** Artist, time stamps, spine facts; and white on the room's palest spot. */
internal const val RestingTextContrast = 4.5

/** The lyric list's ink: large type. Also the least a region's quiet ink is left at. */
internal const val RestingLargeContrast = 3.0

/** The current lyric line, over what its neighbours have; the chosen tab, over what the others have. */
private const val CurrentLineLead = 1.5

/** A lyric line's ink moves in steps of this much: scrolling over the room it changes a few times on its way, not at every cell. */
private const val InkStep = 1f / 16f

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

    /** How strong the points are lit, of their own strength: all of it, or the most that lets white read everywhere. */
    val light: Float = lightForWhite()

    /** The colour at ([x], [y]) of the window (0..1): what [drawCoverPoints] leaves there. */
    fun at(x: Float, y: Float): Rgb = at(x, y, light)

    private fun at(x: Float, y: Float, light: Float): Rgb {
        val out = DoubleArray(3) { topRgb[it] + (bottomRgb[it] - topRgb[it]) * y }
        for (p in CoverPoints) {
            val d = hypot((x - p.x) * width, (y - p.y) * height) / (p.reach * width)
            val a = coverPointAlpha(d) * CoverPointAlphaDark * light
            if (a <= 0f) continue
            val c = lights[p.color]
            // (BlendMode.Screen)
            for (i in 0..2) out[i] += a * c[i] * (1.0 - out[i])
        }
        return out
    }

    private fun lightForWhite(): Float {
        var light = 1f
        // The palest spot moves a little as the lights come down: found again until white reads on it.
        repeat(LightRounds) {
            val (x, y) = palestSpot(light)
            fun reads(light: Float) = worstContrast(White, listOf(at(x, y, light))) >= RestingTextContrast
            if (reads(light)) return light
            light = leastWhere(from = light, to = 0f, ::reads)
        }
        return light
    }

    private fun palestSpot(light: Float): Pair<Float, Float> {
        val steps = 0..SpotSteps
        return steps.flatMap { x -> steps.map { y -> x.toFloat() / SpotSteps to y.toFloat() / SpotSteps } }
            .maxBy { (x, y) -> relativeLuminance(at(x, y, light)) }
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
private const val LightRounds = 4
private const val SpotSteps = 24

// ── The rule ──

/** [ink] at [alpha] against the ground it reads worst on. */
internal fun worstContrast(ink: Rgb, ground: List<Rgb>, alpha: Double = 1.0): Double = ground.minOf { g ->
    val shown = DoubleArray(3) { g[it] + (ink[it] - g[it]) * alpha }
    contrastOf(relativeLuminance(shown), relativeLuminance(g))
}

private fun contrastOf(a: Double, b: Double): Double = (max(a, b) + 0.05) / (min(a, b) + 0.05)

/** The point nearest [from] on the way to [to] where [holds] does; [to] if it never does. */
private inline fun leastWhere(from: Float, to: Float, holds: (Float) -> Boolean): Float {
    var short = from
    var enough = to
    repeat(14) {
        val mid = (short + enough) / 2f
        if (holds(mid)) enough = mid else short = mid
    }
    return enough
}

/** [ink] taken [shift] of the way to white; 0 is [ink] itself. */
internal fun whitened(ink: Rgb, shift: Float): Rgb = DoubleArray(3) { ink[it] + (1.0 - ink[it]) * shift }

/** How far [ink] has to go toward white to read at [target] on [ground]: 0 where it does already, 1 if nothing does. */
internal fun restingShift(ink: Rgb, ground: List<Rgb>, target: Double): Float = when {
    worstContrast(ink, ground) >= target -> 0f
    worstContrast(White, ground) <= target -> 1f
    else -> leastWhere(0f, 1f) { worstContrast(whitened(ink, it), ground) >= target }
}

/** The least strength that gives [ink] [target] on [ground]; 1 if nothing does. */
private fun strengthFor(ink: Rgb, ground: List<Rgb>, target: Double): Float =
    leastWhere(0f, 1f) { worstContrast(ink, ground, it.toDouble()) >= target }

/** The contrast a line [fade] strong in the distance fade is given: a dark cover's 2.0 far off, a little over 3 beside the current line. */
internal fun fadeContrast(fade: Float): Double =
    (2.0 + 1.2 * (fade - FarFade) / (NeighbourFade - FarFade)).coerceIn(1.9, 3.2)

/**
 * How strong a line that isn't being sung is set over [ground] in the list's [ink]: [fade], or more where that
 * wouldn't show. [held] is what it is set at now, kept while it still does.
 */
internal fun restingLineStrength(ink: Rgb, ground: List<Rgb>, fade: Float, held: Float = 0f): Float {
    // (over the line as a whole, as a fade is seen; not its poorest corner)
    val mean = DoubleArray(3) { i -> ground.sumOf { it[i] } / ground.size }
    val strength = max(fade, strengthFor(ink, listOf(mean), fadeContrast(fade)))
    return if (strength in held - 1.5f * InkStep..held) held else max(fade, stepped(strength))
}

/** [amount] in whole [InkStep]s, never less of it. */
private fun stepped(amount: Float): Float = min(1f, ceil(amount / InkStep - 0.001f) * InkStep)

/** The line being sung, over [ground]. */
internal fun restingCurrentLine(line: Rgb, ground: List<Rgb>): Rgb =
    whitened(line, stepped(restingShift(line, ground, RestingLargeContrast * CurrentLineLead)))

/**
 * How far a region's inks go toward white. [lines] is the lyric list's ink (0: the list stays as it is), [rest] how
 * strong what isn't chosen has to be set in the strong ink, and [turned] is 1 where the region had to move at all.
 */
internal data class RoomShift(
    val strong: Float = 0f,
    val quiet: Float = 0f,
    val accent: Float = 0f,
    val lines: Float = 0f,
    val rest: Float = 0f,
    val turned: Float = 0f,
)

/**
 * The top row's or a page's inks over [ground]: the scheme's own where [strong] reads as text and [quiet] still shows
 * (as on a dark cover), else all of them as far as they need.
 */
internal fun restingRoomShift(strong: Rgb, quiet: Rgb, accent: Rgb, ground: List<Rgb>): RoomShift {
    val strongReads = worstContrast(strong, ground) >= RestingTextContrast
    if (strongReads && worstContrast(quiet, ground) >= RestingLargeContrast) return RoomShift()
    val strongShift = restingShift(strong, ground, RestingTextContrast * CurrentLineLead)
    val chosen = whitened(strong, strongShift)
    // The chosen tab keeps its lead even where the room leaves little to share.
    val others = min(RestingTextContrast, worstContrast(chosen, ground) / CurrentLineLead)
    return RoomShift(
        strong = strongShift,
        quiet = restingShift(quiet, ground, RestingTextContrast),
        accent = restingShift(accent, ground, RestingTextContrast),
        lines = restingShift(quiet, ground, RestingLargeContrast),
        rest = strengthFor(chosen, ground, others),
        turned = 1f,
    )
}

private val White: Rgb = doubleArrayOf(1.0, 1.0, 1.0)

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

/** The host of this screen: its room is worked out once per cover, theme and window size, in the [twoColumn] forms only. */
@Composable
internal fun rememberRestingInkHost(coverField: CoverField?, twoColumn: Boolean, resting: () -> Boolean): RestingInkHost {
    val host = remember { RestingInkHost() }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val latestResting by rememberUpdatedState(resting)
    val atRest by remember { derivedStateOf { latestResting() } }
    val room = remember(coverField, scheme, twoColumn, host.width, host.height) {
        if (!dark || !twoColumn || host.width == 0 || host.height == 0) return@remember null
        restWashColors(
            coverField,
            dark = true,
            fallback = listOf(scheme.primary, scheme.tertiary, scheme.secondary),
            aura = scheme.primary,
        ).room(scheme.surfaceContainer, scheme.background, host.width, host.height)
    }
    SideEffect { host.room = room.takeIf { atRest } }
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

/** The shift alone rides the effects spring: unshifted text is [base] itself, changing as it always did. */
@Composable
private fun rememberShifted(base: Color, shift: Float?): Color = base.shiftedBy(rememberSettled(shift))

private fun Color.shiftedBy(shift: Float): Color =
    if (shift == 0f) this else Color(whitened(argbToRgb(toArgb()), shift).toArgb())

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

/** The lyrics' [column] over the room, and how far its lines go toward white (0: they are as they always were). */
internal data class LyricRoom(val shift: Float, val column: InkSpot)

/** The [LyricRoom] these rows stand in; null where the lines aren't the resting two-column player's. */
internal val LocalLyricRoom = compositionLocalOf<LyricRoom?> { null }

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
    /** The strength of something set in [strong] that isn't the chosen one: [own], or more where that wouldn't read. */
    fun restAlpha(own: Float): Float = max(own, rest)

    /** The strength of a small label in [quiet]: [own], or all of it where the room is pale. */
    fun labelAlpha(own: Float): Float = max(own, turned)
}

private val LocalRoomInk = compositionLocalOf<RoomInk?> { null }

/** The inks to write with here; the scheme's own outside a [RestingInkRegion]. */
@Composable
internal fun roomInk(): RoomInk = LocalRoomInk.current ?: MaterialTheme.colorScheme.let { scheme ->
    RoomInk(strong = scheme.onSurface, quiet = scheme.onSurfaceVariant, accent = scheme.primary)
}

/** A part of the two-column player whose inks go together ([roomInk]), standing at [spot]: the top row, the tabs, or the page (whose lyric rows also get their [LocalLyricRoom]). */
@Composable
internal fun RestingInkRegion(spot: InkSpot, content: @Composable () -> Unit) {
    val host = LocalRestingInk.current
    val scheme = MaterialTheme.colorScheme
    val shift by remember(host, spot, scheme) {
        val strong = argbToRgb(scheme.onSurface.toArgb())
        val quiet = argbToRgb(scheme.onSurfaceVariant.toArgb())
        val accent = argbToRgb(scheme.primary.toArgb())
        derivedStateOf { host.groundAt(spot)?.let { restingRoomShift(strong, quiet, accent, it) } }
    }
    val ink = RoomInk(
        strong = rememberShifted(scheme.onSurface, shift?.strong),
        quiet = rememberShifted(scheme.onSurfaceVariant, shift?.quiet),
        accent = rememberShifted(scheme.primary, shift?.accent),
        rest = rememberSettled(shift?.rest),
        turned = rememberSettled(shift?.turned),
    )
    CompositionLocalProvider(
        LocalRoomInk provides ink,
        LocalLyricRoom provides LyricRoom(shift?.lines ?: 0f, spot),
        content = content,
    )
}

@Composable
private fun paleLyricRoom(): LyricRoom? = LocalLyricRoom.current?.takeIf { it.shift > 0f }

/** The host a lyric row reports its place to: none unless its list has moved, so ordinary scrolling costs nothing. */
@Composable
internal fun lyricRowHost(): RestingInkHost? = LocalRestingInk.current.takeIf { paleLyricRoom() != null }

/** A line that isn't being sung, in a pale room: its colour and how strong it is set. */
internal data class FadedInk(val color: Color, val alpha: Float)

/** A line of the list, in a pale room: null anywhere else. [fade] is its strength in the distance fade. */
@Composable
internal fun rememberFadedLine(row: InkSpot, line: Color, fade: Float): FadedInk? {
    val host = LocalRestingInk.current
    val list = paleLyricRoom() ?: return null
    val faded by remember(host, list, row, line, fade) {
        // One ink for the whole list, the fade in its strength, as ever: a line scrolling over the room is only set
        // stronger or weaker.
        val ink = whitened(argbToRgb(line.toArgb()), list.shift)
        val color = Color(ink.toArgb())
        var held = 0f
        derivedStateOf {
            val ground = host.groundAt(row) ?: host.groundAt(list.column) ?: return@derivedStateOf null
            held = restingLineStrength(ink, ground, fade, held)
            FadedInk(color, held)
        }
    }
    return faded
}

/** The line being sung, in a pale room; [line] anywhere else. */
@Composable
internal fun rememberCurrentLine(row: InkSpot, line: Color): Color {
    val host = LocalRestingInk.current
    val list = paleLyricRoom() ?: return line
    val sung by remember(host, list, row, line) {
        val ink = argbToRgb(line.toArgb())
        derivedStateOf {
            val ground = host.groundAt(row) ?: host.groundAt(list.column) ?: return@derivedStateOf line
            Color(restingCurrentLine(ink, ground).toArgb())
        }
    }
    return sung
}
