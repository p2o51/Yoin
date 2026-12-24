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
// The noise's value at a lattice point. A point is a corner of four cells, and the GPU rounds the hash a little
// differently from each: where it lands on fract's wrap, one cell read 1 and its neighbour 0, and that cell stood
// on the picture as a square. The value runs back down before the wrap instead of falling off it.
float lat(vec2 i) {
  float h = hash12(i);
  return min(h / .9, (1. - h) * 10.);
}
float vn(vec2 p) {
  vec2 i = floor(p);
  vec2 f = fract(p);
  vec2 u = f * f * (3. - 2. * f);
  return mix(mix(lat(i), lat(i + vec2(1., 0.)), u.x), mix(lat(i + vec2(0., 1.)), lat(i + vec2(1., 1.)), u.x), u.y);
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
uniform float uSolid;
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
uniform vec2 uSeed;
uniform vec4 uStir0;
uniform vec4 uStir1;
uniform vec4 uStir2;
uniform vec4 uStirK0;
uniform vec4 uStirK1;
uniform vec4 uStirK2;
uniform vec4 uPoolK;
uniform float uBleedSoft;
uniform float uSpill;
uniform vec4 uNat;
uniform vec4 uNatA;
uniform float uRough;
uniform float uStillK;
uniform float uPatS;
uniform vec3 uAcc;
uniform vec3 uAccL;
uniform vec4 uBleed;
uniform float uBleedEnd;  // px: where the spill ends at the right (two columns: at their lyrics)
uniform vec3 uBleedK;     // the cover-colour spill: its front's wobble ×, reach ×, how far the flow swirls its colours ×
uniform shader uSmall;
uniform shader uBand;
uniform shader uSmallB;
// ---- interactions (focus-interact): each is a velocity field that lasts a moment; the pool as it was drawn
// last frame is carried along it (advected), then let go back into the pool's own flow (relaxed)
uniform shader uPrev;     // the pool as drawn last frame
uniform vec4 uAdv;        // on, dt (s), the pool's own turn rate (rad/s: the history turns with it), a fresh random
uniform vec4 uImpA[6];    // per impulse, dp: origin x, y, size a, size b
uniform vec4 uImpB[6];    // type (1 seek, 2 ripple, 3 push), then this instant's speeds (dp/s or rad/s)
uniform vec4 uImpC[6];    // carry x, y (dp/s), relax rate (1/s), seed

vec3 hash33(vec3 p) {
  p = fract(p * vec3(.1031, .1030, .0973));
  p += dot(p, p.yxz + 33.33);
  p = fract((p.xxy + p.yxx) * p.zyx);
  return -1. + 2. * min(p / .9, (1. - p) * 10.);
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
// the impulses at this point: their velocity (dp/s) and how much of last frame's ink this pixel keeps
void impulses(vec2 dp, float t, float dt, out vec2 v, out float keep) {
  v = vec2(0.);
  keep = 0.;
  for (int i = 0; i < 6; i++) {
    float ty = uImpB[i].x;
    if (ty < .5) continue;
    vec2 d = dp - uImpA[i].xy;
    float E = 0.;
    float sd = uImpC[i].w;
    if (ty < 1.5) {
      // seek: the ink between the tapped line's old place and the current slot goes with the lyrics — most in a
      // wandering band down the middle, so its sides shear into an eddy, which turns, with a little churn on it
      float sx = uImpA[i].z;
      float sy = uImpA[i].w;
      float wob = gn(vec3(dp / 95. + sd, t * .15)) * sx * .55;
      float gxa = (d.x + wob) / sx;
      float gx = exp(-gxa * gxa);
      float gya = abs(d.y) / sy;
      float gy = exp(-gya * gya * gya);
      v.y += uImpB[i].y * gx * gy;
      float se = .8 * min(sx, sy + 40.) + 14.;
      v += uImpB[i].z * vec2(-d.y, d.x) * exp(-dot(d, d) / (se * se));
      vec2 cu = vec2(gn(vec3(dp / 58. + sd, t * .5)), gn(vec3(dp / 58. + sd + 7.3, t * .5 + 3.)));
      float cya = abs(d.y) / (sy + 30.);
      v += cu * uImpB[i].w * gx * exp(-cya * cya);
      float ex = d.x / (sx * 2.);
      float ey = abs(d.y) / (sy * 1.35 + 80.);
      E = exp(-ex * ex) * exp(-ey * ey);
    } else if (ty < 2.5) {
      // ripple: a ring from the key; inside it the ink is moved back and forth, the crest gives it a small net push
      // and the front can carry it
      float r = length(d);
      float R = uImpA[i].z;
      float lam = uImpA[i].w;
      float sr = r - R;
      vec2 nr = d / max(r, 1.);
      float ea = sr < 0. ? sr / (lam * 1.9) : sr / (lam * .55);
      float env = exp(-ea * ea);
      float near = smoothstep(0., lam * .7, r);
      float fa = sr / lam;
      float front = exp(-fa * fa);
      v += nr * (uImpB[i].y * sin(6.2832 * sr / lam) * env + uImpB[i].z * front) * near;
      float ca = sr / (lam * 1.3);
      v += uImpC[i].xy * exp(-ca * ca) * near;
      float tail = lam * 2.5 + uImpB[i].w * .6;
      float ta = max(-sr, 0.) / tail;
      E = (1. - smoothstep(lam, 3. * lam, sr)) * exp(-ta * ta);
    } else {
      // push: ink parted away from a point (negative: gathered toward it)
      float r = length(d);
      float sg = uImpA[i].z;
      vec2 nr = d / max(r, 1.);
      float q = r / sg;
      v += nr * uImpB[i].y * 2.33 * q * exp(-q * q);
      float ea = r / (sg * 2.3);
      E = exp(-ea * ea);
    }
    // stirred ink goes back into the pool unevenly: some patches let go sooner than others
    float patchy = .45 + 1.1 * vn(dp / 70. + sd * 1.7);
    float k = smoothstep(.02, .3, E) * exp(-dt * (uImpC[i].z * patchy + (1. - E) * 7.));
    keep = max(keep, k);
  }
}
mat2 rot(float a) { float c = cos(a); float s = sin(a); return mat2(c, s, -s, c); }
vec3 smallAt(vec2 uv) { return uSmall.eval(clamp(uv, 0., 1.) * 32.).rgb; }
vec3 bandAt(vec2 uv) { return uBand.eval(clamp(uv, 0., 1.) * 32.).rgb; }

// The pool's pigment at a (flowed) point: two-level warp for the hue bands, a slow field for lightness.
vec3 inkAt(vec2 spq, vec2 spr, vec2 sp, vec2 pl, float tooth, float z, vec2 drift, float ring,
           out vec2 qo, out vec2 ro, out float palG, out float accG) {
  vec2 q = vec2(fbm2(spq * .75 + drift, z), fbm2(spq * .75 + vec2(5.2, 1.3) - drift, z + 3.1));
  vec2 r = vec2(fbm2(spr * .9 + 1.9 * q + vec2(1.7, 9.2), z * 1.2 + 1.), fbm2(spr * .9 + 1.9 * q + vec2(8.3, 2.8), z * 1.2 + 7.));
  float f = .5 + .77 * fbm2(sp * 1.22 + 1.55 * r, z * .8 + 11.);
  qo = q;
  ro = r;
  // YOI-47 (51's square-cornered boundary): the hue areas' fronts are iso-lines of a field whose structure is
  // wider than a phone (~700 dp), so across the screen they ran as straight lines, ±.09 narrow — flat ink
  // regions with ruler edges, meeting other fronts at corners. A smaller-scale wander bends them, and they
  // feather a little wider: ink that has run, not a cut.
  float fq = smoothstep(.24, .76, f + .25 * q.y + .16 * fbm2(sp * 5.5 + 1.3 * r, z * .9 + 21.)) + uRough * .16 * tooth;
  float ew = .19;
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
    // YOI-47 (51's square-cornered boundary): the old cover's colours were read through a triangle fold and
    // the front was a clamped, near-linear field with a narrow edge — on a phone (the pool's structures are
    // wider than the screen) straight seams, flat plateaus meeting at hard corners. A smooth mirrored repeat
    // (no crease), a soft saturation (no kink), and a front that wanders at a smaller scale and feathers wider.
    vec2 su = .5 - .5 * cos(3.14159 * (sp * .31 + r * .6 + uPalMix.z));
    vec3 oc = lin2lab(s2l(uSmallB.eval(su * 32.).rgb));
    cB.yz = mix(cB.yz, oc.yz, uPalMix.y * .12);
    float front = .5 + 1.25 * (q.x * .6 - r.x * .5 + q.y * .35) + .3 * (fbm2(sp * 2.1 + 1.3 * q, z * .9 + 17.) - .1);
    palG = smoothstep(-.24, .14, uPalMix.x - smoothstep(-.35, 1.35, front));
    c = mix(cB, c, palG);
  }
  float lf = fbm2(pl * .34 + drift * .5 + uSeed.yx * .5, z * .6 + 4.);
  if (ring > .001) lf += 1.2 * ring * gn(vec3(pl * 2.6 + uSeed, z * 2. + 9.));
  // The album supplies the lightness. Shadows move within that paper,
  // with less modulation on a uniform print or at either end of the gamut.
  c.x += lf * mix(.19, .085, uSolid) * smoothstep(.0, .23, min(c.x, 1. - c.x));
  accG = smoothstep(uAcc.y - uAcc.z, uAcc.y + uAcc.z, .5 + 1.1 * (r.x * .7 + q.y * .5 - r.y * .3) + .03 * tooth * uRough);
  c.yz *= 1. + .09 * ring;
  return c;
}

void stirOne(vec2 P, vec4 S, vec4 K, float still, float t, inout vec2 stirD, inout float stirRing) {
  float A = K.x * (.55 + .45 * still);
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
  stirD += (rad * ring * .035 + cu * env * .17 + vec2(.05, .02) * env) * A;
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
  // Diffuse the neighbouring border into the paper. The outward projection
  // gets wider and softer with distance, without repeating the image.
  vec2 uv = (P - uCover.xy) / uCover.zw;
  vec2 dd = abs(P - uBleed.xy - uBleed.zw * .5) - uBleed.zw * .5;
  float side = (length(max(dd, vec2(0.))) + min(max(dd.x, dd.y), 0.)) / max(1., uCover.w);
  float wave = (.18 * q.x + .15 * r.y + .12 * fbm2(p * 2.2 + uSeed, z + 2.3)) * uBleedSoft;
  float front = side + wave * mix(.8, 1.3, uBleedK.x * .33) - .16 * uPoolK.w * length(stirD);
  float reach = smoothstep(-.14, .43 * uBleedK.y, front);
  vec2 driftUV = (.38 * q + .52 * r) * (.18 + smoothstep(-.12, .42, side) * uBleedK.z);
  vec2 edgeUV = uv + driftUV + stirD * .21;
  vec3 border = mix(smallAt(edgeUV), bandAt(edgeUV), smoothstep(-.14, .31, front));
  vec3 dye = mix(uAccLB, uAccL, gPal);
  float bloom = smoothstep(.08, .9, accM + .38 * r.x + .1 * stirRing);
  vec3 tint = mix(c, dye, bloom * uAcc.x * (.15 + .16 * uSolid));
  vec3 paper = l2s(lab2lin(tint));
  // The lyrics beside a cover stand on the paper: a spill far from it in lightness (a dark foot under dark type)
  // thins out before their first letters, here sooner, there later. One close to the paper runs on as it likes.
  float off = smoothstep(.12, .34, abs(dot(paper - border, vec3(.299, .587, .114))));
  float early = 80. * (.65 * vn(dp / 74. + uSeed) + .35 * vn(dp / 27. + uSeed.yx));
  reach = max(reach, off * smoothstep(-84., 0., (P.x - uBleedEnd) / uPx + early));
  vec3 col = mix(paper, border, (1. - reach) * (1. - uSolid) * uSpill);
  col += (hash12(P) - .5) / 255.;
  if (uAdv.x > .5) {
    vec2 iv;
    float keep;
    impulses(dp, t, uAdv.y, iv, keep);
    if (keep > .001) {
      // last frame's ink, carried by the impulses and by the pool's own turn (so it doesn't lag the pool)
      vec2 o2 = P - uNat.yz;
      vec2 vb = uAdv.z * vec2(-o2.y, o2.x);
      vec2 Ps = P - (iv * uPx + vb) * uAdv.y;
      vec3 prev = uPrev.eval(clamp(Ps, vec2(.5), uRes - .5)).rgb;
      // stochastic rounding: the 8-bit history can't stall short of the pool it relaxes into
      col = mix(col, prev, keep) + (hash12(P + fract(uAdv.w) * vec2(113.1, 71.7)) - .5) / 255. * keep;
    }
  }
  return half4(col, 1.);
}
"""

    /** Max lyric lines the composite draws in one frame. */
    const val MaxLines = 16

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
uniform vec4 uPoolScale;
uniform vec2 uLyrY;
uniform float uQuality;
// the focus transition (one progress value drives all of it, so it is interruptible both ways)
uniform vec4 uEntA;
uniform vec4 uEntR;
uniform vec4 uEntR2;
uniform vec4 uEntF;
uniform vec4 uDampC;
uniform vec3 uEntC;       // entering: the card's fray, the soak wave, on
uniform vec4 uImpA[6];
uniform vec4 uImpB[6];
uniform vec4 uDens;
uniform vec2 uCovShape;   // px corner radius (the app cover's 16 dp at rest, square in focus), melt 0..1
uniform float uLyrAlpha;  // the ink lyrics' share of the hand-off from the app's list
uniform float uLyrInk;    // the lines' floor under the ink front's gate (entry): they never wait for a far front
uniform vec3 uLyrCut;     // px: where the lyrics are gone (just above the title), the long fade's length, how much
uniform vec4 uEdgeM;      // which cover edges run into the pool: left, top, right, bottom
uniform vec4 uCovX;       // px: the cover pass's reach — its rect grown past the dissolving edges (the dye runs on)
uniform float uFlowK;     // how much the pool's ink tears the cover's dissolving edge (0 = the noise alone)
uniform float uSideK;     // the side edges' dissolve depth, × the bottom's
uniform vec2 uSideT;      // dp: how deep the left and right sides fade while the cover travels (0: settled)
uniform vec4 uSung;       // px: the line being sung (left, top, right, bottom), its share (sungGround)
uniform float uSungK;
uniform vec3 uGround;
uniform vec4 uText;
uniform float uTextK;
uniform float uTextW;     // how fast it thins sideways: slowly under a cover (its foot is as wide), sharply beside one
uniform vec4 uTextG;
uniform vec4 uTextB;
uniform float uTextBK;
uniform vec4 uBed;        // px: the ink's bed under the lyrics (inkBed): starts, whole, how much, its edge's wander
uniform vec2 uSubj;       // YOI-65: the right edge's place (share of the cover's width), its band's width ×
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
uniform vec4 uCovMapA;    // the cover inside its white / black bars (FocusCoverMatte): uv offset and scale, and
uniform vec4 uCovClipA;   // the uv it keeps inside; the whole cover without bars
uniform vec4 uCovMapB;
uniform vec4 uCovClipB;
uniform float uFB;
uniform float uFBLyr;
uniform vec4 uEdgeV;
uniform vec2 uEdgeT;
uniform vec4 uTr;
uniform vec3 uWater;
uniform float uSolid;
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
uniform vec4 uLBox[16];
uniform vec4 uLQuad[16];
uniform vec4 uLUvR[16];
uniform vec4 uLUvB[16];
uniform vec4 uLA[16];
uniform vec4 uLB[16];
uniform vec4 uLC[16];
"""

    /** What the lyrics sit on ([focusInkBed], [focusSungBox]). */
    private const val FN_GROUND = """
float groundLum(vec3 c) { return dot(c * c, vec3(.2126, .7152, .0722)); }
// Where the lyrics run over the cover's foot, the ink carries on up under them: past uBed.x (none) to uBed.y
// (whole) the cover gives way, but only where its colour fights the lyrics' (dark under dark type, light under
// light): the rest of the picture stays.
float inkBed(vec2 P, vec3 c) {
  if (uBed.z <= .001 || P.y < uBed.x - uBed.w) return 1.;
  float n = (vn(P / uPx / 70. + vec2(3.)) - .5) * 2.;
  float b = smoothstep(uBed.x, uBed.y, P.y + n * uBed.w * (1. - smoothstep(uBed.x, uBed.y, P.y)));
  float lu = groundLum(c);
  return 1. - uBed.z * b * mix(1. - smoothstep(.2, .34, lu), smoothstep(.07, .16, lu), uDark);
}
// The line being sung reads at 4.5:1 or better: round it the paper's own ink (uGround: the paper, thinned for
// dark type, deepened for light) comes up through whatever is there, as far as that takes and no further. A
// ground that already carries the line is untouched. Its reach is wide and uneven: ink, never a box.
vec3 sungGround(vec3 c, vec2 P) {
  if (uSungK <= .001) return c;
  vec2 q = max(max(uSung.xy - P, P - uSung.zw), vec2(0.)) / uPx;
  // (a line starts at its left: a cover beside it stays as printed, no smudge on its picture)
  if (P.x < uSung.x) q.x *= 2.2;
  if (max(q.x, q.y) > 220.) return c;
  float n = vn(P / uPx / 95. + vec2(11.)) * .7 + vn(P / uPx / 37. + vec2(4., 9.)) * .3 - .5;
  float w = uSungK * (1. - smoothstep(4., 84. + 110. * n, length(q * vec2(.62, 1.))));
  if (w <= 0.) return c;
  c = clamp(c, 0., 1.);
  float lu = groundLum(c);
  float lg = groundLum(uGround);
  float t = uDark > .5 ? (lu - .125) / max(lu - lg, .001) : (.285 - lu) / max(lg - lu, .001);
  return sqrt(mix(c * c, uGround * uGround, w * clamp(t, 0., 1.)));
}
// The same under the title and what stands with it, where dark type would sink into a dark foot or light type into a
// bright one: the paper's ink comes up through it to the luminance the type needs (uTextG.a). What was a little
// lighter ends a little lighter still, so the ink keeps its shading; a ground that carries the type is untouched.
vec3 textGround(vec3 c, vec2 P) {
  if (uTextK + uTextBK <= .001) return c;
  vec2 q = max(max(uText.xy - P, P - uText.zw), vec2(0.)) / uPx;
  q.x *= uTextW;
  // (the fact that stands beside a cover: a soft patch about its own letters, no strip down the cover's side)
  vec2 qb = max(max(uTextB.xy - P, P - uTextB.zw), vec2(0.)) / uPx;
  if (max(q.x, q.y) > 152. && max(qb.x, qb.y) > 200.) return c;
  float n = vn(P / uPx / 80. + vec2(23., 5.)) * .7 + vn(P / uPx / 31. + vec2(8., 17.)) * .3 - .5;
  float w = 1. - smoothstep(4., 104. + 92. * n, length(q));
  float wb = 1. - smoothstep(0., 150. + 100. * n, length(qb));
  w = max(w * w * uTextK, wb * wb * uTextBK);
  if (w <= 0.) return c;
  c = clamp(c, 0., 1.);
  float lu = groundLum(c);
  if (uDark > .5) {
    float low = uTextG.a * .7;
    if (lu <= low) return c;
    float d = (lu - uTextG.a * (1. - .3 * pow(low / lu, 2.33))) / max(lu - groundLum(uTextG.rgb), .001);
    return sqrt(mix(c * c, uTextG.rgb * uTextG.rgb, w * clamp(d, 0., 1.)));
  }
  float top = uTextG.a * 1.3;
  if (lu >= top) return c;
  float t = (uTextG.a * (1. + .3 * pow(lu / top, 4.33)) - lu) / max(groundLum(uTextG.rgb) - lu, .001);
  return sqrt(mix(c * c, uTextG.rgb * uTextG.rgb, w * clamp(t, 0., 1.)));
}
"""

    private const val FN_COVER_SHARP = """
vec2 coverUv(float b, vec2 uv) {
  return b < .5 ? clamp(uCovMapA.xy + uv * uCovMapA.zw, uCovClipA.xy, uCovClipA.zw) : clamp(uCovMapB.xy + uv * uCovMapB.zw, uCovClipB.xy, uCovClipB.zw);
}
vec3 coverSharp(float b, vec2 uv) {
  vec2 c = coverUv(b, uv);
  return b < .5 ? uCovA.eval(c * uCovSizeA).rgb : uCovB.eval(c * uCovSizeB).rgb;
}
// a cover blurred by a mip level 0..5.2 (pre-shrunk copies at 128 and 32 px instead of mipmaps)
"""

    private const val FN_COVER = """
vec3 coverLod(float b, vec2 uv, float lod) {
  vec3 s = coverSharp(b, uv);
  if (lod < .01) return s;
  vec2 c = coverUv(b, uv);
  vec3 m1 = b < .5 ? uCovA1.eval(c * 128.).rgb : uCovB1.eval(c * 128.).rgb;
  vec3 m2 = b < .5 ? uCovA2.eval(c * 32.).rgb : uCovB2.eval(c * 32.).rgb;
  vec3 x = mix(s, m1, clamp(lod / 3., 0., 1.));
  return mix(x, m2, clamp((lod - 3.) / 2., 0., 1.));
}
// v15: the cover is a sheet just under the surface; on a change the old one sinks while the next rises
vec3 covC(vec2 uv) {
  float m = uTr.x;
  if (m <= 0. && uEntC.y > .001) {
    // entering: a soak wave passes through the sheet — it softens (more at its edges), wavers a little, dries back
    float sk = uEntC.y;
    vec2 wv = vec2(vn(uv * 4.5 + vec2(uT * .6, 1.3)), vn(uv * 4.5 + vec2(7.3, -uT * .5))) - .5;
    wv += .4 * (vec2(vn(uv * 10. + uT * .9), vn(uv * 10. + 4. - uT * .8)) - .5);
    float edge = 1. - smoothstep(0., .22, min(min(uv.x, 1. - uv.x), min(uv.y, 1. - uv.y)));
    return coverLod(0., uv + wv * .014 * sk, sk * mix(1., 2.5, edge));
  }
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
// Round 5 (owner): the dissolving edges are ink diffusing in water — a domain-warped boundary drifting
// with the flow, tendrils, the cover's blurred colour running on past its rect (uCovX) and thinning out,
// so the pool continues the cover; no slab, no band, no line where the rect ends.
float printedInk(vec3 colour, float melt) {
  vec3 d = abs(colour - uWater);
  float ink = smoothstep(.0196, .1765, max(d.x, max(d.y, d.z)));
  // The original print is whole on entry and while it changes hands.
  return mix(1., ink, melt * uSolid * (1. - smoothstep(0., .48, uTr.x) * (1. - smoothstep(.52, 1., uTr.x))));
}
vec4 coverPass(vec2 P, float gr) {
  vec2 uv = (P - uCovR.xy) / uCovR.zw;
  vec2 L = (P - uCovR.xy) / uPx;
  float H = uCovR.w / uPx;
  float W = uCovR.z / uPx;
  float melt = uCovShape.y;
  // the card: the app cover's rounded corners at rest, square in focus; entering, its edge frays like wet
  // paper — a soft feathered edge with a little fibre, not torn (focus-entry: .08–.45 s)
  float rc = uCovShape.x / uPx;
  vec2 cq = abs(L - vec2(W, H) * .5) - vec2(W, H) * .5 + rc;
  float sdc = length(max(cq, vec2(0.))) + min(max(cq.x, cq.y), 0.) - rc;
  float fr = uEntC.x;
  float fib = fr > .001 ? ((vn(L / 8.5 + 3.) * .6 + vn(L / 3.1 + 9.) * .4 - .5) * 7. + (vn(L / 42. + 21.) - .5) * 26.) : 0.;
  // the card's edge across a dissolving side widens as it melts, so it meets the dissolve without a seam
  // YOI-65: the right edge stands at uSubj.x of the width (clear of the cover's faces), its band uSubj.y as wide
  float Wd = W * uSubj.x;
  float wD = max(max(max(uEdgeM.z * smoothstep(Wd * .5, Wd, L.x), uEdgeM.w * smoothstep(H * .5, H, L.y)), uEdgeM.x * smoothstep(W * .5, 0., L.x)), uEdgeM.y * smoothstep(H * .5, 0., L.y));
  float wide = 70. * melt * wD;
  // at rest exactly the app's card edge: about a device pixel of antialiasing, not a dp
  float aa = .6 / uPx;
  float ra = 1. - smoothstep(-(aa + 22. * fr + wide), aa + 8. * fr + wide, sdc + fib * fr);
  float outside = step(sdc, 0.) < .5 ? 1. : 0.;
  // past a side that doesn't dissolve only the card's own feather reaches
  // (each edge's share, 0..1, scales its dissolve: YOI-47's centred cover eases every edge in, no switch)
  bool sideOnly = (L.y < 0. && uEdgeM.y < .001) || (L.x < 0. && uEdgeM.x < .001) || (L.x > W && uEdgeM.z < .001) || (L.y > H && uEdgeM.w < .001);
  if (outside > .5 && (sideOnly || melt < .002)) {
    // without the dissolving side's widening: it drew the cover's top row on past its melted corner as a line
    float ro = 1. - smoothstep(-(aa + 22. * fr), aa + 8. * fr, sdc + fib * fr);
    if (ro < .002) return vec4(0.);
    vec3 ce = covC(clamp(uv, 0., 1.));
    return vec4((ce + gr * uGrain * melt) * ro * (1. - .14 * uEntC.y), ro * (1. - .14 * uEntC.y));
  }
  float sh0 = 1. - smoothstep(0., uScrim.z, L.y);
  sh0 = sh0 * sh0 * (3. - 2. * sh0) * uScrim.x * melt;
  float bD = uFB * H;
  float sD = bD * uSideK;
  float sDR = sD * uSubj.y;
  // depth into the cover from the dissolving edges, in units of each edge's dissolve
  float eB0 = 1e3;
  if (uEdgeM.w > .001) eB0 = min(eB0, (H - L.y) / (bD * uEdgeM.w));
  if (uEdgeM.z > .001) eB0 = min(eB0, (Wd - L.x) / (sDR * uEdgeM.z));
  if (uEdgeM.x > .001) eB0 = min(eB0, L.x / (sD * uEdgeM.x));
  if (uEdgeM.y > .001) eB0 = min(eB0, L.y / (sD * uEdgeM.y));
  // well inside (past the widest the warped edge reaches) the cover is just the cover: no noise
  // a big cover's edge wanders further (its warp in proportion, from 420 dp up)
  float ws = clamp(H / 420., 1., 1.5);
  if (outside < .5 && (eB0 > 1.3 + 66. * ws / min(bD, min(sD, sDR)) || melt < .002)) {
    vec3 c0 = covC(vec2(uv.x, clamp(uv.y, 0., 1.)));
    float printAlpha = printedInk(c0, melt);
    c0 = uScrim.y > 0. ? mix(c0, c0 * .32, sh0) : mix(c0, mix(c0, vec3(1.), .85), sh0);
    // melted, the card's edge (widened toward a dissolving side) no longer cuts into the far sides
    float ta = mix(ra, 1., melt) * printAlpha * (1. - .14 * uEntC.y) * inkBed(P, covC(vec2(uv.x, clamp(uv.y, 0., 1.))));
    // the paper's grain comes onto the cover with the melt: at rest it is the app's own clean print
    return vec4((textGround(sungGround(c0, P), P) + gr * uGrain * melt) * ta, ta);
  }
  // ink in water: three octaves of warp, each riding the last, drifting on the pool's clock
  float et = uEdgeT.x * uEdgeT.y;
  vec2 Ls = L + uEdgeV.xy;
  vec2 q1 = vec2(vn(Ls / 150. + vec2(et * .05, -et * .03)), vn(Ls / 150. + vec2(5.2 - et * .04, 1.3))) - .5;
  vec2 q2 = vec2(vn(Ls / 58. + q1 * 2.2 + vec2(-et * .09, et * .07)), vn(Ls / 58. + q1 * 2.2 + vec2(9.1, 3.7 + et * .08))) - .5;
  vec2 q3 = vec2(vn(Ls / 21. + q2 * 1.6 + vec2(et * .12, 0.)), vn(Ls / 21. + q2 * 1.6 + vec2(17.3, -et * .1))) - .5;
  float wa = (.6 + .4 * clamp(uEdgeV.z, 0., 1.5)) * melt * clamp(H / 420., .52, 1.);
  vec2 Lw = L + (q1 * 52. + q2 * 15. + q3 * 5.) * wa * ws;
  if (uFlowK > 0.) {
    // the pool's own ink tears the edge: it is pushed along the field's lightness slopes, so the front
    // follows the pool's structures and moves with them (round 6, two columns)
    float hx = 18. * uPx;
    float l0 = dot(fieldAt(P), vec3(.299, .587, .114));
    float lx = dot(fieldAt(P + vec2(hx, 0.)), vec3(.299, .587, .114));
    float ly = dot(fieldAt(P + vec2(0., hx)), vec3(.299, .587, .114));
    vec2 tear = vec2(lx - l0, ly - l0) * 225.;
    float tl = length(tear);
    if (tl > 60. * ws) tear *= 60. * ws / tl;
    Lw += tear * uFlowK * melt;
  }
  // a narrowed band wanders as much less (YOI-65: the wide layouts' narrow band stays at the cover's edge)
  // (the far edges, drawn in off a cover's bars, keep all of it: straight there, the picture read as a box)
  float free = max(min(1., uEdgeM.x * 4.) * (1. - smoothstep(W * .3, W * .5, L.x)), min(1., uEdgeM.y * 4.) * (1. - smoothstep(H * .3, H * .5, L.y)));
  Lw = L + (Lw - L) * mix(min(uSubj.y, 1.), 1., free);
  // (a small cover's edges are near everywhere: past their dissolve the picture is whole, no wander opens a hole in it)
  Lw = L + (Lw - L) * (1. - smoothstep(.75, 1.15, eB0));
  float eB = 1e3;
  if (uEdgeM.w > .001) eB = min(eB, (H - Lw.y) / (bD * uEdgeM.w));
  if (uEdgeM.z > .001) eB = min(eB, (Wd - Lw.x) / (sDR * uEdgeM.z));
  if (uEdgeM.x > .001) eB = min(eB, Lw.x / (sD * uEdgeM.x));
  if (uEdgeM.y > .001) eB = min(eB, Lw.y / (sD * uEdgeM.y));
  // the profile runs from full cover one dissolve deep to nothing CovReach of a dissolve outside
  float v = (eB + .5) / 1.5;
  // tendrils: fine streaks riding the warp, strongest at the edge itself
  float tend = vn(Lw / 24. + q2 * 2.5 + vec2(0., et * .2)) - .5;
  float nz = vn(Lw / 64.) * .8 + vn(Lw / 24. + 17.) * .2;
  float env = exp(-eB * eB * 3.);
  v += ((nz - .5) * .45 + tend * .22 * clamp(uEdgeV.w + .35, 0., 1.6)) * env * uBleedSoft;
  float a0 = smoothstep(0., 1., v);
  // a long thin tail outside: the dye thins rather than stops
  float a = mix(a0, sqrt(max(a0, 0.)) * a0, .35);
  // ink on wet tracing paper: a faint tide mark where the front dried (a little more pigment, a little
  // deeper), broken up along its length; and the margin stays slightly translucent to the pool beneath
  float tf = (v - .2 - (tend * .08)) / .07;
  float tide = exp(-tf * tf) * smoothstep(.25, .65, vn(Lw / 38. + 5.)) * melt;
  a = min(1., a + .10 * tide) * mix(1., .9, (1. - smoothstep(.55, 1., v)) * melt);
  // at rest the cover is the app's card (its rounded corners, opaque); melting, the profile takes over —
  // continuous across the rect's edge (a hairline seam there would read as a drawn line)
  // continuous across the rect's edge: the card (with its fray) at rest, the dissolve's profile as it melts
  // Preserve subjects close to a side, with a narrower margin midway down.
  float middle = smoothstep(.0, .3, .45 - abs(uv.y - .5));
  float fringe = smoothstep(-.38, mix(.89, .52, middle), eB + (nz - .5) * .34);
  a = mix(ra, mix(mix(a, fringe, .74), smoothstep(.0, .105, min(
      min(mix(1., 1. - uv.y, uEdgeM.w), mix(1., 1. - uv.x, uEdgeM.z)),
      min(mix(1., uv.x, uEdgeM.x), mix(1., uv.y, uEdgeM.y)))), uSolid), melt);
  // wet paper goes a little translucent while the soak wave passes
  a *= 1. - .14 * uEntC.y;
  // never a line where the pass's reach ends: the dye is gone well before it, whatever the noise did
  vec2 rx = (P - uCovX.xy) / uPx;
  vec2 rw = uCovX.zw / uPx;
  float toReach = 1e3;
  if (uEdgeM.x > .001) toReach = min(toReach, rx.x / uEdgeM.x);
  if (uEdgeM.z > .001) toReach = min(toReach, (rw.x - rx.x) / uEdgeM.z);
  if (uEdgeM.w > .001) toReach = min(toReach, (rw.y - rx.y) / uEdgeM.w);
  if (uEdgeM.y > .001) toReach = min(toReach, rx.y / uEdgeM.y);
  a *= smoothstep(0., 40. + 50. * uFlowK, toReach);
  if (a < .002) return vec4(0.);
  // the colour: the cover, blurring toward the edge and past it (its edge colours carried out)
  // Keep the centre strip of the photograph legible almost to the sides.
  float fb = (1. - smoothstep(-.18, .8 - .32 * middle, eB)) * melt;
  // the picture drifts only a little with the edge (more reads as a creased cloth, not ink)
  vec2 suv = clamp(uv + (Lw - L) / vec2(W, H) * .12 * fb, 0., 1.);
  vec3 c = covC(suv);
  a *= printedInk(c, melt);
  fb *= 1. - uSolid;
  vec3 cb = mix(coverLod(0., suv, 5.2), coverLod(1., suv, 5.2), smoothstep(.2, .9, uTr.x));
  c = mix(c, cb, smoothstep(.08, .98, fb + .25 * max(-eB, 0.)) * .84);
  // Let the same current refract and tint the wet fringe, leaving the dry print intact.
  float wash = smoothstep(.1, .95, fb) * (.22 + .14 * tend);
  c = mix(c, fieldAt(P), wash);
  c *= 1. - .055 * tide * (1. - uSolid);
  a *= inkBed(P, c);
  c = textGround(sungGround(c, P), P);
  // Keep pigment in the irregular front only. A second contour at a fixed depth
  // traced the printed rectangle through low-contrast skies.
  float sh = 1. - smoothstep(0., uScrim.z, L.y);
  sh = sh * sh * (3. - 2. * sh) * uScrim.x;
  c = uScrim.y > 0. ? mix(c, c * .32, sh * melt) : mix(c, mix(c, vec3(1.), .85), sh * melt);
  return vec4((c + gr * uGrain * melt) * a, a);
}
// a side still on its way to the screen's edge fades over a few dp inside the picture, in a wandering line
vec4 coverDraw(vec2 P, float gr) {
  vec4 o = coverPass(P, gr);
  if (uSideT.x + uSideT.y < .01) return o;
  vec2 L = (P - uCovR.xy) / uPx;
  float n = .5 * vn(L / 23. + 5.);
  // over and under the picture its dye runs far out, pale: there the side goes much deeper, from the first of it
  float out1 = smoothstep(0., 36., max(-L.y, L.y - uCovR.w / uPx));
  vec2 far = min(uSideT / max(uCovShape.y, .05), vec2(40.)) * 2.;
  vec2 deep = mix(uSideT, far, out1);
  float a = 1.;
  if (uSideT.x > .01) a *= smoothstep(n * deep.x, (n + 1.) * deep.x, L.x);
  if (uSideT.y > .01) a *= smoothstep(n * deep.y, (n + 1.) * deep.y, uCovR.z / uPx - L.x);
  return o * mix(1., a, max(out1, smoothstep(0., .25, uCovShape.y)));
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
vec3 adaptCol(vec3 base, vec3 under, float cur) {
  // The print keeps the palette's polarity. The water dyes the strokes, never a box behind them.
  float lu = dot(under, vec3(.299, .587, .114));
  float risk = uDark < .5 ? 1. - smoothstep(.16, .68, lu) : smoothstep(.32, .84, lu);
  vec3 dye = mix(under, uColInv, .08);
  vec3 printInk = mix(base, dye, mix(.26, .055, cur) * uAdapt);
  vec3 deep = uDark < .5 ? printInk * .35 : mix(printInk, vec3(1.), .75);
  return mix(printInk, deep, risk * cur * uAdapt);
}

// one lyric line: returns premultiplied colour to lay over what is there (prototype fsLyr)
"""

    private const val FN_LINE = """
// A line giving way (the transport cut, the window's top edge) dries rather than turns translucent:
// a see-through glyph shows the paper's grain through its body — a stippled, grainy line on device
// (round 6). Its coverage is thinned from the edges in, the body staying opaque, and only the last
// stretch fades. o is premultiplied, k the give-way 0..1 (1 = whole).
vec4 giveWay(vec4 o, float k) {
  if (k >= .999 || o.a <= 0.) return o;
  float a2 = clamp((o.a - (1. - k)) / max(k, .001), 0., 1.) * smoothstep(0., .25, k);
  return o * (a2 / o.a);
}
vec4 linePass(vec2 P, vec4 box, vec4 quad, vec4 uvR, vec4 uvB, vec4 A4, vec4 B4, vec4 C4) {
  float cur = A4.x;
  float tone = A4.y;
  float uEn = A4.z;
  float uSoak = A4.w;
  float uStart = B4.x;
  float exitOn = B4.y;
  float seedL = B4.w;
  float lineOp = B4.z;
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
  // Only the active strokes can carry a little of the opposite pigment at their edges.
  // The atlas already holds a soft impression, so no screen-space protection band is needed.
  float rimInk = 0.;
  if (cur > .01 && wet <= .002 && a < .99) {
    rimInk = glyphAt(lp, 2.7, uvR, uvB, cur) * cur;
  }
  if (wet <= .002 && max(a, rimInk) < .002) return vec4(0.);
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
    vec3 c1 = mix(mix(adaptCol(mix(uColR, uColA, cur), fld, cur), fld, tone), pg * (uDark < .5 ? .85 : 1.), smoothstep(.05, .6, wet));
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
    // a leaving line: its crisp core goes a little sooner, its ink cloud later and more softly (refinement 2)
    float gone1 = isExit > .5 ? pow(1. - smoothstep(.42, .88, ex), 1.6) : enGone;
    float gone2 = isExit > .5 ? 1. - smoothstep(.55, 1.06, ex) : enGone;
    float wn = smoothstep(0., 12. * uPx, min(min(P.x - quad.x, quad.x + quad.z - P.x), min(P.y - quad.y, quad.y + quad.w - P.y)));
    a1 *= gone1 * wn * lineOp;
    a2 *= gone2 * wn * lineOp;
    float aa = a1 + a2 * (1. - a1);
    if (aa < .002) return vec4(0.);
    vec3 resw = mix(mix(dstw, c2, a2), c1, a1);
    return covA > .001 ? vec4(c1 * a1 + c2 * a2 * (1. - a1), aa) : vec4(resw - dstw * (1. - aa), aa);
  }
  a *= lineOp;
  vec3 col = mix(adaptCol(mix(uColR, uColA, cur), fld, cur), dstw, tone);
  if (rimInk > .002) {
    float lum = dot(fld, vec3(.299, .587, .114));
    float low = uDark < .5 ? 1. - smoothstep(.08, .44, lum) : smoothstep(.56, .92, lum);
    float rimAlpha = rimInk * low * (1. - a) * lineOp * .85;
    return vec4(col * a + uColInv * rimAlpha, a + rimAlpha);
  }
  return vec4(col * a, a);
}

"""

    /**
     * Entering / leaving Focus (focus-entry script A): the room the app shows is wetted first — a darker,
     * translucent damp front from the cover's edges, wandering like water soaking into paper — and the
     * pool's colour ink comes up behind it. The part of the pool under Focus's cover (lit by the cover's own
     * spill) surfaces only as the sheet sinks over it: no bright rim around the smaller card.
     * x: the pool's share, y: damp, z: the damp front's tide-line.
     */
    private const val FN_ENTRY = """
vec3 entMask(vec2 P) {
  if (uEntA.x < .5) return vec3(1., 0., 0.);
  if (uEntA.y > 1.5) return vec3(uEntA.w, 0., 0.);
  vec2 Pd = P / uPx;
  float rr = uEntR2.x;
  vec2 cc = uEntR.xy + uEntR.zw * .5;
  vec2 dd = abs(Pd - cc) - uEntR.zw * .5 + rr;
  float q = length(max(dd, vec2(0.))) + min(max(dd.x, dd.y), 0.) - rr;
  // device check (round 7b): measured from the cover's rect alone, a front far from it ran straight across
  // the screen (a horizon with a serrated, grass-like top) and its far side read as a rounded panel. The
  // fronts are rounded toward a bloom from the cover (part distance from its centre) and wander in broad
  // lobes that grow as they travel — ink dropped on wet paper — with only a little fine edge, soft.
  float qr = length(Pd - cc) - .5 * max(uEntR.z, uEntR.w);
  q = mix(q, max(q, qr), .65);
  float t = uEntR2.z;
  float grow = clamp(uEntA.w / 420., .35, 1.6);
  vec2 fcc = uEntF.xy + uEntF.zw * .5;
  vec2 fd = abs(Pd - fcc) - uEntF.zw * .5;
  float sdF = length(max(fd, vec2(0.))) + min(max(fd.x, fd.y), 0.);
  // the lobes swing by half of grow at most: where the ink is all there or not there yet whatever they do, and
  // where the damp hasn't come near, their noise (the dearest part of the entry) needn't be worked out
  float swing = .5 * grow;
  bool dry = q - swing * 230. >= uEntA.w + 60.;
  if (dry && q - swing * 190. >= uEntA.z + 110.) return vec3(0.);
  if (q + swing * 230. <= uEntA.w - 150. && (uEntR2.y > .5 || uEntR2.w >= .95 || sdF >= swing * 40.)) return vec3(1., 0., 0.);
  float wd = (vn(Pd / 170. + vec2(t * .03, 1.7)) * .65 + vn(Pd / 66. + 3.) * .27 + vn(Pd / 24. + 11.) * .08 - .5) * grow;
  float wi = dry ? 0. : (vn(Pd / 150. + 17. - vec2(0., t * .025)) * .66 + vn(Pd / 58. + 4.) * .26 + vn(Pd / 21. + 23.) * .08 - .5) * grow;
  float qd = q + wd * 190.;
  float qi = q + wi * 230.;
  float damp = 1. - smoothstep(uEntA.z - 70., uEntA.z + 30., qd);
  float ink = 1. - smoothstep(uEntA.w - 150., uEntA.w + 60., qi);
  // continuous with the sinking (round 7c: held to geo .9–1 it filled all at once at the end, and opened a
  // rectangular hole at the start of the exit)
  // (leaving, the pool stays under the shrinking cover and drains with the front: no hole, no straight edge)
  if (uEntR2.y < .5) ink *= 1. - (1. - smoothstep(-70., 0., sdF + wi * 40.)) * (1. - smoothstep(.25, .95, uEntR2.w));
  float tf = (qd - uEntA.z + 20.) / 24.;
  float rim = exp(-tf * tf) * (1. - ink);
  return vec3(ink, damp, rim);
}
"""

    /**
     * The ripple's and the push's ink density (focus-interact): where a ring squeezes the ink it is denser,
     * where it stretches it the paper shows through; a push thins where it parts and piles at its rim. Applied
     * on screen (never fed back into the pool's history). uDens: the paper (sRGB) and the strength.
     */
    /**
     * YOI-47, the like (51's pick: the prototype's A + C): a small heart of accent ink blooms where the cover
     * was double-tapped and slowly dissolves into what is under it, while one ring of accent rides out with
     * the pool's own ripple (same speed). Reduced motion: the heart fades in and out, still; no ring.
     */
    private const val FN_LIKE = """
uniform vec4 uLike;       // px: tap x, y; s since the like (< 0: none); 1 = reduced motion
uniform vec3 uLikeAcc;    // the accent ink (sRGB)
float likeDot2(vec2 v) { return dot(v, v); }
// iq's heart: the tip at the origin, the lobes up to y ~ 1.1, x within ~ .6
float sdHeart(vec2 p) {
  p.x = abs(p.x);
  if (p.y + p.x > 1.) return sqrt(likeDot2(p - vec2(.25, .75))) - .35355;
  return sqrt(min(likeDot2(p - vec2(0., 1.)), likeDot2(p - .5 * max(p.x + p.y, 0.)))) * sign(p.x - p.y);
}
vec3 likeInk(vec3 under, vec2 P) {
  float t = uLike.z;
  if (t < 0.) return under;
  vec2 d = (P - uLike.xy) / uPx;
  bool still = uLike.w > .5;
  vec3 c = under;
  if (!still) {
    // one ring of accent on the pool's ripple front (FocusInteractParams.RipSpeed), thinning as it goes
    float r = length(d);
    float ra = (r - 240. * t) / 15.;
    c = mix(c, uLikeAcc, .5 * exp(-t / .75) * exp(-ra * ra) * smoothstep(12., 54., r));
  }
  // the drop: blooms in ~.45 s, holds, then from ~.9 s its edge loosens and it runs into the colours under it
  float bloom = still ? 1. : .35 + .65 * (1. - pow(1. - clamp(t / .45, 0., 1.), 3.));
  float m = still ? 0. : smoothstep(.9, 3.6, t);
  float S = 40. * bloom * (1. + .22 * m);
  vec2 w = d + (vec2(vn(d / 9. + t * .3), vn(d / 9. + 7.1 - t * .25)) - .5) * (3. + 24. * m);
  float sd = sdHeart(vec2(w.x, -w.y) / S + vec2(0., .55)) * S;
  float edge = 1.4 + 7. * m;
  float inside = 1. - smoothstep(-edge, edge, sd);
  float a = still ? smoothstep(0., .15, t) * (1. - smoothstep(.9, 1.4, t)) : smoothstep(0., .07, t) * (1. - m);
  if (inside * a <= .002) return c;
  // wet ink: paler inside, a little more pigment where the front dried
  float rim = exp(-pow(max(-sd, 0.) / (3. + 3. * m), 2.));
  vec3 ink = mix(mix(uLikeAcc, under, .25), uLikeAcc * .8, rim);
  ink = mix(ink, under, .55 * m);
  return mix(c, ink, inside * a * .94);
}
"""

    private const val FN_DENS = """
float inkDens(vec2 dp) {
  float dn = 0.;
  for (int i = 0; i < 6; i++) {
    float ty = uImpB[i].x;
    if (ty < 1.5) continue;
    vec2 d = dp - uImpA[i].xy;
    float r = length(d);
    if (ty < 2.5) {
      float lam = uImpA[i].w;
      float sr = r - uImpA[i].z;
      float ea = sr < 0. ? sr / (lam * 1.9) : sr / (lam * .55);
      dn += uImpB[i].y / max(uImpB[i].w, 1.) * sin(6.2832 * sr / lam) * exp(-ea * ea) * smoothstep(0., lam * .7, r);
    } else {
      float q = r / uImpA[i].z;
      dn += uImpB[i].z * (q * q - .6) * 2. * exp(-q * q);
    }
  }
  return clamp(dn, -1., 1.);
}
vec3 applyDens(vec3 c, vec2 P) {
  if (uDens.w <= 0. || uImpB[0].x + uImpB[1].x + uImpB[2].x + uImpB[3].x + uImpB[4].x + uImpB[5].x < 1.5) return c;
  float dn = inkDens(P / uPx);
  if (abs(dn) <= .012) return c;
  return clamp(uDens.rgb + (c - uDens.rgb) * (1. + uDens.w * dn), 0., 1.);
}
"""

    private const val FIELD_TEXTURE = """
uniform shader uPoolA;
uniform shader uPoolB;
uniform float uPoolMix;
uniform vec4 uPoolScale;
vec3 fieldAt(vec2 fc) { return mix(uPoolA.eval(fc * uPoolScale.xy).rgb, uPoolB.eval(fc * uPoolScale.zw).rgb, uPoolMix); }
// YOI-47 (51's 锯齿感): the pool is ~0.35 px per dp, so on screen one pool texel is ~7 px. Bilinear magnifies
// an edge sharper than a texel (the ink bands' fronts) into a staircase of texel-tall steps. The base reads it
// through a cubic B-spline instead (C2-smooth, no texel grid), as four bilinear taps per texture.
vec2 bsW(vec2 p, out vec2 h0, out vec2 h1, out vec2 g0) {
  vec2 t = p - .5;
  vec2 i = floor(t);
  vec2 f = t - i;
  vec2 f2 = f * f;
  vec2 f3 = f2 * f;
  vec2 w0 = (1. - 3. * f + 3. * f2 - f3) / 6.;
  vec2 w1 = (4. - 6. * f2 + 3. * f3) / 6.;
  vec2 w2 = (1. + 3. * f + 3. * f2 - 3. * f3) / 6.;
  vec2 w3 = f3 / 6.;
  g0 = w0 + w1;
  h0 = i - .5 + w1 / g0;
  h1 = i + 1.5 + w3 / (w2 + w3);
  return 1. - g0;
}
vec3 poolSmoothA(vec2 p) {
  vec2 h0; vec2 h1; vec2 g0;
  vec2 g1 = bsW(p, h0, h1, g0);
  return g0.y * (g0.x * uPoolA.eval(h0).rgb + g1.x * uPoolA.eval(vec2(h1.x, h0.y)).rgb) +
    g1.y * (g0.x * uPoolA.eval(vec2(h0.x, h1.y)).rgb + g1.x * uPoolA.eval(h1).rgb);
}
vec3 poolSmoothB(vec2 p) {
  vec2 h0; vec2 h1; vec2 g0;
  vec2 g1 = bsW(p, h0, h1, g0);
  return g0.y * (g0.x * uPoolB.eval(h0).rgb + g1.x * uPoolB.eval(vec2(h1.x, h0.y)).rgb) +
    g1.y * (g0.x * uPoolB.eval(vec2(h0.x, h1.y)).rgb + g1.x * uPoolB.eval(h1).rgb);
}
vec3 fieldSmooth(vec2 fc) {
  if (uPoolMix <= .001) return poolSmoothA(fc * uPoolScale.xy);
  if (uPoolMix >= .999) return poolSmoothB(fc * uPoolScale.zw);
  return mix(poolSmoothA(fc * uPoolScale.xy), poolSmoothB(fc * uPoolScale.zw), uPoolMix);
}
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
uniform vec4 uCovR;
uniform vec4 uEntA;
uniform vec4 uEntR;
uniform vec4 uEntR2;
uniform vec4 uEntF;
uniform vec4 uDampC;
uniform vec4 uImpA[6];
uniform vec4 uImpB[6];
uniform vec4 uDens;
uniform vec4 uBed;
uniform vec4 uSung;
uniform float uSungK;
uniform vec3 uGround;
uniform vec4 uText;
uniform float uTextK;
uniform float uTextW;     // how fast it thins sideways: slowly under a cover (its foot is as wide), sharply beside one
uniform vec4 uTextG;
uniform vec4 uTextB;
uniform float uTextBK;
uniform float uDark;
""" + FN_GROUND + FN_ENTRY + FN_DENS + FN_LIKE + """
half4 main(float2 fc) {
  // entering: the room the app shows, wetted by a darker translucent front (and its faint tide-line), then
  // the pool's colour ink (premultiplied: the room shows through where nothing is yet)
  vec3 em = entMask(fc);
  vec4 wet = uDampC * em.y;
  wet += vec4(0., 0., 0., .055 * em.z) * (1. - wet.a);
  // no ink here yet: its colour would count for nothing, and working it out is most of this pass
  if (em.x <= 0.) return half4(wet);
  vec3 fld = fieldSmooth(fc);
  float gr = uGrainTile.eval(fc).r * 2. - 1.;
  vec3 col = fld + gr * uGrain;
  if (uGran > 0.) {
    // pigment settles in the paper's valleys, more where there is more colour
    float T = uGranTile.eval(fc / uPx * (256. / 72.)).r - .5;
    float sat = max(max(fld.r, fld.g), fld.b) - min(min(fld.r, fld.g), fld.b);
    col = fld * (1. - uGran * T * (.3 + 1.6 * sat)) + gr * uGrain;
  }
  // tracing paper: a very soft, large pulp mottling — thinner pulp lets a little more light through
  vec2 dq = fc / uPx;
  float pm = vn(dq / 46.) * .55 + vn(dq / 17. + 5.) * .3 + vn(dq / 7. + 9.) * .15 - .5;
  col *= 1. + .045 * pm;
  col = textGround(sungGround(col - gr * uGrain, fc), fc) + gr * uGrain;
  col = applyDens(col, fc);
  col = likeInk(col, fc);
  return half4(col * em.x + wet.rgb * (1. - em.x), em.x + wet.a * (1. - em.x));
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
uniform vec4 uCovMapA;    // the cover inside its white / black bars (FocusCoverMatte): uv offset and scale, and
uniform vec4 uCovClipA;   // the uv it keeps inside; the whole cover without bars
uniform vec4 uCovMapB;
uniform vec4 uCovClipB;
uniform float uFB;
uniform vec4 uEdgeV;
uniform vec2 uEdgeT;
uniform vec4 uTr;
uniform vec3 uWater;
uniform float uSolid;
uniform vec3 uScrim;
uniform float uBleedSoft;
uniform vec4 uEdgeM;
uniform float uSideK;
uniform vec2 uSideT;      // dp: how deep the left and right sides fade while the cover travels (0: settled)
uniform vec2 uSubj;
uniform vec4 uBed;
uniform vec4 uSung;
uniform float uSungK;
uniform vec3 uGround;
uniform vec4 uText;
uniform float uTextK;
uniform float uTextW;     // how fast it thins sideways: slowly under a cover (its foot is as wide), sharply beside one
uniform vec4 uTextG;
uniform vec4 uTextB;
uniform float uTextBK;
uniform float uDark;
uniform vec4 uCovX;
uniform float uFlowK;
uniform vec2 uCovShape;
uniform vec3 uEntC;
uniform float uT;
""" + FIELD_TEXTURE + FN_GROUND + FN_COVER_SHARP + FN_COVER + FN_LIKE + """
half4 main(float2 fc) {
  float gr = uGrainTile.eval(fc).r * 2. - 1.;
  vec4 o = coverDraw(fc, gr);
  // the like's heart and ring over the cover where it shows (the base draws them where it doesn't)
  if (uLike.z >= 0. && o.a > .002) o.rgb = likeInk(o.rgb / o.a, fc) * o.a;
  return half4(o);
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
uniform vec4 uCovMapA;    // the cover inside its white / black bars (FocusCoverMatte): uv offset and scale, and
uniform vec4 uCovClipA;   // the uv it keeps inside; the whole cover without bars
uniform vec4 uCovMapB;
uniform vec4 uCovClipB;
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
uniform float uLyrInk;    // the lines' floor under the ink front's gate (entry): they never wait for a far front
uniform vec3 uLyrCut;     // px: where the lyrics are gone (just above the title), the long fade's length, how much
uniform vec4 uEntA;
uniform vec4 uEntR;
uniform vec4 uEntR2;
uniform vec4 uEntF;
uniform vec4 uBox;
uniform vec4 uQuad;
uniform vec4 uUvR;
uniform vec4 uUvB;
uniform vec4 uLA4;
uniform vec4 uLB4;
uniform vec4 uLC4;
""" + FN_COVER_SHARP + FN_GLYPH + FN_LINE + FN_ENTRY + """
half4 main(float2 fc) {
  vec4 o = linePass(fc, uBox, uQuad, uUvR, uUvB, uLA4, uLB4, uLC4);
  if (o.a <= 0.) return half4(0.);
  float cut = (1. - uLyrCut.z * smoothstep(uLyrCut.x - uLyrCut.y, uLyrCut.x, fc.y));
  // a line comes up only where the colour ink is full: at the front its gather haze would show its quad
  return half4(giveWay(o, cut) * (uLyrAlpha * max(smoothstep(.2, .75, entMask(fc).x), uLyrInk)));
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
""" + FN_GROUND + FN_COVER_SHARP + FN_COVER + FN_GLYPH + FN_LINE + FN_ENTRY + FN_DENS + FN_LIKE + """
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
  vec2 dq = P / uPx;
  float pm = vn(dq / 46.) * .55 + vn(dq / 17. + 5.) * .3 + vn(dq / 7. + 9.) * .15 - .5;
  col *= 1. + .045 * pm;
  col = textGround(sungGround(col - gr * uGrain, fc), fc) + gr * uGrain;
  col = applyDens(col, P);
  vec3 em = entMask(P);
  float rev = em.x;
  vec4 wet = uDampC * em.y;
  wet += vec4(0., 0., 0., .055 * em.z) * (1. - wet.a);
  col = col * rev + wet.rgb * (1. - rev);
  float alpha = rev + wet.a * (1. - rev);
  if (uCovOn > .5 && P.x >= uCovX.x && P.x <= uCovX.x + uCovX.z && P.y >= uCovX.y && P.y <= uCovX.y + uCovX.w) {
    vec4 cv = coverDraw(P, gr);
    col = cv.rgb + col * (1. - cv.a);
    alpha = cv.a + alpha * (1. - cv.a);
  }
  // the like's heart and ring over the pool and the cover alike (YOI-47; under the lyrics)
  if (uLike.z >= 0. && alpha > .002) col = likeInk(col / alpha, P) * alpha;
  float cut = (1. - uLyrCut.z * smoothstep(uLyrCut.x - uLyrCut.y, uLyrCut.x, P.y));
  if (uLyrAlpha > .002 && P.y >= uLyrY.x && P.y <= uLyrY.y) {
    for (int i = 0; i < 16; i++) {
      if (float(i) >= uLineCount) break;
      vec4 q = uLQuad[i];
      if (P.x < q.x || P.y < q.y || P.x > q.x + q.z || P.y > q.y + q.w) continue;
      vec4 o = giveWay(linePass(P, uLBox[i], q, uLUvR[i], uLUvB[i], uLA[i], uLB[i], uLC[i]), cut) * (uLyrAlpha * max(smoothstep(.2, .75, rev), uLyrInk));
      col = o.rgb + col * (1. - o.a);
      alpha = o.a + alpha * (1. - o.a);
    }
  }
  return half4(col, alpha);
}
"""
}
