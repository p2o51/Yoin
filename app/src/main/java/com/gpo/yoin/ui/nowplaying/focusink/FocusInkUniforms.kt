package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.min

/*
 * Every uniform of the two Focus v15 passes for one frame, as plain float arrays (the prototype's
 * `frame()` uniform block). Pure Kotlin so the same numbers drive the device's RuntimeShaders and
 * the WebGL reference harness (FocusInkRenderTest dumps them). Units follow the prototype: the pool
 * in its own layer's pixels ([poolPx] per dp), the composite in screen pixels ([density] per dp).
 */

/**
 * The palette as currently shown: paper, text and tone chase the target; the inks jump (they spread
 * through the pool instead).
 */
class FocusInkShown(target: FocusInkPalette) {
    var area: List<DoubleArray> = target.area
    var cum: DoubleArray = target.cum
    var accent: DoubleArray = target.accent
    var baseL: DoubleArray = target.base.toLab()
    var paperL: DoubleArray = (if (target.dark) target.base else target.paper).toLab()
    var lightMean: Double = target.lightMean
    var darkMean: Double = target.darkMean
    var inverse: Rgb = target.inverse.copyOf()
    var colA: Rgb = target.lyricActive.copyOf()
    var colR: Rgb = target.lyricRest.copyOf()
    var water: Rgb = target.water

    /** One step of the chase toward [target] by [k] (0..1). */
    fun chase(target: FocusInkPalette, k: Double) {
        fun mix(a: DoubleArray, b: DoubleArray) = DoubleArray(a.size) { a[it] + (b[it] - a[it]) * k }
        area = target.area
        cum = target.cum
        accent = target.accent
        baseL = mix(baseL, target.base.toLab())
        paperL = mix(paperL, (if (target.dark) target.base else target.paper).toLab())
        lightMean += (target.lightMean - lightMean) * k
        darkMean += (target.darkMean - darkMean) * k
        inverse = mix(inverse, target.inverse)
        colA = mix(colA, target.lyricActive)
        colR = mix(colR, target.lyricRest)
        water = target.water
    }

    /** The inks a track change leaves behind (`PB`). */
    fun inks(): Triple<List<DoubleArray>, DoubleArray, DoubleArray> = Triple(area, cum, accent)
}

/** A line's slots in the two glyph atlases (px). [bold] is null where only the rest size is built. */
data class FocusAtlasSlot(val regular: FloatArray, val bold: FloatArray?)

/** One frame of the stage, everything the two passes read. Lengths in dp unless noted. */
class FocusInkFrameInput(
    val widthDp: Float,
    val heightDp: Float,
    val density: Float,
    val poolPx: Float,
    val dark: Boolean,
    /** The pool's clock (seconds) and the track change's stir of every layer's angle. */
    val fieldTime: Double,
    val spin: Double,
    val poolSeed: Pair<Float, Float>,
    val shown: FocusInkShown,
    /** The previous track's inks while they linger, else null. */
    val lingering: Triple<List<DoubleArray>, DoubleArray, DoubleArray>?,
    val paletteSpread: Float,
    val paletteSeed: Float,
    /** The cover on screen (dp); [coverOn] false = nothing drawn (no art yet). */
    val cover: FloatArray,
    val coverOn: Boolean,
    val coverSizeA: Pair<Float, Float>,
    val coverSizeB: Pair<Float, Float>,
    val edge: FocusEdgeShape,
    val coverTopLuminance: Float,
    val track: FocusTrackChange?,
    val trackSeed: Float,
    val frame: FocusLyricFrame,
    val lines: List<FocusLineState>,
    val metrics: List<FocusLineMetric>,
    val slots: (Int) -> FocusAtlasSlot?,
    val stirs: List<FocusStir>,
)

class FocusInkUniforms(val pool: Map<String, FloatArray>, val composite: Map<String, FloatArray>)

private fun f(vararg v: Float) = v
private fun d3(v: DoubleArray) = floatArrayOf(v[0].toFloat(), v[1].toFloat(), v[2].toFloat())

/** The prototype's uniform block for [input]. */
fun focusInkUniforms(input: FocusInkFrameInput): FocusInkUniforms {
    val px = input.poolPx
    val c = input.cover
    val dark = input.dark
    val shown = input.shown
    val phase = input.track?.phase ?: FocusTrackPhase.None
    val trOn = phase.old || phase.new
    val pool = HashMap<String, FloatArray>(64)
    pool["uRes"] = f(input.widthDp * px, input.heightDp * px)
    pool["uPx"] = f(px)
    pool["uTime"] = f((input.fieldTime * FocusInkParams.NatMorph).toFloat())
    pool["uDark"] = f(if (dark) 1f else 0f)
    pool["uCover"] = f(c[0] * px, c[1] * px, c[2] * px, c[3] * px)
    shown.area.forEachIndexed { i, v -> pool["uA$i"] = d3(v) }
    pool["uCum"] = d3(shown.cum)
    val old = input.lingering ?: shown.inks()
    old.first.forEachIndexed { i, v -> pool["uB$i"] = d3(v) }
    pool["uCumB"] = d3(old.second)
    pool["uAccLB"] = d3(old.third)
    val spread = if (input.lingering != null) input.paletteSpread else 2f
    pool["uPalMix"] = f(spread, FocusInkParams.TrRaw.toFloat(), input.paletteSeed)
    pool["uBaseL"] = d3(shown.baseL)
    pool["uPaperL"] = d3(shown.paperL)
    pool["uSeed"] = f(input.poolSeed.first, input.poolSeed.second)
    pool["uChroma"] = f((FocusInkParams.Chroma + if (dark) 0.1 else 0.0).toFloat())
    pool["uLmin"] = f(FocusInkParams.Lmin.toFloat())
    pool["uLmax"] = f((0.44 + (shown.darkMean - 0.30)).toFloat())
    pool["uZone"] = f((c[1] + c[3] * 0.86f) * px, c[3] * 0.26f * px)
    val fr = input.frame
    pool["uCalm"] = f((fr.winTop + 18) * px, (fr.winTop + 170) * px, 72 * px)
    // three swells: the leaving lines, and the cover sinking on a track change (slot 2)
    val sv = Array(3) { FloatArray(4) { 1f } }
    val sk = Array(3) { FloatArray(4) }
    if (trOn && input.track != null && FocusInkParams.TrWave > 0) {
        sv[2] = f((c[0] + c[2] / 2) * px, (c[1] + c[3] * 0.62f) * px, c[2] * 0.5f * px, c[3] * 0.5f * px)
        sk[2] = f(input.track.waveAmp, input.track.m.toFloat(), input.trackSeed, 0f)
    }
    input.stirs.take(if (trOn) 2 else 3).forEachIndexed { j, s ->
        sv[j] = f(s.cx * px, s.cy * px, s.rx * px, s.ry * px)
        sk[j] = f(s.amp, s.soak, s.seed, 0f)
    }
    for (j in 0 until 3) {
        pool["uStir$j"] = sv[j]
        pool["uStirK$j"] = sk[j]
    }
    pool["uPoolK"] = f(
        FocusInkParams.CoverStill.toFloat(),
        (c[1] + c[3]) * px,
        FocusInkParams.Calm.toFloat(),
        FocusInkParams.StirCover.toFloat(),
    )
    pool["uBleedSoft"] = f(FocusInkParams.BleedSoft.toFloat())
    pool["uDarkL"] = f(shown.darkMean.toFloat())
    pool["uSpill"] = f((FocusInkParams.Spill * (1 - sstep(0.0, 0.8, phase.m.toDouble()))).toFloat())
    // the pivot sits where the prototype's does on its 412 × 915 phone, scaled to this screen
    val pivotX = (FocusInkParams.NatX / 412.0 * input.widthDp).toFloat()
    val pivotY = (FocusInkParams.NatY / 915.0 * input.heightDp).toFloat()
    pool["uNat"] = f(1f, pivotX * px, pivotY * px, (0.5 * FocusInkParams.NatIrr).toFloat())
    pool["uNatA"] = focusNaturalAngles(input.fieldTime, input.spin, fr.dir)
    pool["uRough"] = f(FocusInkParams.Rough.toFloat())
    pool["uStillK"] = f(FocusInkParams.StillLow.toFloat())
    pool["uPatS"] = f(1f)
    pool["uAcc"] = f(FocusInkParams.Acc.toFloat(), FocusInkParams.AccArea.toFloat(), FocusInkParams.AccEdge.toFloat())
    pool["uAccL"] = d3(shown.accent)
    val lm = shown.lightMean.toFloat()
    pool["uLm"] = f(lm, lm + 0.043f, lm - 0.082f)
    val far = 4000f
    pool["uBleed"] = f((c[0] - far) * px, c[1] * px, (c[2] + 2 * far) * px, c[3] * px)
    pool["uFe"] = f(c[3] * 0.22f / FocusInkParams.PatternDp.toFloat())

    val dn = input.density
    val comp = HashMap<String, FloatArray>(48)
    comp["uScr"] = f(input.widthDp * dn, input.heightDp * dn)
    comp["uPx"] = f(dn)
    comp["uGrain"] = f((if (dark) FocusInkParams.GrainDark else FocusInkParams.GrainLight).toFloat())
    comp["uGran"] = f((FocusInkParams.Gran * 0.24).toFloat())
    comp["uDark"] = f(if (dark) 1f else 0f)
    comp["uT"] = f(input.fieldTime.toFloat())
    comp["uCovOn"] = f(if (input.coverOn) 1f else 0f)
    comp["uCovR"] = f(c[0] * dn, c[1] * dn, c[2] * dn, c[3] * dn)
    comp["uCovSizeA"] = f(input.coverSizeA.first, input.coverSizeA.second)
    comp["uCovSizeB"] = f(input.coverSizeB.first, input.coverSizeB.second)
    comp["uFB"] = f((FocusInkParams.CoverFadeBottom * input.edge.depth).toFloat())
    comp["uFBLyr"] = f(FocusInkParams.CoverFadeBottom.toFloat())
    comp["uEdgeV"] = f(input.edge.seedX, input.edge.seedY, input.edge.undulation, input.edge.tendrils)
    comp["uEdgeT"] = f((input.fieldTime * FocusInkParams.Flow).toFloat(), FocusInkParams.EdgeFlow.toFloat())
    val m = input.track?.takeIf { it.on }?.m?.toFloat()?.coerceIn(0.0001f, 0.9999f) ?: 0f
    comp["uTr"] = f(m, 0f, input.fieldTime.toFloat(), input.trackSeed)
    comp["uWater"] = d3(shown.water)
    comp["uScrim"] = f(FocusInkParams.Scrim.toFloat(), if (input.coverTopLuminance < 0.42f) 1f else -1f, 72f)
    comp["uBleedSoft"] = f(FocusInkParams.BleedSoft.toFloat())
    comp["uUnderB"] = f(if (input.track?.on == true && input.track.swapped) 1f else 0f)
    comp["uLyrW"] = f(fr.lyricWidth)
    comp["uColA"] = d3(shown.colA)
    comp["uColR"] = d3(shown.colR)
    comp["uColInv"] = d3(shown.inverse)
    comp["uAdapt"] = f(FocusInkParams.Adapt.toFloat())
    comp["uPale"] = f(1f)
    comp["uZoneT"] = f(110f * dn)
    val n = FocusInkShaders.MaxLines
    val box = FloatArray(4 * n)
    val quad = FloatArray(4 * n)
    val uvR = FloatArray(4 * n)
    val uvB = FloatArray(4 * n)
    val la = FloatArray(4 * n)
    val lb = FloatArray(4 * n)
    val lc = FloatArray(4 * n)
    var count = 0
    for (l in input.lines) {
        if (count >= n) break
        val slot = input.slots(l.index) ?: continue
        val metric = input.metrics[l.index]
        val b = focusLineBox(l, metric, fr, dn)
        val q = focusLineQuad(b, l)
        val o = count * 4
        for (k in 0 until 4) {
            box[o + k] = b[k] * dn
            quad[o + k] = q[k] * dn
            uvR[o + k] = slot.regular[k]
            uvB[o + k] = slot.bold?.get(k) ?: 0f
        }
        la[o] = l.cur
        la[o + 1] = l.tone
        la[o + 2] = l.entry
        la[o + 3] = l.soak
        lb[o] = l.start
        lb[o + 1] = if (l.exitOn) 1f else 0f
        lb[o + 2] = if (l.trackEntry) 1f else 0f
        lb[o + 3] = (((l.index % 97) + 97) % 97) * 7.31f
        lc[o] = l.advX
        lc[o + 1] = l.advY
        lc[o + 2] = l.scale
        lc[o + 3] = metric.heightDp
        count++
    }
    comp["uLineCount"] = f(count.toFloat())
    comp["uLBox"] = box
    comp["uLQuad"] = quad
    comp["uLUvR"] = uvR
    comp["uLUvB"] = uvB
    comp["uLA"] = la
    comp["uLB"] = lb
    comp["uLC"] = lc
    return FocusInkUniforms(pool, comp)
}

/** The pool's resolution: 1 px per dp (the prototype's ½ field on its 2× screen), capped for very large windows. */
fun focusPoolPx(widthDp: Float, heightDp: Float): Float = min(1f, kotlin.math.sqrt(420_000f / (widthDp * heightDp)))
