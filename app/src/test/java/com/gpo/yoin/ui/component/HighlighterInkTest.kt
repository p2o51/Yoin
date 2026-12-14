package com.gpo.yoin.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import hct.Hct
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The search highlighter's ink (owner 2026-12-03): the light theme's marker as it was, a dark tone of it in dark. */
class HighlighterInkTest {

    // Yoin's violet, the owner's screenshot's lime-tertiary room, a blue cover, a red cover, a grey-ish seed.
    private val seeds = listOf(0xFF6750A4.toInt(), 0xFF3B2F7A.toInt(), 0xFF1E88E5.toInt(), 0xFFC62828.toInt(), 0xFF7A7A70.toInt())

    @Test
    fun should_keepTertiaryContainer_when_themeIsLight() {
        seeds.forEach { seed ->
            val scheme = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = false)
            assertEquals(scheme.tertiaryContainer, searchHighlighterInk(scheme))
        }
    }

    @Test
    fun should_useDarkToneOfTheContainerReadableUnderOnSurface_when_themeIsDark() {
        seeds.forEach { seed ->
            val scheme = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = true)
            val ink = searchHighlighterInk(scheme)
            val inkHct = Hct.fromInt(ink.toArgb())
            val containerHct = Hct.fromInt(scheme.tertiaryContainer.toArgb())
            // A dark marker, not the bright container the dark scheme carries.
            assertEquals(DarkHighlighterTone, inkHct.tone, 1.0)
            assertTrue("ink darker than the container", ink.luminance() < scheme.tertiaryContainer.luminance())
            // Same hue as the light marker, so the two themes read as one pen (achromatic seeds have no hue to keep).
            if (containerHct.chroma > 8.0) assertTrue("hue kept", hueDistance(inkHct.hue, containerHct.hue) < 12.0)
            // The hit's own text (on-surface, and the muted subtitle ink) stays readable on it.
            assertTrue("onSurface on ink ≥ 4.5:1", contrast(scheme.onSurface, ink) >= 4.5)
            assertTrue("onSurfaceVariant on ink ≥ 3:1", contrast(scheme.onSurfaceVariant, ink) >= 3.0)
            assertTrue("better than on the container", contrast(scheme.onSurface, ink) > contrast(scheme.onSurface, scheme.tertiaryContainer))
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun hueDistance(a: Double, b: Double): Double = abs(a - b).let { min(it, 360.0 - it) }
}
