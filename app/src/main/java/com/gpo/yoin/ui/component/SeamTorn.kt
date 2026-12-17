package com.gpo.yoin.ui.component

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * 撕纸, the Torn top seam ([SeamTopStyle.Torn], prototype 2026-12): the chrome reads as a sheet of
 * cardstock laid over the page, and its bottom edge is torn. Content slides under the sheet and is cut
 * by the tear (never faded); along the tear a thin band of the card's white core shows, 1–4dp, wider
 * and narrower as a real tear runs, with loose fibres and a hairline shadow on what lies below.
 *
 * At rest at the top there is no tear: the bar is flat. Over the first [SeamDissolveTokens.TornReveal]
 * of scroll the tear opens (its depth, the core and the shadow all grow from nothing), then holds still.
 * Nothing in it follows speed or time — a torn edge does not ripple.
 *
 * Cheap by construction: the contour is layered value noise with a fixed seed per page, built into four
 * Paths once per width (and density, seed); a frame only scales them by how far the tear is open. The
 * sheet's face is not painted: the content is masked away above the tear, so whatever is behind the
 * viewport — the bar's own colour — shows through, as the tide does.
 */
internal object SeamTorn {
    /** The tear at full open, in px below the seam (y down). Rebuilt only when [ensure] sees a new key. */
    class Edge {
        /** From above the seam down to the paper's edge: the content is cut away under it. */
        val cut = Path()

        /** The white core: between the coloured face's edge and the paper's edge. */
        val core = Path()

        /** The colour bleeding a hair into the core at the face's edge. */
        val bleed = Path()

        /** Loose fibres past the paper's edge, drawn half clear. */
        val fuzz = Path()

        /** A hairline shadow on the content just below the paper's edge. */
        val shadow = Path()

        /** The deepest point of everything drawn, px, for the band's layer. */
        var depth = 0f
            private set

        /** How many times the paths were built (tests: once per width). */
        var builds = 0
            private set

        private var width = -1f
        private var density = 0f
        private var seed = 0

        internal fun matches(width: Float, density: Float, seed: Int): Boolean =
            width == this.width && density == this.density && seed == this.seed

        internal fun built(width: Float, density: Float, seed: Int, depth: Float) {
            this.width = width
            this.density = density
            this.seed = seed
            this.depth = depth
            builds++
        }
    }

    /** One column of the tear, dp below the seam: face edge ≤ paper edge ≤ fibres ≤ shadow. */
    class Column(
        /** Where the coloured face ends (A). */
        val face: Float,
        /** Where the paper ends (B): the white core is A..B. */
        val paper: Float,
        /** Where the loose fibres end. */
        val fibres: Float,
        /** How far the colour bleeds into the core past A. */
        val bleed: Float,
    ) {
        val core: Float get() = paper - face
    }

    /**
     * The tear at [xDp] (dp along the edge) for [seed]. Pure: the same seed gives the same tear, and x
     * alone decides each column, so a wider window only adds tear at the end.
     */
    fun column(xDp: Float, seed: Int): Column {
        // Large → small: a slow wander, the tear's bumps, then the fibrous serration (linear = jagged).
        val wander = Wander * noise(xDp / WanderLength, seed, smooth = true)
        val bumps = Bumps * noise(xDp / BumpLength, seed + 1, smooth = true) +
            Nicks * noise(xDp / NickLength, seed + 2, smooth = true)
        val serration = Serration * noise(xDp / SerrationLength, seed + 3, smooth = false) +
            Fibre * noise(xDp / FibreLength, seed + 4, smooth = false)
        val body = SeamDissolveTokens.TornDepth.value + wander + bumps
        // The core's own width runs on its own noise: a tear's white band swells and pinches.
        val coreMin = SeamDissolveTokens.TornCoreMin.value
        val coreMax = SeamDissolveTokens.TornCoreMax.value
        val coreT = (
            .45f + .5f * noise(xDp / CoreLength, seed + 5, smooth = true) +
                .3f * noise(xDp / CoreShortLength, seed + 6, smooth = true) +
                .12f * noise(xDp / CoreFibreLength, seed + 7, smooth = false)
            ).coerceIn(0f, 1f)
        val core = coreMin + (coreMax - coreMin) * coreT * coreT * (3f - 2f * coreT)
        val paper = max(body + serration, FaceFloor + coreMin)
        // The face's edge is torn too, on its own fine noise, never closer than the thinnest core.
        val face = (body - core + FaceRag * noise(xDp / FaceRagLength, seed + 8, smooth = false))
            .coerceIn(FaceFloor, paper - coreMin)
        // Sparse fibres: most of the edge has a fine fuzz, a few strands reach further.
        val strand = max(0f, noise(xDp / StrandLength, seed + 9, smooth = false))
        val long = max(0f, noise(xDp / LongStrandLength, seed + 10, smooth = true) - .55f) / .45f
        val fibres = paper + FuzzBase + FuzzStrand * strand * strand + FuzzLong * long
        val bleed = BleedBase + BleedVar * max(0f, noise(xDp / BleedLength, seed + 11, smooth = false))
        return Column(face = face, paper = paper, fibres = fibres, bleed = min(bleed, paper - face))
    }

    /** Builds [edge] for [width] px, unless it already holds this width, density and [seed]. */
    fun Density.ensure(edge: Edge, width: Float, seed: Int): Edge {
        if (edge.matches(width, density, seed)) return edge
        val step = SeamDissolveTokens.TornStep.toPx()
        val margin = SeamDissolveTokens.TornStep.toPx() * 4f
        val count = ceil((width + margin * 2f) / step).toInt() + 1
        val xs = FloatArray(count)
        val face = FloatArray(count)
        val paper = FloatArray(count)
        val fibres = FloatArray(count)
        val bleed = FloatArray(count)
        val shadow = SeamDissolveTokens.TornShadow.toPx()
        var deepest = 0f
        for (i in 0 until count) {
            val x = min(-margin + i * step, width + margin)
            val c = column(x / density, seed)
            xs[i] = x
            face[i] = c.face * density
            paper[i] = c.paper * density
            fibres[i] = c.fibres * density
            bleed[i] = (c.face + c.bleed) * density
            deepest = max(deepest, max(fibres[i], paper[i] + shadow))
        }
        val top = -margin
        edge.cut.rewind()
        edge.cut.moveTo(xs[0], top)
        for (i in 0 until count) edge.cut.lineTo(xs[i], paper[i])
        edge.cut.lineTo(xs[count - 1], top)
        edge.cut.close()
        edge.core.band(xs, upper = face, lower = paper)
        edge.bleed.band(xs, upper = face, lower = bleed)
        edge.fuzz.band(xs, upper = paper, lower = fibres)
        edge.shadow.band(xs, upper = paper, lower = FloatArray(count) { paper[it] + shadow })
        edge.built(width, density, seed, ceil(deepest) + 1f)
        return edge
    }

    /** How far the tear is open after [scrolledPx] of scroll: eased in over the reveal distance. */
    fun open(scrolledPx: Float, revealPx: Float): Float {
        val t = seamReveal(scrolledPx, revealPx)
        return 1f - (1f - t) * (1f - t)
    }

    /**
     * The paper's colours for a sheet whose face is [face] (null: unknown, judged by [night]). The core is
     * filled with a repeating opacity ramp across x ([fibrePx] per period): paper fibre, not a flat strip.
     * In the dark it is a cool grey a little below the face's brightness, its fibre clearly broken up;
     * in the light the warm white is barely touched.
     */
    fun colors(face: Color?, night: Boolean, fibrePx: Float, seed: Int = 0): Colors {
        val dark = if (face != null) face.luminance() < DarkFaceLuminance else night
        val felt = dark && feltDarkCore
        val base = when {
            felt -> CoreDarkFelt
            dark -> CoreDark
            else -> CoreLight
        }
        val tint = when {
            felt -> CoreTintDarkFelt
            dark -> CoreTintDark
            else -> CoreTintLight
        }
        val core = if (face != null) lerp(base, face, tint) else base
        val (low, high) = when {
            felt -> 1f to 1f
            dark -> FibreLowDark to 1f
            else -> FibreLowLight to 1f
        }
        // Periodic: the last stop repeats the first, so the tiles meet without a seam.
        val stops = Array(FibreStops + 1) { i ->
            val k = i % FibreStops
            val n = .8f * noise(k * .73f, seed + 12, smooth = false) + .2f * noise(k * .17f, seed + 13, smooth = true)
            val a = low + (high - low) * (.5f + .5f * n).coerceIn(0f, 1f)
            i.toFloat() / FibreStops to core.copy(alpha = a)
        }
        return Colors(
            core = core,
            coreBrush = Brush.horizontalGradient(
                colorStops = stops,
                startX = 0f,
                endX = max(1f, fibrePx),
                tileMode = TileMode.Repeated,
            ),
            bleed = face?.copy(alpha = BleedAlpha) ?: Color.Transparent,
            fuzz = core.copy(alpha = FuzzAlpha),
            shadow = Color.Black.copy(alpha = if (dark) ShadowAlphaDark else ShadowAlphaLight),
        )
    }

    class Colors(val core: Color, val coreBrush: Brush, val bleed: Color, val fuzz: Color, val shadow: Color)

    /** Review renders only: the first round's warm, flat dark core ("felt"), to compare with the fibre one. */
    @Volatile
    internal var feltDarkCore: Boolean = false

    /** A closed band between two contours sampled at the same xs: [upper] left → right, [lower] back. */
    private fun Path.band(xs: FloatArray, upper: FloatArray, lower: FloatArray) {
        rewind()
        moveTo(xs[0], upper[0])
        for (i in 1 until xs.size) lineTo(xs[i], upper[i])
        for (i in xs.size - 1 downTo 0) lineTo(xs[i], lower[i])
        close()
    }

    /** Value noise in [-1, 1] at [x] (lattice units), smoothstep or linear between lattice points. */
    internal fun noise(x: Float, seed: Int, smooth: Boolean): Float {
        val cell = floor(x)
        val i = cell.toInt()
        val f = x - cell
        val t = if (smooth) f * f * (3f - 2f * f) else f
        val a = hash(i, seed)
        return a + (hash(i + 1, seed) - a) * t
    }

    private fun hash(i: Int, seed: Int): Float {
        var h = i * -0x61c88647 + seed * 0x27d4eb2d
        h = h xor (h ushr 15)
        h *= 0x2c1b3c6d
        h = h xor (h ushr 12)
        h *= 0x297a2d39
        h = h xor (h ushr 15)
        return (h ushr 8) / 8_388_608f - 1f
    }

    // The tear's octaves, dp (amplitude) over dp (length).
    private const val Wander = 3f
    private const val WanderLength = 170f
    private const val Bumps = 1.9f
    private const val BumpLength = 48f
    private const val Nicks = 1f
    private const val NickLength = 15f
    private const val Serration = .42f
    private const val SerrationLength = 4.5f
    private const val Fibre = .26f
    private const val FibreLength = 1.6f

    private const val CoreLength = 36f
    private const val CoreShortLength = 10f
    private const val CoreFibreLength = 2.6f

    /** The coloured face never reaches the seam itself (the bar would look cut). */
    private const val FaceFloor = .5f
    private const val FaceRag = .35f
    private const val FaceRagLength = 3.1f

    private const val FuzzBase = .15f
    private const val FuzzStrand = .7f
    private const val StrandLength = 1.3f
    private const val FuzzLong = .9f
    private const val LongStrandLength = 6f

    private const val BleedBase = .25f
    private const val BleedVar = .45f
    private const val BleedLength = 2.2f

    private const val DarkFaceLuminance = .3f

    /** A warm paper white; in the dark a cool grey, so the core never glares and reads as fibre. */
    private val CoreLight = Color(0xFFFFFCF4)
    private val CoreDark = Color(0xFFA6A9AC)
    private val CoreDarkFelt = Color(0xFFBDB5A9)
    private const val CoreTintLight = .06f
    private const val CoreTintDark = .1f
    private const val CoreTintDarkFelt = .18f

    /** The core's fibre: opacity stops across one period, low end per theme. */
    private const val FibreStops = 96
    private const val FibreLowDark = .6f
    private const val FibreLowLight = .84f
    private const val BleedAlpha = .55f
    private const val FuzzAlpha = .5f
    private const val ShadowAlphaLight = .1f
    private const val ShadowAlphaDark = .32f
}
