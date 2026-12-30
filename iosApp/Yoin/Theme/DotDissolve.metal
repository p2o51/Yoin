#include <metal_stdlib>
#include <SwiftUI/SwiftUI_Metal.h>
using namespace metal;

// Android DotDissolve (ui/nowplaying/DotDissolve.kt): the content is masked by
// a grid of dots `cell` apart whose radius is `radius` (both in points); a
// pixel survives where it lies inside its cell's dot. Half a point of edge
// keeps the dots round at any scale.
[[ stitchable ]] half4 yoinDotDissolve(float2 position, half4 color, float cell, float radius) {
    float2 local = fmod(position, cell) - cell * 0.5;
    float d = length(local);
    half keep = half(1.0 - smoothstep(radius - 0.5, radius + 0.5, d));
    return color * keep;
}

// Focus's lyric halftone on ONE grid for a whole list (Android lyricHalftone):
// `origin` is this view's top-left in the list's content space, so every line's
// dots share the list's grid and line up with their neighbours; the grid rides
// with the content as it scrolls.
[[ stitchable ]] half4 yoinDotGrid(float2 position, half4 color, float cell, float radius, float2 origin) {
    float2 p = position + origin;
    float2 local = p - cell * floor(p / cell) - cell * 0.5;
    float d = length(local);
    half keep = half(1.0 - smoothstep(radius - 0.5, radius + 0.5, d));
    return color * keep;
}

// Focus's edge dots (Android EdgeDotBand.kt drawEdgeBand), per pixel: one
// fixed hex lattice `5.4` apart whose dots only change SIZE — biggest at the
// screen edge, shrinking to nothing inward; slow waves travel round the
// border. Lengths are points. Over a faint wash of the cover's colours.
//
// size: the view; phase: the waves' clock (s); focus 0..1; burst/fade: the
// band's life (edgeBandLife); playing 0..1; cover, lyrics: where it grows out
// from and where a line swell starts; lineLife / songLife: seconds since the
// last line / song pulse (negative = none); dark 0/1; ink0..3: the dots'
// colours by angle; wash0..3: bottom, top, left, right wash colours.
static float edgeBandRadius(float2 p, float2 size, float phase, float focus, float burst, float fade,
                            float playing, float2 cover, float2 lyrics, float lineLife, float songLife,
                            float bandWidth, float rMax, float corner, float limit) {
    float w = size.x, h = size.y;
    float ex = min(p.x, w - p.x);
    float ey = min(p.y, h - p.y);
    if (ex > limit && ey > limit) return 0.0;
    float e = min(ex, ey);
    if (ex < corner && ey < corner) e = corner - length(float2(corner - ex, corner - ey));
    float th = atan2(p.y - h * 0.5, p.x - w * 0.5);
    float wave = clamp(0.5 + 0.36 * sin(2.0 * th - phase * 0.35) + 0.16 * sin(5.0 * th + phase * 0.25 + 1.1), 0.08, 1.0);
    // Entry: grows out from the cover's side with a small overshoot.
    float ek = clamp(focus * 1.8 - length(p - cover) / length(size) * 0.8, 0.0, 1.0);
    float q = ek - 1.0;
    float grow = 1.0 + 2.1 * q * q * q + 1.1 * q * q;
    float swell = 1.0;
    if (lineLife >= 0.0 && lineLife <= 1.6) {
        float amp = 0.38 * exp(-lineLife * 1.6);
        float dd = length(p - lyrics) - lineLife * 620.0;
        swell += amp * exp(-dd * dd / 5000.0);
    }
    if (songLife >= 0.0 && songLife <= 1.4) {
        float amp = 0.55 * sin(M_PI_F * songLife / 1.4);
        float dx = p.x - songLife * w * 0.9;
        swell += amp * exp(-dx * dx / 9000.0);
    }
    float play = 0.78 + 0.22 * playing;
    float reach = max(1.0, bandWidth * wave * grow * play * swell);
    float d = 1.0 - e / reach;
    if (d <= 0.0) return 0.0;
    d = d * d * (3.0 - 2.0 * d);
    float r = rMax * d;
    return r >= 0.25 ? r : 0.0;
}

static half4 over(half4 top, half4 under) { return top + under * (1.0h - top.a); }

[[ stitchable ]] half4 yoinEdgeBand(float2 position, half4 color, float2 size, float phase, float focus,
                                    float burst, float fade, float playing, float2 cover, float2 lyrics,
                                    float lineLife, float songLife, float dark,
                                    half4 ink0, half4 ink1, half4 ink2, half4 ink3,
                                    half4 wash0, half4 wash1, half4 wash2, half4 wash3) {
    float w = size.x, h = size.y;
    float shortSide = min(w, h);
    float bandWidth = shortSide * 0.15 * (1.0 + 1.4 * burst) * (0.25 + 0.75 * fade);
    float rMax = 1.2 * (1.0 + 0.4 * burst);
    float corner = shortSide * 0.09;
    float limit = bandWidth * 1.7;

    // The faint wash under the band, so the dots sit on light.
    float washAlpha = (dark > 0.5 ? 0.22 : 0.3) * focus * fade;
    float washDepth = max(1.0, bandWidth * 1.1);
    float2 p = position;
    half4 out = half4(0.0h);
    out = over(wash1 * half(washAlpha * clamp(1.0 - p.y / washDepth, 0.0, 1.0)), out);
    out = over(wash0 * half(washAlpha * clamp(1.0 - (h - p.y) / washDepth, 0.0, 1.0)), out);
    out = over(wash2 * half(washAlpha * clamp(1.0 - p.x / washDepth, 0.0, 1.0)), out);
    out = over(wash3 * half(washAlpha * clamp(1.0 - (w - p.x) / washDepth, 0.0, 1.0)), out);

    // The nearest lattice dot: rows `pitch·0.866` apart, odd rows offset by half.
    float pitch = 5.4;
    float rowStep = pitch * 0.866;
    float j0 = floor(p.y / rowStep);
    float best = 1e9;
    float2 dot = float2(0.0);
    for (int k = 0; k < 2; k++) {
        float j = j0 + float(k);
        float off = fmod(j, 2.0) > 0.5 ? pitch * 0.5 : 0.0;
        float i = round((p.x - off) / pitch);
        float2 c = float2(i * pitch + off, j * rowStep);
        float dd = length(p - c);
        if (dd < best) { best = dd; dot = c; }
    }
    if (dot.x < 0.0 || dot.x > w || dot.y > h) return out;
    float r = edgeBandRadius(dot, size, phase, focus, burst, fade, playing, cover, lyrics, lineLife, songLife,
                             bandWidth, rMax, corner, limit);
    if (r <= 0.0) return out;
    float cover01 = 1.0 - smoothstep(r - 0.4, r + 0.4, best);
    if (cover01 <= 0.0) return out;
    // Twelve colour segments round the screen, very slowly rotating.
    float th = atan2(dot.y - h * 0.5, dot.x - w * 0.5);
    float seg = floor(((th / (2.0 * M_PI_F) + 0.5) + phase * 0.004) * 12.0);
    seg = fmod(fmod(seg, 12.0) + 12.0, 12.0);
    float u = seg / 12.0 * 4.0;
    int a = int(floor(u)) % 4;
    float f = u - floor(u);
    half4 inks[4] = { ink0, ink1, ink2, ink3 };
    half4 ink = mix(inks[a], inks[(a + 1) % 4], half(f));
    float alpha = (dark > 0.5 ? 0.55 : 0.45) * focus * min(1.0, fade * 1.4) * cover01;
    // Inks arrive opaque (premultiplied = straight); scale to the dot's alpha.
    return over(half4(ink.rgb, 1.0h) * half(alpha), out);
}

// -----------------------------------------------------------------------------
// Inbox Identify song prismatic caustic dot wave (YOI-67, Android InboxRecognize.kt).
// Two alternating diagonal silk/caustic ribbons sweep across a 21°-rotated fine
// hexagonal micro-dot lattice with generous calm negative space, a soft diffuse
// caustic mist underneath, and restrained RGB (dark) / optical-ink (light)
// chromatic dispersion at the dots and wave rims.
// -----------------------------------------------------------------------------

static float recognizeWaveRaw(float2 p, float2 size, float t, float level, float breath, float2 mark) {
    float halfMax = max(max(size.x, size.y) * 0.5, 1.0);
    float2 u = (p - size * 0.5) / halfMax;
    const float cycle = 6.2;
    const float activeFrac = 0.62;

    // Ribbon A: '\' diagonal sweeping toward top-right (+0.74, -0.67).
    float pA = fract(t / cycle);
    float uA = clamp(pA / activeFrac, 0.0, 1.0);
    float winA = pow(max(sin(M_PI_F * uA), 0.0), 0.75);
    float cA = mix(-1.22, 1.22, smoothstep(0.0, 1.0, uA));
    float alongA = u.x * 0.67 + u.y * 0.74;
    float acrossA = u.x * 0.74 - u.y * 0.67;
    float bendA = 0.13 * sin(alongA * 2.8 - t * 1.25) + 0.055 * sin(alongA * 4.9 + t * 0.8);
    float wA = 0.33 + 0.055 * sin(alongA * 2.1 + t * 0.95) + 0.06 * level;
    float dA = acrossA - cA + bendA;
    float bandA = exp(-(dA * dA) / (wA * wA)) * winA;

    // Ribbon B: '/' diagonal sweeping toward bottom-right (+0.62, +0.78), half-cycle offset.
    float pB = fract(t / cycle + 0.5);
    float uB = clamp(pB / activeFrac, 0.0, 1.0);
    float winB = pow(max(sin(M_PI_F * uB), 0.0), 0.75);
    float cB = mix(-1.22, 1.22, smoothstep(0.0, 1.0, uB));
    float alongB = u.x * 0.78 - u.y * 0.62;
    float acrossB = u.x * 0.62 + u.y * 0.78;
    float bendB = 0.13 * sin(alongB * 2.6 + t * 1.15 + 1.1) + 0.055 * sin(alongB * 4.7 - t * 0.75);
    float wB = 0.32 + 0.055 * cos(alongB * 2.0 - t * 0.9) + 0.06 * level;
    float dB = acrossB - cB + bendB;
    float bandB = exp(-(dB * dB) / (wB * wB)) * winB;

    float val = clamp(bandA + bandB - 0.38 * bandA * bandB, 0.0, 1.0);

    // Subtle radial listening pulse from the Cookie9 mark on the mic level.
    if (breath > 0.01 && mark.x >= 0.0 && mark.y >= 0.0) {
        float ringPhase = fract((t - 1.45) / 2.8);
        float ringR = ringPhase * max(size.x, size.y) * 0.58;
        float distM = length(p - mark);
        float rz = (distM - ringR) / 34.0;
        float pulse = exp(-rz * rz) * sin(M_PI_F * ringPhase);
        val = clamp(val + breath * (0.07 + 0.14 * level) * pulse, 0.0, 1.0);
    }
    return val;
}

static float recognizeConvergeEnvelope(float wBase, float2 pScreen, float2 size, float2 center, float gather) {
    if (gather <= 0.001) return wBase;
    float distC = length(pScreen - center);
    float maxR = max(length(size * 0.55), 1.0);
    float radNorm = distC / maxR;
    float pull = smoothstep(0.0, 0.88, gather);
    float horizon = mix(1.38, 0.22, smoothstep(0.04, 0.90, gather));
    float inwardWindow = 1.0 - smoothstep(horizon - 0.36, horizon + 0.14, radNorm);
    float frontDist = (radNorm - (horizon - 0.10)) / 0.26;
    float convergeFront = exp(-frontDist * frontDist) * smoothstep(0.0, 0.24, gather) * (1.0 - smoothstep(0.68, 0.96, gather));
    float coreDist = max(distC - 72.0 * (1.0 - 0.25 * pull), 0.0) / 86.0;
    float corePool = exp(-coreDist * coreDist) * smoothstep(0.0, 0.28, gather) * (1.0 - smoothstep(0.70, 0.98, gather));
    return clamp(wBase * inwardWindow + 0.48 * convergeFront + 0.42 * corePool, 0.0, 1.0);
}

static float2 recognizeWarpForGather(float2 p, float2 size, float2 center, float gather) {
    if (gather <= 0.001) return p;
    float pull = smoothstep(0.0, 0.88, gather);
    float2 vec = p - center;
    float distC = length(vec);
    float maxR = max(length(size * 0.55), 1.0);
    float radNorm = distC / maxR;
    float softR = distC / (distC + 26.0);
    float radialShift = pull * (distC * 0.56 + 112.0 * pull * softR);
    float swirl = 0.20 * pull * (1.0 - smoothstep(0.0, 1.15, radNorm));
    float cs = cos(swirl);
    float sn = sin(swirl);
    float2 rotVec = float2(vec.x * cs + vec.y * sn, -vec.x * sn + vec.y * cs);
    float scaleR = distC > 0.001 ? (distC + radialShift) / distC : 1.0;
    return center + rotVec * scaleR;
}

static float2 recognizeChannel(float2 pos, float2 disp, float waveShift, float2 size,
                               float t, float level, float breath, float2 mark,
                               float2 center, float gather, float feather) {
    const float pitch = 5.4;
    const float rowStep = pitch * 0.8660254;
    const float ca = 0.9335804; // cos(21°)
    const float sa = 0.3583679; // sin(21°)

    float pull = smoothstep(0.0, 0.88, gather);
    float2 pScreen = pos + disp;
    float2 p = recognizeWarpForGather(pScreen, size, center, gather);
    float2 rot = float2(p.x * ca + p.y * sa, -p.x * sa + p.y * ca);
    float j0 = floor(rot.y / rowStep);
    float bestD2 = 1e9;
    float2 bestC = float2(0.0);
    for (int dk = 0; dk < 2; dk++) {
        float j = j0 + float(dk);
        float odd = fmod(abs(j), 2.0) > 0.5 ? 1.0 : 0.0;
        float off = odd * pitch * 0.5;
        float i = round((rot.x - off) / pitch);
        float2 c = float2(i * pitch + off, j * rowStep);
        float2 diff = rot - c;
        float d2 = dot(diff, diff);
        if (d2 < bestD2) { bestD2 = d2; bestC = c; }
    }
    float2 sc = float2(bestC.x * ca - bestC.y * sa, bestC.x * sa + bestC.y * ca);
    float wBase = recognizeWaveRaw(sc + float2(waveShift * 5.0, waveShift * 2.5), size, t, level, breath, mark);
    float w = recognizeConvergeEnvelope(wBase, pScreen, size, center, gather) * feather;
    float r = pitch * 0.34 * pow(max(w, 0.0), 0.72) * (0.92 + 0.18 * level) * (1.0 + 0.24 * pull);
    float dist = sqrt(bestD2);
    float aa = 0.62 * (1.0 + 0.35 * pull);
    float dotMask = (1.0 - smoothstep(r - aa, r + aa, dist)) * smoothstep(0.03, 0.16, w);
    float dotVal = dotMask * (0.30 + 0.70 * w);
    float mistBase = recognizeWaveRaw(p + float2(waveShift * 6.0, waveShift * 3.0), size, t, level, breath, mark);
    float mistW = recognizeConvergeEnvelope(mistBase, pScreen, size, center, gather) * feather;
    float mistVal = pow(max(mistW, 0.0), 1.55);
    return float2(dotVal, mistVal);
}

[[ stitchable ]] half4 yoinRecognizeField(float2 position, half4 color, float2 size,
                                          float time, float fieldAlpha, float gather,
                                          float breath, float level, float2 mark,
                                          float dark, half4 pageColor, half4 inkColor) {
    float g = clamp(gather, 0.0, 1.0);
    float fieldFade = 1.0 - smoothstep(0.68, 0.98, g);
    float vis = fieldAlpha * fieldFade;
    if (vis <= 0.004) return half4(pageColor.rgb, 1.0h);

    float2 center = (mark.x >= 0.0 && mark.y >= 0.0) ? mark : size * 0.5;
    float ex = min(position.x, size.x - position.x);
    float ey = min(position.y, size.y - position.y);
    float feather = 0.35 + 0.65 * smoothstep(0.0, 22.0, ex) * smoothstep(0.0, 22.0, ey);

    float t = time + 1.45;
    float2 disp = float2(0.82, 0.28);
    float2 chR = recognizeChannel(position,  disp,  1.0, size, t, level, breath, mark, center, g, feather);
    float2 chG = recognizeChannel(position, float2(0.0), 0.0, size, t, level, breath, mark, center, g, feather);
    float2 chB = recognizeChannel(position, -disp, -1.0, size, t, level, breath, mark, center, g, feather);

    float chroma = dark > 0.5 ? 0.42 : 0.34;
    float dMono = (chR.x + chG.x + chB.x) / 3.0;
    float mMono = (chR.y + chG.y + chB.y) / 3.0;
    float3 dVec = mix(float3(dMono), float3(chR.x, chG.x, chB.x), chroma);
    float3 mVec = mix(float3(mMono), float3(chR.y, chG.y, chB.y), chroma * 0.7);

    float3 bg = float3(pageColor.rgb);
    float3 ink = float3(inkColor.rgb);
    float3 outRgb;
    if (dark > 0.5) {
        // Luminous silver-primary dots & diffuse caustic mist over the dark sheet.
        float3 tint = mix(ink, float3(0.95, 0.95, 0.99), 0.42);
        outRgb = bg + mVec * tint * 0.10 + dVec * tint * 0.46 * (1.0 - bg);
    } else {
        // Optical subtractive ink dispersion over the light primary-tinted sheet.
        float3 comp = 1.0 - ink;
        outRgb = bg - mVec * (0.075 * comp + 0.015) - dVec * (0.34 * comp + 0.06);
    }
    outRgb = clamp(mix(bg, outRgb, vis), 0.0, 1.0);
    return half4(half3(outRgb), 1.0h);
}

// -----------------------------------------------------------------------------
// Smart Link Card (OpenInCard Option A) prismatic caustic micro-dot veil.
// 21°-rotated hexagonal micro-dot lattice sweeping across the card on arrival /
// link resolution and settling into a calm top-right corner veil clear of text.
// -----------------------------------------------------------------------------

static float smartCardEnergy(float2 p, float2 size, float t, float activeEnergy, float cA, float winA,
                             float boost, float loading) {
    float2 n = p / max(size, float2(1.0));
    float corner = max(0.0, 1.0 - length(float2((n.x - 0.94) * 1.35, (n.y - 0.08) * 1.75)));
    float mask = max(corner * 0.95, max(boost * 0.85, loading * 0.70));
    if (mask <= 0.02) return 0.0;
    float halfMax = max(max(size.x, size.y) * 0.5, 1.0);
    float2 u = (p - size * 0.5) / halfMax;
    float along = u.x * 0.67 + u.y * 0.74;
    float across = u.x * 0.74 - u.y * 0.67;
    float bend = 0.14 * sin(along * 2.8 - t * 1.2) + 0.05 * sin(along * 4.8 + t * 0.75);
    float d = across - cA + bend;
    float band = exp(-(d * d) / (0.36 * 0.36)) * winA;
    return clamp((0.24 + band * 0.95) * mask * (0.55 + 0.55 * activeEnergy), 0.0, 1.0);
}

static float2 smartCardDot(float2 pos, float2 size, float pitch, float2 offset, float t,
                           float activeEnergy, float cA, float winA, float boost, float loading) {
    const float cos21 = 0.9335804;
    const float sin21 = 0.35836795;
    float2 rel = (pos + offset) - size * 0.5;
    float2 rot = float2(rel.x * cos21 + rel.y * sin21, -rel.x * sin21 + rel.y * cos21);
    float rowStep = pitch * 0.8660254;
    float j0 = floor(rot.y / rowStep);
    float best = 1e6;
    float2 bestRot = float2(0.0);
    for (int k = 0; k < 2; k++) {
        float j = j0 + float(k);
        float rowOff = fmod(abs(j), 2.0) > 0.5 ? pitch * 0.5 : 0.0;
        float i = round((rot.x - rowOff) / pitch);
        float2 c = float2(i * pitch + rowOff, j * rowStep);
        float dd = length(rot - c);
        if (dd < best) { best = dd; bestRot = c; }
    }
    float2 dotPos = size * 0.5 + float2(bestRot.x * cos21 - bestRot.y * sin21, bestRot.x * sin21 + bestRot.y * cos21);
    float energy = smartCardEnergy(dotPos, size, t, activeEnergy, cA, winA, boost, loading);
    if (energy <= 0.05) return float2(0.0);
    float r = pitch * (0.10 + 0.18 * energy);
    float cov = 1.0 - smoothstep(r - 0.5, r + 0.5, best);
    return float2(cov, energy);
}

[[ stitchable ]] half4 yoinSmartCardVeil(float2 position, half4 color, float2 size,
                                         float time, float boost, float loading, float dark,
                                         half4 primaryColor, half4 tertiaryColor) {
    float activeEnergy = loading > 0.5 ? 0.92 : max(0.28, boost);
    float pA = fract(time / 5.4);
    float uA = clamp(pA / 0.72, 0.0, 1.0);
    float winA = pow(max(sin(M_PI_F * uA), 0.0), 0.75);
    float cA = mix(-1.3, 1.3, smoothstep(0.0, 1.0, uA));
    const float pitch = 5.8;
    float shift = pitch * 0.14 * (0.7 + 0.7 * activeEnergy);

    float2 cMid = smartCardDot(position, size, pitch, float2(0.0), time, activeEnergy, cA, winA, boost, loading);
    float2 cL = smartCardDot(position, size, pitch, float2(shift, shift * 0.25), time, activeEnergy, cA, winA, boost, loading);
    float2 cR = smartCardDot(position, size, pitch, float2(-shift, -shift * 0.25), time, activeEnergy, cA, winA, boost, loading);

    float3 prim = float3(primaryColor.rgb);
    float3 tert = float3(tertiaryColor.rgb);
    if (dark > 0.5) {
        float3 rgb = float3(0.51, 0.88, 1.0) * (cL.x * cL.y * 0.26)
                   + tert * (cR.x * cR.y * 0.25)
                   + float3(0.94, 0.96, 1.0) * (cMid.x * cMid.y * 0.42);
        float a = clamp(max(max(cL.x * cL.y * 0.28, cR.x * cR.y * 0.26), cMid.x * cMid.y * 0.44), 0.0, 1.0);
        return half4(half3(rgb), half(a));
    } else {
        float3 rgb = prim * (cL.x * cL.y * 0.26) + tert * (cR.x * cR.y * 0.18);
        float a = clamp(max(cL.x * cL.y * 0.28, cR.x * cR.y * 0.20), 0.0, 1.0);
        return half4(half3(rgb), half(a));
    }
}

// -----------------------------------------------------------------------------
// The Inbox's oldest piece rolling off (Android ui/inbox/InboxFull.kt
// inboxEdgeDissolve): the same grid of dots, given a direction and a ragged
// front, so it reads as leaving from one side. `amount` brings the front in
// from the start edge, `phase` (radians) breathes it, `mirrored` = right to left.
// What is drawn reaches `room` out of `size` on every side.
// -----------------------------------------------------------------------------

static float inboxCellSeed(int x, int y) {
    int h = x * 374761393 + y * 668265263;
    h = (h ^ int(uint(h) >> 13)) * 1274126177;
    return float((h ^ int(uint(h) >> 16)) & 0xFFFF) / 65535.0;
}

[[ stitchable ]] half4 yoinInboxEdgeDissolve(float2 position, half4 color, float2 size, float room, float amount, float phase, float mirrored) {
    if (amount <= 0.001 || size.x <= 0.0 || size.y <= 0.0) return color;
    position -= room;
    const float tau = 2.0 * M_PI_F;
    float2 count = max(ceil(size / 4.0), 1.0);
    float2 cell = size / count;
    float2 index = floor(position / cell);
    float2 center = (index + 0.5) * cell;
    float u = center.x / size.x;
    if (mirrored > 0.5) u = 1.0 - u;
    float v = center.y / size.y;
    float seed = inboxCellSeed(int(index.x), int(index.y));
    float front = amount * (0.13 + 0.035 * sin(phase));
    float order = 0.8 * u + 0.2 * (1.0 - v) + (seed - 0.5) * 0.16 + 0.03 * sin(phase * 2.0 + seed * tau);
    float local = (order - front) / 0.42;
    if (local >= 1.0) return color;
    float full = length(cell) * 0.5;
    float radius = 0.0;
    if (local > 0.0) radius = full * local * local * (3.0 - 2.0 * local);
    else if (local > -0.45 && seed > 0.64) radius = full * 0.4 * (1.0 + local / 0.45);
    if (radius <= 0.0) return half4(0.0h);
    half keep = half(1.0 - smoothstep(radius - 0.4, radius + 0.4, length(position - center)));
    return color * keep;
}
