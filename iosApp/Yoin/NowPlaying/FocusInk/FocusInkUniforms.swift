import Foundation
import simd

/*
 * Every uniform of Focus v15's Metal passes for one frame (Android FocusInkUniforms.kt's `focusInkUniforms`, the
 * prototype's `frame()` uniform block), written into the structs of FocusInkGPUTypes.swift. Units follow the
 * prototype: the pool in its own texture's pixels (`poolPx` per point), the composite in screen pixels
 * (`density` per point). iOS differences: see FocusInkCompU.
 */

/// The prototype's three inks a track change leaves behind (`PB`).
typealias FocusInks = (area: [[Double]], cum: [Double], accent: [Double])

/// The palette as currently shown: the lyrics' inks chase the target; the pool's inks and paper jump (they spread
/// through the pool instead).
final class FocusInkShown {
    var solid: Float
    var area: [[Double]]
    var cum: [Double]
    var accent: [Double]
    var inverse: FocusRgb
    var colA: FocusRgb
    var colR: FocusRgb
    var water: FocusRgb

    init(_ target: FocusInkPalette) {
        solid = target.solid
        area = target.area
        cum = target.cum
        accent = target.accent
        inverse = target.inverse
        colA = target.lyricActive
        colR = target.lyricRest
        water = target.water
    }

    /// One step of the chase toward `target` by `k` (0…1), its type by `type`: while the old song's paper lingers, the
    /// lines keep its ink until the new one has come up under them.
    func chase(_ target: FocusInkPalette, _ k: Double, type: Double) {
        func mix(_ a: [Double], _ b: [Double], _ by: Double) -> [Double] { (0..<a.count).map { a[$0] + (b[$0] - a[$0]) * by } }
        solid = target.solid
        area = target.area
        cum = target.cum
        accent = target.accent
        inverse = mix(inverse, target.inverse, k)
        colA = mix(colA, target.lyricActive, type)
        colR = mix(colR, target.lyricRest, type)
        water = target.water
    }

    /// The inks a track change leaves behind (`PB`).
    func inks() -> FocusInks { (area, cum, accent) }
}

/// The inks in the pool while a change is under way, `spread` of the way from `old` to `new`: what the next one
/// leaves behind when it comes before this one is through.
func focusInksInPool(_ old: FocusInks, _ new: FocusInks, _ spread: Float) -> FocusInks {
    let k = Double(min(max(spread, 0), 1))
    func mix(_ a: [Double], _ b: [Double]) -> [Double] { zip(a, b).map { $0 + ($1 - $0) * k } }
    return (zip(old.area, new.area).map { mix($0, $1) }, mix(old.cum, new.cum), mix(old.accent, new.accent))
}

/// A line's slots in the two glyph atlases: NORMALISED texture rects (x, y, w, h); `bold` nil where only the rest
/// size is built.
struct FocusAtlasSlot: Equatable, Sendable {
    var regular: SIMD4<Float>
    var bold: SIMD4<Float>?
}

/// One frame of the stage, everything the passes read. Lengths in points unless noted.
struct FocusInkFrameInput {
    var widthDp: Float
    var heightDp: Float
    /// Screen pixels per point.
    var density: Float
    /// Pool texture pixels per point.
    var poolPx: Float
    var dark: Bool
    /// The pool's clock (seconds) and the track change's stir of every layer's angle.
    var fieldTime: Double
    var spin: Double
    var poolSeed: SIMD2<Float>
    var shown: FocusInkShown
    /// The previous track's inks while they linger, else nil.
    var lingering: FocusInks?
    var paletteSpread: Float
    var paletteSeed: Float
    /// The cover on screen (points, x y w h); `coverOn` false = nothing drawn (no art yet).
    var cover: [Float]
    var coverOn: Bool
    /// The two covers' texture sizes (pixels).
    var coverSizeA: SIMD2<Float>
    var coverSizeB: SIMD2<Float>
    var edge: FocusEdgeShape
    var coverTopLuminance: Float
    var track: FocusTrackChange?
    var trackSeed: Float
    var frame: FocusLyricFrame
    var lines: [FocusLineState]
    var metrics: [FocusLineMetric]
    var slots: (Int) -> FocusAtlasSlot?
    var stirs: [FocusStir]
    /// Pool textures: the newer one's share (0…1).
    var poolMix: Float = 1
    /// 1 normal / high, 0 low (one blur level for the blots, no granulation).
    var quality: Float = 1
    var layout: FocusInkLayout? = nil
    /// Entering / leaving Focus: the phases, the two fronts (points: damp, colour ink) and Focus's own cover rect;
    /// nil once settled.
    var entry: FocusEntry? = nil
    /// The interactions alive this frame, the time since the pool's last render (s), the pool's own flow rate.
    var interactions: FocusInkInteractions? = nil
    var advDt: Float = 0.05
    var flowK: Float = 1
    var entryFronts: [Float]? = nil
    var focusCover: [Float]? = nil
    /// Cover corner radius (screen px) and how far it has melted into the pool (0…1).
    var coverCorner: Float = 0
    var melt: Float = 1
    /// The ink lyrics' share of the hand-off from the app's list (0…1).
    var lyricsAlpha: Float = 1
    /// How much of the transport shows over the lyrics (0…1): the lines under it dim by this much.
    var controlsShown: Float = 0
    /// YOI-47: the leaving song's lines (`FocusLineState.set` 1): their metrics and glyph slots.
    var metricsOld: [FocusLineMetric] = []
    var slotsOld: (Int) -> FocusAtlasSlot? = { _ in nil }
    /// YOI-47, the like: tap x, y (points), seconds since it, 1 for Reduce Motion; nil when none shows.
    var like: SIMD4<Float>? = nil
    /// Where the cover's dissolving right edge stands and its band's width ×, already eased in with the melt.
    var coverCut: FocusCoverCut = .full
    /// Where the two covers are sampled, inside their white or black bars (`focusMatteSampling`).
    var coverMapA: [Float] = [0, 0, 1, 1, 0, 0, 1, 1]
    var coverMapB: [Float] = [0, 0, 1, 1, 0, 0, 1, 1]
    /// The title and what stands with it, over the ink; nil: none to carry.
    var textGround: FocusTextGround? = nil

    var resolvedLayout: FocusInkLayout { layout ?? .phone(widthDp, heightDp) }
}

/// Both passes' uniforms for one frame.
struct FocusInkUniformSet {
    var pool = FocusInkPoolU()
    var impulses = FocusInkImpulses()
    var comp = FocusInkCompU()
    /// One per line drawn (≤ `focusInkMaxLines`), in draw order.
    var lines: [FocusInkLineU] = []
    /// Each drawn line's glyph set (0 this song's, 1 the leaving song's): the line draws bind its atlas.
    var lineSets: [Int] = []
    /// The cover pass's reach (uCovX) in screen px, for the cover draw.
    var coverReachPx = SIMD4<Float>()
}

/// Max lyric lines the composite draws in one frame.
let focusInkMaxLines = 20

@inline(__always) private func v1(_ a: Float) -> SIMD4<Float> { SIMD4(a, 0, 0, 0) }
@inline(__always) private func v2(_ a: Float, _ b: Float) -> SIMD4<Float> { SIMD4(a, b, 0, 0) }
@inline(__always) private func v3(_ a: Float, _ b: Float, _ c: Float) -> SIMD4<Float> { SIMD4(a, b, c, 0) }
@inline(__always) private func d3(_ v: [Double]) -> SIMD4<Float> { SIMD4(Float(v[0]), Float(v[1]), Float(v[2]), 0) }

/// The prototype's uniform block for `input`, written into `out` (its line list reused).
func focusInkUniforms(_ input: FocusInkFrameInput, into out: inout FocusInkUniformSet) {
    let px = input.poolPx
    let c = input.cover
    let dark = input.dark
    let shown = input.shown
    let phase = input.track?.phase ?? .none
    let trOn = phase.old || phase.new
    let lay = input.resolvedLayout

    // ---- the pool ----
    var p = FocusInkPoolU()
    p.uRes = v2(input.widthDp * px, input.heightDp * px)
    p.uPx = v1(px)
    p.uTime = v1(Float(input.fieldTime * FocusInkParams.natMorph))
    p.uSolid = v1(shown.solid)
    p.uCover = SIMD4(c[0] * px, c[1] * px, c[2] * px, c[3] * px)
    p.uA0 = d3(shown.area[0])
    p.uA1 = d3(shown.area[1])
    p.uA2 = d3(shown.area[2])
    p.uA3 = d3(shown.area[3])
    p.uCum = d3(shown.cum)
    let old = input.lingering ?? shown.inks()
    p.uB0 = d3(old.area[0])
    p.uB1 = d3(old.area[1])
    p.uB2 = d3(old.area[2])
    p.uB3 = d3(old.area[3])
    p.uCumB = d3(old.cum)
    p.uAccLB = d3(old.accent)
    let spread: Float = input.lingering != nil ? input.paletteSpread : 2
    p.uPalMix = v3(spread, Float(FocusInkParams.trRaw), input.paletteSeed)
    p.uSeed = v2(input.poolSeed.x, input.poolSeed.y)
    let fr = input.frame
    // three swells: the leaving lines, and the cover sinking on a track change (slot 2)
    var stir = [SIMD4<Float>](repeating: SIMD4(1, 1, 1, 1), count: 3)
    var stirK = [SIMD4<Float>](repeating: SIMD4<Float>(), count: 3)
    if trOn, let track = input.track, FocusInkParams.trWave > 0 {
        stir[2] = SIMD4((c[0] + c[2] / 2) * px, (c[1] + c[3] * 0.62) * px, c[2] * 0.5 * px, c[3] * 0.5 * px)
        stirK[2] = SIMD4(track.waveAmp, Float(track.m), input.trackSeed, 0)
    }
    let stirCount = min(input.stirs.count, trOn ? 2 : 3)
    for j in 0..<stirCount {
        let st = input.stirs[j]
        stir[j] = SIMD4(st.cx * px, st.cy * px, st.rx * px, st.ry * px)
        stirK[j] = SIMD4(st.amp, st.soak, st.seed, 0)
    }
    p.uStir0 = stir[0]
    p.uStir1 = stir[1]
    p.uStir2 = stir[2]
    p.uStirK0 = stirK[0]
    p.uStirK1 = stirK[1]
    p.uStirK2 = stirK[2]
    p.uPoolK = SIMD4(Float(FocusInkParams.coverStill), (c[1] + c[3]) * px, Float(FocusInkParams.calm),
                     Float(FocusInkParams.stirCover))
    p.uBleedSoft = v1(Float(FocusInkParams.bleedSoft))
    // the interactions: the impulses, and last frame's pool carried along them (turning with the pool)
    if let ix = input.interactions {
        ix.fill(&out.impulses)
    } else {
        for i in 0..<18 { out.impulses.values[i] = SIMD4<Float>() }
    }
    let advOn = input.interactions?.active == true
    let om = Float(2 * Double.pi / FocusInkParams.natRev * Double(input.flowK)) * lay.dir
    p.uAdv = SIMD4(advOn ? 1 : 0, input.advDt, om,
                   advOn ? Float((input.fieldTime * 7.31).truncatingRemainder(dividingBy: 1)) : 0)
    p.uSpill = v1(Float(FocusInkParams.spill * (1 - sstep(0, 0.8, Double(phase.m)))))
    p.uNat = SIMD4(1, lay.pivotDp[0] * px, lay.pivotDp[1] * px, Float(0.5 * FocusInkParams.natIrr))
    p.uNatA = focusNaturalAngles(input.fieldTime, input.spin, lay.dir)
    // Saturated, flat borders magnify the paper's texture: its high frequencies go down together in the pool, the print
    // and the composite, the larger ink currents staying whole.
    let texture = focusPaperTexture(shown.solid, shown.water)
    p.uRough = v1(Float(FocusInkParams.rough) * texture)
    p.uStillK = v1(Float(FocusInkParams.stillLow))
    p.uPatS = v1(lay.patternScale)
    p.uAcc = v3(Float(FocusInkParams.acc), Float(FocusInkParams.accArea), Float(FocusInkParams.accEdge))
    p.uAccL = d3(shown.accent)
    let far: Float = 4000
    let fl = lay.far
    // the spill's front starts where the cover's right edge now stands
    let cutW = c[2] * (1 - input.coverCut.k) * min(max(lay.edges[2], 0), 1)
    p.uBleed = SIMD4((c[0] - far * fl[0]) * px, (c[1] - far * fl[1]) * px,
                     (c[2] - cutW + far * (fl[0] + fl[2])) * px, (c[3] + far * (fl[1] + fl[3])) * px)
    p.uBleedEnd = v1(min(lay.inkEnd, far) * px)
    p.uBleedK = v3(lay.bleedWobble, lay.bleedReach, lay.bleedSwirl)
    out.pool = p

    // ---- the composite ----
    let dn = input.density
    var u = FocusInkCompU()
    // the interactions' density on screen (the ripple's squeeze, the push's rim)
    u.uDens = d3(shown.water)
    u.uDens.w = Float(FocusInteractParams.ripInk)
    u.uScr = v2(input.widthDp * dn, input.heightDp * dn)
    u.uPx = v1(dn)
    // tracing paper (focus-entry refinement 3): the fine grain 13 % lighter; the pulp mottling is in BASE
    u.uGrain = v1(Float(dark ? FocusInkParams.grainDark : FocusInkParams.grainLight) * focusPaperGrain * texture)
    u.uGran = v1(input.quality > 0.5 ? Float(FocusInkParams.gran * 0.24) * texture * texture : 0)
    u.uDark = v1(dark ? 1 : 0)
    u.uT = v1(Float(input.fieldTime))
    u.uPoolMix = v1(input.poolMix)
    u.uQuality = v1(input.quality)
    u.uEdgeM = SIMD4(lay.edges[0], lay.edges[1], lay.edges[2], lay.edges[3])
    u.uSideK = v1(lay.sideFeather)
    u.uFlowK = v1(lay.flowTear)
    u.uSubj = v2(input.coverCut.k, input.coverCut.f)
    focusGroundUniforms(input, &u)
    focusEntryUniforms(input, &u)
    u.uCovShape = v2(input.coverCorner, input.melt)
    u.uLyrAlpha = v1(input.lyricsAlpha)
    if fr.edgeFade > 0 {
        u.uLyrTop = v2((fr.winTop - focusLyricTopFadeGap) * dn, focusLyricTopFade * dn * fr.edgeFade)
    } else {
        u.uLyrTop = v2(-1e6, 0)
    }
    // the ink front only delays the lines a little: past e .25–.42 they show wherever they are (leaving, always)
    if let en = input.entry, en.on, !en.outward {
        u.uLyrInk = v1(Float(sstep(0.25, 0.42, Double(en.e))))
    } else {
        u.uLyrInk = v1(1)
    }
    let cut = focusLyricCutLine(fr)
    u.uLyrCut = v3(cut[0] * dn, cut[2] * dn, cut[1])
    let dim = focusLyricDimLine(fr, input.controlsShown)
    u.uLyrDim = v3(dim[0] * dn, dim[2] * dn, dim[1])
    if let lk = input.like {
        u.uLike = SIMD4(lk.x * dn, lk.y * dn, lk.z, lk.w)
    } else {
        u.uLike = SIMD4(0, 0, -1, 0)
    }
    // the like's accent, deep enough to read as ink on the paper (light enough on the dark one)
    var acc = shown.accent
    acc[0] = dark ? max(acc[0], 0.66) : min(acc[0], 0.56)
    u.uLikeAcc = d3(FocusInkColor.labToRgb(acc))
    u.uCovOn = v1(input.coverOn ? 1 : 0)
    u.uCovR = SIMD4(c[0] * dn, c[1] * dn, c[2] * dn, c[3] * dn)
    let fb = input.coverCut.bottom.isNaN ? focusFadeBottom(input.edge, lay) : input.coverCut.bottom
    let covX = focusCoverReach(c, lay, fb, input.melt)
    u.uCovX = SIMD4(covX[0] * dn, covX[1] * dn, covX[2] * dn, covX[3] * dn)
    out.coverReachPx = u.uCovX
    u.uCovLod = v2(log2(max(input.coverSizeA.x, 1) / 1024), log2(max(input.coverSizeB.x, 1) / 1024))
    func four(_ m: [Float], _ i: Int) -> SIMD4<Float> { SIMD4(m[i], m[i + 1], m[i + 2], m[i + 3]) }
    u.uCovMapA = four(input.coverMapA, 0)
    u.uCovClipA = four(input.coverMapA, 4)
    u.uCovMapB = four(input.coverMapB, 0)
    u.uCovClipB = four(input.coverMapB, 4)
    u.uFB = v1(fb)
    u.uFBLyr = v1(Float(FocusInkParams.coverFadeBottom))
    u.uEdgeV = SIMD4(input.edge.seedX, input.edge.seedY, input.edge.undulation, input.edge.tendrils * input.melt)
    u.uEdgeT = v2(Float(input.fieldTime * FocusInkParams.flow), Float(FocusInkParams.edgeFlow))
    var m: Float = 0
    if let t = input.track, t.on { m = min(max(Float(t.m), 0.0001), 0.9999) }
    u.uTr = SIMD4(m, 0, Float(input.fieldTime), input.trackSeed)
    u.uWater = d3(shown.water)
    u.uSolid = v1(shown.solid)
    // the status bar's scrim is for a cover under it: one whose top dissolves has none
    u.uScrim = v3(Float(FocusInkParams.scrim) * min(max(1 - lay.edges[1], 0), 1), input.coverTopLuminance < 0.42 ? 1 : -1, 72)
    u.uBleedSoft = v1(Float(FocusInkParams.bleedSoft))
    u.uUnderB = v1(input.track?.on == true && input.track?.swapped == true ? 1 : 0)
    u.uColA = d3(shown.colA)
    u.uColR = d3(shown.colR)
    u.uColInv = d3(shown.inverse)
    u.uAdapt = v1(Float(FocusInkParams.adapt))
    u.uPale = v1(1)
    u.uZoneT = v1(110 * dn)
    out.comp = u

    // ---- the lines ----
    out.lines.removeAll(keepingCapacity: true)
    out.lineSets.removeAll(keepingCapacity: true)
    for l in input.lines {
        if out.lines.count >= focusInkMaxLines { break }
        // a line that can't show takes no slot (nor a line pass): YOI-47, the coming song's lines wait unseen while
        // the old ones dissolve
        if l.shown <= 1e-4 { continue }
        guard let slot = l.set == 1 ? input.slotsOld(l.index) : input.slots(l.index) else { continue }
        let ms = l.set == 1 ? input.metricsOld : input.metrics
        guard l.index < ms.count else { continue }
        let metric = ms[l.index]
        let b = focusLineBox(l, metric, fr, dn)
        let q = focusLineQuad(b, l, metric, fr)
        var line = FocusInkLineU()
        line.uBox = SIMD4(b[0] * dn, b[1] * dn, b[2] * dn, b[3] * dn)
        line.uQuad = SIMD4(q[0] * dn, q[1] * dn, q[2] * dn, q[3] * dn)
        line.uUvR = slot.regular
        line.uUvB = slot.bold ?? SIMD4<Float>()
        line.uLA4 = SIMD4(l.cur, l.tone, l.entry, l.soak)
        // the line's own opacity: its entry fade-in and how far it has surfaced while Focus comes in
        line.uLB4 = SIMD4(l.start, l.exitOn ? 1 : 0, l.shown, Float(((l.index % 97) + 97) % 97) * 7.31)
        line.uLC4 = SIMD4(l.advX, l.advY, l.scale, metric.heightDp)
        out.lines.append(line)
        out.lineSets.append(l.set)
    }
}

/// The bottom dissolve's depth, a share of the cover's height.
func focusFadeBottom(_ edge: FocusEdgeShape, _ lay: FocusInkLayout) -> Float {
    Float(FocusInkParams.coverFadeBottom * Double(edge.depth)) * lay.bottomFeather
}

/// What the type stands on (FocusTextGround.swift): the lyrics' bed, the sung line's ground, the title's and the facts'.
private func focusGroundUniforms(_ input: FocusInkFrameInput, _ u: inout FocusInkCompU) {
    let dn = input.density
    let paper = input.shown.water
    let fr = input.frame
    func px(_ r: [Float]) -> SIMD4<Float> { SIMD4(r[0], r[1], r[2], r[3]) * dn }
    u.uBed = SIMD4(0, 1, 0, 0)
    if input.resolvedLayout.edges[3] > 0, fr.edgeFade <= 0, let bed = focusInkBed(input.lines, fr) {
        u.uBed = SIMD4(bed[0] * dn, bed[1] * dn, bed[2] * input.lyricsAlpha * input.melt, 14 * dn)
    }
    if let sung = focusSungBox(input.lines, input.metrics, input.metricsOld, fr) {
        u.uSung = px(sung)
        u.uSungK = v1(sung[4] * input.lyricsAlpha * input.melt)
    }
    u.uGround = d3(focusSungGround(paper, dark: input.dark))
    u.uTextW = v1(1)
    guard let text = input.textGround else { return }
    let need = focusTextNeed(text.ink, dark: input.dark)
    u.uText = SIMD4(text.left, text.top, text.right, text.bottom) * dn
    u.uTextG = d3(focusTextPaper(paper, need, dark: input.dark))
    u.uTextG.w = Float(focusGroundLum(need))
    u.uTextK = v1(text.shown * input.melt)
    u.uTextW = v1(text.thinning)
    if let aside = text.aside {
        u.uTextB = px(aside)
        u.uTextBK = v1(text.asideShown * input.melt)
    }
}

/// The entry's uniforms (Android focusEntryUniforms). uEntA: on, mode (0 the script, 2 a plain fade), damp front,
/// ink front (points; the fade: its amount); uEntR: the cover's rect now (points); uEntR2: its corner radius
/// (points), outward, time, how far it has sunk; uEntF: Focus's cover rect, every side on the screen's edge pushed
/// far out; uDampC: the damp front's premultiplied tint; uEntC: the card's fray, the soak wave, on.
private func focusEntryUniforms(_ input: FocusInkFrameInput, _ u: inout FocusInkCompU) {
    let c = input.cover
    guard let en = input.entry, en.on else {
        u.uEntA = SIMD4<Float>()
        u.uEntR = SIMD4(c[0], c[1], c[2], c[3])
        u.uEntR2 = SIMD4(0, 0, 0, 1)
        u.uEntF = SIMD4(c[0], c[1], c[2], c[3])
        u.uDampC = SIMD4<Float>()
        u.uEntC = SIMD4<Float>()
        return
    }
    let fr = input.entryFronts
    u.uEntA = SIMD4(1, en.reduced ? 2 : 0, fr?[0] ?? 0, en.reduced ? en.e : (fr?[1] ?? 1e5))
    u.uEntR = SIMD4(c[0], c[1], c[2], c[3])
    u.uEntR2 = SIMD4(16 * (1 - en.geo), en.outward ? 1 : 0, Float(input.fieldTime), en.geo)
    // a landscape print travels across the screen: holding the ink back under its final footprint would leave a
    // rectangular patch of the old player ahead of it
    let f = input.resolvedLayout.dir < 0 ? c : input.focusCover ?? c
    let far: Float = 4000
    let l0: Float = f[0] <= 0.5 ? far : 0
    let t0: Float = f[1] <= 0.5 ? far : 0
    let r0: Float = f[0] + f[2] >= input.widthDp - 0.5 ? far : 0
    let b0: Float = f[1] + f[3] >= input.heightDp - 0.5 ? far : 0
    u.uEntF = SIMD4(f[0] - l0, f[1] - t0, f[2] + l0 + r0, f[3] + t0 + b0)
    // the damp front: light paper loses 14 %, dark loses 28 %, and takes a little of the pool's first ink
    let ink0 = input.shown.water
    let dk = Double(focusDampK)
    let alpha = input.dark ? 2 * focusDampK : focusDampK
    u.uDampC = SIMD4(Float(ink0[0] * dk * 0.7), Float(ink0[1] * dk * 0.7), Float(ink0[2] * dk * 0.7), alpha)
    u.uEntC = v3(en.reduced ? 0 : en.fray * (1 - Float(sstep(0.85, 1.0, Double(en.geo)))), en.reduced ? 0 : en.soak, 1)
}
