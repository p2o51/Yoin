package com.gpo.yoin.ui.nowplaying.focusink

/*
 * Focus v15's two GPU passes in AGSL (API 33+), ported from the owner's prototype
 * (yoin-focus-v15.html: fsField's "v6 natural flow" branch, fsBlit, fsCover's 满版 branch and
 * fsLyr's plain + wet branches). Written in the GLSL-compatible subset of AGSL (vec types, no
 * globals, constant loop bounds, explicit squares instead of pow(x, 2.) on negative x) so the very
 * same source also runs in WebGL through a small shim for reference renders (docs/FOCUS-V15.md).
 *
 *  1. POOL — the ink field, drawn at 1 px per dp into a small offscreen layer and upscaled
 *     (FocusInkStage). ~19 gradient-noise evaluations per pixel.
 *  2. COMPOSITE — a RenderEffect over that layer at full resolution: paper granulation + grain,
 *     the cover with its ink-edged bottom dissolve (and the v15 sink / rise on a track change), and
 *     every lyric line, each composited over what is under it exactly as the prototype's blending
 *     does. Per pixel: 1 field read, 4 value noises (grain), the cover's ~6 value noises inside the
 *     cover only, and a rectangle test per line (≤ 12) with glyph work only inside a line's box.
 */
internal object FocusInkShaders {

    private const val COMMON = """
float hash12(vec2 p) {
  vec3 p3 = fract(vec3(p.x, p.y, p.x) * .1031);
  p3 += dot(p3, p3.yzx + 33.33);
  return fract((p3.x + p3.y) * p3.z);
}
float vn(vec2 p) {
  vec2 i = floor(p);
  vec2 f = fract(p);
  vec2 u = f * f * (3. - 2. * f);
  return mix(mix(hash12(i), hash12(i + vec2(1., 0.)), u.x), mix(hash12(i + vec2(0., 1.)), hash12(i + vec2(1., 1.)), u.x), u.y);
}
float grain(vec2 fc) {
  vec2 g = floor(fc);
  return hash12(g) + hash12(g + 71.7) - 1.;
}
vec3 s2l(vec3 c) { return mix(c / 12.92, pow((max(c, vec3(0.)) + .055) / 1.055, vec3(2.4)), step(vec3(.04045), c)); }
vec3 l2s(vec3 c) { c = clamp(c, 0., 1.); return mix(c * 12.92, 1.055 * pow(c, vec3(1. / 2.4)) - .055, step(vec3(.0031308), c)); }
vec3 lin2lab(vec3 c) {
  vec3 m = vec3(.4122214708 * c.r + .5363325363 * c.g + .0514459929 * c.b,
                .2119034982 * c.r + .6806995451 * c.g + .1073969566 * c.b,
                .0883024619 * c.r + .2817188376 * c.g + .6299787005 * c.b);
  m = pow(max(m, vec3(0.)), vec3(1. / 3.));
  return vec3(.2104542553 * m.x + .7936177850 * m.y - .0040720468 * m.z,
              1.9779984951 * m.x - 2.4285922050 * m.y + .4505937099 * m.z,
              .0259040371 * m.x + .7827717662 * m.y - .8086757660 * m.z);
}
vec3 lab2lin(vec3 L) {
  vec3 m = vec3(L.x + .3963377774 * L.y + .2158037573 * L.z, L.x - .1055613458 * L.y - .0638541728 * L.z, L.x - .0894841775 * L.y - 1.2914855480 * L.z);
  m = m * m * m;
  return vec3(4.0767416621 * m.x - 3.3077115913 * m.y + .2309699292 * m.z,
              -1.2684380046 * m.x + 2.6097574011 * m.y - .3413193965 * m.z,
              -.0041960863 * m.x - .7034186147 * m.y + 1.7076147010 * m.z);
}
"""

    /** Pass 1: the pool. Coordinates are the small layer's own pixels (1 px ≈ 1 dp), y down. */
    val POOL: String = COMMON + """
uniform vec2 uRes;
uniform float uPx;
uniform float uTime;
uniform float uDark;
uniform vec4 uCover;
uniform vec3 uA0;
uniform vec3 uA1;
uniform vec3 uA2;
uniform vec3 uA3;
uniform vec3 uCum;
uniform vec3 uB0;
uniform vec3 uB1;
uniform vec3 uB2;
uniform vec3 uB3;
uniform vec3 uCumB;
uniform vec3 uAccLB;
uniform vec3 uPalMix;
uniform vec3 uBaseL;
uniform vec3 uPaperL;
uniform vec2 uSeed;
uniform float uChroma;
uniform float uLmin;
uniform float uLmax;
uniform vec2 uZone;
uniform vec3 uCalm;
uniform vec4 uStir0;
uniform vec4 uStir1;
uniform vec4 uStir2;
uniform vec4 uStirK0;
uniform vec4 uStirK1;
uniform vec4 uStirK2;
uniform vec4 uPoolK;
uniform float uBleedSoft;
uniform float uDarkL;
uniform float uSpill;
uniform vec4 uNat;
uniform vec4 uNatA;
uniform float uRough;
uniform float uStillK;
uniform float uPatS;
uniform float uLay;      // 0 = phone (readable zone by height), 1 = any layout (by distance from the cover)
uniform vec3 uCalmX;     // the calm band's x range and feather (px)
uniform vec3 uAcc;
uniform vec3 uAccL;
uniform vec3 uLm;
uniform vec4 uBleed;
uniform float uFe;
uniform shader uSmall;
uniform shader uBand;
uniform shader uSmallB;

vec3 hash33(vec3 p) {
  p = fract(p * vec3(.1031, .1030, .0973));
  p += dot(p, p.yxz + 33.33);
  return -1. + 2. * fract((p.xxy + p.yxx) * p.zyx);
}
float gn(vec3 p) {
  vec3 i = floor(p);
  vec3 f = fract(p);
  vec3 u = f * f * (3. - 2. * f);
  return mix(mix(mix(dot(hash33(i), f), dot(hash33(i + vec3(1., 0., 0.)), f - vec3(1., 0., 0.)), u.x),
                 mix(dot(hash33(i + vec3(0., 1., 0.)), f - vec3(0., 1., 0.)), dot(hash33(i + vec3(1., 1., 0.)), f - vec3(1., 1., 0.)), u.x), u.y),
             mix(mix(dot(hash33(i + vec3(0., 0., 1.)), f - vec3(0., 0., 1.)), dot(hash33(i + vec3(1., 0., 1.)), f - vec3(1., 0., 1.)), u.x),
                 mix(dot(hash33(i + vec3(0., 1., 1.)), f - vec3(0., 1., 1.)), dot(hash33(i + vec3(1., 1., 1.)), f - vec3(1., 1., 1.)), u.x), u.y), u.z);
}
float fbm2(vec2 p, float z) { return .62 * gn(vec3(p, z)) + .25 * gn(vec3(p * 2.03 + vec2(1.7, 9.2), z)); }
mat2 rot(float a) { float c = cos(a); float s = sin(a); return mat2(c, s, -s, c); }
vec3 smallAt(vec2 uv) { return uSmall.eval(clamp(uv, 0., 1.) * 32.).rgb; }
vec3 bandAt(vec2 uv) { return uBand.eval(clamp(uv, 0., 1.) * 32.).rgb; }

// The pool's pigment at a (flowed) point: two-level warp for the hue bands, a slow field for lightness.
vec3 inkAt(vec2 spq, vec2 spr, vec2 sp, vec2 pl, float tooth, float z, vec2 drift, float ring,
           out vec2 qo, out vec2 ro, out float palG, out float accG) {
  vec2 q = vec2(fbm2(spq * .75 + drift, z), fbm2(spq * .75 + vec2(5.2, 1.3) - drift, z + 3.1));
  vec2 r = vec2(fbm2(spr * .9 + 1.9 * q + vec2(1.7, 9.2), z * 1.2 + 1.), fbm2(spr * .9 + 1.9 * q + vec2(8.3, 2.8), z * 1.2 + 7.));
  float f = .5 + .85 * fbm2(sp * .62 + 1.7 * r, z * .8 + 11.);
  qo = q;
  ro = r;
  float fq = smoothstep(.24, .76, f + .25 * q.y) + uRough * .16 * tooth;
  float ew = .09;
  vec3 c = uA0;
  c = mix(c, uA1, smoothstep(uCum.x - ew, uCum.x + ew, fq));
  c = mix(c, uA2, smoothstep(uCum.y - ew, uCum.y + ew, fq));
  c = mix(c, uA3, smoothstep(uCum.z - ew, uCum.z + ew, fq));
  palG = 1.;
  if (uPalMix.x < 1.14) {
    // the new track's inks spread through the pool unevenly, along the flow; where they have not
    // arrived the old ones remain, with the old cover's own colours picked up by the current
    vec3 cB = uB0;
    cB = mix(cB, uB1, smoothstep(uCumB.x - ew, uCumB.x + ew, fq));
    cB = mix(cB, uB2, smoothstep(uCumB.y - ew, uCumB.y + ew, fq));
    cB = mix(cB, uB3, smoothstep(uCumB.z - ew, uCumB.z + ew, fq));
    vec2 su = abs(fract((sp * .31 + r * .6 + uPalMix.z) * .5) * 2. - 1.);
    vec3 oc = lin2lab(s2l(uSmallB.eval(su * 32.).rgb));
    cB.yz = mix(cB.yz, oc.yz * 1.25, uPalMix.y);
    palG = smoothstep(-.13, .13, uPalMix.x - clamp(.5 + 1.25 * (q.x * .6 - r.x * .5 + q.y * .35), 0., 1.));
    c = mix(cB, c, palG);
  }
  float lf = fbm2(pl * .34 + drift * .5 + uSeed.yx * .5, z * .6 + 4.);
  if (ring > .001) lf += 1.2 * ring * gn(vec3(pl * 2.6 + uSeed, z * 2. + 9.));
  float Lw;
  if (uDark < .5) {
    Lw = uLm.x + .12 * lf;
    Lw -= max(Lw - uLm.y, 0.) * .65;
    Lw = max(Lw, uLm.z);
  } else {
    Lw = uDarkL + .12 * lf;
    Lw -= max(Lw - (uDarkL + .08), 0.) * .65;
    Lw = max(Lw, uDarkL - .15);
  }
  accG = smoothstep(uAcc.y - uAcc.z, uAcc.y + uAcc.z, .5 + 1.1 * (r.x * .7 + q.y * .5 - r.y * .3) + .03 * tooth * uRough);
  c.x = Lw;
  c.yz *= uChroma * (1. + .3 * ring);
  return c;
}

void stirOne(vec2 P, vec4 S, vec4 K, float still, float t, inout vec2 stirD, inout float stirRing) {
  float A = K.x * (.15 + .85 * still);
  if (A < .001) return;
  vec2 d = (P - S.xy) / S.zw;
  d.y *= d.y < 0. ? 1.8 : 1.;
  float rr = length(d);
  float sk = K.y;
  float env = exp(-rr * rr * .55);
  float ru = (rr - (.35 + 1.5 * sk)) / (.42 + .3 * sk);
  float ring = exp(-ru * ru);
  vec2 rad = d / max(rr, .2);
  vec2 cu = vec2(gn(vec3(d * .9 + K.z, t * .05)), gn(vec3(d * .9 + K.z + 7.3, t * .05 + 3.)));
  stirD += (rad * ring * .16 + cu * env * .24 + vec2(.05, .02) * env) * A;
  stirRing = max(stirRing, ring * A);
}

half4 main(float2 fc) {
  vec2 P = fc;
  vec2 dp = P / uPx;
  vec2 p = dp / (420. * uPatS);
  float t = uTime;
  float z = t * .026;
  vec2 drift = vec2(t * .0055, -t * .004);
  float stillW = (vn(dp / 115. + uSeed) - .5) * 76. * uPx * uBleedSoft;
  float still = 1. - uPoolK.x * (1. - smoothstep(uPoolK.y + mix(-60., -150., uStillK) * uPx, uPoolK.y + mix(135., -10., uStillK) * uPx, P.y + stillW));
  // a leaving line dissolved back into the pool stirs it
  float stirRing = 0.;
  vec2 stirD = vec2(0.);
  stirOne(P, uStir0, uStirK0, still, t, stirD, stirRing);
  stirOne(P, uStir1, uStirK1, still, t, stirD, stirRing);
  stirOne(P, uStir2, uStirK2, still, t, stirD, stirRing);
  // the paper's tooth: static in screen space
  float tooth = vn(dp / 2.6 + 3.) * .6 + vn(dp / 6.5 + 13.) * .4 - .5;
  // v6 natural flow: the pool turns about a pivot, every layer at its own pace, with a bounded wobble
  vec2 o = P - uNat.yz;
  float wob = uNat.w * (gn(vec3(p * 1.3 + uSeed, t * .035)) + .5 * gn(vec3(p * 2.9 + uSeed.yx, t * .05 + 4.)));
  float unit = uPx * 420. * uPatS;
  vec2 pq = (uNat.yz + rot(-(uNatA.x + wob * .6)) * o) / unit;
  vec2 pr = (uNat.yz + rot(-(uNatA.y + wob)) * o) / unit;
  vec2 pf = (uNat.yz + rot(-(uNatA.z + wob * .8)) * o) / unit;
  vec2 pl = (uNat.yz + rot(-uNatA.w) * o) / unit;
  vec2 q;
  vec2 r;
  float gPal;
  float accM;
  vec3 c = inkAt(pq + uSeed + stirD, pr + uSeed + stirD, pf + uSeed + stirD, pl + 2.2 * stirD, tooth, z, drift, stirRing, q, r, gPal, accM);
  // vellum: where the pigment is thin the paper shows
  float cloud = .5 + fbm2(dp / (260. * uPatS) + vec2(t * .008, 0.) + uSeed.yx, 5.);
  vec3 paper = uDark < .5 ? uPaperL : vec3(uBaseL.x + uDarkL - .30, uBaseL.yz);
  c = mix(paper, c, mix(.74, 1., smoothstep(.3, .75, cloud)));
  c.x -= uDark < .5 ? max(c.x - uLm.y, 0.) * .7 : max(c.x - (uDarkL + .08), 0.) * .65;
  // the cover's own edge colours run out organically into the pool
  vec2 uv = (P - uCover.xy) / uCover.zw;
  vec2 bc = uBleed.xy + uBleed.zw * .5;
  vec2 dd = abs(P - bc) - uBleed.zw * .5;
  float sdr = (length(max(dd, vec2(0.))) + min(max(dd.x, dd.y), 0.)) / unit;
  float bWave = (.13 * q.x + .09 * r.y + .065 * fbm2(p * 1.35 + uSeed, z * .5 + 2.3)) * uBleedSoft;
  float s2 = sdr + bWave - .5 * uPoolK.w * length(stirD);
  vec2 suv = clamp(uv + (r - .1) * .35 * smoothstep(-.06, .12, sdr) + 1.4 * uPoolK.w * stirD, 0., 1.);
  vec3 raw = smallAt(suv);
  vec3 band = bandAt(suv);
  float bSpan = mix(.25, .44, clamp(uBleedSoft * .65, 0., 1.));
  vec3 bleed = uDark > .5 ? mix(raw, band, smoothstep(-.65 * uFe, .14, s2)) : mix(raw, band, smoothstep(-.60 * uFe, .20, s2));
  vec3 bl = lin2lab(s2l(bleed));
  bl.yz *= mix(1., 1.25, smoothstep(-.12, .24, s2));
  if (uDark > .5) bl.x += (uDarkL - .30) * smoothstep(-.1, .1, s2);
  float w = 1. - smoothstep(-.75 * uFe, uDark > .5 ? bSpan * .92 : bSpan, s2);
  vec3 L = mix(c, bl, w * uSpill);
  // readable band from inside the cover's dissolve down (lightness only)
  float yEq = uLay > .5 ? uCover.y + uCover.w + sdr * unit : P.y;
  float zw = smoothstep(uZone.x - uZone.y, uZone.x, yEq + (q.y + .6 * r.x) * uZone.y * 1.05);
  // the accent ink: the cover's primary at full depth, flowing in
  float aA = accM * uAcc.x;
  L = mix(L, mix(uAccLB, uAccL, gPal), aA);
  zw *= 1. - aA;
  L.x = uDark < .5 ? mix(L.x, max(L.x, uLmin), zw) : mix(L.x, min(L.x, uLmax), zw);
  // calm band behind the current + next lines
  float calmY = P.y + (q.x + .55 * r.y) * 52. * uPx;
  float calm = smoothstep(uCalm.x - uCalm.z, uCalm.x, calmY) * (1. - smoothstep(uCalm.y, uCalm.y + uCalm.z, calmY));
  calm *= smoothstep(uCalmX.x - uCalmX.z, uCalmX.x, P.x) * (1. - smoothstep(uCalmX.y, uCalmX.y + uCalmX.z, P.x));
  calm *= 1. - aA;
  L.x = mix(L.x, uDark < .5 ? uLm.x : uDarkL, uPoolK.z * calm);
  L.yz *= 1. - .55 * uPoolK.z * calm;
  if (uDark > .5) {
    float h = atan(L.z, L.y);
    float Cc = length(L.yz);
    float dk = 1. - smoothstep(.42, .66, L.x);
    float hy = (h - 1.85) / .42;
    float ho = (h - 1.10) / .30;
    float wy = exp(-hy * hy);
    float wo = exp(-ho * ho);
    h += (.75 * wy - .38 * wo) * dk;
    Cc *= 1. + .35 * (wy + wo) * dk;
    L.yz = Cc * vec2(cos(h), sin(h));
  }
  float C = length(L.yz);
  float cap = uDark < .5 ? .17 : .19;
  if (C > cap) L.yz *= cap / C;
  // keep L, give up chroma until the colour fits sRGB
  vec3 lin = lab2lin(L);
  for (int i = 0; i < 7; i++) {
    if (min(min(lin.r, lin.g), lin.b) >= -.003 && max(max(lin.r, lin.g), lin.b) <= 1.003) break;
    L.yz *= .8;
    lin = lab2lin(L);
  }
  vec3 col = l2s(lin) + (hash12(P) - .5) / 255.;
  return half4(col, 1.);
}
"""

    /** Max lyric lines the composite draws in one frame. */
    const val MaxLines = 12

    /** Every composite uniform (the layer route's single pass declares them all). */
    private const val COMPOSITE_HEAD = """
uniform shader uCovA;
uniform shader uCovA1;
uniform shader uCovA2;
uniform shader uCovB;
uniform shader uCovB1;
uniform shader uCovB2;
uniform shader uAtlasR;
uniform shader uAtlasB;
uniform shader uGrainTile;
uniform shader uGranTile;
uniform float uPoolMix;
uniform vec2 uPoolScale;
uniform vec2 uLyrY;
uniform float uQuality;
// the focus transition (one progress value drives all of it, so it is interruptible both ways)
uniform vec3 uReveal;     // px: how far the pool has bled out of the cover's rect, its front's wobble, feather (≥ 1e5: all)
uniform vec2 uCovShape;   // px corner radius (the app cover's 16 dp at rest, square in focus), melt 0..1
uniform float uLyrAlpha;  // the ink lyrics' share of the hand-off from the app's list
uniform vec2 uLyrTop;     // px: the window top where the lyrics are gone, fade length (0: no top fade)
uniform vec3 uLyrCut;     // px: where the lyrics are gone above the transport, fade length, how much (the controls' alpha)
uniform vec4 uTextR0;     // px rects of the app's texts over the pool (title block, transport) and their guards' strengths
uniform vec4 uTextR1;
uniform vec2 uTextG;
uniform vec4 uEdgeM;      // which cover edges run into the pool: left, top, right, bottom
uniform float uSideK;     // the side edges' dissolve depth, × the bottom's
uniform vec2 uScr;
uniform float uPx;
uniform float uGrain;
uniform float uGran;
uniform float uDark;
uniform float uT;
// cover
uniform float uCovOn;
uniform vec4 uCovR;
uniform vec2 uCovSizeA;
uniform vec2 uCovSizeB;
uniform float uFB;
uniform float uFBLyr;
uniform vec4 uEdgeV;
uniform vec2 uEdgeT;
uniform vec4 uTr;
uniform vec3 uWater;
uniform vec3 uScrim;
uniform float uBleedSoft;
uniform float uUnderB;
// lyrics
uniform float uLineCount;
uniform float uLyrW;
uniform vec3 uColA;
uniform vec3 uColR;
uniform vec3 uColInv;
uniform float uAdapt;
uniform float uPale;
uniform float uZoneT;
uniform vec4 uLBox[12];
uniform vec4 uLQuad[12];
uniform vec4 uLUvR[12];
uniform vec4 uLUvB[12];
uniform vec4 uLA[12];
uniform vec4 uLB[12];
uniform vec4 uLC[12];
"""

    private const val FN_COVER_SHARP = """
vec3 coverSharp(float b, vec2 uv) {
  return b < .5 ? uCovA.eval(clamp(uv, 0., 1.) * uCovSizeA).rgb : uCovB.eval(clamp(uv, 0., 1.) * uCovSizeB).rgb;
}
// a cover blurred by a mip level 0..5.2 (pre-shrunk copies at 128 and 32 px instead of mipmaps)
"""

    private const val FN_COVER = """
vec3 coverLod(float b, vec2 uv, float lod) {
  vec2 c = clamp(uv, 0., 1.);
  vec3 s = coverSharp(b, c);
  if (lod < .01) return s;
  vec3 m1 = b < .5 ? uCovA1.eval(c * 128.).rgb : uCovB1.eval(c * 128.).rgb;
  vec3 m2 = b < .5 ? uCovA2.eval(c * 32.).rgb : uCovB2.eval(c * 32.).rgb;
  vec3 x = mix(s, m1, clamp(lod / 3., 0., 1.));
  return mix(x, m2, clamp((lod - 3.) / 2., 0., 1.));
}
// v15: the cover is a sheet just under the surface; on a change the old one sinks while the next rises
vec3 covC(vec2 uv) {
  float m = uTr.x;
  if (m <= 0.) return coverSharp(0., uv);
  vec2 wv = vec2(vn(uv * 4.5 + vec2(uTr.z * .45, uTr.w)), vn(uv * 4.5 + vec2(7.3 + uTr.w, uTr.z * .38))) - .5;
  wv += .45 * (vec2(vn(uv * 11. + uTr.z * .8 + uTr.w), vn(uv * 11. + 4. - uTr.z * .7)) - .5);
  float dA = smoothstep(0., .62, m);
  float dB = 1. - smoothstep(.3, 1., m);
  vec2 ua = (uv - .5) * (1. + .12 * dA) + .5 + wv * .06 * dA;
  vec2 ub = (uv - .5) * (1. + .12 * dB) + .5 + wv * .06 * dB;
  vec3 A = coverLod(0., ua, 5.2 * dA);
  vec3 B = coverLod(1., ub, 5.2 * dB);
  float n = vn(uv * 2.6 + uTr.w * 1.7) * .6 + vn(uv * 6.5 + 3. + uTr.w + wv) * .4;
  float k = smoothstep(-.2, .2, m * 1.52 - .16 - n);
  vec3 c = mix(A, B, k);
  float deep = mix(dA, dB, k);
  return mix(c, uWater, .42 * deep * (1. - abs(2. * k - 1.) * .35));
}
// the cover pass (满版: no top edge; only the bottom runs into the pool). Returns premultiplied.
vec4 coverPass(vec2 P, float gr) {
  vec2 uv = (P - uCovR.xy) / uCovR.zw;
  vec2 L = (P - uCovR.xy) / uPx;
  float H = uCovR.w / uPx;
  float W = uCovR.z / uPx;
  // the app cover's rounded corners at rest, square in focus
  vec2 cq = abs(P - uCovR.xy - uCovR.zw * .5) - uCovR.zw * .5 + uCovShape.x;
  float ra = 1. - smoothstep(-.75, .75, length(max(cq, vec2(0.))) + min(max(cq.x, cq.y), 0.) - uCovShape.x);
  if (ra < .002) return vec4(0.);
  float melt = uCovShape.y;
  float sh0 = 1. - smoothstep(0., uScrim.z, L.y);
  sh0 = sh0 * sh0 * (3. - 2. * sh0) * uScrim.x * melt;
  // distance into the cover from the edges that dissolve, in units of the dissolve's depth
  float eB0 = 1e3;
  float sideD = uFB * H * uSideK;
  if (uEdgeM.w > .5) eB0 = min(eB0, (H - L.y) / (uFB * H));
  if (uEdgeM.z > .5) eB0 = min(eB0, (W - L.x) / sideD);
  if (uEdgeM.x > .5) eB0 = min(eB0, L.x / sideD);
  // well inside (even with the edge breathing ~20 dp) the cover is just the cover: no noise
  if (eB0 > 1.45 || melt < .002) {
    vec3 c0 = covC(vec2(uv.x, clamp(uv.y, 0., 1.)));
    c0 = uScrim.y > 0. ? mix(c0, c0 * .32, sh0) : mix(c0, mix(c0, vec3(1.), .85), sh0);
    return vec4((c0 + gr * uGrain) * ra, ra);
  }
  float et = uEdgeT.x * uEdgeT.y;
  vec2 Ls = L + uEdgeV.xy;
  vec2 wq = vec2(vn(Ls / 95. + vec2(et * .09, 0.)), vn(Ls / 95. + vec2(5.2, et * .075))) - .5;
  vec2 Le = Ls + wq * vec2(46., 30.) * uEdgeV.w - vec2(et * 4.5, 0.);
  L.y += wq.y * 18. * uEdgeV.w * smoothstep(H * (1. - uFB * 1.2), H, L.y);
  float nz = vn(Le / 64.) * .8 + vn(Le / 24. + 17.) * .2;
  float broad = (vn(vec2(Le.x / 145., 2.7 + et * .02)) - .5) * uEdgeV.z;
  float eBb = uEdgeM.w > .5 ? (H - L.y) / (uFB * H) : 1e3;
  // the side edges wander along their length (bays and spits down the side, not a straight gradient:
  // a centred cover read as a dark pillar hanging from the top)
  float xs = L.x + (wq.x * 34. + (vn(vec2(Le.y / 70., 9.3 + et * .03)) - .5) * 40.) * uEdgeV.w;
  float eBs = 1e3;
  if (uEdgeM.z > .5) eBs = min(eBs, (W - xs) / sideD);
  if (uEdgeM.x > .5) eBs = min(eBs, xs / sideD);
  float eB = min(eBb, eBs);
  float broadS = (vn(vec2(Le.y / 120., 6.1 + et * .02)) - .5) * uEdgeV.z;
  float br = mix(broad, broadS, smoothstep(-.08, .08, eBb - eBs));
  float envB = smoothstep(0., .45, eB) * (1. - smoothstep(.75, 1.15, eB));
  float vB = eB * 1.06 - .05 + ((nz - .5) * .42 + br * .32 * uBleedSoft) * envB;
  float a = mix(1., smoothstep(0., 1., vB) * smoothstep(0., .10, eB), melt) * ra;
  if (a < .002) return vec4(0.);
  float fb = (1. - clamp(eB, 0., 1.)) * melt;
  vec2 suv = vec2(uv.x, clamp(uv.y, 0., 1.)) - vec2(0., .05 * fb * fb * (.6 + .8 * nz)) * uEdgeM.w + wq * vec2(.09, .06) * fb * fb * uEdgeV.w * step(.001, uEdgeT.y);
  vec3 c = covC(suv);
  float sh = 1. - smoothstep(0., uScrim.z, L.y);
  sh = sh * sh * (3. - 2. * sh) * uScrim.x;
  c = uScrim.y > 0. ? mix(c, c * .32, sh * melt) : mix(c, mix(c, vec3(1.), .85), sh * melt);
  return vec4((c + gr * uGrain) * a, a);
}
"""

    private const val FN_GLYPH = """
float lodMix(vec3 s, float lod) {
  float w1 = clamp(lod / 2.7, 0., 1.);
  float w2 = clamp((lod - 2.7) / 1.6, 0., 1.);
  return mix(mix(s.r, s.g, w1), s.b, w2);
}
float glyphAt(vec2 lp, float extra, vec4 uvR, vec4 uvB, float cur) {
  lp = clamp(lp, 0., 1.);
  float r = 0.;
  float b = 0.;
  if (cur < .999 || uvB.z <= 0.) r = lodMix(uAtlasR.eval(uvR.xy + lp * uvR.zw).rgb, extra);
  if (cur > .001 && uvB.z > 0.) b = lodMix(uAtlasB.eval(uvB.xy + lp * uvB.zw).rgb, extra);
  return uvB.z > 0. ? mix(r, b, cur) : r;
}
vec3 adaptCol(vec3 base, vec3 under) {
  float lu = dot(under, vec3(.299, .587, .114));
  float f = uDark < .5 ? 1. - smoothstep(.36, .56, lu) : smoothstep(.46, .66, lu);
  return mix(base, uColInv, f * uAdapt);
}

// one lyric line: returns premultiplied colour to lay over what is there (prototype fsLyr)
"""

    private const val FN_LINE = """
vec4 linePass(vec2 P, vec4 box, vec4 quad, vec4 uvR, vec4 uvB, vec4 A4, vec4 B4, vec4 C4) {
  float cur = A4.x;
  float tone = A4.y;
  float uEn = A4.z;
  float uSoak = A4.w;
  float uStart = B4.x;
  float exitOn = B4.y;
  float seedL = B4.w;
  vec2 adv = C4.xy;
  float sc = C4.z;
  vec2 lp = (P - box.xy) / box.zw;
  float dpl = uPx * sc;
  vec2 L = (P - box.xy) / dpl;
  vec2 toLp = vec2(dpl) / box.zw;
  float a = glyphAt(lp, 0., uvR, uvB, cur);
  float ex = 0.;
  float en = 0.;
  vec2 Lc = (P - uCovR.xy) / uPx;
  float Hd = uCovR.w / uPx;
  if (exitOn > .5) {
    // the cover's dissolve contour at this x: the parts nearest it go first
    vec2 Le = vec2(Lc.x, Hd * (1. - .5 * uFBLyr));
    float nzE = vn(Le / 64.) * .8 + vn(Le / 24. + 17.) * .2;
    float edgeY = uCovR.y + (Hd - uFBLyr * Hd * (.5 - .4 * (nzE - .5))) * uPx;
    float w = (vn(P / uPx / 34. + vec2(0., uT * .1)) - .5) * uZoneT * .5;
    float band = 1. - smoothstep(0., uZoneT, P.y - edgeY + w);
    float lead = clamp(band * .6 + (.5 + w / max(uZoneT, 1.)) * .4, 0., 1.);
    float ex0 = uStart * (.30 + .14 * lead);
    float exP = clamp(pow(max(uSoak, 0.), .88) + lead * .16 * uSoak * (1. - uSoak), 0., 1.);
    ex = mix(ex0, 1., exP) * step(.001, uStart + uSoak);
  }
  if (uEn > .001) {
    // ink gathering into text: the lower edge and a slow wandering front stay loose longest
    float w = vn(L * .035 + vec2(3., -uT * .08) + seedL) - .5;
    en = clamp(uEn * (1.12 + .55 * (lp.y - .5) + .7 * w), 0., 1.);
  }
  float wet = max(ex, en);
  if (wet <= .002 && a < .002) return vec4(0.);
  // the field and the paper only where something is drawn
  vec3 fld = fieldAt(P);
  float gr = uGrainTile.eval(P).r * 2. - 1.;
  vec3 dstw = fld + gr * uGrain;
  if (wet > .002) {
    float eB = (Hd - Lc.y) / (uFBLyr * Hd);
    float nzc = vn(Lc / 64.) * .8 + vn(Lc / 24. + 17.) * .2;
    float cv = eB + (nzc - .5) * .4 * min(1., eB * 1.4 + .3);
    float covA = (uCovOn > .5 && Lc.y >= 0. && Lc.y <= Hd && Lc.x >= 0. && Lc.x <= uCovR.z / uPx) ? smoothstep(0., 1., clamp(cv, 0., 1.)) : 0.;
    vec3 under = mix(fld, coverSharp(uUnderB, Lc / vec2(uCovR.z / uPx, Hd)), covA);
    float lu = dot(under, vec3(.299, .587, .114));
    vec3 pgSat = uDark < .5 ? clamp(vec3(.32) + (under - lu) * 3.4, 0., 1.) : clamp(vec3(.80) + (under - lu) * 2.6, 0., 1.);
    // over a near-black cover the pale pigment stays near its colour (no grey smoke band leaving the top)
    float dimU = 1. - smoothstep(.06, .32, lu);
    vec3 pgPale = uDark < .5 ? clamp(vec3(mix(max(lu - .17, .56), lu + .1, dimU)) + (under - lu) * 2.1, 0., 1.) : clamp(vec3(lu + mix(.3, .05, dimU)) + (under - lu) * 1.9, 0., 1.);
    vec3 pg = mix(pgSat, pgPale, uPale);
    if (en > ex) pg = mix(pg, fld * (uDark < .5 ? .9 : 1.15), .4 * en);
    // phase 1: it sinks — the stroke softens, loses contrast, takes the colour underneath
    float isExit = step(en, ex);
    float es = smoothstep(0., .65, wet);
    float eb = max(smoothstep(.30, .92, ex), smoothstep(.3, 1., en) * .85);
    vec2 big = vec2(vn(L * .02 + vec2(0., uT * .3) + seedL), vn(L * .02 + vec2(5.2, -uT * .25) + seedL)) - .5;
    vec2 jt = vec2(vn(L * .16), vn(L * .16 + 9.)) - .5;
    vec2 d = (big * eb * eb * 26. + jt * (.3 + eb * mix(1.8, .7, uPale)) - adv * (.5 + 1. * vn(L * .022 + seedL + 2.))) * toLp;
    float core = glyphAt(lp + d * .5, es * 3.2 + eb * .8, uvR, uvB, cur);
    float g = vn(L * .7);
    float a1 = core * (1. - es * .72) * (1. - eb * .75) * (1. - es * .25 + g * .25 * es);
    a1 *= mix(1., 1. - smoothstep(.52, .86, ex), isExit);
    vec3 c1 = mix(mix(adaptCol(mix(uColR, uColA, cur), fld), fld, tone), pg * (uDark < .5 ? .85 : 1.), smoothstep(.05, .6, wet));
    // phase 2: it soaks apart into wet-edged blots with a tide-line, which break up and dry
    float a2 = 0.;
    vec3 c2 = pg;
    if (eb > .002) {
      float nn = vn(L * .06 + vec2(0., uT * .3)) * mix(.65, .85, uPale) + vn(L * .13) * mix(.35, .15, uPale);
      float n2 = vn(L * .03 + vec2(7., uT * .2));
      vec3 sS = uAtlasR.eval(uvR.xy + clamp(lp + d, 0., 1.) * uvR.zw).rgb;
      // low tier: the large blur from the same read (one atlas read instead of two)
      float bigB = uQuality > .5 ? uAtlasR.eval(uvR.xy + clamp(lp + d * 1.4, 0., 1.) * uvR.zw).b : sS.b;
      float sb = sS.g * mix(1.1, .55, uPale) + bigB * mix(.95, 1.3, uPale) + (nn - .5) * .6 * eb;
      float th = mix(.5, .2, eb);
      float ew = mix(.06, .11, uPale);
      float st = smoothstep(th, th + ew, sb);
      float rim = st * (1. - smoothstep(th + .02, th + .12 + .06 * uPale, sb)) * smoothstep(.38, .6, n2);
      float nBreak = (vn(L * .04 + 3.) * .65 + vn(L * .09) * .35) * .85 + .15;
      float dry = smoothstep(.42, .96, ex);
      float kp = isExit > .5 ? smoothstep(dry * 1.18 - .24, dry * 1.18 + .04, nBreak) : smoothstep(eb * 1.1 - .3, eb * 1.1 - .08, nBreak);
      float gr = mix(.75 + .5 * vn(L * .6), .86 + .28 * vn(L * .45), uPale);
      st *= kp;
      // the tide-line dries sooner over a dark cover, so the soak melts into the dark ink
      rim *= kp * mix(1., 1. - smoothstep(mix(.54, .30, dimU), mix(.88, .62, dimU), ex), isExit);
      a2 = (st * (.16 + .24 * smoothstep(.3, .7, n2)) * gr * mix(1., 1.15, uPale) + rim * mix(.42, .3, uPale)) * smoothstep(0., .3, eb);
      c2 = pg * (uDark < .5 ? 1. - rim * mix(.3, .16, uPale) : 1.);
    }
    float exitGone = pow(1. - smoothstep(.50, .98, ex), 1.6);
    float enGone = 1. - smoothstep(.8, 1., en);
    float gone = mix(enGone, exitGone, isExit);
    float wn = smoothstep(0., 12. * uPx, min(min(P.x - quad.x, quad.x + quad.z - P.x), min(P.y - quad.y, quad.y + quad.w - P.y)));
    a1 *= gone * wn;
    a2 *= gone * wn;
    float aa = a1 + a2 * (1. - a1);
    if (aa < .002) return vec4(0.);
    vec3 resw = mix(mix(dstw, c2, a2), c1, a1);
    return covA > .001 ? vec4(c1 * a1 + c2 * a2 * (1. - a1), aa) : vec4(resw - dstw * (1. - aa), aa);
  }
  if (a < .002) return vec4(0.);
  vec3 col = mix(adaptCol(mix(uColR, uColA, cur), dstw), dstw, tone);
  return vec4(col * a, a);
}

"""

    /**
     * Android (Rebecca's review, YOI-31): the app's own texts over the pool (title / artist, the time
     * stamps) keep their contrast — under their rects the pool is pulled away from the text's lightness
     * where it comes too close (dark theme: bright ink darkened; light theme: deep ink lifted).
     */
    private const val FN_GUARD = """
float rectMask(vec2 P, vec4 r, float f) {
  if (r.z <= 0.) return 0.;
  vec2 d = max(r.xy - P, P - (r.xy + r.zw));
  return 1. - smoothstep(0., f, max(d.x, d.y));
}
vec3 textGuard(vec2 P, vec3 col) {
  float m = max(rectMask(P, uTextR0, 20. * uPx) * uTextG.x, rectMask(P, uTextR1, 20. * uPx) * uTextG.y);
  if (m <= .001) return col;
  float lu = dot(col, vec3(.299, .587, .114));
  if (uDark > .5) return mix(col, col * (.34 / max(lu, .34)), m * smoothstep(.34, .56, lu));
  float t = clamp((.68 - lu) / max(1. - lu, .01), 0., 1.);
  return mix(col, mix(col, vec3(1.), t), m * smoothstep(.62, .42, lu));
}
"""

    private const val FN_REVEAL = """
float revealAt(vec2 P) {
  // entering / leaving focus: the pool bleeds out of (or drains back into) the cover's rect with an inky front
  if (uReveal.x >= 1e5) return 1.;
  vec2 dq = abs(P - uCovR.xy - uCovR.zw * .5) - uCovR.zw * .5;
  float sd = length(max(dq, vec2(0.))) + min(max(dq.x, dq.y), 0.);
  vec2 dp = P / uPx;
  float n = (vn(dp / 46. + vec2(uT * .05, 0.)) - .5) * 1.6 + (vn(dp / 15. + 3.) - .5) * .5;
  float front = uReveal.x + n * uReveal.y;
  return 1. - smoothstep(front - uReveal.z, front, sd);
}
"""

    private const val FIELD_TEXTURE = """
uniform shader uPoolA;
uniform shader uPoolB;
uniform float uPoolMix;
uniform vec2 uPoolScale;
vec3 fieldAt(vec2 fc) { return mix(uPoolA.eval(fc * uPoolScale).rgb, uPoolB.eval(fc * uPoolScale).rgb, uPoolMix); }
"""

    /**
     * Pass 2a, texture route — the base, full screen: the pool (two textures rendered off the UI
     * thread, cross-faded so a ~20 Hz pool reads as continuous motion), the paper's grain and
     * granulation from two small tiles, and the transition's reveal. A few texture reads per pixel.
     */
    val BASE: String = COMMON + FIELD_TEXTURE + """
uniform shader uGrainTile;
uniform shader uGranTile;
uniform float uPx;
uniform float uGrain;
uniform float uGran;
uniform float uT;
uniform vec3 uReveal;
uniform vec4 uCovR;
uniform float uDark;
uniform vec4 uTextR0;
uniform vec4 uTextR1;
uniform vec2 uTextG;
""" + FN_REVEAL + FN_GUARD + """
half4 main(float2 fc) {
  vec3 fld = fieldAt(fc);
  float gr = uGrainTile.eval(fc).r * 2. - 1.;
  vec3 col = fld + gr * uGrain;
  if (uGran > 0.) {
    // pigment settles in the paper's valleys, more where there is more colour
    float T = uGranTile.eval(fc / uPx * (256. / 72.)).r - .5;
    float sat = max(max(fld.r, fld.g), fld.b) - min(min(fld.r, fld.g), fld.b);
    col = fld * (1. - uGran * T * (.3 + 1.6 * sat)) + gr * uGrain;
  }
  col = textGuard(fc, col);
  float rev = revealAt(fc);
  return half4(col * rev, rev);
}
"""

    /** Pass 2b — the cover, drawn over the cover's rect only: its edge melting into the pool, the sink / rise. */
    val COVER: String = COMMON + """
uniform shader uCovA;
uniform shader uCovA1;
uniform shader uCovA2;
uniform shader uCovB;
uniform shader uCovB1;
uniform shader uCovB2;
uniform shader uGrainTile;
uniform float uPx;
uniform float uGrain;
uniform vec4 uCovR;
uniform vec2 uCovSizeA;
uniform vec2 uCovSizeB;
uniform float uFB;
uniform vec4 uEdgeV;
uniform vec2 uEdgeT;
uniform vec4 uTr;
uniform vec3 uWater;
uniform vec3 uScrim;
uniform float uBleedSoft;
uniform vec4 uEdgeM;
uniform float uSideK;
uniform vec2 uCovShape;
""" + FN_COVER_SHARP + FN_COVER + """
half4 main(float2 fc) {
  float gr = uGrainTile.eval(fc).r * 2. - 1.;
  return half4(coverPass(fc, gr));
}
"""

    /** Pass 2c — one lyric line, drawn over its own quad only (the prototype's fsLyr): no per-pixel line loop. */
    val LINE: String = COMMON + FIELD_TEXTURE + """
uniform shader uCovA;
uniform shader uCovB;
uniform shader uAtlasR;
uniform shader uAtlasB;
uniform shader uGrainTile;
uniform float uPx;
uniform float uGrain;
uniform float uDark;
uniform float uT;
uniform float uCovOn;
uniform vec4 uCovR;
uniform vec2 uCovSizeA;
uniform vec2 uCovSizeB;
uniform float uFBLyr;
uniform float uUnderB;
uniform vec3 uColA;
uniform vec3 uColR;
uniform vec3 uColInv;
uniform float uAdapt;
uniform float uPale;
uniform float uZoneT;
uniform float uQuality;
uniform float uLyrAlpha;
uniform vec2 uLyrTop;     // px: the window top where the lyrics are gone, fade length (0: no top fade)
uniform vec3 uLyrCut;     // px: where the lyrics are gone above the transport, fade length, how much (the controls' alpha)
uniform vec3 uReveal;
uniform vec4 uBox;
uniform vec4 uQuad;
uniform vec4 uUvR;
uniform vec4 uUvB;
uniform vec4 uLA4;
uniform vec4 uLB4;
uniform vec4 uLC4;
""" + FN_COVER_SHARP + FN_GLYPH + FN_LINE + FN_REVEAL + """
half4 main(float2 fc) {
  vec4 o = linePass(fc, uBox, uQuad, uUvR, uUvB, uLA4, uLB4, uLC4);
  if (o.a <= 0.) return half4(0.);
  float cut = 1. - uLyrCut.z * smoothstep(uLyrCut.x - uLyrCut.y, uLyrCut.x, fc.y);
  if (uLyrTop.y > 0.) cut *= smoothstep(uLyrTop.x, uLyrTop.x + uLyrTop.y, fc.y);
  return half4(o * (uLyrAlpha * revealAt(fc) * cut));
}
"""

    /** Uniforms each LINE draw sets from that line's slice of the composite's line arrays. */
    val LinePerLine = mapOf(
        "uBox" to "uLBox",
        "uQuad" to "uLQuad",
        "uUvR" to "uLUvR",
        "uUvB" to "uLUvB",
        "uLA4" to "uLA",
        "uLB4" to "uLB",
        "uLC4" to "uLC",
    )

    /** Pass 2, layer route (fallback): one RenderEffect over the upscaled pool layer ([uField]), every part in one pass. */
    val COMPOSITE_LAYER: String = COMMON + """
uniform shader uField;
""" + COMPOSITE_HEAD + """
vec3 fieldAt(vec2 fc) { return uField.eval(fc).rgb + 0. * uPoolMix + 0. * uPoolScale.x; }
""" + FN_COVER_SHARP + FN_COVER + FN_GLYPH + FN_LINE + FN_REVEAL + FN_GUARD + """
half4 main(float2 fc) {
  vec2 P = fc;
  vec3 fld = fieldAt(fc);
  float gr = uGrainTile.eval(fc).r * 2. - 1.;
  vec3 col = fld + gr * uGrain;
  if (uGran > 0.) {
    float T = uGranTile.eval(fc / uPx * (256. / 72.)).r - .5;
    float sat = max(max(fld.r, fld.g), fld.b) - min(min(fld.r, fld.g), fld.b);
    col = fld * (1. - uGran * T * (.3 + 1.6 * sat)) + gr * uGrain;
  }
  col = textGuard(P, col);
  float rev = revealAt(P);
  col *= rev;
  float alpha = rev;
  if (uCovOn > .5 && P.x >= uCovR.x && P.x <= uCovR.x + uCovR.z && P.y >= uCovR.y && P.y <= uCovR.y + uCovR.w) {
    vec4 cv = coverPass(P, gr);
    col = cv.rgb + col * (1. - cv.a);
    alpha = cv.a + alpha * (1. - cv.a);
  }
  float cut = 1. - uLyrCut.z * smoothstep(uLyrCut.x - uLyrCut.y, uLyrCut.x, P.y);
  if (uLyrTop.y > 0.) cut *= smoothstep(uLyrTop.x, uLyrTop.x + uLyrTop.y, P.y);
  if (uLyrAlpha > .002 && P.y >= uLyrY.x && P.y <= uLyrY.y) {
    for (int i = 0; i < 12; i++) {
      if (float(i) >= uLineCount) break;
      vec4 q = uLQuad[i];
      if (P.x < q.x || P.y < q.y || P.x > q.x + q.z || P.y > q.y + q.w) continue;
      vec4 o = linePass(P, uLBox[i], q, uLUvR[i], uLUvB[i], uLA[i], uLB[i], uLC[i]) * (uLyrAlpha * rev * cut);
      col = o.rgb + col * (1. - o.a);
      alpha = o.a + alpha * (1. - o.a);
    }
  }
  return half4(col, alpha);
}
"""
}
