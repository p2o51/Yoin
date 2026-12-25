package com.gpo.yoin.ui.nowplaying.focusink

import com.gpo.yoin.ui.nowplaying.FocusTimedPortraitInsetFraction
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Every uniform of the two Focus v15 passes for one frame, as plain float arrays (the prototype's
 * `frame()` uniform block). Pure Kotlin so the same numbers drive the device's RuntimeShaders and
 * the WebGL reference harness (FocusInkRenderTest dumps them). Units follow the prototype: the pool
 * in its own layer's pixels ([poolPx] per dp), the composite in screen pixels ([density] per dp).
 */

/**
 * The palette as currently shown: text chases the target; the inks jump (they spread
 * through the pool instead).
 */
class FocusInkShown(target: FocusInkPalette) {
    var solid = target.solid
    var area: List<DoubleArray> = target.area
    var cum: DoubleArray = target.cum
    var accent: DoubleArray = target.accent
    var inverse: Rgb = target.inverse.copyOf()
    var colA: Rgb = target.lyricActive.copyOf()
    var colR: Rgb = target.lyricRest.copyOf()
    var water: Rgb = target.water

    /** One step of the chase toward [target] by [k] (0..1), the lines' type by [type]. */
    fun chase(target: FocusInkPalette, k: Double, type: Double = k) {
        fun mix(a: DoubleArray, b: DoubleArray, by: Double = k) = DoubleArray(a.size) { a[it] + (b[it] - a[it]) * by }
        solid = target.solid
        area = target.area
        cum = target.cum
        accent = target.accent
        inverse = mix(inverse, target.inverse)
        colA = mix(colA, target.lyricActive, type)
        colR = mix(colR, target.lyricRest, type)
        water = target.water
    }

    /** The inks a track change leaves behind (`PB`). */
    fun inks(): Triple<List<DoubleArray>, DoubleArray, DoubleArray> = Triple(area, cum, accent)
}

/**
 * The inks in the pool while [new] ones have spread through it by [spread] ([FocusTrackChange.paletteSpread]) from
 * the [old]: a change that starts by then leaves these behind, not the ones that had hardly come up.
 */
fun focusInksInPool(
    old: Triple<List<DoubleArray>, DoubleArray, DoubleArray>,
    new: Triple<List<DoubleArray>, DoubleArray, DoubleArray>,
    spread: Float,
): Triple<List<DoubleArray>, DoubleArray, DoubleArray> {
    val by = spread.coerceIn(0f, 1f).toDouble()
    fun mix(a: DoubleArray, b: DoubleArray) = DoubleArray(b.size) { a[it] + (b[it] - a[it]) * by }
    return Triple(List(new.first.size) { mix(old.first[it], new.first[it]) }, mix(old.second, new.second), mix(old.third, new.third))
}

/**
 * Where the pool's geometry comes from (the prototype's `SCREENS` entries): which cover edges run
 * into the pool, which sides of the cover's rect reach past the screen, the pattern's scale, how the
 * readable zone is measured, the calm band's x range and the circulation's pivot and direction.
 */
data class FocusInkLayout(
    val edges: FloatArray,
    val far: FloatArray,
    val patternScale: Float,
    val general: Boolean,
    val calmX: FloatArray,
    val pivotDp: FloatArray,
    val dir: Float,
    /** The side edges' dissolve depth, × the bottom's (wider where a side runs into the pool). */
    val sideFeather: Float = 1f,
    /**
     * How much of the pool's readability holds apply (its lightness zone and the calm band behind the
     * lines). The phone keeps the prototype's; elsewhere the owner put art first (round 5: the zone,
     * measured from the cover's rect, read as a straight dark band down the cover's right edge).
     */
    val readable: Float = 1f,
    /** The bottom edge's dissolve depth, × the edge shape's (the sides scale with it, × [sideFeather]). */
    val bottomFeather: Float = 1f,
    /** The pool's spill of the cover's edge colours: its front's wobble ×, its reach ×. */
    val bleedWobble: Float = 1f,
    val bleedReach: Float = 1f,
    /** How far the pool's flow swirls the spilled cover colours ×. */
    val bleedSwirl: Float = 1f,
    /** How much the pool's ink tears the cover's dissolving edge (0: its own noise alone). */
    val flowTear: Float = 0f,
    /** The pool's readable zone: 0 by height (the phone), 1 by distance from the cover ([general]); eased between. */
    val layK: Float = if (general) 1f else 0f,
    /** Where the cover's running ink ends at the right at the latest (dp): two columns', at their lyrics. */
    val inkEnd: Float = Float.POSITIVE_INFINITY,
) {
    companion object {
        /** The phone: cover full-bleed on top, only its bottom dissolves, the pool turns clockwise. */
        fun phone(widthDp: Float, heightDp: Float) = FocusInkLayout(
            edges = floatArrayOf(0f, 0f, 0f, 1f),
            far = floatArrayOf(1f, 0f, 1f, 0f),
            patternScale = 1f,
            general = false,
            calmX = floatArrayOf(-1e5f, 1e5f),
            pivotDp = floatArrayOf((FocusInkParams.NatX / 412.0 * widthDp).toFloat(), (FocusInkParams.NatY / 915.0 * heightDp).toFloat()),
            dir = 1f,
        )

        /**
         * Near-square and wide windows (the prototype's 横·A 大封面): the cover fills the height on
         * the left and only its right edge runs into the pool; the lyrics ride a column on the
         * right; the pool turns the other way so the lyrics still rise and a leaving line drifts
         * toward the cover.
         */
        fun wide(lyricXDp: Float, widthDp: Float, heightDp: Float) = FocusInkLayout(
            edges = floatArrayOf(0f, 0f, 1f, 0f),
            far = floatArrayOf(1f, 1f, 0f, 1f),
            patternScale = 1.5f,
            general = true,
            calmX = floatArrayOf(lyricXDp - 42f, widthDp),
            pivotDp = floatArrayOf(lyricXDp - 42f, heightDp * 0.55f),
            dir = -1f,
        )
    }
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
    /** Pool textures: the newer one's share (0..1) and screen px → pool texture px. */
    val poolMix: Float = 1f,
    val poolScale: Float = 1f,
    val poolScaleY: Float = poolScale,
    val previousPoolScale: Float? = null,
    val previousPoolScaleY: Float? = null,
    /** 1 normal / high, 0 low (one blur level for the blots, no granulation). */
    val quality: Float = 1f,
    val layout: FocusInkLayout = FocusInkLayout.phone(widthDp, heightDp),
    /**
     * Entering / leaving Focus (focus-entry script A): the phases, the two fronts (dp: damp, colour ink)
     * and Focus's own cover rect (dp); null once settled.
     */
    val entry: FocusEntry? = null,
    /**
     * The interactions (focus-interact): the impulses alive this frame, the time since the pool's last
     * render (s; the history is carried that far), and the pool's own flow rate (1 playing, slower paused).
     */
    val interactions: FocusInkInteractions? = null,
    val advDt: Float = 0.05f,
    val flowK: Float = 1f,
    val entryFronts: FloatArray? = null,
    val focusCover: FloatArray? = null,
    /** Cover corner radius (px) and how far it has melted into the pool (0..1). */
    val coverCorner: Float = 0f,
    val melt: Float = 1f,
    /** The ink lyrics' share of the hand-off from the app's list (0..1). */
    val lyricsAlpha: Float = 1f,
    /** YOI-47: the leaving song's lines ([FocusLineState.set] 1): their metrics and glyph slots. */
    val metricsOld: List<FocusLineMetric> = emptyList(),
    val slotsOld: (Int) -> FocusAtlasSlot? = { null },
    /** YOI-47, the like: tap x, y (dp), seconds since it, 1 for reduced motion; null when none shows. */
    val like: FloatArray? = null,
    /**
     * YOI-65: where the cover's dissolving right edge stands (a share of its width) and its band's width ×,
     * already eased in with the melt ([FocusCoverCut.Full]: the rect's own edge, the layout's band).
     */
    val coverCut: FocusCoverCut = FocusCoverCut.Full,
    /** How deep the cover's left and right sides fade while it travels ([focusTravellingSides]); null: they don't. */
    val sides: FloatArray? = null,
    /** Where the two covers are sampled, inside their white or black bars ([focusMatteSampling]). */
    val coverMapA: FloatArray = focusMatteSampling(FocusCoverMatte.None, FloatArray(4), 0f),
    val coverMapB: FloatArray = coverMapA,
    /** The title and what stands with it, over the ink; null: none to carry. */
    val textGround: FocusTextGround? = null,
)

/**
 * Both passes' uniforms, filled in place every frame (no per-frame maps or arrays): one buffer per
 * uniform, sized as the AGSL declares it.
 */
class FocusInkUniforms {
    val pool = HashMap<String, FloatArray>(64)
    val composite = HashMap<String, FloatArray>(48)

    /** Each drawn line's glyph set (0 this song's, 1 the leaving song's): the line draws bind by it. */
    val lineSets = FloatArray(FocusInkShaders.MaxLines)
}

private fun MutableMap<String, FloatArray>.buf(name: String, n: Int): FloatArray {
    val b = this[name]
    if (b != null && b.size == n) return b
    return FloatArray(n).also { this[name] = it }
}

private fun MutableMap<String, FloatArray>.f1(name: String, a: Float) {
    buf(name, 1)[0] = a
}

private fun MutableMap<String, FloatArray>.f2(name: String, a: Float, b: Float) {
    val x = buf(name, 2)
    x[0] = a
    x[1] = b
}

private fun MutableMap<String, FloatArray>.f3(name: String, a: Float, b: Float, c: Float) {
    val x = buf(name, 3)
    x[0] = a
    x[1] = b
    x[2] = c
}

private fun MutableMap<String, FloatArray>.f4(name: String, a: Float, b: Float, c: Float, d: Float) {
    val x = buf(name, 4)
    x[0] = a
    x[1] = b
    x[2] = c
    x[3] = d
}

private fun MutableMap<String, FloatArray>.d3(name: String, v: DoubleArray) = f3(name, v[0].toFloat(), v[1].toFloat(), v[2].toFloat())

/** The prototype's uniform block for [input], written into [out] (a fresh buffer set if none given). */
fun focusInkUniforms(input: FocusInkFrameInput, out: FocusInkUniforms = FocusInkUniforms()): FocusInkUniforms {
    val px = input.poolPx
    val c = input.cover
    val dark = input.dark
    val shown = input.shown
    val phase = input.track?.phase ?: FocusTrackPhase.None
    val trOn = phase.old || phase.new
    val pool = out.pool
    pool.f2("uRes", input.widthDp * px, input.heightDp * px)
    pool.f1("uPx", px)
    pool.f1("uTime", (input.fieldTime * FocusInkParams.NatMorph).toFloat())
    pool.f1("uSolid", shown.solid)
    pool.f4("uCover", c[0] * px, c[1] * px, c[2] * px, c[3] * px)
    for (i in 0 until 4) pool.d3(AreaNames[i], shown.area[i])
    pool.d3("uCum", shown.cum)
    val old = input.lingering ?: shown.inks()
    for (i in 0 until 4) pool.d3(OldAreaNames[i], old.first[i])
    pool.d3("uCumB", old.second)
    pool.d3("uAccLB", old.third)
    val spread = if (input.lingering != null) input.paletteSpread else 2f
    pool.f3("uPalMix", spread, FocusInkParams.TrRaw.toFloat(), input.paletteSeed)
    pool.f2("uSeed", input.poolSeed.first, input.poolSeed.second)
    val lay = input.layout
    val fr = input.frame
    // three swells: the leaving lines, and the cover sinking on a track change (slot 2)
    for (j in 0 until 3) {
        pool.f4(StirNames[j], 1f, 1f, 1f, 1f)
        pool.f4(StirKNames[j], 0f, 0f, 0f, 0f)
    }
    if (trOn && input.track != null && FocusInkParams.TrWave > 0) {
        pool.f4(StirNames[2], (c[0] + c[2] / 2) * px, (c[1] + c[3] * 0.62f) * px, c[2] * 0.5f * px, c[3] * 0.5f * px)
        pool.f4(StirKNames[2], input.track.waveAmp, input.track.m.toFloat(), input.trackSeed, 0f)
    }
    val stirCount = minOf(input.stirs.size, if (trOn) 2 else 3)
    for (j in 0 until stirCount) {
        val st = input.stirs[j]
        pool.f4(StirNames[j], st.cx * px, st.cy * px, st.rx * px, st.ry * px)
        pool.f4(StirKNames[j], st.amp, st.soak, st.seed, 0f)
    }
    pool.f4(
        "uPoolK",
        FocusInkParams.CoverStill.toFloat(),
        (c[1] + c[3]) * px,
        FocusInkParams.Calm.toFloat(),
        FocusInkParams.StirCover.toFloat(),
    )
    pool.f1("uBleedSoft", FocusInkParams.BleedSoft.toFloat())
    // the interactions: the impulses, and last frame's pool carried along them (turning with the pool)
    run {
        val ia = pool.buf("uImpA", 24)
        val ib = pool.buf("uImpB", 24)
        val ic = pool.buf("uImpC", 24)
        val ix = input.interactions
        if (ix != null) ix.fill(ia, ib, ic) else {
            ia.fill(0f)
            ib.fill(0f)
            ic.fill(0f)
        }
        val on = ix != null && ix.active
        val om = (2 * Math.PI / FocusInkParams.NatRev * input.flowK).toFloat() * lay.dir
        pool.f4("uAdv", if (on) 1f else 0f, input.advDt, om, if (on) ((input.fieldTime * 7.31) % 1.0).toFloat() else 0f)
    }
    pool.f1("uSpill", (FocusInkParams.Spill * (1 - sstep(0.0, 0.8, phase.m.toDouble()))).toFloat())
    pool.f4("uNat", 1f, lay.pivotDp[0] * px, lay.pivotDp[1] * px, (0.5 * FocusInkParams.NatIrr).toFloat())
    val ang = focusNaturalAngles(input.fieldTime, input.spin, lay.dir)
    pool.f4("uNatA", ang[0], ang[1], ang[2], ang[3])
    // Saturated, flat borders magnify the paper texture. Reduce the high frequencies
    // together in the pool, print and composite, keeping the larger ink currents intact.
    val texture = focusPaperTexture(shown.solid, shown.water)
    pool.f1("uRough", FocusInkParams.Rough.toFloat() * texture)
    pool.f1("uStillK", FocusInkParams.StillLow.toFloat())
    pool.f1("uPatS", lay.patternScale)
    pool.f3("uAcc", FocusInkParams.Acc.toFloat(), FocusInkParams.AccArea.toFloat(), FocusInkParams.AccEdge.toFloat())
    pool.d3("uAccL", shown.accent)
    val far = 4000f
    val fl = lay.far
    // YOI-65: the spill's front starts where the cover's right edge now stands
    val cutW = c[2] * (1f - input.coverCut.k) * lay.edges[2].coerceIn(0f, 1f)
    pool.f4(
        "uBleed",
        (c[0] - far * fl[0]) * px,
        (c[1] - far * fl[1]) * px,
        (c[2] - cutW + far * (fl[0] + fl[2])) * px,
        (c[3] + far * (fl[1] + fl[3])) * px,
    )
    pool.f1("uBleedEnd", minOf(lay.inkEnd, far) * px)
    pool.f3("uBleedK", lay.bleedWobble, lay.bleedReach, lay.bleedSwirl)

    val dn = input.density
    val comp = out.composite
    // the interactions' density on screen (the ripple's squeeze, the push's rim)
    run {
        val ia = pool.getValue("uImpA")
        val ib = pool.getValue("uImpB")
        comp.buf("uImpA", 24).let { ia.copyInto(it) }
        comp.buf("uImpB", 24).let { ib.copyInto(it) }
        val paper = shown.water
        comp.f4("uDens", paper[0].toFloat(), paper[1].toFloat(), paper[2].toFloat(), FocusInteractParams.RipInk.toFloat())
    }
    comp.f2("uScr", input.widthDp * dn, input.heightDp * dn)
    comp.f1("uPx", dn)
    val grain = if (dark) FocusInkParams.GrainDark else FocusInkParams.GrainLight
    comp.f1("uGrain", grain.toFloat() * FocusPaperGrain * texture)
    comp.f1("uGran", if (input.quality > 0.5f) (FocusInkParams.Gran * 0.24).toFloat() * texture * texture else 0f)
    comp.f1("uDark", if (dark) 1f else 0f)
    comp.f1("uT", input.fieldTime.toFloat())
    comp.f1("uPoolMix", input.poolMix)
    comp.f4(
        "uPoolScale",
        input.previousPoolScale ?: input.poolScale,
        input.previousPoolScaleY ?: input.poolScaleY,
        input.poolScale,
        input.poolScaleY,
    )
    comp.f1("uQuality", input.quality)
    comp.f4("uEdgeM", lay.edges[0], lay.edges[1], lay.edges[2], lay.edges[3])
    comp.f1("uSideK", lay.sideFeather)
    comp.f1("uFlowK", lay.flowTear)
    comp.f2("uSubj", input.coverCut.k, input.coverCut.f)
    val bed = if (lay.edges[3] > 0f && input.frame.edgeFade <= 0f) focusInkBed(input.lines, input.frame) else null
    if (bed == null) {
        comp.f4("uBed", 0f, 1f, 0f, 0f)
    } else {
        comp.f4("uBed", bed[0] * dn, bed[1] * dn, bed[2] * input.lyricsAlpha * input.melt, FocusBedWander * dn)
    }
    val sung = focusSungBox(input.lines, input.metrics, input.metricsOld, fr)
    comp.f4("uSung", (sung?.get(0) ?: 0f) * dn, (sung?.get(1) ?: 0f) * dn, (sung?.get(2) ?: 0f) * dn, (sung?.get(3) ?: 0f) * dn)
    comp.f1("uSungK", (sung?.get(4) ?: 0f) * input.lyricsAlpha * input.melt)
    comp.d3("uGround", focusSungGround(shown.water, dark))
    val text = input.textGround
    if (text == null) {
        comp.f4("uText", 0f, 0f, 0f, 0f)
        comp.f4("uTextG", 1f, 1f, 1f, 0f)
        comp.f1("uTextK", 0f)
        comp.f1("uTextW", 1f)
        comp.f4("uTextB", 0f, 0f, 0f, 0f)
        comp.f1("uTextBK", 0f)
    } else {
        val need = focusTextNeed(text.ink, dark)
        val ground = focusTextPaper(shown.water, need, dark)
        comp.f4("uText", text.left * dn, text.top * dn, text.right * dn, text.bottom * dn)
        comp.f4("uTextG", ground[0].toFloat(), ground[1].toFloat(), ground[2].toFloat(), focusGroundLum(need).toFloat())
        comp.f1("uTextK", text.shown * input.melt)
        comp.f1("uTextW", text.thinning)
        val aside = text.aside
        comp.f4("uTextB", (aside?.get(0) ?: 0f) * dn, (aside?.get(1) ?: 0f) * dn, (aside?.get(2) ?: 0f) * dn, (aside?.get(3) ?: 0f) * dn)
        comp.f1("uTextBK", if (aside == null) 0f else text.asideShown * input.melt)
    }
    focusEntryUniforms(input, comp)
    comp.f2("uCovShape", input.coverCorner, input.melt)
    comp.f1("uLyrAlpha", input.lyricsAlpha)
    // the ink front only delays the lines a little: past e .25–.42 they show wherever they are (round 7d: in
    // two columns the front reached the far column late, the lines popped in seconds after)
    comp.f1("uLyrInk", input.entry?.let { if (it.on && !it.outward) sstep(0.25, 0.42, it.e.toDouble()).toFloat() else 1f } ?: 1f)
    val cut = focusLyricCutLine(input.frame)
    comp.f3("uLyrCut", cut[0] * dn, cut[2] * dn, cut[1])
    val lk = input.like
    if (lk != null) comp.f4("uLike", lk[0] * dn, lk[1] * dn, lk[2], lk[3]) else comp.f4("uLike", 0f, 0f, -1f, 0f)
    run {
        // the accent, deep enough to read as ink on the paper (light enough on the dark one)
        val acc = shown.accent.copyOf()
        acc[0] = if (dark) maxOf(acc[0], 0.66) else minOf(acc[0], 0.56)
        val rgb = labToRgb(acc)
        comp.f3("uLikeAcc", rgb[0].toFloat(), rgb[1].toFloat(), rgb[2].toFloat())
    }
    comp.f1("uCovOn", if (input.coverOn) 1f else 0f)
    comp.f4("uCovR", c[0] * dn, c[1] * dn, c[2] * dn, c[3] * dn)
    // YOI-65: wide layouts' narrow band overrides the bottom dissolve's depth (FocusCoverCut.bottom)
    val fadeBottom = input.coverCut.bottom.takeIf { !it.isNaN() }
        ?: ((FocusInkParams.CoverFadeBottom * input.edge.depth).toFloat() * lay.bottomFeather)
    val covX = focusCoverReach(c, lay, fadeBottom, input.melt)
    comp.f4("uCovX", covX[0] * dn, covX[1] * dn, covX[2] * dn, covX[3] * dn)
    comp.f2("uCovSizeA", input.coverSizeA.first, input.coverSizeA.second)
    comp.f2("uCovSizeB", input.coverSizeB.first, input.coverSizeB.second)
    input.coverMapA.let { m ->
        comp.f4("uCovMapA", m[0], m[1], m[2], m[3])
        comp.f4("uCovClipA", m[4], m[5], m[6], m[7])
    }
    input.coverMapB.let { m ->
        comp.f4("uCovMapB", m[0], m[1], m[2], m[3])
        comp.f4("uCovClipB", m[4], m[5], m[6], m[7])
    }
    comp.f1("uFB", fadeBottom)
    comp.f2("uSideT", input.sides?.get(0) ?: 0f, input.sides?.get(1) ?: 0f)
    comp.f1("uFBLyr", FocusInkParams.CoverFadeBottom.toFloat())
    comp.f4("uEdgeV", input.edge.seedX, input.edge.seedY, input.edge.undulation, input.edge.tendrils * input.melt)
    comp.f2("uEdgeT", (input.fieldTime * FocusInkParams.Flow).toFloat(), FocusInkParams.EdgeFlow.toFloat())
    val m = input.track?.takeIf { it.on }?.m?.toFloat()?.coerceIn(0.0001f, 0.9999f) ?: 0f
    comp.f4("uTr", m, 0f, input.fieldTime.toFloat(), input.trackSeed)
    comp.d3("uWater", shown.water)
    comp.f1("uSolid", shown.solid)
    // the status bar's scrim is for a cover under it: a floating one (its top dissolving) has none
    comp.f3("uScrim", FocusInkParams.Scrim.toFloat() * (1f - input.layout.edges[1]).coerceIn(0f, 1f), if (input.coverTopLuminance < 0.42f) 1f else -1f, 72f)
    comp.f1("uBleedSoft", FocusInkParams.BleedSoft.toFloat())
    comp.f1("uUnderB", if (input.track?.on == true && input.track.swapped) 1f else 0f)
    comp.f1("uLyrW", fr.lyricWidth)
    comp.d3("uColA", shown.colA)
    comp.d3("uColR", shown.colR)
    comp.d3("uColInv", shown.inverse)
    comp.f1("uAdapt", FocusInkParams.Adapt.toFloat())
    comp.f1("uPale", 1f)
    comp.f1("uZoneT", 110f * dn)
    val n = FocusInkShaders.MaxLines
    val box = comp.buf("uLBox", 4 * n)
    val quad = comp.buf("uLQuad", 4 * n)
    val uvR = comp.buf("uLUvR", 4 * n)
    val uvB = comp.buf("uLUvB", 4 * n)
    val la = comp.buf("uLA", 4 * n)
    val lb = comp.buf("uLB", 4 * n)
    val lc = comp.buf("uLC", 4 * n)
    var count = 0
    var yMin = Float.POSITIVE_INFINITY
    var yMax = Float.NEGATIVE_INFINITY
    val sets = out.lineSets
    for (l in input.lines) {
        if (count >= n) break
        // a line that can't show takes no slot (nor a line pass): YOI-47, the coming song's lines wait unseen
        // while the old ones dissolve — packed first, they pushed the leaving block out of the slots
        if (l.shown <= 1e-4f) continue
        val slot = (if (l.set == 1) input.slotsOld(l.index) else input.slots(l.index)) ?: continue
        val metric = (if (l.set == 1) input.metricsOld else input.metrics).getOrNull(l.index) ?: continue
        val b = focusLineBox(l, metric, fr, dn)
        val q = focusLineQuad(b, l, metric, fr)
        val o = count * 4
        for (k in 0 until 4) {
            box[o + k] = b[k] * dn
            quad[o + k] = q[k] * dn
            uvR[o + k] = slot.regular[k]
            uvB[o + k] = slot.bold?.get(k) ?: 0f
        }
        yMin = minOf(yMin, q[1] * dn)
        yMax = maxOf(yMax, (q[1] + q[3]) * dn)
        la[o] = l.cur
        la[o + 1] = l.tone
        la[o + 2] = l.entry
        la[o + 3] = l.soak
        lb[o] = l.start
        lb[o + 1] = if (l.exitOn) 1f else 0f
        // the line's own opacity: its entry fade-in and how far it has surfaced while Focus comes in
        lb[o + 2] = l.shown
        lb[o + 3] = (((l.index % 97) + 97) % 97) * 7.31f
        lc[o] = l.advX
        lc[o + 1] = l.advY
        lc[o + 2] = l.scale
        lc[o + 3] = metric.heightDp
        sets[count] = l.set.toFloat()
        count++
    }
    comp.f1("uLineCount", count.toFloat())
    // the band of rows any line can touch: the rest of the screen skips the line loop
    if (count == 0) comp.f2("uLyrY", 1f, 0f) else comp.f2("uLyrY", yMin, yMax)
    return out
}

/** How far a line is there to be read, for its ground: whole a little before the line is, gone as it dries. */
private fun focusSeen(l: FocusLineState): Float =
    (2f * l.shown).coerceAtMost(1f) * (1f - sstep(0.0, 0.6, l.soak.toDouble()).toFloat())

/**
 * The ink's bed under the lyrics (dp): where it starts, where it is whole, and how much of it there is. It is whole
 * from just above the first line there is to read; it follows the lines as they move, and lets go of a leaving one as
 * that dries. Null: no lines.
 */
internal fun focusInkBed(lines: List<FocusLineState>, frame: FocusLyricFrame): FloatArray? {
    var top = Float.NaN
    var strength = 0f
    // from the lowest up: each line lifts the bed to itself as far as it is there to be read
    for (l in lines.asReversed()) {
        // (a leaving line is gone within a few frames; the bed lets go of it at the pace it dries)
        val there = if (l.exitOn) focusSeen(l.copy(opacityIn = 1f)) else focusSeen(l)
        if (there <= 0f) continue
        top = if (top.isNaN()) l.y else minOf(top, top + (l.y - top) * there)
        strength = maxOf(strength, there)
    }
    if (top.isNaN()) return null
    // (a line gliding away takes no more of the cover along than the lines may stand on)
    if (frame.topGone.isFinite()) top = maxOf(top, minOf(frame.winTop, frame.topGone + FocusLeaveFade))
    val whole = top - FocusBedMargin
    return floatArrayOf(whole - FocusBedFeather, whole, FocusBedDepth * strength)
}

/**
 * The line being sung (dp: left, top, right, bottom, and how much of it there is). Through a line change it takes in
 * both lines, each from its own middle outward, so neither is without its ground and nothing jumps. Null: none.
 */
internal fun focusSungBox(lines: List<FocusLineState>, metrics: List<FocusLineMetric>, old: List<FocusLineMetric>, frame: FocusLyricFrame): FloatArray? {
    fun there(l: FocusLineState) = l.cur * focusSeen(l)
    fun metric(l: FocusLineState) = (if (l.set == 1) old else metrics).getOrNull(l.index)
    var sum = 0f
    var middle = 0f
    for (l in lines) {
        if (metric(l) == null) continue
        sum += there(l)
        middle += there(l) * l.yCenter
    }
    if (sum <= 0.01f) return null
    middle /= sum
    var top = middle
    var bottom = middle
    for (l in lines) {
        val m = metric(l) ?: continue
        val share = (there(l) * 2f).coerceAtMost(1f)
        if (share <= 0f) continue
        val half = m.heightDp * l.scale / 2f
        top = minOf(top, middle + (l.yCenter - half - middle) * share)
        bottom = maxOf(bottom, middle + (l.yCenter + half - middle) * share)
    }
    // a column's ground runs across the window like the cover's foot it stands on; beside a cover it keeps to its
    // side, and runs on past the window's: an end close to the screen's edge would make a card of it
    val left = if (frame.edgeFade > 0f) frame.lyricX else -1e4f
    return floatArrayOf(left, top, 1e4f, bottom, sum.coerceAtMost(1f))
}

/** The luminance a ground needs for type of [ink] (light on a [dark] one) to read at 4.5:1, with a little to spare for the grain. */
internal fun focusTextNeed(ink: Rgb, dark: Boolean): Double =
    if (dark) ((relativeLuminance(ink) + 0.05) / 4.5 - 0.05).coerceAtLeast(0.0) / FocusTextNeedSpareDark
    else (4.5 * (relativeLuminance(ink) + 0.05) - 0.05) * FocusTextNeedSpare

/** The [paper]'s ink that comes up under type whose ground must be at [need]: lit past it, or deepened below it. */
internal fun focusTextPaper(paper: Rgb, need: Double, dark: Boolean): Rgb =
    if (dark) focusPaperAt(paper, need * FocusTextGroundDeep, dark = true) else focusPaperLit(paper, need * FocusTextGroundHead)

/** A grey's relative luminance as the shader reckons it (groundLum: gamma 2). */
internal fun focusGroundLum(luminance: Double): Double {
    val l = luminance.coerceIn(0.0, 1.0)
    val s = if (l <= 0.0031308) l * 12.92 else 1.055 * Math.pow(l, 1 / 2.4) - 0.055
    return s * s
}

private const val FocusTextNeedSpare = 1.06

/** (more on a dark ground: there the shader's gamma 2 takes a strong colour for darker than it is) */
private const val FocusTextNeedSpareDark = 1.16
private const val FocusTextGroundHead = 1.4
private const val FocusTextGroundDeep = 0.65

/** The [paper] at a luminance that carries the current line's type: thinned under dark type, deepened under light. */
internal fun focusSungGround(paper: Rgb, dark: Boolean): Rgb = focusPaperAt(paper, if (dark) 0.095 else 0.33, dark)

/** The [paper] thinned ([dark]: deepened) as far as it takes to reach [luminance]. */
internal fun focusPaperAt(paper: Rgb, luminance: Double, dark: Boolean): Rgb {
    val lum = relativeLuminance(paper)
    if (if (dark) lum <= luminance else lum >= luminance) return paper
    val end = if (dark) 0.0 else 1.0
    var low = 0.0
    var high = 1.0
    fun at(t: Double) = DoubleArray(3) { paper[it] + (end - paper[it]) * t }
    repeat(16) {
        val mid = (low + high) / 2
        val l = relativeLuminance(at(mid))
        if (if (dark) l > luminance else l < luminance) low = mid else high = mid
    }
    return at(high)
}

/** The [paper] lit up in its own hue to [luminance] (thinned on from where a channel is full): never paler ink than its own. */
internal fun focusPaperLit(paper: Rgb, luminance: Double): Rgb {
    val most = paper.max()
    if (relativeLuminance(paper) >= luminance || most <= 0.0) return focusPaperAt(paper, luminance, dark = false)
    var low = 1.0
    var high = 1.0 / most
    fun at(k: Double) = DoubleArray(3) { (paper[it] * k).coerceAtMost(1.0) }
    if (relativeLuminance(at(high)) < luminance) return focusPaperAt(at(high), luminance, dark = false)
    repeat(16) {
        val mid = (low + high) / 2
        if (relativeLuminance(at(mid)) < luminance) low = mid else high = mid
    }
    return at(high)
}

/** The bed is whole this far (dp) above its first line, and starts this much (dp) higher still. */
private const val FocusBedMargin = 8f
private const val FocusBedFeather = 30f

/** How far (dp) the bed's edge wanders, and how much of the cover gives way at most. */
private const val FocusBedWander = 14f
private const val FocusBedDepth = 0.96f

/** Tracing paper: the fine grain's share of round 6's (focus-entry refinement 3: −13 %). */
const val FocusPaperGrain = 0.87f

internal fun focusPaperTexture(solid: Float, paper: Rgb): Float {
    val chroma = (paper.max() - paper.min()).toFloat().coerceIn(0f, 1f)
    return 1f - solid * (0.48f + 0.38f * (chroma / 0.72f).coerceAtMost(1f))
}

/**
 * The entry's uniforms. uEntA: on, mode (0 the script, 2 a plain fade), damp front, ink front (dp; the
 * fade: its amount); uEntR: the cover's rect now (dp); uEntR2: its corner radius (dp), -, time, how far
 * it has sunk; uEntF: Focus's cover rect (dp), every side on the screen's edge pushed far out (only its
 * dissolving edges count); uDampC: the damp front's premultiplied tint (the room darkened and a little of
 * the pool's first ink); uEntC: the card's fray, the soak wave, on.
 */
private fun focusEntryUniforms(input: FocusInkFrameInput, comp: MutableMap<String, FloatArray>) {
    val en = input.entry
    val fr = input.entryFronts
    val c = input.cover
    if (en == null || !en.on) {
        comp.f4("uEntA", 0f, 0f, 0f, 0f)
        comp.f4("uEntR", c[0], c[1], c[2], c[3])
        comp.f4("uEntR2", 0f, 0f, 0f, 1f)
        comp.f4("uEntF", c[0], c[1], c[2], c[3])
        comp.f4("uDampC", 0f, 0f, 0f, 0f)
        comp.f3("uEntC", 0f, 0f, 0f)
        return
    }
    comp.f4("uEntA", 1f, if (en.reduced) 2f else 0f, fr?.get(0) ?: 0f, if (en.reduced) en.e else fr?.get(1) ?: 1e5f)
    comp.f4("uEntR", c[0], c[1], c[2], c[3])
    comp.f4("uEntR2", 16f * (1f - en.geo), if (en.outward) 1f else 0f, input.fieldTime.toFloat(), en.geo)
    // A landscape print travels across the screen. Holding the ink back under its
    // final footprint leaves a rectangular patch of the old player ahead of it.
    val f = if (input.layout.dir < 0f) c else input.focusCover ?: c
    val far = 4000f
    val l0 = if (f[0] <= 0.5f) far else 0f
    val t0 = if (f[1] <= 0.5f) far else 0f
    val r0 = if (f[0] + f[2] >= input.widthDp - 0.5f) far else 0f
    val b0 = if (f[1] + f[3] >= input.heightDp - 0.5f) far else 0f
    comp.f4("uEntF", f[0] - l0, f[1] - t0, f[2] + l0 + r0, f[3] + t0 + b0)
    // the damp front: light paper loses 14 %, dark loses 28 %, and takes a little of the pool's first ink
    val ink0 = input.shown.water
    val dk = FocusDampK
    val alpha = if (input.dark) 2 * dk else dk
    comp.f4("uDampC", (ink0[0] * dk * 0.7).toFloat(), (ink0[1] * dk * 0.7).toFloat(), (ink0[2] * dk * 0.7).toFloat(), alpha)
    comp.f3("uEntC", if (en.reduced) 0f else en.fray * (1f - sstep(0.85, 1.0, en.geo.toDouble()).toFloat()), if (en.reduced) 0f else en.soak, 1f)
}

/** How damp the room goes before the ink comes (the prototype's dampK). */
const val FocusDampK = 0.14f

private val AreaNames = arrayOf("uA0", "uA1", "uA2", "uA3")
private val OldAreaNames = arrayOf("uB0", "uB1", "uB2", "uB3")
private val StirNames = arrayOf("uStir0", "uStir1", "uStir2")
private val StirKNames = arrayOf("uStirK0", "uStirK1", "uStirK2")

/** The pool's texture resolution: [poolPxPerDp], capped for very large windows (~420 k px at 1 px per dp). */
fun focusPoolPx(widthDp: Float, heightDp: Float, poolPxPerDp: Float): Float =
    min(poolPxPerDp, kotlin.math.sqrt(420_000f / (widthDp * heightDp)) * poolPxPerDp)

/**
 * One rung of the quality ladder: the pool's px per dp and render rate, whether the paper is
 * granulated and the blots use both blur levels, and the composite's rate while only the pool moves.
 */
data class FocusInkLevel(val poolPx: Float, val poolHz: Float, val quality: Float, val quietHz: Float)

/**
 * The ladder, best first. The stage starts on its tier's rung and steps down (never back up within a
 * focus session) when frames keep missing their vsync (FocusInkStage's governor).
 */
val FocusInkLevels = listOf(
    FocusInkLevel(0.5f, 30f, 1f, 60f),
    FocusInkLevel(0.35f, 20f, 1f, 30f),
    FocusInkLevel(0.3f, 15f, 1f, 30f),
    FocusInkLevel(0.25f, 12f, 0f, 30f),
    FocusInkLevel(0.25f, 10f, 0f, 20f),
)

/** Where a session starts on [FocusInkLevels]: high is debug only, low is power saver / low RAM. */
enum class FocusInkTier(val startLevel: Int) {
    High(0),
    Normal(1),
    Low(3),
}

/** Where the stage puts things for one window (dp): the cover's focus rect, the pool's layout, the lyric frame. */
/**
 * Rebecca's review (YOI-31): a centred cover's side dissolves read as a narrow, straight gradient (a dark
 * pillar from the top); the two-column cover's right edge met the pool steeply at the top. Wider, and
 * wandering along their length ([FocusInkShaders] coverPass).
 */
/** The ink lyrics' alpha at [yDp] (stage dp): the column's long fade down to the title, the shader's `uLyrCut`. */
fun focusLyricCut(yDp: Float, frame: FocusLyricFrame): Float {
    val (end, depth, length) = focusLyricCutLine(frame)
    val t = ((yDp - (end - length)) / length).coerceIn(0f, 1f)
    return 1f - depth * t * t * (3f - 2f * t)
}

/**
 * YOI-47 (51): the lyric column runs on down to just above the title and fades out toward it over a long
 * stretch — never a hard cut above the controls. (y where they are gone, how much, the fade's length; dp.)
 * No mask where the lines fade each as a whole: phones, and beside a cover ([focusWholeLines]).
 */
fun focusLyricCutLine(frame: FocusLyricFrame): FloatArray {
    // Keep a positive shader span even with zero mask strength (smoothstep requires distinct edges).
    if (frame.wholePhraseEntry || frame.edgeFade > 0f) return floatArrayOf(frame.winBottom, 0f, 1f)
    val (end, fade) = focusLyricFadeLine(frame)
    return floatArrayOf(end, 1f, fade)
}

/** The column's fade toward its foot (dp): where it ends, and its length. */
internal fun focusLyricFadeLine(frame: FocusLyricFrame): FloatArray {
    if (frame.wholePhraseEntry) return floatArrayOf(frame.winBottom, 1f)
    val end = frame.winBottom - 4f
    val win = frame.winBottom - frame.winTop
    // (a window of two lines — the big square cover's — keeps a short fade at the title: there is no room)
    val long = if (win < FocusLongFadeMinWindow) FocusLyricFadeMin else (win * FocusLyricFadeShare).coerceIn(FocusLyricFadeMin, FocusLyricFadeMax)
    // where the controls sit over the column (one column), the fade starts no higher than their top: the
    // lines above them stay whole, those running on under them go faint toward the title (and dim further
    // while the controls show)
    val fade = if (frame.edgeFade > 0f) long else minOf(long, (end - (frame.row1 - FocusInkParams.LyricCutGap.toFloat())).coerceAtLeast(FocusLyricFadeMin))
    return floatArrayOf(end, fade)
}

/** The long fade toward the title: this share of the window, within these bounds (dp). */
const val FocusLyricFadeShare = 0.36f
const val FocusLyricFadeMin = 28f
const val FocusLyricFadeMax = 260f

/** Below this window height (dp) the column has only its two lines' room: no long fade. */
const val FocusLongFadeMinWindow = 220f

/** The two-column window's top edge: a line starting there is gone this far (dp) above its top, over [LyricTopFade] dp. */
const val LyricTopFadeGap = 64f
const val LyricTopFade = 56f

/**
 * The cover pass's reach (dp, x y w h): the cover's rect grown past each dissolving edge by half that
 * edge's dissolve depth plus the warp's widest swing, where its dye runs on into the pool (once it melts).
 */
fun focusCoverReach(cover: FloatArray, layout: FocusInkLayout, fadeDepth: Float, melt: Float): FloatArray {
    // the card's wet-paper fray reaches a few dp past its rect on every side
    val pad = FocusCardFrayPad
    if (melt <= 0.002f) return floatArrayOf(cover[0] - pad, cover[1] - pad, cover[2] + 2 * pad, cover[3] + 2 * pad)
    val scale = (cover[3] / 420f).coerceIn(1f, 1.5f)
    // the pool's tear (up to 60 dp, × the cover's scale) and the longer fade-out it needs at the reach
    val warp = CoverWarpReach * scale + layout.flowTear * (60f * scale + 50f)
    val bottom = 0.5f * fadeDepth * cover[3] + warp
    val side = 0.5f * fadeDepth * cover[3] * layout.sideFeather + warp
    // each edge's share scales its reach (YOI-47: the centred cover's edges, the top one too, ease in)
    val l = side * layout.edges[0]
    val t = side * layout.edges[1]
    val r = side * layout.edges[2]
    val b = bottom * layout.edges[3]
    // (never short of the cover itself)
    val right = minOf(cover[0] + cover[2] + r + pad, maxOf(layout.inkEnd, cover[0] + cover[2] + pad))
    return floatArrayOf(cover[0] - l - pad, cover[1] - t - pad, right - (cover[0] - l - pad), cover[3] + t + b + 2 * pad)
}

/**
 * How deep (dp: left, right) the [cover]'s sides fade while it is still on its way. A side that Focus sets on the
 * screen's edge stands inside the screen until then, and cut straight there it drew a line down the picture beside the
 * edges that dissolve. By the distance left to go: none once it is there, so a settled Focus is unchanged.
 */
internal fun focusTravellingSides(cover: FloatArray, rest: FloatArray, full: FloatArray, widthDp: Float, melt: Float): FloatArray {
    fun depth(now: Float, from: Float, to: Float) =
        if (to > 0.5f || from < 1f) 0f else FocusTravelSide * melt * sqrt((now / from).coerceIn(0f, 1f))
    return floatArrayOf(
        depth(cover[0], rest[0], full[0]),
        depth(widthDp - cover[0] - cover[2], widthDp - rest[0] - rest[2], widthDp - full[0] - full[2]),
    )
}

/** The deepest (dp) a travelling side fades. */
private const val FocusTravelSide = 40f

/**
 * YOI-47: a song without lyrics (or none yet) is the centred composition — the cover floats where the
 * app's cover settles, or stands in the window's corner ([edges], [focusSoloEdges]). [k] 0..1 eases [base] (the
 * lyric layout) into it; the pool's turn and pattern stay the lyric layout's (they would jump).
 */
fun focusFloatingLayout(base: FocusInkLayout, k: Float, edges: FloatArray = floatArrayOf(1f, 1f, 1f, 1f)): FocusInkLayout {
    if (k <= 0f) return base
    val t = k.coerceIn(0f, 1f)
    fun l(a: Float, b: Float) = a + (b - a) * t
    return base.copy(
        edges = FloatArray(4) { l(base.edges[it], edges[it]) },
        far = FloatArray(4) { l(base.far[it], 1f - edges[it]) },
        general = true,
        layK = l(base.layK, 1f),
        sideFeather = l(base.sideFeather, FloatingSideFeather),
        readable = l(base.readable, ArtFirstReadable),
        bottomFeather = l(base.bottomFeather, FloatingFeather),
        bleedWobble = l(base.bleedWobble, 1f),
        bleedReach = l(base.bleedReach, 1f),
        bleedSwirl = l(base.bleedSwirl, 1f),
        flowTear = l(base.flowTear, 0f),
        // (no lyrics to end at: the ink runs free again well before the cover is on its own side)
        inkEnd = base.inkEnd + 2000f * t,
    )
}

/**
 * The dissolving edges of a cover flush against the window's right side ([side] 0) or left (1): the one toward the
 * text, and the foot of one that is less than the window's height ([short]). Between the two, both sides.
 */
fun focusSoloEdges(side: Float, short: Boolean): FloatArray =
    floatArrayOf(minOf(1f, 2f * (1f - side)), 0f, minOf(1f, 2f * side), if (short) 1f else 0f)

/**
 * The floating cover's dissolve: its bottom's depth × [FloatingFeather], the sides and the top the same
 * ([FloatingSideFeather]). Shallower than the lyric layouts' one or two dissolving edges: with all four
 * running the picture keeps half its width clear.
 */
const val FloatingFeather = 0.59f
const val FloatingSideFeather = 0.77f

/** [a] eased toward [b] by [t] (dp rects, x y w h). */
fun lerpRect(a: FloatArray, b: FloatArray, t: Float): FloatArray = FloatArray(4) { a[it] + (b[it] - a[it]) * t.coerceIn(0f, 1f) }

/**
 * Past the profile's own reach (½ a dissolve): the edge warp's widest swing, ½ × (76 + 18 + 6) × its
 * strength (≤ 1.2) = 60 dp, plus room for the noise and tendrils and the pass's last 40 dp fade-out.
 */
const val CoverWarpReach = 66f + 60f

/** How far past the card's rect its fray may feather (dp): 4 + .5 dp at full fray, with a margin. */
const val FocusCardFrayPad = 6f

/** Off the phone, the pool's readability holds at this share (art first, owner round 5). */
const val ArtFirstReadable = 0.2f

/**
 * Two columns (device check, round 6): the big landscape cover kept its black ground as a dark column
 * between the picture and the dissolve. Its edges dissolve deeper — the right one from just past the
 * picture — so the whole margin melts like the square's.
 */
const val TwoColumnSideFeather = 1.8f
const val TwoColumnBottomFeather = 1.35f

/**
 * The pool's own spill of the cover's edge colours ran parallel to the cover's right edge at a fixed
 * distance — with a black cover, the dark column the device check saw; and 51 (round 6) still saw a
 * "region" with smoke around it. In two columns the spill is carried out by the flow instead: its front
 * wobbles 3× as far and is broken into the flow's streaks, it reaches 1.4× as far, the flow swirls its
 * colours 2.4× as far, and the pool's ink tears the cover's own edge ([TwoColumnFlowTear]).
 */
const val TwoColumnBleedWobble = 3f
const val TwoColumnBleedReach = 1.4f
const val TwoColumnBleedSwirl = 2.4f
const val TwoColumnFlowTear = 1f

const val CappedSideFeather = 1.45f
const val WideSideFeather = 1.3f

/**
 * [spine]: where the album's spine (书脊, the app's NowPlayingSpine) stands on the pool beside the cover
 * (dp, x y w h), or null where the layout has none.
 */
data class FocusStageGeometry(
    val coverFull: FloatArray,
    val layout: FocusInkLayout,
    val frame: FocusLyricFrame,
    val spine: FloatArray? = null,
    /** Two columns: where the About facts sit, just under the cover (dp: x, top, width). */
    val about: FloatArray? = null,
)

/** The spine's band (two lines of labelLarge and their gap) and its clearance from the cover and the lyrics. */
const val FocusSpineWidth = 48f
const val FocusSpineGap = 20f

/**
 * The square / portrait-tablet cover: this share of the width, short of the spine's strip (owner,
 * round 6: at least ~82 %; 86 % = 579 dp on a 673 × 800 window).
 */
const val FocusBigCoverMaxShare = 0.86f

/** The least room under the big cover for the lyrics (dp): two lines, the current one wrapping, on its foot. */
const val FocusMinLyricsRoom = 110f

/** How far above the title an upcoming line's top may still show in the big-cover layouts (dp). */
const val FocusTitleClearance = 40f

/** Where an upcoming line may still show above the title in the phone / centred layouts (dp). */
const val FocusTitleRunOn = 16f

/** Two lyric lines (a rest one, the gap, the current one wrapping once) and their margin above the title (dp). */
const val FocusTwoLinesDp = 150f

/** From the big cover's foot to the window top (dp): the line just sung rests on the dissolve's tail. */
const val FocusBigCoverLyricGap = 8f

/** Between the cover and the lyrics (dp) where a near-square window holds the cover to the room they leave it. */
const val FocusCoverLyricGap = 24f

/** How far a cover's dissolving edge runs on past its rect in two columns, as a share of its side. */
private const val FocusCoverInkRun = 0.13f

/** In two columns the cover's running ink is gone this far (dp) into the lyrics (all but gone at their first letters). */
private const val FocusCoverInkEnd = 8f

/** Match the single column hero's actual margins, including narrow and inset windows. */
internal fun focusPortraitAbout(left: Float, top: Float, width: Float): FloatArray? {
    if (!left.isFinite() || !top.isFinite() || left < 0f || width <= 2f * left || top < 64f) return null
    return floatArrayOf(left, top - 64f, width - 2f * left, top - 8f)
}

/** Two columns: About shares the title's left edge. */
const val FocusAboutX = 24f

/** The About facts' room (dp) over the artist in two columns without lyrics: two rows. */
const val FocusSoloAboutHeight = 58f

/** The narrowest window (dp) whose capped column puts the cover top-left with the spine. */
const val FocusSpineMinWindow = 600f

/** At least this much (dp) for a leaving line to give way in, where the lyrics start on the cover's foot. */
internal const val FocusLeaveFade = 12f

private const val TabletLyricStart = 0.53f
private const val TabletLyricMargin = 24f

// Measure wrapped lines with the same right margin the renderer reserves.
internal fun focusWideLyricWidth(width: Float, height: Float, available: Float): Float =
    if (height >= 600f && width > height) minOf(available, width * (1f - TabletLyricStart) - TabletLyricMargin) else available

/** The frame the lines are masked in once they took their [room]: over the cover's foot where it now stands. */
internal fun FocusLyricFrame.withRoom(room: FocusLineRoom): FocusLyricFrame {
    if (room == FocusLineRoom.None || !topGone.isFinite()) return this
    val slack = (winTop - topGone - FocusLeaveFade).coerceAtLeast(0f)
    return copy(topGone = topGone - room.coverGive, winTop = winTop - room.coverGive - slack * room.drop)
}

/**
 * The column's cover set down by [inset], its foot [give] dp higher: it goes back up first, and is smaller
 * only by what that leaves (from its corner beside the spine, else about its middle).
 */
internal fun focusCoverGiving(cover: FloatArray, inset: Float, give: Float): FloatArray {
    val up = minOf(give, inset)
    val less = minOf(give - up, cover[3] * 0.5f)
    val x = if (cover[0] > 0.5f) cover[0] + less / 2f else cover[0]
    return floatArrayOf(x, cover[1] + inset - up, cover[2] - less, cover[3] - less)
}

/** The spine runs down the cover's side, clear of the status bar and short of the cover's dissolving foot. */
private fun spineBeside(x: Float, side: Float): FloatArray? {
    val top = 44f
    val len = side - top - 40f
    return if (len < 120f) null else floatArrayOf(x, top, FocusSpineWidth, len)
}

/**
 * The layouts, after the prototype's screens:
 *  - a column (phone, enlarged phone): the cover full-bleed on top — capped at half the height, so on
 *    tablets in portrait and near-square windows it is centred with its sides dissolving too and the
 *    lyrics keep their room (竖);
 *  - two columns (landscape, tablets): the cover top-left, its right and bottom edges running into the
 *    pool, the lyrics in the right column, the pool turning the other way (横).
 * [lyricsTopDp] is the app list's top (the ink lyrics hand off at the same place); NaN = the prototype's rule.
 * [coverInsetDp] is how far a column's cover is set down from the window's top: the lyrics keep clear of its foot there.
 */
fun focusStageGeometry(
    widthDp: Float,
    heightDp: Float,
    twoColumn: Boolean,
    lyricLeftDp: Float,
    lyricWidthDp: Float,
    controlsTopDp: Float,
    titleTopDp: Float,
    lyricsTopDp: Float,
    lyricsBottomDp: Float,
    appCoverRightDp: Float,
    appCoverBottomDp: Float,
    coverInsetDp: Float = 0f,
): FocusStageGeometry {
    val scale = (kotlin.math.min(widthDp, heightDp) / 470f).coerceIn(1f, 1.9f)
    if (twoColumn && !lyricLeftDp.isNaN()) {
        // Keep the tablet print anchored at the top left. The regular lyric list
        // stays fixed. Short landscape phones keep their transport-driven artwork size.
        val compactSide = minOf(maxOf(appCoverRightDp, appCoverBottomDp), lyricLeftDp - 24f).coerceAtLeast(120f)
        val grow = sstep(480.0, 600.0, heightDp.toDouble()).toFloat()
        val spare = (widthDp - lyricLeftDp - lyricWidthDp - TabletLyricMargin).coerceAtLeast(0f)
        val lyricX = lyricLeftDp + minOf(spare, (widthDp * TabletLyricStart - lyricLeftDp).coerceAtLeast(0f)) * grow
        // (a near-square window's cover, and the ink that runs on past its edge, end before the lyrics)
        val square = 1f - sstep(1.3, 1.55, (widthDp / heightDp).toDouble()).toFloat()
        val clear = (lyricX - FocusCoverLyricGap * (1f - square / 2f)) / (1f + FocusCoverInkRun * square)
        val tabletSide = minOf(maxOf(compactSide, minOf(heightDp * 0.76f, lyricLeftDp * 1.16f)), clear)
        val side = compactSide + (tabletSide - compactSide) * grow
        val bottom = if (lyricsBottomDp.isNaN()) heightDp - 40f else lyricsBottomDp
        val top = (if (lyricsTopDp.isNaN()) 96f else lyricsTopDp + 14f) + 12f * grow
        val type = focusActiveSize(lyricWidthDp, twoColumnHeightDp = heightDp) / focusActiveSize(lyricWidthDp)
        return FocusStageGeometry(
            about = floatArrayOf(FocusAboutX, minOf(compactSide + 18f, heightDp * 0.68f), compactSide - FocusAboutX - 8f),
            coverFull = floatArrayOf(0f, 0f, side, side),
            layout = FocusInkLayout(
                edges = floatArrayOf(0f, 0f, 1f, 1f),
                far = floatArrayOf(1f, 1f, 0f, 0f),
                patternScale = scale,
                general = true,
                calmX = floatArrayOf(lyricX - 60f, widthDp),
                pivotDp = floatArrayOf(lyricX - 20f, heightDp * 0.54f),
                dir = -1f,
                sideFeather = TwoColumnSideFeather,
                readable = ArtFirstReadable,
                bottomFeather = TwoColumnBottomFeather,
                bleedWobble = TwoColumnBleedWobble,
                bleedReach = TwoColumnBleedReach,
                bleedSwirl = TwoColumnBleedSwirl,
                flowTear = TwoColumnFlowTear,
                inkEnd = lyricX + FocusCoverInkEnd,
            ),
            frame = FocusLyricFrame(
                winTop = top,
                winBottom = bottom,
                row1 = bottom - 24f,
                lyricX = lyricX,
                lyricWidth = lyricWidthDp,
                dir = -1f,
                edgeFade = 1f,
                history = if (heightDp >= 600f && widthDp > heightDp) 3 else 1,
                rowDp = (FocusInkParams.FsActive * FocusInkParams.LineHeight * type).toFloat(),
            ),
        )
    }
    val halfSide = kotlin.math.min(widthDp, heightDp * 0.5f)
    val capped = halfSide < widthDp - 1f
    // owner (round 5): near-square and portrait-tablet windows put the cover top-left with the spine on
    // its right (the lyrics below, a few lines fewer is fine) — where the spine has the room; else centred
    // (Medium widths and up: a short phone keeps the centred cover)
    val withSpine = capped && widthDp >= FocusSpineMinWindow && widthDp - halfSide >= FocusSpineWidth + 2 * FocusSpineGap
    // owner (round 6, 51's red box on the square tablet): the cover at least ~82 % of the width — as long
    // as the spine keeps its strip and two lyric lines and the title still fit below; the lyrics may be
    // two lines (the one just sung and the current one)
    val titleDp = if (titleTopDp.isNaN()) controlsTopDp + 120f else titleTopDp
    // the inset timed lyrics leave over the cover: its size counts only this much, so it keeps from song to song
    val held = minOf(coverInsetDp, heightDp * FocusTimedPortraitInsetFraction)
    // the spine's cover as the width has it, what is left between it and the two lines, and the air kept there: on the
    // dissolve's tail where there is plenty, clear of the lines where the window holds the cover to the room it leaves
    val widest = minOf(widthDp - FocusSpineWidth - 2 * FocusSpineGap, widthDp * FocusBigCoverMaxShare)
    val spare = titleDp - FocusTwoLinesDp - held - widest
    val lyricGap = if (held > 0f) (FocusCoverLyricGap + 16f - spare).coerceIn(FocusBigCoverLyricGap, FocusCoverLyricGap) else FocusBigCoverLyricGap
    val side = if (withSpine) {
        // never so big that a short square window falls under two lines — set down, its foot stays above them
        val room = if (held > 0f) FocusTwoLinesDp + held + lyricGap else FocusMinLyricsRoom
        kotlin.math.max(halfSide, kotlin.math.min(widest, titleDp - room))
    } else if (capped) {
        // the cover and the lyrics' inset over it share the half: on a short phone the lyrics have none to spare
        halfSide - held
    } else {
        halfSide
    }
    val layout = if (withSpine) {
        FocusInkLayout(
            edges = floatArrayOf(0f, 0f, 1f, 1f),
            far = floatArrayOf(1f, 1f, 0f, 0f),
            patternScale = scale,
            general = true,
            calmX = floatArrayOf(-1e5f, 1e5f),
            pivotDp = floatArrayOf(widthDp * 0.65f, heightDp * 0.7f),
            dir = 1f,
            sideFeather = WideSideFeather,
            readable = ArtFirstReadable,
        )
    } else if (capped) {
        FocusInkLayout(
            edges = floatArrayOf(1f, 0f, 1f, 1f),
            far = floatArrayOf(0f, 1f, 0f, 0f),
            patternScale = scale,
            general = true,
            calmX = floatArrayOf(-1e5f, 1e5f),
            pivotDp = floatArrayOf(widthDp * 0.65f, heightDp * 0.7f),
            dir = 1f,
            sideFeather = CappedSideFeather,
            readable = ArtFirstReadable,
        )
    } else {
        FocusInkLayout.phone(widthDp, heightDp)
    }
    // the app list's top (the hand-off), but never inside the cover's dissolve (short and near-square windows)
    val foot = side + coverInsetDp
    val winTop = if (withSpine) {
        // the big cover: the two lines sit just under it
        kotlin.math.min(foot + lyricGap, titleDp - FocusTwoLinesDp)
    } else if (lyricsTopDp.isNaN()) {
        (controlsTopDp - 199f).coerceIn(foot + 40f, foot + 83f)
    } else {
        kotlin.math.max(lyricsTopDp + 14f, foot + 24f)
    }
    return FocusStageGeometry(
        coverFull = floatArrayOf(if (withSpine) 0f else (widthDp - side) / 2f, 0f, side, side),
        layout = layout,
        spine = if (withSpine) spineBeside(side + FocusSpineGap, side) else null,
        frame = FocusLyricFrame(
            winTop = winTop,
            winBottom = if (titleTopDp.isNaN()) controlsTopDp + 120f else titleTopDp,
            row1 = controlsTopDp,
            lyricX = if (lyricLeftDp.isNaN()) 24f else lyricLeftDp,
            lyricWidth = lyricWidthDp,
            // the big-cover layouts: as many lines as fit between the cover's foot and the title (at least
            // the line just sung and the current one; the transport's cut clears the controls while shown)
            // (and where the window is too short for the long fade toward the title: there it sliced the next line)
            wholePhraseEntry = (widthDp < FocusSpineMinWindow && heightDp > widthDp) ||
                (if (titleTopDp.isNaN()) controlsTopDp + 120f else titleTopDp) - winTop < FocusLongFadeMinWindow,
            topGone = if (withSpine) winTop - FocusLeaveFade else minOf(foot, winTop - FocusLeaveFade),
            emergeAt = if (withSpine) titleDp - FocusTitleClearance else titleDp - FocusTitleRunOn,
        ),
    )
}
