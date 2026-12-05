package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The enter / exit choreography and the per-window layouts (docs/FOCUS-V15.md). */
class FocusInkTransitionTest {

    @Test
    fun should_beTheAppCoverAtRest_andTheFullStageInFocus() {
        val rest = focusTransition(0f, 2.625f, 1080f, 2400f)
        assertEquals(0f, rest.melt, 0f)
        assertEquals(0f, rest.lyricsAlpha, 0f)
        assertEquals(16f * 2.625f, rest.cornerPx, 1e-4f)
        // nothing of the pool outside the cover: no reach, no wobble
        assertEquals(0f, rest.reveal[0], 0f)
        assertEquals(0f, rest.reveal[1], 0f)
        val focus = focusTransition(1f, 2.625f, 1080f, 2400f)
        assertEquals(1f, focus.melt, 0f)
        assertEquals(1f, focus.lyricsAlpha, 0f)
        assertEquals(0f, focus.cornerPx, 0f)
        assertTrue(focus.reveal[0] >= 1e5f)
    }

    @Test
    fun should_moveMonotonically_soExitIsEnterInReverse() {
        var prev = focusTransition(0f, 2f, 800f, 1800f)
        for (i in 1..100) {
            val t = focusTransition(i / 100f, 2f, 800f, 1800f)
            assertTrue(t.melt >= prev.melt && t.lyricsAlpha >= prev.lyricsAlpha && t.cornerPx <= prev.cornerPx)
            assertTrue(t.reveal[0] >= prev.reveal[0])
            prev = t
        }
        // the ink lyrics come in over e .20 → .65, overlapping the app list's exit (0 → .35)
        assertEquals(0f, focusTransition(0.20f, 2f, 800f, 1800f).lyricsAlpha, 1e-6f)
        assertTrue(focusTransition(0.30f, 2f, 800f, 1800f).lyricsAlpha > 0.05f)
        assertEquals(1f, focusTransition(0.65f, 2f, 800f, 1800f).lyricsAlpha, 1e-6f)
    }

    @Test
    fun should_keepThePhoneFullBleed_andTheLyricsRoomOnNearSquareWindows() {
        val phone = focusStageGeometry(412f, 915f, false, 28f, 356f, 694f, 813f, Float.NaN, Float.NaN, 0f, 0f)
        assertTrue(phone.coverFull.contentEquals(floatArrayOf(0f, 0f, 412f, 412f)))
        assertEquals(495f, phone.frame.winTop, 0.5f)
        assertTrue(phone.layout.edges.contentEquals(floatArrayOf(0f, 0f, 0f, 1f)))
        assertEquals(null, phone.spine)
        // an unfolded Fold: the cover top-left, big (owner, round 6: at least ~82 % of the width) with the
        // spine in the strip on its right; two lyric lines and the title below; right and bottom dissolve
        val square = focusStageGeometry(690f, 840f, false, 24f, 642f, 640f, 760f, Float.NaN, Float.NaN, 0f, 0f)
        val side = square.coverFull[2]
        assertTrue("cover $side ≥ 82 % of 690", side >= 0.82f * 690f)
        assertEquals(0f, square.coverFull[0], 0f)
        assertTrue(square.layout.edges.contentEquals(floatArrayOf(0f, 0f, 1f, 1f)))
        val spine = square.spine!!
        assertTrue("spine right of the cover", spine[0] >= side + FocusSpineGap - 0.5f && spine[0] + spine[2] <= 690f)
        assertTrue("spine along the cover", spine[1] >= 0f && spine[1] + spine[3] <= side)
        assertTrue("two lines fit above the title", square.frame.winBottom - square.frame.winTop >= 2 * 38.4f + 13f)
        assertEquals(0, square.frame.ahead)
        // a short phone keeps the centred half-height cover and every upcoming line
        val short = focusStageGeometry(475f, 751f, false, 24f, 427f, 600f, 690f, Float.NaN, Float.NaN, 0f, 0f)
        assertEquals((475f - 375.5f) / 2f, short.coverFull[0], 0.5f)
        assertEquals(null, short.spine)
        assertEquals(Int.MAX_VALUE, short.frame.ahead)
    }

    @Test
    fun should_putTheCoverTopLeftAndTheLyricsRight_inTwoColumns() {
        val g = focusStageGeometry(1280f, 800f, true, 724f, 480f, Float.NaN, Float.NaN, 150f, 716f, 600f, 600f)
        // the cover top-left as the app has it; no spine strip — the About facts sit under the cover
        // (owner, round 6), the lyrics in the right column
        assertTrue(g.coverFull.contentEquals(floatArrayOf(0f, 0f, 600f, 600f)))
        assertEquals(null, g.spine)
        val about = g.about!!
        assertTrue(about[1] >= 600f && about[0] + about[2] <= 600f)
        assertEquals(724f, g.frame.lyricX, 0f)
        assertEquals(-1f, g.layout.dir, 0f)
        assertTrue(g.layout.general)
        // never under the lyrics
        val tight = focusStageGeometry(1000f, 800f, true, 520f, 440f, Float.NaN, Float.NaN, 150f, 716f, 700f, 700f)
        assertTrue(tight.coverFull[2] <= 520f - 24f)
    }
}
