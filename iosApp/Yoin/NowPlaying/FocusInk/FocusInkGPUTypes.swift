import simd

/*
 * The uniform blocks of Focus v15's Metal passes (FocusInk.metal), mirrored field for field. Every field is a
 * float4 (Swift SIMD4<Float>: 16-byte stride and alignment, so the two layouts agree without padding rules):
 * a scalar in .x, a vec2 in .xy, a vec3 in .xyz. Names are Android's AGSL uniform names (FocusInkShaders.kt),
 * so FocusInkUniforms.swift reads like Android's FocusInkUniforms.kt.
 *
 * Changing a field here means changing the same struct at the top of FocusInk.metal, in the same order.
 */

/// The pool pass (Android POOL). Units: the pool texture's own pixels (`uPx` per point).
struct FocusInkPoolU {
    var uRes = SIMD4<Float>()
    var uPx = SIMD4<Float>()
    var uTime = SIMD4<Float>()
    var uSolid = SIMD4<Float>()
    var uCover = SIMD4<Float>()
    var uA0 = SIMD4<Float>()
    var uA1 = SIMD4<Float>()
    var uA2 = SIMD4<Float>()
    var uA3 = SIMD4<Float>()
    var uCum = SIMD4<Float>()
    var uB0 = SIMD4<Float>()
    var uB1 = SIMD4<Float>()
    var uB2 = SIMD4<Float>()
    var uB3 = SIMD4<Float>()
    var uCumB = SIMD4<Float>()
    var uAccLB = SIMD4<Float>()
    var uPalMix = SIMD4<Float>()
    var uSeed = SIMD4<Float>()
    var uStir0 = SIMD4<Float>()
    var uStir1 = SIMD4<Float>()
    var uStir2 = SIMD4<Float>()
    var uStirK0 = SIMD4<Float>()
    var uStirK1 = SIMD4<Float>()
    var uStirK2 = SIMD4<Float>()
    var uPoolK = SIMD4<Float>()
    var uBleedSoft = SIMD4<Float>()
    var uSpill = SIMD4<Float>()
    var uNat = SIMD4<Float>()
    var uNatA = SIMD4<Float>()
    var uRough = SIMD4<Float>()
    var uStillK = SIMD4<Float>()
    var uPatS = SIMD4<Float>()
    var uAcc = SIMD4<Float>()
    var uAccL = SIMD4<Float>()
    var uBleed = SIMD4<Float>()
    var uBleedEnd = SIMD4<Float>()
    var uBleedK = SIMD4<Float>()
    var uAdv = SIMD4<Float>()
}

/// The interactions' impulses (Android uImpA / uImpB / uImpC, six each): A[0…5], then B[0…5], then C[0…5].
/// Bound as a separate buffer to the pool pass and the base pass.
struct FocusInkImpulses {
    static let count = 6
    var values = [SIMD4<Float>](repeating: SIMD4<Float>(), count: 18)

    subscript(a i: Int) -> SIMD4<Float> {
        get { values[i] }
        set { values[i] = newValue }
    }
    subscript(b i: Int) -> SIMD4<Float> {
        get { values[6 + i] }
        set { values[6 + i] = newValue }
    }
    subscript(c i: Int) -> SIMD4<Float> {
        get { values[12 + i] }
        set { values[12 + i] = newValue }
    }
}

/// The composite passes (Android BASE, COVER, LINE share one block). Units: screen pixels (`uPx` per point).
/// iOS differences from the AGSL: textures are sampled in normalised coordinates, so
/// - `uScr` (screen px) also maps a screen pixel onto the pool textures (fieldAt = sample(fc / uScr));
/// - the covers are mipmapped textures, not 128 / 32 px copies: `uCovLod` x / y = log2(width / 1024) of cover
///   A / B, added to the AGSL's lod (Android's 128 px copy is lod 3 of a 1024 px cover, its 32 px one lod 5);
/// - the atlas slots (`uUvR` / `uUvB` per line) are normalised texture rects.
struct FocusInkCompU {
    var uQuality = SIMD4<Float>()
    var uEntA = SIMD4<Float>()
    var uEntR = SIMD4<Float>()
    var uEntR2 = SIMD4<Float>()
    var uEntF = SIMD4<Float>()
    var uDampC = SIMD4<Float>()
    var uEntC = SIMD4<Float>()
    var uDens = SIMD4<Float>()
    var uCovShape = SIMD4<Float>()
    var uLyrAlpha = SIMD4<Float>()
    var uLyrTop = SIMD4<Float>()
    var uLyrInk = SIMD4<Float>()
    var uLyrCut = SIMD4<Float>()
    var uEdgeM = SIMD4<Float>()
    var uCovX = SIMD4<Float>()
    var uFlowK = SIMD4<Float>()
    var uSideK = SIMD4<Float>()
    var uScr = SIMD4<Float>()
    var uPx = SIMD4<Float>()
    var uGrain = SIMD4<Float>()
    var uGran = SIMD4<Float>()
    var uDark = SIMD4<Float>()
    var uT = SIMD4<Float>()
    var uPoolMix = SIMD4<Float>()
    var uCovOn = SIMD4<Float>()
    var uCovR = SIMD4<Float>()
    var uCovLod = SIMD4<Float>()
    var uFB = SIMD4<Float>()
    var uFBLyr = SIMD4<Float>()
    var uEdgeV = SIMD4<Float>()
    var uEdgeT = SIMD4<Float>()
    var uTr = SIMD4<Float>()
    var uWater = SIMD4<Float>()
    var uScrim = SIMD4<Float>()
    var uBleedSoft = SIMD4<Float>()
    var uUnderB = SIMD4<Float>()
    var uColA = SIMD4<Float>()
    var uColR = SIMD4<Float>()
    var uColInv = SIMD4<Float>()
    var uAdapt = SIMD4<Float>()
    var uPale = SIMD4<Float>()
    var uZoneT = SIMD4<Float>()
    /// YOI-47: the lines under the shown controls dim (px: the controls' top, fade length, how much).
    var uLyrDim = SIMD4<Float>()
    /// YOI-47, the like: px tap x, y; s since it (< 0: none); 1 = Reduce Motion. And its accent ink (sRGB).
    var uLike = SIMD4<Float>(0, 0, -1, 0)
    var uLikeAcc = SIMD4<Float>()
    /// How much of a flat, single-colour paper the cover is (0…1): its ground is the pool itself.
    var uSolid = SIMD4<Float>()
    /// The right edge's place (share of the cover's width) and its band's width ×.
    var uSubj = SIMD4<Float>(1, 1, 0, 0)
    /// The covers inside their white / black bars: uv offset and scale, and the uv kept inside.
    var uCovMapA = SIMD4<Float>(0, 0, 1, 1)
    var uCovClipA = SIMD4<Float>(0, 0, 1, 1)
    var uCovMapB = SIMD4<Float>(0, 0, 1, 1)
    var uCovClipB = SIMD4<Float>(0, 0, 1, 1)
    /// The ink's bed under the lyrics (px): starts, whole, how much, its edge's wander.
    var uBed = SIMD4<Float>()
    /// The line being sung (px: left, top, right, bottom), its share, and the ink that comes up under it.
    var uSung = SIMD4<Float>()
    var uSungK = SIMD4<Float>()
    var uGround = SIMD4<Float>()
    /// The title's block (px: left, top, right, bottom), its share, how fast its ground thins sideways, that ground's
    /// ink (rgb) and the luminance it must reach (a); the fact beside a cover and its share.
    var uText = SIMD4<Float>()
    var uTextK = SIMD4<Float>()
    var uTextW = SIMD4<Float>()
    var uTextG = SIMD4<Float>()
    var uTextB = SIMD4<Float>()
    var uTextBK = SIMD4<Float>()
}

/// One lyric line's own uniforms (Android LINE's uBox … uLC4, the line's slice of uLBox … uLC).
/// Rects are screen px (x, y, w, h); `uUvR` / `uUvB` normalised atlas rects (`uUvB.z` 0: no bold slot).
struct FocusInkLineU {
    var uBox = SIMD4<Float>()
    var uQuad = SIMD4<Float>()
    var uUvR = SIMD4<Float>()
    var uUvB = SIMD4<Float>()
    var uLA4 = SIMD4<Float>()
    var uLB4 = SIMD4<Float>()
    var uLC4 = SIMD4<Float>()
}

/// Texture and buffer slots shared by FocusInkRenderer.swift and FocusInk.metal.
enum FocusInkSlot {
    // fragment buffers
    static let uniforms = 0
    static let impulses = 1
    static let line = 2
    // vertex buffers (the rect vertex shader): the rect (px) and the target's size (px)
    static let vRect = 0
    static let vTarget = 1
    // pool pass textures
    static let poolSmall = 0, poolBand = 1, poolSmallB = 2, poolPrev = 3
    // composite textures (base / cover / line)
    static let poolA = 0, poolB = 1, grain = 2, gran = 3, coverA = 4, coverB = 5, atlasR = 6, atlasB = 7
}
