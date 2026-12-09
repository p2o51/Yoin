@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.openin

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Prismatic caustic 21°-rotated hexagonal micro-dot veil for the Smart Link Card (`OpenInCard`,
 * Option A, YOI-67 visual kinship). Sweeps diagonally across the card on arrival or while reading
 * link metadata, then settles into a calm top-right corner veil so text and buttons stay crisp.
 */
@Composable
internal fun OpenInCausticVeil(
    pulseKey: Any,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    val dark = LocalContentColor.current.luminance() > 0.5f
    val primary = if (dark) MaterialTheme.colorScheme.inversePrimary else MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val arrival = remember(pulseKey) { Animatable(1f) }
    val sweep = remember(pulseKey) { Animatable(0.85f) }
    LaunchedEffect(pulseKey) {
        arrival.snapTo(1f)
        arrival.animateTo(0f, tween(durationMillis = 1_800))
    }
    LaunchedEffect(pulseKey, loading) {
        if (loading) {
            var lastNanos = 0L
            while (true) {
                val nanos = withFrameNanos { it }
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos).coerceIn(0L, 64_000_000L)) / 1_000_000_000f
                    sweep.snapTo((sweep.value + dt * 1.45f) % 620f)
                }
                lastNanos = nanos
            }
        } else {
            sweep.snapTo(0.85f)
            sweep.animateTo(
                targetValue = 2.85f,
                animationSpec = tween(durationMillis = 2_600, easing = LinearEasing),
            )
        }
    }

    val pitchPx = with(LocalDensity.current) { 5.8.dp.toPx() }
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(CARD_CAUSTIC_AGSL) }.getOrNull()
        } else {
            null
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val boost = arrival.value * arrival.value
        val activeEnergy = if (loading) 0.92f else maxOf(0.28f, boost)

        // Soft top-right ambient caustic mist (never muddies the title/artist zone).
        val mistAlpha = (if (dark) 0.20f else 0.14f) * (0.65f + 0.50f * activeEnergy)
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to primary.copy(alpha = mistAlpha),
                    0.52f to tertiary.copy(alpha = mistAlpha * 0.44f),
                    1.0f to Color.Transparent,
                ),
                center = Offset(w * 0.88f, h * 0.14f),
                radius = w * 0.62f,
            ),
        )

        val t = sweep.value
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader != null) {
            shader.setFloatUniform("uSize", w, h)
            shader.setFloatUniform("uTime", t)
            shader.setFloatUniform("uPitch", pitchPx)
            shader.setFloatUniform("uBoost", boost)
            shader.setFloatUniform("uLoading", if (loading) 1f else 0f)
            shader.setFloatUniform("uDark", if (dark) 1f else 0f)
            shader.setFloatUniform("uPrimary", primary.red, primary.green, primary.blue)
            shader.setFloatUniform("uTertiary", tertiary.red, tertiary.green, tertiary.blue)
            drawRect(brush = ShaderBrush(shader))
            return@Canvas
        }

        // Identical-math Canvas fallback for API < 33 and Robolectric renders.
        val cycle = 5.4f
        val pA = ((t / cycle) % 1f + 1f) % 1f
        val uA = (pA / 0.72f).coerceIn(0f, 1f)
        val winA = sin(PI * uA).toFloat().coerceAtLeast(0f).pow(0.75f)
        val cA = -1.3f + 2.6f * (uA * uA * (3f - 2f * uA))

        val cx = w * 0.5f
        val cy = h * 0.5f
        val diag = hypot(w, h) * 0.54f
        val halfMax = maxOf(w, h) * 0.5f
        val rowStep = pitchPx * 0.8660254f
        val rBase = pitchPx * 0.10f
        val rAmp = pitchPx * 0.18f
        val shiftBase = pitchPx * 0.14f

        var ry = -diag
        while (ry <= diag) {
            val rowIdx = (ry / rowStep).roundToInt()
            val off = if ((rowIdx and 1) != 0) pitchPx * 0.5f else 0f
            var rx = -diag
            while (rx <= diag) {
                val lx = rx + off
                val x = cx + lx * COS21 - ry * SIN21
                val y = cy + lx * SIN21 + ry * COS21
                if (x in -4f..(w + 4f) && y in -4f..(h + 4f)) {
                    val nx = x / w
                    val ny = y / h
                    val corner = (1f - hypot((nx - 0.94f) * 1.35f, (ny - 0.08f) * 1.75f)).coerceAtLeast(0f)
                    val mask = maxOf(corner * 0.95f, boost * 0.85f, if (loading) 0.70f else 0f)
                    if (mask > 0.02f) {
                        val ux = (x - cx) / halfMax
                        val uy = (y - cy) / halfMax
                        val along = ux * 0.67f + uy * 0.74f
                        val across = ux * 0.74f - uy * 0.67f
                        val bend = 0.14f * sin(along * 2.8f - t * 1.2f) + 0.05f * sin(along * 4.8f + t * 0.75f)
                        val d = across - cA + bend
                        val band = exp(-(d * d) / (0.36f * 0.36f)) * winA
                        val energy = ((0.24f + band * 0.95f) * mask * (0.55f + 0.55f * activeEnergy)).coerceIn(0f, 1f)
                        if (energy > 0.06f) {
                            val r = rBase + energy * rAmp
                            val shift = shiftBase * (0.7f + 0.7f * energy)
                            val alpha = (if (dark) 0.50f else 0.32f) * energy
                            if (dark) {
                                drawCircle(
                                    color = Color(0.51f, 0.88f, 1.0f, alpha * 0.52f),
                                    radius = r * 0.92f,
                                    center = Offset(x - shift, y - shift * 0.25f),
                                )
                                drawCircle(
                                    color = tertiary.copy(alpha = alpha * 0.50f),
                                    radius = r * 0.88f,
                                    center = Offset(x + shift, y + shift * 0.25f),
                                )
                                drawCircle(
                                    color = Color(0.94f, 0.96f, 1.0f, alpha * 0.82f),
                                    radius = r * 0.82f,
                                    center = Offset(x, y),
                                )
                            } else {
                                drawCircle(
                                    color = primary.copy(alpha = alpha * 0.82f),
                                    radius = r,
                                    center = Offset(x - shift * 0.6f, y),
                                )
                                drawCircle(
                                    color = tertiary.copy(alpha = alpha * 0.55f),
                                    radius = r * 0.85f,
                                    center = Offset(x + shift * 0.6f, y + shift * 0.3f),
                                )
                            }
                        }
                    }
                }
                rx += pitchPx
            }
            ry += rowStep
        }
    }
}

private const val COS21 = 0.9335804f
private const val SIN21 = 0.35836795f

private const val CARD_CAUSTIC_AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform float uPitch;
uniform float uBoost;
uniform float uLoading;
uniform float uDark;
uniform float3 uPrimary;
uniform float3 uTertiary;

const float PI = 3.14159265;
const float COS21 = 0.9335804;
const float SIN21 = 0.35836795;

float sampleEnergy(float2 p, float activeEnergy, float cA, float winA) {
    float2 n = p / max(uSize, float2(1.0));
    float corner = max(0.0, 1.0 - length(float2((n.x - 0.94) * 1.35, (n.y - 0.08) * 1.75)));
    float mask = max(corner * 0.95, max(uBoost * 0.85, uLoading * 0.70));
    if (mask <= 0.02) return 0.0;
    float halfMax = max(max(uSize.x, uSize.y) * 0.5, 1.0);
    float2 u = (p - uSize * 0.5) / halfMax;
    float along = u.x * 0.67 + u.y * 0.74;
    float across = u.x * 0.74 - u.y * 0.67;
    float bend = 0.14 * sin(along * 2.8 - uTime * 1.2) + 0.05 * sin(along * 4.8 + uTime * 0.75);
    float d = across - cA + bend;
    float band = exp(-(d * d) / (0.36 * 0.36)) * winA;
    return clamp((0.24 + band * 0.95) * mask * (0.55 + 0.55 * activeEnergy), 0.0, 1.0);
}

float dotCov(float2 frag, float pitch, float2 offset, float activeEnergy, float cA, float winA, out float energyOut) {
    float2 rel = (frag + offset) - uSize * 0.5;
    float2 rot = float2(rel.x * COS21 + rel.y * SIN21, -rel.x * SIN21 + rel.y * COS21);
    float rowStep = pitch * 0.8660254;
    float j0 = floor(rot.y / rowStep);
    float best = 1e6;
    float2 bestRot = float2(0.0);
    for (int k = 0; k < 2; k++) {
        float j = j0 + float(k);
        float rowOff = mod(abs(j), 2.0) > 0.5 ? pitch * 0.5 : 0.0;
        float i = floor((rot.x - rowOff) / pitch + 0.5);
        float2 c = float2(i * pitch + rowOff, j * rowStep);
        float dd = length(rot - c);
        if (dd < best) {
            best = dd;
            bestRot = c;
        }
    }
    float2 dotPos = uSize * 0.5 + float2(bestRot.x * COS21 - bestRot.y * SIN21, bestRot.x * SIN21 + bestRot.y * COS21);
    energyOut = sampleEnergy(dotPos, activeEnergy, cA, winA);
    if (energyOut <= 0.05) return 0.0;
    float r = pitch * (0.10 + 0.18 * energyOut);
    return 1.0 - smoothstep(r - 0.6, r + 0.6, best);
}

half4 main(float2 fragCoord) {
    float activeEnergy = uLoading > 0.5 ? 0.92 : max(0.28, uBoost);
    float pA = fract(uTime / 5.4);
    float uA = clamp(pA / 0.72, 0.0, 1.0);
    float winA = pow(max(sin(PI * uA), 0.0), 0.75);
    float cA = mix(-1.3, 1.3, smoothstep(0.0, 1.0, uA));
    float shift = uPitch * 0.14 * (0.7 + 0.7 * activeEnergy);

    float eC = 0.0, eL = 0.0, eR = 0.0;
    float covC = dotCov(fragCoord, uPitch, float2(0.0), activeEnergy, cA, winA, eC);
    float covL = dotCov(fragCoord, uPitch, float2(shift, shift * 0.25), activeEnergy, cA, winA, eL);
    float covR = dotCov(fragCoord, uPitch, float2(-shift, -shift * 0.25), activeEnergy, cA, winA, eR);

    if (uDark > 0.5) {
        float3 col = float3(0.51, 0.88, 1.0) * (covL * eL * 0.26)
                   + uTertiary * (covR * eR * 0.25)
                   + float3(0.94, 0.96, 1.0) * (covC * eC * 0.42);
        float a = clamp(max(max(covL * eL * 0.28, covR * eR * 0.26), covC * eC * 0.44), 0.0, 1.0);
        return half4(half3(col), half(a));
    } else {
        float3 col = uPrimary * (covL * eL * 0.26) + uTertiary * (covR * eR * 0.18);
        float a = clamp(max(covL * eL * 0.28, covR * eR * 0.20), 0.0, 1.0);
        return half4(half3(col), half(a));
    }
}
"""
