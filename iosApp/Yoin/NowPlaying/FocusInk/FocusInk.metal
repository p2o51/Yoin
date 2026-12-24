#include <metal_stdlib>
using namespace metal;

/*
 * Focus v15's GPU passes on iOS, ported from Android's AGSL (FocusInkShaders.kt: POOL, BASE, COVER, LINE),
 * which ports the owner's prototype (yoin-focus-v15.html). docs/FOCUS-V15.md, "iOS".
 *
 * The uniform blocks mirror FocusInkGPUTypes.swift field for field (every field a float4).
 */

struct PoolU {
    float4 uRes, uPx, uTime, uSolid, uCover, uA0, uA1, uA2, uA3, uCum, uB0, uB1, uB2, uB3, uCumB, uAccLB, uPalMix,
        uSeed, uStir0, uStir1, uStir2, uStirK0, uStirK1, uStirK2, uPoolK, uBleedSoft, uSpill, uNat, uNatA, uRough,
        uStillK, uPatS, uAcc, uAccL, uBleed, uBleedEnd, uBleedK, uAdv;
};

struct CompU {
    float4 uQuality, uEntA, uEntR, uEntR2, uEntF, uDampC, uEntC, uDens, uCovShape, uLyrAlpha, uLyrInk, uLyrCut,
        uEdgeM, uCovX, uFlowK, uSideK, uScr, uPx, uGrain, uGran, uDark, uT, uPoolMix, uCovOn, uCovR, uCovLod, uFB,
        uFBLyr, uEdgeV, uEdgeT, uTr, uWater, uScrim, uBleedSoft, uUnderB, uColA, uColR, uColInv, uAdapt, uPale, uZoneT,
        uLike, uLikeAcc, uSolid, uSubj, uCovMapA, uCovClipA, uCovMapB, uCovClipB, uBed, uSung, uSungK, uGround,
        uText, uTextK, uTextW, uTextG, uTextB, uTextBK;
};

struct LineU {
    float4 uBox, uQuad, uUvR, uUvB, uLA4, uLB4, uLC4;
};

// Slots (FocusInkSlot in FocusInkGPUTypes.swift)
#define SLOT_U 0
#define SLOT_IMP 1
#define SLOT_LINE 2
#define T_POOL_SMALL 0
#define T_POOL_BAND 1
#define T_POOL_SMALLB 2
#define T_POOL_PREV 3
#define T_POOLA 0
#define T_POOLB 1
#define T_GRAIN 2
#define T_GRAN 3
#define T_COVA 4
#define T_COVB 5
#define T_ATLASR 6
#define T_ATLASB 7

struct FocusInkVOut {
    float4 position [[position]];
};

// A full-target triangle (the pool, the base).
vertex FocusInkVOut focusInkFullVertex(uint vid [[vertex_id]]) {
    float2 p = float2((vid << 1) & 2, vid & 2);
    FocusInkVOut o;
    o.position = float4(p * 2.0 - 1.0, 0.0, 1.0);
    return o;
}

// A rect in target pixels (x, y, w, h; y down): the cover's reach, a line's quad.
vertex FocusInkVOut focusInkRectVertex(uint vid [[vertex_id]],
                                       constant float4& rect [[buffer(0)]],
                                       constant float2& target [[buffer(1)]]) {
    float2 corner = float2(vid & 1, (vid >> 1) & 1);
    float2 px = rect.xy + corner * rect.zw;
    float2 ndc = float2(px.x / target.x * 2.0 - 1.0, 1.0 - px.y / target.y * 2.0);
    FocusInkVOut o;
    o.position = float4(ndc, 0.0, 1.0);
    return o;
}

// ---- the passes (ported below) ----

// Samplers: AGSL's eval takes pixel coordinates; Metal samples in normalised ones.
constexpr sampler fiLin(coord::normalized, address::clamp_to_edge, filter::linear);
constexpr sampler fiRep(coord::normalized, address::repeat, filter::linear);
constexpr sampler fiMip(coord::normalized, address::clamp_to_edge, filter::linear, mip_filter::linear);

// ---- common (Android COMMON) ----

// GLSL's smoothstep, written out: some calls run with edge0 > edge1 (a reversed ramp), which MSL leaves undefined.
static inline float sst(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

static inline float hash12(float2 p) {
    float3 p3 = fract(float3(p.x, p.y, p.x) * .1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// The noise's value at a lattice point. A point is a corner of four cells, and the GPU rounds the hash a little
// differently from each: where it lands on fract's wrap, one cell read 1 and its neighbour 0, and that cell stood on
// the picture as a square. The value runs back down before the wrap instead of falling off it.
static inline float lat(float2 i) {
    float h = hash12(i);
    return min(h / .9, (1. - h) * 10.);
}

static inline float vn(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 w = f * f * (3. - 2. * f);
    return mix(mix(lat(i), lat(i + float2(1., 0.)), w.x), mix(lat(i + float2(0., 1.)), lat(i + float2(1., 1.)), w.x), w.y);
}

static inline float3 s2l(float3 c) {
    return mix(c / 12.92, pow((max(c, float3(0.)) + .055) / 1.055, float3(2.4)), step(float3(.04045), c));
}

static inline float3 l2s(float3 c) {
    c = clamp(c, 0., 1.);
    return mix(c * 12.92, 1.055 * pow(c, float3(1. / 2.4)) - .055, step(float3(.0031308), c));
}

static inline float3 lin2lab(float3 c) {
    float3 m = float3(.4122214708 * c.r + .5363325363 * c.g + .0514459929 * c.b,
                      .2119034982 * c.r + .6806995451 * c.g + .1073969566 * c.b,
                      .0883024619 * c.r + .2817188376 * c.g + .6299787005 * c.b);
    m = pow(max(m, float3(0.)), float3(1. / 3.));
    return float3(.2104542553 * m.x + .7936177850 * m.y - .0040720468 * m.z,
                  1.9779984951 * m.x - 2.4285922050 * m.y + .4505937099 * m.z,
                  .0259040371 * m.x + .7827717662 * m.y - .8086757660 * m.z);
}

static inline float3 lab2lin(float3 L) {
    float3 m = float3(L.x + .3963377774 * L.y + .2158037573 * L.z,
                      L.x - .1055613458 * L.y - .0638541728 * L.z,
                      L.x - .0894841775 * L.y - 1.2914855480 * L.z);
    m = m * m * m;
    return float3(4.0767416621 * m.x - 3.3077115913 * m.y + .2309699292 * m.z,
                  -1.2684380046 * m.x + 2.6097574011 * m.y - .3413193965 * m.z,
                  -.0041960863 * m.x - .7034186147 * m.y + 1.7076147010 * m.z);
}

// ======================================================================================================
// Pass 1: the pool. Coordinates are the pool texture's own pixels (uPx per point), y down.
// ======================================================================================================

static inline float3 hash33(float3 p) {
    p = fract(p * float3(.1031, .1030, .0973));
    p += dot(p, p.yxz + 33.33);
    p = fract((p.xxy + p.yxx) * p.zyx);
    return -1. + 2. * min(p / .9, (1. - p) * 10.); // no jump at fract's wrap (lat)
}

static inline float gn(float3 p) {
    float3 i = floor(p);
    float3 f = fract(p);
    float3 w = f * f * (3. - 2. * f);
    return mix(mix(mix(dot(hash33(i), f), dot(hash33(i + float3(1., 0., 0.)), f - float3(1., 0., 0.)), w.x),
                   mix(dot(hash33(i + float3(0., 1., 0.)), f - float3(0., 1., 0.)), dot(hash33(i + float3(1., 1., 0.)), f - float3(1., 1., 0.)), w.x), w.y),
               mix(mix(dot(hash33(i + float3(0., 0., 1.)), f - float3(0., 0., 1.)), dot(hash33(i + float3(1., 0., 1.)), f - float3(1., 0., 1.)), w.x),
                   mix(dot(hash33(i + float3(0., 1., 1.)), f - float3(0., 1., 1.)), dot(hash33(i + float3(1., 1., 1.)), f - float3(1., 1., 1.)), w.x), w.y), w.z);
}

static inline float fbm2(float2 p, float z) {
    return .62 * gn(float3(p, z)) + .25 * gn(float3(p * 2.03 + float2(1.7, 9.2), z));
}

// The impulses at this point (focus-interact): their velocity (dp/s) and how much of last frame's ink this pixel keeps.
static void impulses(constant float4* imp, float2 dp, float t, float dt, thread float2& v, thread float& keep) {
    v = float2(0.);
    keep = 0.;
    for (int i = 0; i < 6; i++) {
        float4 A = imp[i];
        float4 B = imp[6 + i];
        float4 C = imp[12 + i];
        float ty = B.x;
        if (ty < .5) continue;
        float2 d = dp - A.xy;
        float E = 0.;
        float sd = C.w;
        if (ty < 1.5) {
            // seek: the ink between the tapped line's old place and the current slot goes with the lyrics — most in a
            // wandering band down the middle, so its sides shear into an eddy, which turns, with a little churn on it
            float sx = A.z;
            float sy = A.w;
            float wob = gn(float3(dp / 95. + sd, t * .15)) * sx * .55;
            float gxa = (d.x + wob) / sx;
            float gx = exp(-gxa * gxa);
            float gya = abs(d.y) / sy;
            float gy = exp(-gya * gya * gya);
            v.y += B.y * gx * gy;
            float se = .8 * min(sx, sy + 40.) + 14.;
            v += B.z * float2(-d.y, d.x) * exp(-dot(d, d) / (se * se));
            float2 cu = float2(gn(float3(dp / 58. + sd, t * .5)), gn(float3(dp / 58. + sd + 7.3, t * .5 + 3.)));
            float cya = abs(d.y) / (sy + 30.);
            v += cu * B.w * gx * exp(-cya * cya);
            float ex = d.x / (sx * 2.);
            float ey = abs(d.y) / (sy * 1.35 + 80.);
            E = exp(-ex * ex) * exp(-ey * ey);
        } else if (ty < 2.5) {
            // ripple: a ring from the key; inside it the ink is moved back and forth, the crest gives it a small net
            // push and the front can carry it
            float r = length(d);
            float R = A.z;
            float lam = A.w;
            float sr = r - R;
            float2 nr = d / max(r, 1.);
            float ea = sr < 0. ? sr / (lam * 1.9) : sr / (lam * .55);
            float env = exp(-ea * ea);
            float nearK = sst(0., lam * .7, r);
            float fa = sr / lam;
            float frontK = exp(-fa * fa);
            v += nr * (B.y * sin(6.2832 * sr / lam) * env + B.z * frontK) * nearK;
            float ca = sr / (lam * 1.3);
            v += C.xy * exp(-ca * ca) * nearK;
            float tailL = lam * 2.5 + B.w * .6;
            float ta = max(-sr, 0.) / tailL;
            E = (1. - sst(lam, 3. * lam, sr)) * exp(-ta * ta);
        } else {
            // push: ink parted away from a point (negative: gathered toward it)
            float r = length(d);
            float sg = A.z;
            float2 nr = d / max(r, 1.);
            float q = r / sg;
            v += nr * B.y * 2.33 * q * exp(-q * q);
            float ea = r / (sg * 2.3);
            E = exp(-ea * ea);
        }
        // stirred ink goes back into the pool unevenly: some patches let go sooner than others
        float patchy = .45 + 1.1 * vn(dp / 70. + sd * 1.7);
        float k = sst(.02, .3, E) * exp(-dt * (C.z * patchy + (1. - E) * 7.));
        keep = max(keep, k);
    }
}

static inline float2x2 rot2(float a) {
    float c = cos(a);
    float s = sin(a);
    return float2x2(float2(c, s), float2(-s, c));
}

// The pool's pigment at a (flowed) point: two-level warp for the hue bands, a slow field for lightness.
static float3 inkAt(constant PoolU& u, texture2d<float> smallB, float2 spq, float2 spr, float2 sp, float2 pl,
                    float tooth, float z, float2 drift, float ring,
                    thread float2& qo, thread float2& ro, thread float& palG, thread float& accG) {
    float2 q = float2(fbm2(spq * .75 + drift, z), fbm2(spq * .75 + float2(5.2, 1.3) - drift, z + 3.1));
    float2 r = float2(fbm2(spr * .9 + 1.9 * q + float2(1.7, 9.2), z * 1.2 + 1.), fbm2(spr * .9 + 1.9 * q + float2(8.3, 2.8), z * 1.2 + 7.));
    float f = .5 + .77 * fbm2(sp * 1.22 + 1.55 * r, z * .8 + 11.);
    qo = q;
    ro = r;
    // YOI-47 (Android #508, 51's square-cornered boundary): the hue areas' fronts are iso-lines of a field whose
    // structure is wider than a phone (~700 pt), so across the screen they ran as straight lines, ±.09 narrow — flat
    // ink regions with ruler edges, meeting other fronts at corners. A smaller-scale wander bends them, and they
    // feather a little wider: ink that has run, not a cut.
    float fq = sst(.24, .76, f + .25 * q.y + .16 * fbm2(sp * 5.5 + 1.3 * r, z * .9 + 21.)) + u.uRough.x * .16 * tooth;
    float ew = .19;
    float3 c = u.uA0.xyz;
    c = mix(c, u.uA1.xyz, sst(u.uCum.x - ew, u.uCum.x + ew, fq));
    c = mix(c, u.uA2.xyz, sst(u.uCum.y - ew, u.uCum.y + ew, fq));
    c = mix(c, u.uA3.xyz, sst(u.uCum.z - ew, u.uCum.z + ew, fq));
    palG = 1.;
    if (u.uPalMix.x < 1.14) {
        // the new track's inks spread through the pool unevenly, along the flow; where they have not
        // arrived the old ones remain, with the old cover's own colours picked up by the current
        float3 cB = u.uB0.xyz;
        cB = mix(cB, u.uB1.xyz, sst(u.uCumB.x - ew, u.uCumB.x + ew, fq));
        cB = mix(cB, u.uB2.xyz, sst(u.uCumB.y - ew, u.uCumB.y + ew, fq));
        cB = mix(cB, u.uB3.xyz, sst(u.uCumB.z - ew, u.uCumB.z + ew, fq));
        // YOI-47 (#508): the old cover's colours were read through a triangle fold and the front was a clamped,
        // near-linear field with a narrow edge — on a phone straight seams, flat plateaus meeting at hard corners.
        // A smooth mirrored repeat (no crease), a soft saturation (no kink), and a front that wanders at a smaller
        // scale and feathers wider.
        float2 su = .5 - .5 * cos(3.14159 * (sp * .31 + r * .6 + u.uPalMix.z));
        float3 oc = lin2lab(s2l(smallB.sample(fiLin, su).rgb));
        cB.yz = mix(cB.yz, oc.yz, u.uPalMix.y * .12);
        float front = .5 + 1.25 * (q.x * .6 - r.x * .5 + q.y * .35) + .3 * (fbm2(sp * 2.1 + 1.3 * q, z * .9 + 17.) - .1);
        palG = sst(-.24, .14, u.uPalMix.x - sst(-.35, 1.35, front));
        c = mix(cB, c, palG);
    }
    float lf = fbm2(pl * .34 + drift * .5 + u.uSeed.yx * .5, z * .6 + 4.);
    if (ring > .001) lf += 1.2 * ring * gn(float3(pl * 2.6 + u.uSeed.xy, z * 2. + 9.));
    // The album supplies the lightness: shadows move within that paper, with less modulation on a uniform print or at
    // either end of the gamut.
    c.x += lf * mix(.19, .085, u.uSolid.x) * sst(0., .23, min(c.x, 1. - c.x));
    accG = sst(u.uAcc.y - u.uAcc.z, u.uAcc.y + u.uAcc.z, .5 + 1.1 * (r.x * .7 + q.y * .5 - r.y * .3) + .03 * tooth * u.uRough.x);
    c.yz *= 1. + .09 * ring;
    return c;
}

static void stirOne(float2 P, float4 S, float4 K, float still, float t, thread float2& stirD, thread float& stirRing) {
    float A = K.x * (.55 + .45 * still);
    if (A < .001) return;
    float2 d = (P - S.xy) / S.zw;
    d.y *= d.y < 0. ? 1.8 : 1.;
    float rr = length(d);
    float sk = K.y;
    float env = exp(-rr * rr * .55);
    float ru = (rr - (.35 + 1.5 * sk)) / (.42 + .3 * sk);
    float ring = exp(-ru * ru);
    float2 rad = d / max(rr, .2);
    float2 cu = float2(gn(float3(d * .9 + K.z, t * .05)), gn(float3(d * .9 + K.z + 7.3, t * .05 + 3.)));
    stirD += (rad * ring * .035 + cu * env * .17 + float2(.05, .02) * env) * A;
    stirRing = max(stirRing, ring * A);
}

fragment float4 focusInkPool(FocusInkVOut vin [[stage_in]],
                             constant PoolU& u [[buffer(SLOT_U)]],
                             constant float4* imp [[buffer(SLOT_IMP)]],
                             texture2d<float> small [[texture(T_POOL_SMALL)]],
                             texture2d<float> band [[texture(T_POOL_BAND)]],
                             texture2d<float> smallB [[texture(T_POOL_SMALLB)]],
                             texture2d<float> prev [[texture(T_POOL_PREV)]]) {
    float2 P = vin.position.xy;
    float px = u.uPx.x;
    float2 dp = P / px;
    float patS = u.uPatS.x;
    float2 p = dp / (420. * patS);
    float t = u.uTime.x;
    float z = t * .026;
    float2 drift = float2(t * .0055, -t * .004);
    float bleedSoft = u.uBleedSoft.x;
    float stillW = (vn(dp / 115. + u.uSeed.xy) - .5) * 76. * px * bleedSoft;
    float4 poolK = u.uPoolK;
    float stillK = u.uStillK.x;
    float still = 1. - poolK.x * (1. - sst(poolK.y + mix(-60., -150., stillK) * px, poolK.y + mix(135., -10., stillK) * px, P.y + stillW));
    // a leaving line dissolved back into the pool stirs it
    float stirRing = 0.;
    float2 stirD = float2(0.);
    stirOne(P, u.uStir0, u.uStirK0, still, t, stirD, stirRing);
    stirOne(P, u.uStir1, u.uStirK1, still, t, stirD, stirRing);
    stirOne(P, u.uStir2, u.uStirK2, still, t, stirD, stirRing);
    // the paper's tooth: static in screen space
    float tooth = vn(dp / 2.6 + 3.) * .6 + vn(dp / 6.5 + 13.) * .4 - .5;
    // v6 natural flow: the pool turns about a pivot, every layer at its own pace, with a bounded wobble
    float2 piv = u.uNat.yz;
    float2 o = P - piv;
    float wob = u.uNat.w * (gn(float3(p * 1.3 + u.uSeed.xy, t * .035)) + .5 * gn(float3(p * 2.9 + u.uSeed.yx, t * .05 + 4.)));
    float unit = px * 420. * patS;
    float4 natA = u.uNatA;
    float2 pq = (piv + rot2(-(natA.x + wob * .6)) * o) / unit;
    float2 pr = (piv + rot2(-(natA.y + wob)) * o) / unit;
    float2 pf = (piv + rot2(-(natA.z + wob * .8)) * o) / unit;
    float2 pl = (piv + rot2(-natA.w) * o) / unit;
    float2 q;
    float2 r;
    float gPal;
    float accM;
    float2 seed = u.uSeed.xy;
    float3 c = inkAt(u, smallB, pq + seed + stirD, pr + seed + stirD, pf + seed + stirD, pl + 2.2 * stirD, tooth, z, drift, stirRing,
                     q, r, gPal, accM);
    // Diffuse the neighbouring border into the paper. The outward projection gets wider and softer with distance,
    // without repeating the image.
    float4 cover = u.uCover;
    float4 bleedR = u.uBleed;
    float3 bleedK = u.uBleedK.xyz;
    float2 uv = (P - cover.xy) / cover.zw;
    float2 dd = abs(P - bleedR.xy - bleedR.zw * .5) - bleedR.zw * .5;
    float side = (length(max(dd, float2(0.))) + min(max(dd.x, dd.y), 0.)) / max(1., cover.w);
    float wave = (.18 * q.x + .15 * r.y + .12 * fbm2(p * 2.2 + seed, z + 2.3)) * bleedSoft;
    float front = side + wave * mix(.8, 1.3, bleedK.x * .33) - .16 * poolK.w * length(stirD);
    float reach = sst(-.14, .43 * bleedK.y, front);
    float2 driftUV = (.38 * q + .52 * r) * (.18 + sst(-.12, .42, side) * bleedK.z);
    float2 edgeUV = clamp(uv + driftUV + stirD * .21, 0., 1.);
    float3 border = mix(small.sample(fiLin, edgeUV).rgb, band.sample(fiLin, edgeUV).rgb, sst(-.14, .31, front));
    float solid = u.uSolid.x;
    float3 dye = mix(u.uAccLB.xyz, u.uAccL.xyz, gPal);
    float bloom = sst(.08, .9, accM + .38 * r.x + .1 * stirRing);
    float3 tint = mix(c, dye, bloom * u.uAcc.x * (.15 + .16 * solid));
    float3 paper = l2s(lab2lin(tint));
    // The lyrics beside a cover stand on the paper: a spill far from it in lightness (a dark foot under dark type)
    // thins out before their first letters, here sooner, there later. One close to the paper runs on as it likes.
    float off = sst(.12, .34, abs(dot(paper - border, float3(.299, .587, .114))));
    float early = 80. * (.65 * vn(dp / 74. + seed) + .35 * vn(dp / 27. + seed.yx));
    reach = max(reach, off * sst(-84., 0., (P.x - u.uBleedEnd.x) / px + early));
    float3 col = mix(paper, border, (1. - reach) * (1. - solid) * u.uSpill.x);
    col += (hash12(P) - .5) / 255.;
    float4 adv = u.uAdv;
    if (adv.x > .5) {
        float2 iv;
        float keep;
        impulses(imp, dp, t, adv.y, iv, keep);
        if (keep > .001) {
            // last frame's ink, carried by the impulses and by the pool's own turn (so it doesn't lag the pool)
            float2 o2 = P - piv;
            float2 vb = adv.z * float2(-o2.y, o2.x);
            float2 Ps = P - (iv * px + vb) * adv.y;
            float2 res = u.uRes.xy;
            float3 pv = prev.sample(fiLin, clamp(Ps, float2(.5), res - .5) / res).rgb;
            // stochastic rounding: the 8-bit history can't stall short of the pool it relaxes into
            col = mix(col, pv, keep) + (hash12(P + fract(adv.w) * float2(113.1, 71.7)) - .5) / 255. * keep;
        }
    }
    return float4(col, 1.);
}

// ======================================================================================================
// Pass 2: the composite (screen pixels, uPx per point): BASE (full screen), COVER (its reach), LINE (its quad).
// ======================================================================================================

static inline float3 fieldAt(constant CompU& u, texture2d<float> poolA, texture2d<float> poolB, float2 fc) {
    float2 st = fc / u.uScr.xy;
    return mix(poolA.sample(fiLin, st).rgb, poolB.sample(fiLin, st).rgb, u.uPoolMix.x);
}

// YOI-47 (51's 锯齿感, Android #499): the pool is ~0.35 px per point, so on screen one pool texel is ~7 px. Bilinear
// magnifies an edge sharper than a texel (the ink bands' fronts) into a staircase of texel-tall steps. The base reads
// it through a cubic B-spline instead (C2-smooth, no texel grid), as four bilinear taps per texture.
static inline float3 poolSmooth(texture2d<float> t, float2 st) {
    float2 sz = float2(t.get_width(), t.get_height());
    float2 p = st * sz;
    float2 tc = p - .5;
    float2 i = floor(tc);
    float2 f = tc - i;
    float2 f2 = f * f;
    float2 f3 = f2 * f;
    float2 w0 = (1. - 3. * f + 3. * f2 - f3) / 6.;
    float2 w1 = (4. - 6. * f2 + 3. * f3) / 6.;
    float2 w2 = (1. + 3. * f + 3. * f2 - 3. * f3) / 6.;
    float2 w3 = f3 / 6.;
    float2 g0 = w0 + w1;
    float2 g1 = 1. - g0;
    float2 h0 = (i - .5 + w1 / g0) / sz;
    float2 h1 = (i + 1.5 + w3 / (w2 + w3)) / sz;
    return g0.y * (g0.x * t.sample(fiLin, h0).rgb + g1.x * t.sample(fiLin, float2(h1.x, h0.y)).rgb) +
           g1.y * (g0.x * t.sample(fiLin, float2(h0.x, h1.y)).rgb + g1.x * t.sample(fiLin, h1).rgb);
}

static inline float3 fieldSmooth(constant CompU& u, texture2d<float> poolA, texture2d<float> poolB, float2 fc) {
    float2 st = fc / u.uScr.xy;
    float m = u.uPoolMix.x;
    if (m <= .001) return poolSmooth(poolA, st);
    if (m >= .999) return poolSmooth(poolB, st);
    return mix(poolSmooth(poolA, st), poolSmooth(poolB, st), m);
}

static inline float grainAt(texture2d<float> grain, float2 fc) {
    return grain.read(uint2(max(fc, float2(0.))) % 128u).r * 2. - 1.;
}

// ---- the grounds: what the lyrics, the title and the facts sit on ----

static inline float groundLum(float3 c) { return dot(c * c, float3(.2126, .7152, .0722)); }

// Where the lyrics run over the cover's foot, the ink carries on up under them: past uBed.x (none) to uBed.y (whole)
// the cover gives way, but only where its colour fights the lyrics' (dark under dark type, light under light): the
// rest of the picture stays.
static float inkBed(constant CompU& u, float2 P, float3 c) {
    float4 bed = u.uBed;
    if (bed.z <= .001 || P.y < bed.x - bed.w) return 1.;
    float n = (vn(P / u.uPx.x / 70. + float2(3.)) - .5) * 2.;
    float b = sst(bed.x, bed.y, P.y + n * bed.w * (1. - sst(bed.x, bed.y, P.y)));
    float lu = groundLum(c);
    return 1. - bed.z * b * mix(1. - sst(.2, .34, lu), sst(.07, .16, lu), u.uDark.x);
}

// The line being sung reads at 4.5:1 or better: round it the paper's own ink (uGround: the paper, thinned for dark
// type, deepened for light) comes up through whatever is there, as far as that takes and no further. A ground that
// already carries the line is untouched. Its reach is wide and uneven: ink, never a box.
static float3 sungGround(constant CompU& u, float3 c, float2 P) {
    float sungK = u.uSungK.x;
    if (sungK <= .001) return c;
    float4 sung = u.uSung;
    float2 dp = P / u.uPx.x;
    float2 q = max(max(sung.xy - P, P - sung.zw), float2(0.)) / u.uPx.x;
    // (a line starts at its left: a cover beside it stays as printed, no smudge on its picture)
    if (P.x < sung.x) q.x *= 2.2;
    if (max(q.x, q.y) > 220.) return c;
    float n = vn(dp / 95. + float2(11.)) * .7 + vn(dp / 37. + float2(4., 9.)) * .3 - .5;
    float w = sungK * (1. - sst(4., 84. + 110. * n, length(q * float2(.62, 1.))));
    if (w <= 0.) return c;
    c = clamp(c, 0., 1.);
    float3 ground = u.uGround.xyz;
    float lu = groundLum(c);
    float lg = groundLum(ground);
    float t = u.uDark.x > .5 ? (lu - .125) / max(lu - lg, .001) : (.285 - lu) / max(lg - lu, .001);
    return sqrt(mix(c * c, ground * ground, w * clamp(t, 0., 1.)));
}

// The same under the title and what stands with it, where dark type would sink into a dark foot or light type into a
// bright one.
static float3 textGround(constant CompU& u, float3 c, float2 P) {
    float textK = u.uTextK.x;
    float asideK = u.uTextBK.x;
    if (textK + asideK <= .001) return c;
    float px = u.uPx.x;
    float2 q = max(max(u.uText.xy - P, P - u.uText.zw), float2(0.)) / px;
    q.x *= u.uTextW.x; // how fast it thins sideways: slowly under a cover, sharply beside one
    // (the fact that stands beside a cover: a soft patch about its own letters, no strip down the cover's side)
    float2 qb = max(max(u.uTextB.xy - P, P - u.uTextB.zw), float2(0.)) / px;
    if (max(q.x, q.y) > 152. && max(qb.x, qb.y) > 200.) return c;
    float n = vn(P / px / 80. + float2(23., 5.)) * .7 + vn(P / px / 31. + float2(8., 17.)) * .3 - .5;
    float w = 1. - sst(4., 104. + 92. * n, length(q));
    float wb = 1. - sst(0., 150. + 100. * n, length(qb));
    w = max(w * w * textK, wb * wb * asideK);
    if (w <= 0.) return c;
    c = clamp(c, 0., 1.);
    float4 G = u.uTextG;
    float lu = groundLum(c);
    float lg = groundLum(G.rgb);
    if (u.uDark.x > .5) {
        float low = G.a * .7;
        if (lu <= low) return c;
        float d = (lu - G.a * (1. - .3 * pow(low / lu, 2.33))) / max(lu - lg, .001);
        return sqrt(mix(c * c, G.rgb * G.rgb, w * clamp(d, 0., 1.)));
    }
    float top = G.a * 1.3;
    if (lu >= top) return c;
    float t = (G.a * (1. + .3 * pow(lu / top, 4.33)) - lu) / max(lg - lu, .001);
    return sqrt(mix(c * c, G.rgb * G.rgb, w * clamp(t, 0., 1.)));
}

// The cover inside its white or black bars (FocusCoverMatte): the point of the texture a point of the sheet shows.
static inline float2 coverUv(constant CompU& u, float b, float2 uv) {
    float4 m = b < .5 ? u.uCovMapA : u.uCovMapB;
    float4 c = b < .5 ? u.uCovClipA : u.uCovClipB;
    return clamp(m.xy + uv * m.zw, c.xy, c.zw);
}

static inline float3 coverSharp(constant CompU& u, texture2d<float> covA, texture2d<float> covB, float b, float2 uv) {
    float2 c = coverUv(u, b, uv);
    return b < .5 ? covA.sample(fiMip, c, level(0.)).rgb : covB.sample(fiMip, c, level(0.)).rgb;
}

// A cover blurred by a mip level 0..5.2 (AGSL lod; Android mixes copies pre-shrunk to 128 and 32 px, iOS has real
// mipmaps: uCovLod holds log2(width / 1024) so lod 3 / 5 land where Android's copies do).
static inline float3 coverLod(constant CompU& u, texture2d<float> covA, texture2d<float> covB, float b, float2 uv, float lod) {
    if (lod < .01) return coverSharp(u, covA, covB, b, uv);
    float2 c = coverUv(u, b, uv);
    float lv = max(0., lod + (b < .5 ? u.uCovLod.x : u.uCovLod.y));
    return b < .5 ? covA.sample(fiMip, c, level(lv)).rgb : covB.sample(fiMip, c, level(lv)).rgb;
}

// v15: the cover is a sheet just under the surface; on a change the old one sinks while the next rises
static float3 covC(constant CompU& u, texture2d<float> covA, texture2d<float> covB, float2 uv) {
    float m = u.uTr.x;
    float T = u.uT.x;
    if (m <= 0. && u.uEntC.y > .001) {
        // entering: a soak wave passes through the sheet — it softens (more at its edges), wavers a little, dries back
        float sk = u.uEntC.y;
        float2 wv = float2(vn(uv * 4.5 + float2(T * .6, 1.3)), vn(uv * 4.5 + float2(7.3, -T * .5))) - .5;
        wv += .4 * (float2(vn(uv * 10. + T * .9), vn(uv * 10. + 4. - T * .8)) - .5);
        float edge = 1. - sst(0., .22, min(min(uv.x, 1. - uv.x), min(uv.y, 1. - uv.y)));
        return coverLod(u, covA, covB, 0., uv + wv * .014 * sk, sk * mix(1., 2.5, edge));
    }
    if (m <= 0.) return coverSharp(u, covA, covB, 0., uv);
    float4 tr = u.uTr;
    float2 wv = float2(vn(uv * 4.5 + float2(tr.z * .45, tr.w)), vn(uv * 4.5 + float2(7.3 + tr.w, tr.z * .38))) - .5;
    wv += .45 * (float2(vn(uv * 11. + tr.z * .8 + tr.w), vn(uv * 11. + 4. - tr.z * .7)) - .5);
    float dA = sst(0., .62, m);
    float dB = 1. - sst(.3, 1., m);
    float2 ua = (uv - .5) * (1. + .12 * dA) + .5 + wv * .06 * dA;
    float2 ub = (uv - .5) * (1. + .12 * dB) + .5 + wv * .06 * dB;
    float3 A = coverLod(u, covA, covB, 0., ua, 5.2 * dA);
    float3 B = coverLod(u, covA, covB, 1., ub, 5.2 * dB);
    float n = vn(uv * 2.6 + tr.w * 1.7) * .6 + vn(uv * 6.5 + 3. + tr.w + wv) * .4;
    float k = sst(-.2, .2, m * 1.52 - .16 - n);
    float3 c = mix(A, B, k);
    float deep = mix(dA, dB, k);
    return mix(c, u.uWater.xyz, .42 * deep * (1. - abs(2. * k - 1.) * .35));
}

// The cover pass (满版: no top edge; only the dissolving edges run into the pool). Returns premultiplied.
// Round 5 (owner): the dissolving edges are ink diffusing in water — a domain-warped boundary drifting with the
// flow, tendrils, the cover's blurred colour running on past its rect (uCovX) and thinning out, so the pool
// continues the cover; no slab, no band, no line where the rect ends.

// How much of a solid cover's print stands on the paper of its own colour: the paper itself is the pool there.
static inline float printedInk(constant CompU& u, float3 colour, float melt) {
    float solid = u.uSolid.x;
    if (solid <= .001) return 1.;
    float3 d = abs(colour - u.uWater.xyz);
    float ink = sst(.0196, .1765, max(d.x, max(d.y, d.z)));
    // The original print is whole on entry and while it changes hands.
    return mix(1., ink, melt * solid * (1. - sst(0., .48, u.uTr.x) * (1. - sst(.52, 1., u.uTr.x))));
}

static float4 coverPass(constant CompU& u, texture2d<float> poolA, texture2d<float> poolB,
                        texture2d<float> covA, texture2d<float> covB, float2 P, float gr) {
    float px = u.uPx.x;
    float4 covR = u.uCovR;
    float4 edgeM = u.uEdgeM;
    float3 scrim = u.uScrim.xyz;
    float grainK = u.uGrain.x;
    float entSoak = u.uEntC.y;
    float2 uv = (P - covR.xy) / covR.zw;
    float2 L = (P - covR.xy) / px;
    float H = covR.w / px;
    float W = covR.z / px;
    float melt = u.uCovShape.y;
    // the card: the app cover's rounded corners at rest, square in focus; entering, its edge frays like wet
    // paper — a soft feathered edge with a little fibre, not torn
    float rc = u.uCovShape.x / px;
    float2 cq = abs(L - float2(W, H) * .5) - float2(W, H) * .5 + rc;
    float sdc = length(max(cq, float2(0.))) + min(max(cq.x, cq.y), 0.) - rc;
    float fr = u.uEntC.x;
    float fib = fr > .001 ? ((vn(L / 8.5 + 3.) * .6 + vn(L / 3.1 + 9.) * .4 - .5) * 7. + (vn(L / 42. + 21.) - .5) * 26.) : 0.;
    // the card's edge across a dissolving side widens as it melts, so it meets the dissolve without a seam
    // (the right edge stands at uSubj.x of the width, clear of the cover's faces, its band uSubj.y as wide)
    float Wd = W * u.uSubj.x;
    float wD = max(max(max(edgeM.z * sst(Wd * .5, Wd, L.x), edgeM.w * sst(H * .5, H, L.y)), edgeM.x * sst(W * .5, 0., L.x)),
                   edgeM.y * sst(H * .5, 0., L.y));
    // iOS (review of the v2 captures): the card's straight edge and the dissolve's profile were cross-faded linearly
    // with the melt, so for a moment the card's edge showed as a straight line through the melting side. The profile
    // takes over in the melt's first third, and the card's edge widens with it.
    float meltK = sst(0., .3, melt);
    float wide = 110. * meltK * wD;
    // at rest exactly the app's card edge: about a device pixel of antialiasing, not a dp
    float aa = .6 / px;
    float ra = 1. - sst(-(aa + 22. * fr + wide), aa + 8. * fr + wide, sdc + fib * fr);
    float outside = step(sdc, 0.) < .5 ? 1. : 0.;
    // iOS: a side that keeps its edge in Focus ends on the window's; on the way there it stands in the open, and the
    // dissolve of the sides beside it ran on past it in straight posts. It wanders off into the ink too, as far as the
    // window's edge is away (FocusCoverSides.swift): nothing once it is there.
    float2 g0 = covR.xy / px, g1 = (u.uScr.xy - covR.xy - covR.zw) / px;
    float sideK = 1.;
    if (meltK > .001) {
        float4 gap = clamp(float4(g0, g1), 0., 44.) * meltK * (1. - step(.001, edgeM));
        float4 past = float4(-L.x, -L.y, L.x - W, L.y - H);
        if (any(gap > .5) && any(past > -gap * 1.5)) {
            float wn = (vn(L / 46. + 31.) * .7 + vn(L / 17. + 5.) * .3 - .5) * .9;
            for (int i = 0; i < 4; i++) {
                if (gap[i] > .5) sideK *= 1. - sst(-gap[i], gap[i], past[i] + wn * gap[i]);
            }
        }
    }
    // past a side that doesn't dissolve only the card's own feather reaches
    // (each edge's share, 0..1, scales its dissolve: Android YOI-47 — no switch)
    bool sideOnly = (L.y < 0. && edgeM.y < .001) || (L.x < 0. && edgeM.x < .001) || (L.x > W && edgeM.z < .001) ||
                    (L.y > H && edgeM.w < .001);
    if (outside > .5 && ((sideOnly && sideK < .002) || melt < .002)) {
        ra *= 1. - meltK;
        if (ra < .002) return float4(0.);
        float3 ce = covC(u, covA, covB, clamp(uv, 0., 1.));
        return float4((ce + gr * grainK * melt) * ra * (1. - .14 * entSoak), ra * (1. - .14 * entSoak));
    }
    float sh0 = 1. - sst(0., scrim.z, L.y);
    sh0 = sh0 * sh0 * (3. - 2. * sh0) * scrim.x * melt;
    float bD = u.uFB.x * H;
    float sD = bD * u.uSideK.x;
    float sDR = sD * u.uSubj.y;
    // depth into the cover from the dissolving edges, in units of each edge's dissolve
    float eB0 = 1e3;
    if (edgeM.w > .001) eB0 = min(eB0, (H - L.y) / (bD * edgeM.w));
    if (edgeM.z > .001) eB0 = min(eB0, (Wd - L.x) / (sDR * edgeM.z));
    if (edgeM.x > .001) eB0 = min(eB0, L.x / (sD * edgeM.x));
    if (edgeM.y > .001) eB0 = min(eB0, L.y / (sD * edgeM.y));
    // well inside (past the widest the warped edge reaches) the cover is just the cover: no noise;
    // a big cover's edge wanders further (its warp in proportion, from 420 dp up)
    float ws = clamp(H / 420., 1., 1.5);
    if (outside < .5 && (eB0 > 1.3 + 66. * ws / min(bD, min(sD, sDR)) || melt < .002)) {
        float3 c0 = covC(u, covA, covB, float2(uv.x, clamp(uv.y, 0., 1.)));
        float printAlpha = printedInk(u, c0, melt) * inkBed(u, P, c0);
        c0 = scrim.y > 0. ? mix(c0, c0 * .32, sh0) : mix(c0, mix(c0, float3(1.), .85), sh0);
        // melted, the card's edge (widened toward a dissolving side) no longer cuts into the far sides
        float ta = mix(ra, sideK, meltK) * printAlpha * (1. - .14 * entSoak);
        // the paper's grain comes onto the cover with the melt: at rest it is the app's own clean print
        return float4((textGround(u, sungGround(u, c0, P), P) + gr * grainK * melt) * ta, ta);
    }
    // ink in water: three octaves of warp, each riding the last, drifting on the pool's clock
    float et = u.uEdgeT.x * u.uEdgeT.y;
    float4 edgeV = u.uEdgeV;
    float2 Ls = L + edgeV.xy;
    float2 q1 = float2(vn(Ls / 150. + float2(et * .05, -et * .03)), vn(Ls / 150. + float2(5.2 - et * .04, 1.3))) - .5;
    float2 q2 = float2(vn(Ls / 58. + q1 * 2.2 + float2(-et * .09, et * .07)), vn(Ls / 58. + q1 * 2.2 + float2(9.1, 3.7 + et * .08))) - .5;
    float2 q3 = float2(vn(Ls / 21. + q2 * 1.6 + float2(et * .12, 0.)), vn(Ls / 21. + q2 * 1.6 + float2(17.3, -et * .1))) - .5;
    float wa = (.6 + .4 * clamp(edgeV.z, 0., 1.5)) * melt * clamp(H / 420., .52, 1.);
    float2 Lw = L + (q1 * 52. + q2 * 15. + q3 * 5.) * wa * ws;
    float flowK = u.uFlowK.x;
    if (flowK > 0.) {
        // the pool's own ink tears the edge: it is pushed along the field's lightness slopes, so the front
        // follows the pool's structures and moves with them (round 6, two columns)
        float hx = 18. * px;
        float3 lum = float3(.299, .587, .114);
        float l0 = dot(fieldAt(u, poolA, poolB, P), lum);
        float lx = dot(fieldAt(u, poolA, poolB, P + float2(hx, 0.)), lum);
        float ly = dot(fieldAt(u, poolA, poolB, P + float2(0., hx)), lum);
        float2 tear = float2(lx - l0, ly - l0) * 225.;
        float tl = length(tear);
        if (tl > 60. * ws) tear *= 60. * ws / tl;
        Lw += tear * flowK * melt;
    }
    // a narrowed band wanders as much less (the wide layouts' narrow band stays at the cover's edge); the far edges,
    // drawn in off a cover's bars, keep all of it: straight there, the picture read as a box
    float freeK = max(min(1., edgeM.x * 4.) * (1. - sst(W * .3, W * .5, L.x)), min(1., edgeM.y * 4.) * (1. - sst(H * .3, H * .5, L.y)));
    Lw = L + (Lw - L) * mix(min(u.uSubj.y, 1.), 1., freeK);
    // (a small cover's edges are near everywhere: past their dissolve the picture is whole, no wander opens a hole)
    Lw = L + (Lw - L) * (1. - sst(.75, 1.15, eB0));
    float eB = 1e3;
    if (edgeM.w > .001) eB = min(eB, (H - Lw.y) / (bD * edgeM.w));
    if (edgeM.z > .001) eB = min(eB, (Wd - Lw.x) / (sDR * edgeM.z));
    if (edgeM.x > .001) eB = min(eB, Lw.x / (sD * edgeM.x));
    if (edgeM.y > .001) eB = min(eB, Lw.y / (sD * edgeM.y));
    // the profile runs from full cover one dissolve deep to nothing half a dissolve outside
    float v = (eB + .5) / 1.5;
    // tendrils: fine streaks riding the warp, strongest at the edge itself
    float tend = vn(Lw / 24. + q2 * 2.5 + float2(0., et * .2)) - .5;
    float nz = vn(Lw / 64.) * .8 + vn(Lw / 24. + 17.) * .2;
    float env = exp(-eB * eB * 3.);
    v += ((nz - .5) * .45 + tend * .22 * clamp(edgeV.w + .35, 0., 1.6)) * env * u.uBleedSoft.x;
    float a0 = sst(0., 1., v);
    // a long thin tail outside: the dye thins rather than stops
    float a = mix(a0, sqrt(max(a0, 0.)) * a0, .35);
    // ink on wet tracing paper: a faint tide mark where the front dried, broken up along its length; and the
    // margin stays slightly translucent to the pool beneath
    float tf = (v - .2 - (tend * .08)) / .07;
    float tide = exp(-tf * tf) * sst(.25, .65, vn(Lw / 38. + 5.)) * melt;
    a = min(1., a + .10 * tide) * mix(1., .9, (1. - sst(.55, 1., v)) * melt);
    // continuous across the rect's edge: the card (with its fray) at rest, the dissolve's profile as it melts
    // Subjects close to a side are kept, with a narrower margin midway down.
    float solid = u.uSolid.x;
    float middle = sst(0., .3, .45 - abs(uv.y - .5));
    float fringe = sst(-.38, mix(.89, .52, middle), eB + (nz - .5) * .34);
    float sheet = sst(0., .105, min(min(mix(1., 1. - uv.y, edgeM.w), mix(1., 1. - uv.x, edgeM.z)),
                                    min(mix(1., uv.x, edgeM.x), mix(1., uv.y, edgeM.y))));
    // iOS: a side that dissolves only in part kept the whole sheet past its rect: right under the status bar, where the
    // window ends it, but a slab over the header while the cover is still on its way
    float4 depthIn = float4(uv.x, uv.y, 1. - uv.x, 1. - uv.y);
    float4 part = select(float4(1.), depthIn / max(edgeM, .001), edgeM > .001);
    float ends = sst(0., .105, min(min(part.x, part.y), min(part.z, part.w)));
    sheet = mix(ends, sheet, sst(.7, 1., u.uEntR2.w));
    a = mix(ra, mix(mix(a, fringe, .74), sheet, solid) * sideK, meltK);
    // wet paper goes a little translucent while the soak wave passes
    a *= 1. - .14 * entSoak;
    // never a line where the pass's reach ends: the dye is gone well before it, whatever the noise did
    float4 covX = u.uCovX;
    float2 rx = (P - covX.xy) / px;
    float2 rw = covX.zw / px;
    float toReach = 1e3;
    if (edgeM.x > .001) toReach = min(toReach, rx.x / edgeM.x);
    if (edgeM.z > .001) toReach = min(toReach, (rw.x - rx.x) / edgeM.z);
    if (edgeM.w > .001) toReach = min(toReach, (rw.y - rx.y) / edgeM.w);
    if (edgeM.y > .001) toReach = min(toReach, rx.y / edgeM.y);
    a *= sst(0., 40. + 50. * flowK, toReach);
    if (a < .002) return float4(0.);
    // the colour: the cover, blurring toward the edge and past it (its edge colours carried out)
    // (the centre strip of the photograph stays legible almost to the sides)
    float fb = (1. - sst(-.18, .8 - .32 * middle, eB)) * melt;
    // the picture drifts only a little with the edge (more reads as a creased cloth, not ink)
    float2 suv = clamp(uv + (Lw - L) / float2(W, H) * .12 * fb, 0., 1.);
    float3 c = covC(u, covA, covB, suv);
    a *= printedInk(u, c, melt);
    fb *= 1. - solid;
    float3 cb = mix(coverLod(u, covA, covB, 0., suv, 5.2), coverLod(u, covA, covB, 1., suv, 5.2), sst(.2, .9, u.uTr.x));
    c = mix(c, cb, sst(.08, .98, fb + .25 * max(-eB, 0.)) * .84);
    // the same current refracts and tints the wet fringe, leaving the dry print intact
    float wash = sst(.1, .95, fb) * (.22 + .14 * tend);
    c = mix(c, fieldAt(u, poolA, poolB, P), wash);
    c *= 1. - .055 * tide * (1. - solid);
    a *= inkBed(u, P, c);
    c = textGround(u, sungGround(u, c, P), P);
    float sh = 1. - sst(0., scrim.z, L.y);
    sh = sh * sh * (3. - 2. * sh) * scrim.x;
    c = scrim.y > 0. ? mix(c, c * .32, sh * melt) : mix(c, mix(c, float3(1.), .85), sh * melt);
    return float4((c + gr * grainK * melt) * a, a);
}

// ---- entering / leaving Focus (focus-entry script A) ----
// The room the app shows is wetted first — a darker, translucent damp front from the cover's edges, wandering
// like water soaking into paper — and the pool's colour ink comes up behind it. The part of the pool under
// Focus's cover surfaces only as the sheet sinks over it: no bright rim around the smaller card.
// x: the pool's share, y: damp, z: the damp front's tide-line.
static float3 entMask(constant CompU& u, float2 P) {
    float4 entA = u.uEntA;
    if (entA.x < .5) return float3(1., 0., 0.);
    if (entA.y > 1.5) return float3(entA.w, 0., 0.);
    float4 entR = u.uEntR;
    float4 entR2 = u.uEntR2;
    float4 entF = u.uEntF;
    float2 Pd = P / u.uPx.x;
    float rr = entR2.x;
    float2 cc = entR.xy + entR.zw * .5;
    float2 dd = abs(Pd - cc) - entR.zw * .5 + rr;
    float q = length(max(dd, float2(0.))) + min(max(dd.x, dd.y), 0.) - rr;
    // round 7b: the fronts are rounded toward a bloom from the cover and wander in broad lobes that grow as they
    // travel — ink dropped on wet paper — with only a little fine edge, soft
    float qr = length(Pd - cc) - .5 * max(entR.z, entR.w);
    q = mix(q, max(q, qr), .65);
    float t = entR2.z;
    float grow = clamp(entA.w / 420., .35, 1.6);
    float wd = (vn(Pd / 170. + float2(t * .03, 1.7)) * .65 + vn(Pd / 66. + 3.) * .27 + vn(Pd / 24. + 11.) * .08 - .5) * grow;
    float wi = (vn(Pd / 150. + 17. - float2(0., t * .025)) * .66 + vn(Pd / 58. + 4.) * .26 + vn(Pd / 21. + 23.) * .08 - .5) * grow;
    float qd = q + wd * 190.;
    float qi = q + wi * 230.;
    float damp = 1. - sst(entA.z - 70., entA.z + 30., qd);
    float ink = 1. - sst(entA.w - 150., entA.w + 60., qi);
    float2 fcc = entF.xy + entF.zw * .5;
    float2 fd = abs(Pd - fcc) - entF.zw * .5;
    float sdF = length(max(fd, float2(0.))) + min(max(fd.x, fd.y), 0.);
    // continuous with the sinking (round 7c); leaving, the pool stays under the shrinking cover and drains with the
    // front: no hole, no straight edge
    // (iOS: a wider, wandering front, so Focus's cover rect never shows as a straight line in the pool)
    if (entR2.y < .5) ink *= 1. - (1. - sst(-140., 0., sdF + wi * 90.)) * (1. - sst(.25, .95, entR2.w));
    float tf = (qd - entA.z + 20.) / 24.;
    float rim = exp(-tf * tf) * (1. - ink);
    return float3(ink, damp, rim);
}

// ---- ink density (focus-interact): where a ring squeezes the ink it is denser, where it stretches it the paper
// shows through; a push thins where it parts and piles at its rim. On screen only, never fed back into the pool.
static float inkDens(constant float4* imp, float2 dp) {
    float dn = 0.;
    for (int i = 0; i < 6; i++) {
        float4 A = imp[i];
        float4 B = imp[6 + i];
        float ty = B.x;
        if (ty < 1.5) continue;
        float2 d = dp - A.xy;
        float r = length(d);
        if (ty < 2.5) {
            float lam = A.w;
            float sr = r - A.z;
            float ea = sr < 0. ? sr / (lam * 1.9) : sr / (lam * .55);
            dn += B.y / max(B.w, 1.) * sin(6.2832 * sr / lam) * exp(-ea * ea) * sst(0., lam * .7, r);
        } else {
            float q = r / A.z;
            dn += B.z * (q * q - .6) * 2. * exp(-q * q);
        }
    }
    return clamp(dn, -1., 1.);
}

static float3 applyDens(constant CompU& u, constant float4* imp, float3 c, float2 P) {
    if (u.uDens.w <= 0. || imp[6].x + imp[7].x + imp[8].x + imp[9].x + imp[10].x + imp[11].x < 1.5) return c;
    float dn = inkDens(imp, P / u.uPx.x);
    if (abs(dn) <= .012) return c;
    return clamp(u.uDens.rgb + (c - u.uDens.rgb) * (1. + u.uDens.w * dn), 0., 1.);
}

// ---- the like (YOI-47, 51's pick: the prototype's A + C) ----
// A small heart of accent ink blooms where the cover was double-tapped and slowly dissolves into what is under it,
// while one ring of accent rides out with the pool's own ripple (same speed). Reduce Motion: the heart fades in and
// out, still; no ring. uLike: px tap x, y; s since the like (< 0: none); 1 = reduced. uLikeAcc: the accent (sRGB).
static inline float likeDot2(float2 v) { return dot(v, v); }
// iq's heart: the tip at the origin, the lobes up to y ~ 1.1, x within ~ .6
static inline float sdHeart(float2 p) {
    p.x = abs(p.x);
    if (p.y + p.x > 1.) return sqrt(likeDot2(p - float2(.25, .75))) - .35355;
    return sqrt(min(likeDot2(p - float2(0., 1.)), likeDot2(p - .5 * max(p.x + p.y, 0.)))) * sign(p.x - p.y);
}

static float3 likeInk(constant CompU& u, float3 under, float2 P) {
    float t = u.uLike.z;
    if (t < 0.) return under;
    float2 d = (P - u.uLike.xy) / u.uPx.x;
    bool still = u.uLike.w > .5;
    float3 acc = u.uLikeAcc.xyz;
    float3 c = under;
    if (!still) {
        // one ring of accent on the pool's ripple front (FocusInteractParams.ripSpeed), thinning as it goes
        float r = length(d);
        float ra = (r - 240. * t) / 15.;
        c = mix(c, acc, .5 * exp(-t / .75) * exp(-ra * ra) * sst(12., 54., r));
    }
    // the drop: blooms in ~.45 s, holds, then from ~.9 s its edge loosens and it runs into the colours under it
    float bloom = still ? 1. : .35 + .65 * (1. - pow(1. - clamp(t / .45, 0., 1.), 3.));
    float m = still ? 0. : sst(.9, 3.6, t);
    float S = 40. * bloom * (1. + .22 * m);
    float2 w = d + (float2(vn(d / 9. + t * .3), vn(d / 9. + 7.1 - t * .25)) - .5) * (3. + 24. * m);
    float sd = sdHeart(float2(w.x, -w.y) / S + float2(0., .55)) * S;
    float edge = 1.4 + 7. * m;
    float inside = 1. - sst(-edge, edge, sd);
    float a = still ? sst(0., .15, t) * (1. - sst(.9, 1.4, t)) : sst(0., .07, t) * (1. - m);
    if (inside * a <= .002) return c;
    // wet ink: paler inside, a little more pigment where the front dried
    float rim = exp(-pow(max(-sd, 0.) / (3. + 3. * m), 2.));
    float3 ink = mix(mix(acc, under, .25), acc * .8, rim);
    ink = mix(ink, under, .55 * m);
    return mix(c, ink, inside * a * .94);
}

// Pass 2a — the base, full screen: the pool (two textures cross-faded), the paper's grain and granulation from
// two small tiles, the pulp mottling, the interactions' density and the transition's reveal.
fragment float4 focusInkBase(FocusInkVOut vin [[stage_in]],
                             constant CompU& u [[buffer(SLOT_U)]],
                             constant float4* imp [[buffer(SLOT_IMP)]],
                             texture2d<float> poolA [[texture(T_POOLA)]],
                             texture2d<float> poolB [[texture(T_POOLB)]],
                             texture2d<float> grain [[texture(T_GRAIN)]],
                             texture2d<float> gran [[texture(T_GRAN)]]) {
    float2 fc = vin.position.xy;
    float px = u.uPx.x;
    float3 fld = fieldSmooth(u, poolA, poolB, fc);
    float gr = grainAt(grain, fc);
    float3 col = fld + gr * u.uGrain.x;
    if (u.uGran.x > 0.) {
        // pigment settles in the paper's valleys, more where there is more colour
        float T = gran.sample(fiRep, fc / px / 72.).r - .5;
        float sat = max(max(fld.r, fld.g), fld.b) - min(min(fld.r, fld.g), fld.b);
        col = fld * (1. - u.uGran.x * T * (.3 + 1.6 * sat)) + gr * u.uGrain.x;
    }
    // tracing paper: a very soft, large pulp mottling — thinner pulp lets a little more light through
    float2 dq = fc / px;
    float pm = vn(dq / 46.) * .55 + vn(dq / 17. + 5.) * .3 + vn(dq / 7. + 9.) * .15 - .5;
    col *= 1. + .045 * pm;
    col = textGround(u, sungGround(u, col - gr * u.uGrain.x, fc), fc) + gr * u.uGrain.x;
    col = applyDens(u, imp, col, fc);
    col = likeInk(u, col, fc);
    // entering: the room the app shows, wetted by a darker translucent front (and its faint tide-line), then the
    // pool's colour ink (premultiplied: the room shows through where nothing is yet)
    float3 em = entMask(u, fc);
    float4 wet = u.uDampC * em.y;
    wet += float4(0., 0., 0., .055 * em.z) * (1. - wet.a);
    return float4(col * em.x + wet.rgb * (1. - em.x), em.x + wet.a * (1. - em.x));
}

// Pass 2b — the cover, drawn over its reach only: its edge melting into the pool, the sink / rise.
fragment float4 focusInkCover(FocusInkVOut vin [[stage_in]],
                              constant CompU& u [[buffer(SLOT_U)]],
                              texture2d<float> poolA [[texture(T_POOLA)]],
                              texture2d<float> poolB [[texture(T_POOLB)]],
                              texture2d<float> grain [[texture(T_GRAIN)]],
                              texture2d<float> covA [[texture(T_COVA)]],
                              texture2d<float> covB [[texture(T_COVB)]]) {
    float2 fc = vin.position.xy;
    float gr = grainAt(grain, fc);
    float4 o = coverPass(u, poolA, poolB, covA, covB, fc, gr);
    // the like's heart and ring over the cover where it shows (the base draws them where it doesn't)
    if (u.uLike.z >= 0. && o.a > .002) o.rgb = likeInk(u, o.rgb / o.a, fc) * o.a;
    return o;
}

// ---- glyphs ----

static inline float lodMix(float3 s, float lod) {
    float w1 = clamp(lod / 2.7, 0., 1.);
    float w2 = clamp((lod - 2.7) / 1.6, 0., 1.);
    return mix(mix(s.r, s.g, w1), s.b, w2);
}

static float glyphAt(texture2d<float> atlasR, texture2d<float> atlasB, float2 lp, float extra, float4 uvR, float4 uvB, float cur) {
    lp = clamp(lp, 0., 1.);
    float r = 0.;
    float b = 0.;
    if (cur < .999 || uvB.z <= 0.) r = lodMix(atlasR.sample(fiLin, uvR.xy + lp * uvR.zw).rgb, extra);
    if (cur > .001 && uvB.z > 0.) b = lodMix(atlasB.sample(fiLin, uvB.xy + lp * uvB.zw).rgb, extra);
    return uvB.z > 0. ? mix(r, b, cur) : r;
}

static inline float3 adaptCol(constant CompU& u, float3 base, float3 under, float cur) {
    // The print keeps the palette's polarity. The water dyes the strokes, never a box behind them.
    float lu = dot(under, float3(.299, .587, .114));
    bool light = u.uDark.x < .5;
    float risk = light ? 1. - sst(.16, .68, lu) : sst(.32, .84, lu);
    float3 dye = mix(under, u.uColInv.xyz, .08);
    float3 printInk = mix(base, dye, mix(.26, .055, cur) * u.uAdapt.x);
    float3 deep = light ? printInk * .35 : mix(printInk, float3(1.), .75);
    return mix(printInk, deep, risk * cur * u.uAdapt.x);
}

// A line giving way (the transport cut, the window's top edge) dries rather than turns translucent: a see-through
// glyph shows the paper's grain through its body (round 6). Its coverage is thinned from the edges in, the body
// staying opaque, and only the last stretch fades. o is premultiplied, k the give-way 0..1 (1 = whole).
static inline float4 giveWay(float4 o, float k) {
    if (k >= .999 || o.a <= 0.) return o;
    float a2 = clamp((o.a - (1. - k)) / max(k, .001), 0., 1.) * sst(0., .25, k);
    return o * (a2 / o.a);
}

// one lyric line: premultiplied colour to lay over what is there (prototype fsLyr)
static float4 linePass(constant CompU& u, constant LineU& l, float2 P,
                       texture2d<float> poolA, texture2d<float> poolB, texture2d<float> grain,
                       texture2d<float> covA, texture2d<float> covB,
                       texture2d<float> atlasR, texture2d<float> atlasB) {
    float4 box = l.uBox;
    float4 quad = l.uQuad;
    float4 uvR = l.uUvR;
    float4 uvB = l.uUvB;
    float4 A4 = l.uLA4;
    float4 B4 = l.uLB4;
    float4 C4 = l.uLC4;
    float cur = A4.x;
    float tone = A4.y;
    float uEn = A4.z;
    float uSoak = A4.w;
    float uStart = B4.x;
    float exitOn = B4.y;
    float seedL = B4.w;
    float lineOp = B4.z;
    float px = u.uPx.x;
    float T = u.uT.x;
    float dark = u.uDark.x;
    float pale = u.uPale.x;
    float zoneT = u.uZoneT.x;
    float fbLyr = u.uFBLyr.x;
    float4 covR = u.uCovR;
    float3 colA = u.uColA.xyz;
    float3 colR = u.uColR.xyz;
    float2 adv = C4.xy;
    float sc = C4.z;
    float2 lp = (P - box.xy) / box.zw;
    float dpl = px * sc;
    float2 L = (P - box.xy) / dpl;
    float2 toLp = float2(dpl) / box.zw;
    float a = glyphAt(atlasR, atlasB, lp, 0., uvR, uvB, cur);
    float ex = 0.;
    float en = 0.;
    float2 Lc = (P - covR.xy) / px;
    float Hd = covR.w / px;
    if (exitOn > .5) {
        // the cover's dissolve contour at this x: the parts nearest it go first
        float2 Le = float2(Lc.x, Hd * (1. - .5 * fbLyr));
        float nzE = vn(Le / 64.) * .8 + vn(Le / 24. + 17.) * .2;
        float edgeY = covR.y + (Hd - fbLyr * Hd * (.5 - .4 * (nzE - .5))) * px;
        float w = (vn(P / px / 34. + float2(0., T * .1)) - .5) * zoneT * .5;
        float bandK = 1. - sst(0., zoneT, P.y - edgeY + w);
        float lead = clamp(bandK * .6 + (.5 + w / max(zoneT, 1.)) * .4, 0., 1.);
        float ex0 = uStart * (.30 + .14 * lead);
        float exP = clamp(pow(max(uSoak, 0.), .88) + lead * .16 * uSoak * (1. - uSoak), 0., 1.);
        ex = mix(ex0, 1., exP) * step(.001, uStart + uSoak);
    }
    if (uEn > .001) {
        // ink gathering into text: the lower edge and a slow wandering front stay loose longest
        float w = vn(L * .035 + float2(3., -T * .08) + seedL) - .5;
        en = clamp(uEn * (1.12 + .55 * (lp.y - .5) + .7 * w), 0., 1.);
    }
    float wet = max(ex, en);
    // Only the active strokes carry a little of the opposite pigment at their edges (the atlas already holds a soft
    // impression, so no screen-space protection band is needed).
    float rimInk = 0.;
    if (cur > .01 && wet <= .002 && a < .99) rimInk = glyphAt(atlasR, atlasB, lp, 2.7, uvR, uvB, cur) * cur;
    if (wet <= .002 && max(a, rimInk) < .002) return float4(0.);
    // the field and the paper only where something is drawn
    float3 fld = fieldAt(u, poolA, poolB, P);
    float gr = grainAt(grain, P);
    float3 dstw = fld + gr * u.uGrain.x;
    if (wet > .002) {
        float eB = (Hd - Lc.y) / (fbLyr * Hd);
        float nzc = vn(Lc / 64.) * .8 + vn(Lc / 24. + 17.) * .2;
        float cv = eB + (nzc - .5) * .4 * min(1., eB * 1.4 + .3);
        float covA0 = (u.uCovOn.x > .5 && Lc.y >= 0. && Lc.y <= Hd && Lc.x >= 0. && Lc.x <= covR.z / px) ? sst(0., 1., clamp(cv, 0., 1.)) : 0.;
        float3 under = mix(fld, coverSharp(u, covA, covB, u.uUnderB.x, Lc / float2(covR.z / px, Hd)), covA0);
        float lu = dot(under, float3(.299, .587, .114));
        float3 pgSat = dark < .5 ? clamp(float3(.32) + (under - lu) * 3.4, 0., 1.) : clamp(float3(.80) + (under - lu) * 2.6, 0., 1.);
        // over a near-black cover the pale pigment stays near its colour (no grey smoke band leaving the top)
        float dimU = 1. - sst(.06, .32, lu);
        float3 pgPale = dark < .5 ? clamp(float3(mix(max(lu - .17, .56), lu + .1, dimU)) + (under - lu) * 2.1, 0., 1.)
                                  : clamp(float3(lu + mix(.3, .05, dimU)) + (under - lu) * 1.9, 0., 1.);
        float3 pg = mix(pgSat, pgPale, pale);
        if (en > ex) pg = mix(pg, fld * (dark < .5 ? .9 : 1.15), .4 * en);
        // phase 1: it sinks — the stroke softens, loses contrast, takes the colour underneath
        float isExit = step(en, ex);
        float es = sst(0., .65, wet);
        float eb = max(sst(.30, .92, ex), sst(.3, 1., en) * .85);
        float2 big = float2(vn(L * .02 + float2(0., T * .3) + seedL), vn(L * .02 + float2(5.2, -T * .25) + seedL)) - .5;
        float2 jt = float2(vn(L * .16), vn(L * .16 + 9.)) - .5;
        float2 d = (big * eb * eb * 26. + jt * (.3 + eb * mix(1.8, .7, pale)) - adv * (.5 + 1. * vn(L * .022 + seedL + 2.))) * toLp;
        float core = glyphAt(atlasR, atlasB, lp + d * .5, es * 3.2 + eb * .8, uvR, uvB, cur);
        float g = vn(L * .7);
        float a1 = core * (1. - es * .72) * (1. - eb * .75) * (1. - es * .25 + g * .25 * es);
        a1 *= mix(1., 1. - sst(.52, .86, ex), isExit);
        float3 c1 = mix(mix(adaptCol(u, mix(colR, colA, cur), fld, cur), fld, tone), pg * (dark < .5 ? .85 : 1.), sst(.05, .6, wet));
        // phase 2: it soaks apart into wet-edged blots with a tide-line, which break up and dry
        float a2 = 0.;
        float3 c2 = pg;
        if (eb > .002) {
            float nn = vn(L * .06 + float2(0., T * .3)) * mix(.65, .85, pale) + vn(L * .13) * mix(.35, .15, pale);
            float n2 = vn(L * .03 + float2(7., T * .2));
            float3 sS = atlasR.sample(fiLin, uvR.xy + clamp(lp + d, 0., 1.) * uvR.zw).rgb;
            // low tier: the large blur from the same read (one atlas read instead of two)
            float bigB = u.uQuality.x > .5 ? atlasR.sample(fiLin, uvR.xy + clamp(lp + d * 1.4, 0., 1.) * uvR.zw).b : sS.b;
            float sb = sS.g * mix(1.1, .55, pale) + bigB * mix(.95, 1.3, pale) + (nn - .5) * .6 * eb;
            float th = mix(.5, .2, eb);
            float ew = mix(.06, .11, pale);
            float st = sst(th, th + ew, sb);
            float rim = st * (1. - sst(th + .02, th + .12 + .06 * pale, sb)) * sst(.38, .6, n2);
            float nBreak = (vn(L * .04 + 3.) * .65 + vn(L * .09) * .35) * .85 + .15;
            float dry = sst(.42, .96, ex);
            float kp = isExit > .5 ? sst(dry * 1.18 - .24, dry * 1.18 + .04, nBreak) : sst(eb * 1.1 - .3, eb * 1.1 - .08, nBreak);
            float grn = mix(.75 + .5 * vn(L * .6), .86 + .28 * vn(L * .45), pale);
            st *= kp;
            // the tide-line dries sooner over a dark cover, so the soak melts into the dark ink
            rim *= kp * mix(1., 1. - sst(mix(.54, .30, dimU), mix(.88, .62, dimU), ex), isExit);
            a2 = (st * (.16 + .24 * sst(.3, .7, n2)) * grn * mix(1., 1.15, pale) + rim * mix(.42, .3, pale)) * sst(0., .3, eb);
            c2 = pg * (dark < .5 ? 1. - rim * mix(.3, .16, pale) : 1.);
        }
        float enGone = 1. - sst(.8, 1., en);
        // a leaving line: its crisp core goes a little sooner, its ink cloud later and more softly (refinement 2)
        float gone1 = isExit > .5 ? pow(1. - sst(.42, .88, ex), 1.6) : enGone;
        float gone2 = isExit > .5 ? 1. - sst(.55, 1.06, ex) : enGone;
        float wn = sst(0., 12. * px, min(min(P.x - quad.x, quad.x + quad.z - P.x), min(P.y - quad.y, quad.y + quad.w - P.y)));
        a1 *= gone1 * wn * lineOp;
        a2 *= gone2 * wn * lineOp;
        float aa = a1 + a2 * (1. - a1);
        if (aa < .002) return float4(0.);
        float3 resw = mix(mix(dstw, c2, a2), c1, a1);
        return covA0 > .001 ? float4(c1 * a1 + c2 * a2 * (1. - a1), aa) : float4(resw - dstw * (1. - aa), aa);
    }
    a *= lineOp;
    // adapted to the field without its grain: near the switch the grain flipped single pixels between two inks
    float3 col = mix(adaptCol(u, mix(colR, colA, cur), fld, cur), dstw, tone);
    if (rimInk > .002) {
        float lum = dot(fld, float3(.299, .587, .114));
        float low = dark < .5 ? 1. - sst(.08, .44, lum) : sst(.56, .92, lum);
        float rimAlpha = rimInk * low * (1. - a) * lineOp * .85;
        return float4(col * a + u.uColInv.xyz * rimAlpha, a + rimAlpha);
    }
    return float4(col * a, a);
}

// Pass 2c — one lyric line, drawn over its own quad only (the prototype's fsLyr): no per-pixel line loop.
fragment float4 focusInkLine(FocusInkVOut vin [[stage_in]],
                             constant CompU& u [[buffer(SLOT_U)]],
                             constant LineU& l [[buffer(SLOT_LINE)]],
                             texture2d<float> poolA [[texture(T_POOLA)]],
                             texture2d<float> poolB [[texture(T_POOLB)]],
                             texture2d<float> grain [[texture(T_GRAIN)]],
                             texture2d<float> covA [[texture(T_COVA)]],
                             texture2d<float> covB [[texture(T_COVB)]],
                             texture2d<float> atlasR [[texture(T_ATLASR)]],
                             texture2d<float> atlasB [[texture(T_ATLASB)]]) {
    float2 fc = vin.position.xy;
    float4 o = linePass(u, l, fc, poolA, poolB, grain, covA, covB, atlasR, atlasB);
    if (o.a <= 0.) return float4(0.);
    // the column's long fade down to the title (YOI-47)
    float cut = 1. - u.uLyrCut.z * sst(u.uLyrCut.x - u.uLyrCut.y, u.uLyrCut.x, fc.y);
    // a line comes up only where the colour ink is full: at the front its gather haze would show its quad
    return giveWay(o, cut) * (u.uLyrAlpha.x * max(sst(.2, .75, entMask(u, fc).x), u.uLyrInk.x));
}
