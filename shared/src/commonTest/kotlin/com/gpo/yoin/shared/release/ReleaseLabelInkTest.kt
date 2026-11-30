package com.gpo.yoin.shared.release

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The plain release labels' ink on a cover's band, and their joining (owner 2026-11-29). */
class ReleaseLabelInkTest {

    @Test
    fun should_keepThreeToOne_when_theBandIsAnyColour() {
        var least = Float.MAX_VALUE
        for (r in 0..255 step 15) for (g in 0..255 step 15) for (b in 0..255 step 15) {
            val ink = ReleaseMarkRules.bandLabelInk((r shl 16) or (g shl 8) or b)
            least = minOf(least, ink.contrast)
            val alpha = if (ink.light) ReleaseMarkRules.BAND_LABEL_LIGHT_ALPHA else ReleaseMarkRules.BAND_LABEL_DARK_ALPHA
            assertEquals(alpha, ink.alpha)
        }
        assertTrue(least >= ReleaseMarkRules.BAND_LABEL_MIN_CONTRAST, "least contrast $least")
    }

    @Test
    fun should_takeWhite_onMidAndDarkShapes_andBlack_onBrightOnes() {
        assertTrue(ReleaseMarkRules.bandLabelInk(0x856B55).light, "brown")
        assertTrue(ReleaseMarkRules.bandLabelInk(0x273353).light, "navy")
        assertTrue(!ReleaseMarkRules.bandLabelInk(0xE0C138).light, "yellow")
        assertTrue(!ReleaseMarkRules.bandLabelInk(0xD9E3F8).light, "light fallback")
    }

    @Test
    fun should_joinWithAMiddleDot_andLeaveOutBlanks() {
        assertEquals("EP · Single · 全景声", ReleaseMarkRules.joinLabels(listOf("EP", "Single", "全景声")))
        assertEquals("全景声", ReleaseMarkRules.joinLabels(listOf(null, " 全景声 ", "")))
        assertEquals(null, ReleaseMarkRules.joinLabels(listOf(" ", null)))
    }
}
