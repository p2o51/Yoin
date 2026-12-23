package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ground under the title, the artist and the About facts: dark type never sinks into a dark foot, nor light type into a bright one. */
class FocusTextGroundTest {

    private val black = doubleArrayOf(.025, .035, .055)

    private fun mix(a: Rgb, b: Rgb, t: Double) = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }

    /** The shader's textGround at the middle of the type (its reach at 1), on [under]. */
    private fun carried(under: Rgb, paper: Rgb, ink: Rgb, dark: Boolean = false): Rgb {
        val need = focusTextNeed(ink, dark)
        val ground = focusTextPaper(paper, need, dark)
        fun lum(c: Rgb) = .2126 * c[0] * c[0] + .7152 * c[1] * c[1] + .0722 * c[2] * c[2]
        if (dark) {
            val low = focusGroundLum(need) * .7
            if (lum(under) <= low) return under
            val aim = focusGroundLum(need) * (1 - .3 * Math.pow(low / lum(under), 2.33))
            val d = ((lum(under) - aim) / maxOf(lum(under) - lum(ground), .001)).coerceIn(0.0, 1.0)
            return DoubleArray(3) { Math.sqrt(under[it] * under[it] * (1 - d) + ground[it] * ground[it] * d) }
        }
        val top = focusGroundLum(need) * 1.3
        if (lum(under) >= top) return under
        val want = focusGroundLum(need) * (1 + .3 * Math.pow(lum(under) / top, 4.33))
        val t = ((want - lum(under)) / maxOf(lum(ground) - lum(under), .001)).coerceIn(0.0, 1.0)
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
    fun should_carryTheFaintestLightType_onAnyDarkPaperAndAnyFoot() {
        val steps = 0..255 step 51
        val feet = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> doubleArrayOf(r / 255.0, g / 255.0, b / 255.0) } } }
        // the dim ink of light type (FocusInkPalette), warm and cool
        for (ink in listOf(doubleArrayOf(.84, .82, .79), doubleArrayOf(.79, .82, .87))) {
            for (paper in feet.filter { relativeLuminance(it) < .18 }) {
                for (foot in feet) {
                    val under = carried(foot, paper, ink, dark = true)
                    val contrast = (relativeLuminance(ink) + .05) / (relativeLuminance(under) + .05)
                    assertTrue("paper ${paper.toList()}, foot ${foot.toList()}: $contrast", contrast >= 4.5)
                }
            }
        }
    }

    @Test
    fun should_leaveADarkGroundAlone_andKeepItsShading_underLightType() {
        val paper = doubleArrayOf(.12, .16, .34)
        val ink = doubleArrayOf(.84, .82, .79)
        val navy = doubleArrayOf(.10, .12, .24)
        assertArrayEquals(navy, carried(navy, paper, ink, dark = true), 1e-6)
        var last = 0.0
        for (k in 0..100) {
            val l = relativeLuminance(carried(doubleArrayOf(k / 100.0, k / 100.0, k / 100.0), paper, ink, dark = true))
            assertTrue("grey $k: $last to $l", l >= last - 0.004)
            last = l
        }
    }

    @Test
    fun should_leaveAGroundThatCarriesTheTypeAlone() {
        val paper = doubleArrayOf(.92, .88, .80)
        val ink = mix(mix(black, paper, .085), paper, .16)
        for (foot in listOf(paper, doubleArrayOf(.95, .78, .74), doubleArrayOf(.80, .84, .90), doubleArrayOf(1.0, 1.0, 1.0))) {
            assertArrayEquals(foot, carried(foot, paper, ink), 1e-6)
        }
    }

    @Test
    fun should_keepTheInksShading_underTheType() {
        val paper = doubleArrayOf(.92, .88, .80)
        val ink = mix(mix(black, paper, .085), paper, .16)
        var last = 0.0
        for (k in 0..100) {
            val l = relativeLuminance(carried(doubleArrayOf(k / 100.0, k / 100.0, k / 100.0), paper, ink))
            assertTrue("grey $k: $last to $l", l >= last - 0.004)
            last = l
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

    @Test
    fun should_takeInTheTimesOverTheTitle_whileTheControlsShow() {
        fun at(shown: Float, times: Pair<Float, Float> = 480f to 500f) =
            focusTextGround(24f, 560f, 617f, 180f, 512f to 260f, 1f - shown, 1280f, 1f, black, times = times, timesShown = shown)!!
        assertEquals(480f, at(1f).top, 0f)
        assertEquals(524f, at(1f).right, 0f)
        // the facts, which make room for the controls, have it to themselves at ease
        assertEquals(512f, at(0f).top, 0f)
        assertEquals(284f, at(0f).right, 0f)
        // times under the title are on its ground already: it is only as wide as they are
        assertEquals(560f, at(1f, 640f to 500f).top, 0f)
        assertEquals(524f, at(1f, 640f to 500f).right, 0f)
    }

    @Test
    fun should_endShortOfTheCover_whenItStandsBesideTheTitle() {
        fun at(beside: Float) = focusTextGround(24f, 740f, 800f, 300f, null, 0f, 1280f, 1f, black, beside = beside)!!
        // the reach is 150 dp / thinning: across a whole foot above it, not onto a picture 150 dp away
        assertTrue(150f / at(0f).thinning > 400f)
        assertTrue(150f / at(1f).thinning <= 100f)
        assertNotEquals(at(0f).signature(), at(1f).signature())
    }

    @Test
    fun should_carryTheFactsBesideTheCover_onlyWhileTheyShow() {
        fun at(shown: Float, aside: FloatArray? = floatArrayOf(533f, 8f, 577f, 512f)) =
            focusTextGround(24f, 740f, 800f, 300f, null, 0f, 701f, 1f, black, aside, shown)!!
        assertArrayEquals(floatArrayOf(533f, 8f, 577f, 512f), at(1f).aside, 0f)
        assertEquals(1f, at(1f).asideShown, 0f)
        assertEquals(0f, at(1f, aside = null).asideShown, 0f)
        assertNotEquals(at(0f).signature(), at(1f).signature())
        assertNotEquals(at(1f).signature(), at(1f, aside = null).signature())
    }

    @Test
    fun should_standUnderTheFactsOwnLetters_notTheWholeStrip() {
        val strip = floatArrayOf(533f, 8f, 44f, 512f)
        assertArrayEquals(floatArrayOf(546f, 430f, 564f, 500f), focusSpineInk(strip, 70f), 0f)
        // one that pans is as long as the strip shows of it
        assertEquals(28f, focusSpineInk(strip, 900f)[1], 0f)
    }

    @Test
    fun should_lightAPaperInItsOwnHue() {
        val ochre = doubleArrayOf(.715, .53, .261)
        val lit = focusPaperLit(ochre, .38)
        assertEquals(.38, relativeLuminance(lit), 0.002)
        assertEquals(ochre[2] / ochre[0], lit[2] / lit[0], 1e-6)
        // one that is light enough stays; one with a full channel thins
        assertArrayEquals(doubleArrayOf(.9, .86, .78), focusPaperLit(doubleArrayOf(.9, .86, .78), .4), 1e-9)
        assertEquals(.6, relativeLuminance(focusPaperLit(doubleArrayOf(1.0, .5, .4), .6)), 0.002)
    }
}
