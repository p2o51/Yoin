package com.gpo.yoin.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.gpo.yoin.shared.palette.Palette
import kotlin.math.abs
import kotlin.math.roundToInt

/** The colours a cover's seed pass is quantised to (Android's CoverSeedExtractor, the desktop's CoverImages). */
const val CoverSeedColorCount = 16

/** The album's colour in [palette]: vivid first, then dominant, then muted. */
fun coverSeedSwatch(palette: Palette): Palette.Swatch? = palette.vibrantSwatch
    ?: palette.dominantSwatch
    ?: palette.mutedSwatch

data class ExpressiveBackdropColors(
    val baseColor: Color,
    val accentColor: Color,
    /**
     * `true` if `baseColor` / `accentColor` came from palette extraction on
     * the source image; `false` if they are still (or stuck on) the caller-
     * supplied fallback (image not yet loaded, palette found no significant
     * swatch, or extraction is still deferred by the caller's scroll gate).
     *
     * Callers that want to *render* the extracted colors but fall back to a
     * neutral surface when extraction failed (AlbumDetail / PlaylistDetail
     * pass `null` to `ExpressivePageBackground` in that case) should gate
     * on this flag — otherwise the animated transition from fallbackAccent
     * to extracted accent lerps them indistinguishably from
     * `surfaceContainer` on specifically the "no palette resolved" path,
     * which surfaced as "a lot of albums don't look tinted".
     */
    val isResolvedFromPalette: Boolean = false,
)

/** The unfiltered read's colour count — only for covers the seed pass finds no colour in. */
private const val BackdropFallbackColorCount = 12

/**
 * How far (HSL hue degrees) the accent may sit from the base. Dark mode inks
 * with the accent and light mode with the base, so the two must read as the
 * album's one colour (the Memories accent window, 2026-10-05).
 */
const val BackdropAccentHueWindow = 45f

/** Below this HSL saturation a colour has no hue worth matching (greys, near-whites). */
const val BackdropAccentGreyBelow = 0.12f

/** With no swatch in the base's family, the accent is the toned base lifted by this much lightness. */
private const val BackdropAccentLift = 0.18f

/**
 * A cover's backdrop colours, read off the cover the way Now Playing reads it
 * (owner, 2026-10-05: a blue cover showed earth-yellow where Now Playing was
 * right). The base is the playback theme's seed — [coverSeedSwatch] of the
 * 16-colour pass with Palette's default filter (no near-black, near-white or
 * skin-tone "I line" swatches), vibrant → dominant → muted — toned for a
 * backdrop. The accent is the first light / vivid swatch of the same pass in
 * the base's hue family, else the base lifted.
 *
 * What it replaced read a 12-colour pass with `clearFilters()`, which let a
 * cover's skin / ochre band through: a blue cover with a tan ring got a tan
 * accent (dark-mode ratings and inks), and a navy cover with a face on it a
 * tan base. That pass survives only for covers the seed pass finds nothing in
 * (an all-sepia or tan cover, or only near-black and near-white), where Now
 * Playing has no colour either and the card should still wear its cover.
 */
fun readBackdropColors(palette: (maximumColorCount: Int, filters: List<Palette.Filter>) -> Palette): ExpressiveBackdropColors? {
    val filtered = palette(CoverSeedColorCount, listOf(Palette.DEFAULT_FILTER))
    coverSeedSwatch(filtered)?.let { seed ->
        return backdropColorsFrom(Color(seed.rgb), filtered.accentCandidates())
    }
    val unfiltered = palette(BackdropFallbackColorCount, emptyList())
    val swatch = unfiltered.vibrantSwatch
        ?: unfiltered.dominantSwatch
        ?: unfiltered.mutedSwatch
        ?: unfiltered.darkVibrantSwatch
        ?: return null
    return backdropColorsFrom(Color(swatch.rgb), unfiltered.accentCandidates())
}

/** The accent's candidates, best first: light / vivid swatches before muted ones. */
private fun Palette.accentCandidates(): List<Color> = listOfNotNull(
    lightVibrantSwatch,
    vibrantSwatch,
    lightMutedSwatch,
    mutedSwatch,
).map { swatch -> Color(swatch.rgb) }

/**
 * The backdrop colours for a cover whose colour is [seed]: the toned seed as
 * the base; as the accent the first of [accentCandidates] in the seed's hue
 * family ([BackdropAccentHueWindow]), toned — or, when that is the seed itself
 * or none qualifies, the base lifted by [BackdropAccentLift].
 */
fun backdropColorsFrom(seed: Color, accentCandidates: List<Color>): ExpressiveBackdropColors {
    val baseColor = toneBackdropBase(seed)
    val picked = accentCandidates.firstOrNull { candidate -> inBackdropHueFamily(seed, candidate) }
    val accentSource = if (picked == null || picked.toArgb() == seed.toArgb()) {
        lighten(baseColor, BackdropAccentLift)
    } else {
        picked
    }
    return ExpressiveBackdropColors(
        baseColor = baseColor,
        accentColor = toneBackdropAccent(accentSource),
        isResolvedFromPalette = true,
    )
}

/** Whether [candidate] reads as [seed]'s colour: within the hue window, or either is a grey. */
fun inBackdropHueFamily(seed: Color, candidate: Color): Boolean {
    val a = hsl(seed)
    val b = hsl(candidate)
    if (a[1] < BackdropAccentGreyBelow || b[1] < BackdropAccentGreyBelow) return true
    val distance = abs(a[0] - b[0]) % 360f
    return minOf(distance, 360f - distance) <= BackdropAccentHueWindow
}

fun toneBackdropBase(color: Color): Color {
    val hsl = hsl(color)
    hsl[1] = (hsl[1] * 0.82f).coerceIn(0.18f, 0.78f)
    hsl[2] = (hsl[2] * 0.72f + 0.12f).coerceIn(0.24f, 0.62f)
    return Color(hslToArgb(hsl))
}

private fun toneBackdropAccent(color: Color): Color {
    val hsl = hsl(color)
    hsl[1] = (hsl[1] * 1.08f).coerceIn(0.24f, 0.92f)
    hsl[2] = (hsl[2] + 0.14f).coerceIn(0.36f, 0.82f)
    return Color(hslToArgb(hsl))
}

private fun lighten(color: Color, amount: Float): Color {
    val hsl = hsl(color)
    hsl[2] = (hsl[2] + amount).coerceIn(0f, 1f)
    return Color(hslToArgb(hsl))
}

private fun hsl(color: Color): FloatArray = Palette.rgbToHsl(color.toArgb())

/** Opaque ARGB of [hsl] (hue 0..360, saturation and lightness 0..1): androidx ColorUtils.HSLToColor, bit for bit. */
fun hslToArgb(hsl: FloatArray): Int {
    val h = hsl[0]
    val s = hsl[1]
    val l = hsl[2]
    val c = (1f - abs(2 * l - 1f)) * s
    val m = l - 0.5f * c
    val x = c * (1f - abs((h / 60f % 2f) - 1f))
    val (r, g, b) = when (h.toInt() / 60) {
        0 -> Triple(c + m, x + m, m)
        1 -> Triple(x + m, c + m, m)
        2 -> Triple(m, c + m, x + m)
        3 -> Triple(m, x + m, c + m)
        4 -> Triple(x + m, m, c + m)
        5, 6 -> Triple(c + m, m, x + m)
        else -> Triple(0f, 0f, 0f)
    }
    fun channel(value: Float) = (255 * value).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}
