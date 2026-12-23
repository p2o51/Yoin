package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ground under the title, the artist and the About facts: dark type never sinks into a cover's dark foot. */
class FocusTextGroundTest {

    private val black = doubleArrayOf(.025, .035, .055)

    private fun mix(a: Rgb, b: Rgb, t: Double) = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }

    /** The shader's textGround at the middle of the type (its reach at 1), on [under]. */
    private fun carried(under: Rgb, paper: Rgb, ink: Rgb): Rgb {
        val need = focusTextNeed(ink)
        val ground = focusPaperAt(paper, need * 1.15, dark = false)
        fun lum(c: Rgb) = .2126 * c[0] * c[0] + .7152 * c[1] * c[1] + .0722 * c[2] * c[2]
        val t = ((focusGroundLum(need) - lum(under)) / maxOf(lum(ground) - lum(under), .001)).coerceIn(0.0, 1.0)
        return DoubleArray(3) { Math.sqrt(under[it] * under[it] * (1 - t) + ground[it] * ground[it] * t) }
    }

    @Test
    fun should_carryTheFaintestType_onAnyLightPaperAndAnyFoot() {
        val steps = 0..255 step 51
        val feet = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> doubleArrayOf(r / 255.0, g / 255.0, b / 255.0) } } }
        for (paper in feet.filter { relativeLuminance(it) >= .18 }) {
            val ink = mix(mix(black, paper, .085), paper, .16)
            for (foot in feet) {
                val under = carried(foot, paper, ink)
                val contrast = (relativeLuminance(under) + .05) / (relativeLuminance(ink) + .05)
                assertTrue("paper ${paper.toList()}, foot ${foot.toList()}: $contrast", contrast >= 4.5)
            }
        }
    }

    @Test
    fun should_leaveAGroundThatCarriesTheTypeAlone() {
        val paper = doubleArrayOf(.92, .88, .80)
        val ink = mix(mix(black, paper, .085), paper, .16)
        for (foot in listOf(paper, doubleArrayOf(.78, .60, .55), doubleArrayOf(.62, .66, .70), doubleArrayOf(1.0, 1.0, 1.0))) {
            assertArrayEquals(foot, carried(foot, paper, ink), 1e-6)
        }
    }

    @Test
    fun should_takeInTheAboutFactsAsTheyShow_andRunOffTheWindow() {
        fun at(shown: Float, left: Float = 24f) = focusTextGround(left, 560f, 617f, 180f, 512f to 260f, shown, 841f, 1f, black)!!
        assertEquals(560f, at(0f).top, 0f)
        assertEquals(204f, at(0f).right, 0f)
        assertEquals(536f, at(.5f).top, 0.01f)
        assertEquals(512f, at(1f).top, 0f)
        assertEquals(284f, at(1f).right, 0f)
        assertTrue("no end of it at the side it stands at, or at the foot", at(1f).left < -200f && at(1f).bottom > 841f)
        val far = at(1f, left = 560f)
        assertEquals(560f, far.left, 0f)
        assertTrue(far.right > 1041f)
        assertNull(focusTextGround(Float.NaN, 560f, 617f, 180f, null, 0f, 841f, 1f, black))
        assertNotEquals(at(0f).signature(), at(.5f).signature())
    }
}
