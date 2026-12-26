package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The enter / exit choreography and the per-window layouts (docs/FOCUS-V15.md). */
class FocusInkTransitionTest {

    private val rest = floatArrayOf(24f, 110f, 300f, 300f)
    private val full = floatArrayOf(0f, 0f, 412f, 412f)

    @Test
    fun should_beTheAppCardAtRest_andFocusAtOne() {
        val at0 = focusEntry(0f)
        assertEquals(0f, at0.geo, 0f)
        assertEquals(0f, at0.melt, 0f)
        assertEquals(0f, at0.fray, 0f)
        assertTrue(focusEntryRect(rest, full, at0).contentEquals(rest))
        val at1 = focusEntry(1f)
        assertFalse(at1.on)
        assertEquals(1f, at1.geo, 1e-6f)
        assertEquals(1f, at1.melt, 0f)
        assertEquals(0f, at1.soak, 1e-5f)
        assertEquals(0f, at1.spin, 1e-6f)
        assertEquals(0f, at1.stir, 1e-5f)
        assertTrue(focusEntryRect(rest, full, at1).contentEquals(full))
    }

    @Test
    fun should_runScriptA_inItsOrder() {
        fun at(sec: Double) = focusEntry((sec / FocusEntryRefSec).toFloat())
        // 0. touching the water: the card only yields (inward, down) and the chrome / list go early
        val sink = at(0.14)
        val r = focusEntryRect(rest, full, sink)
        assertTrue(r[2] < rest[2] && r[1] > rest[1])
        assertEquals(1f, at(0.30).chrome, 1e-6f)
        // the app's list stays until the ink lines are surfacing
        assertEquals(1f, at(0.5 * FocusEntryRefSec).oldLyrics, 1e-6f)
        assertEquals(0f, at(0.05).oldLyrics, 1e-6f)
        // 1. the melt runs ahead of the geometry; the corners have frayed before the sinking is half done
        assertTrue(at(0.6).melt > at(0.6).geo)
        assertEquals(1f, at(0.45).fray, 1e-6f)
        // 2. one ease (round 7c): no fast start (the first .12 s moves the cover under 2 %), a soak wave
        assertTrue(at(0.12).geo < 0.02f)
        assertEquals(1f, at(0.35 * FocusEntryRefSec).soak, 0.01f)
        assertEquals(0f, at(0.08).soak, 1e-4f)
        // the colour ink behind the damp front, both from the cover's edges
        for (k in 1..19) {
            val en = focusEntry(k / 20f)
            val f = focusEntryFronts(en, focusEntryRect(rest, full, en), 412f, 915f)
            assertTrue("damp ahead of ink at ${k / 20f}", f[0] >= f[1])
        }
        // 3. the lines: the current one first, its neighbours .105 s apart
        val en = at(0.45)
        assertTrue(en.lyr(0) > en.lyr(1) && en.lyr(1) > en.lyr(2))
        assertEquals(at(0.45).lyr(0), at(0.45 + 0.06 * FocusEntryRefSec).lyr(1), 1e-4f)
        // the app's list and the ink lines cross (no empty beat): both partly there somewhere in between
        assertTrue((1..99).any { k -> val x = focusEntry(k / 100f); x.oldLyrics in 0.2f..0.8f && x.lyr(0) in 0.2f..0.8f })
    }

    @Test
    fun should_moveMonotonically_soExitIsEnterInReverse() {
        var prev = focusEntry(0f)
        for (i in 1..200) {
            val en = focusEntry(i / 200f)
            assertTrue(en.melt >= prev.melt - 1e-6f && en.geo >= prev.geo - 1e-6f && en.ink >= prev.ink - 1e-6f && en.damp >= prev.damp - 1e-6f)
            prev = en
        }
    }

    @Test
    fun should_drawTheInkBackEvenly_when_leaving() {
        fun fronts(e: Float): FloatArray {
            val en = focusEntry(e, outward = true)
            return focusEntryFronts(en, focusEntryRect(rest, full, en), 412f, 915f)
        }
        val both = (0..100).map { fronts(it / 100f) }
        both.forEachIndexed { i, f -> assertTrue("damp ahead of ink at $i", f[0] >= f[1]) }
        val steps = both.zipWithNext { a, b -> b[1] - a[1] }
        assertTrue("one way: $steps", steps.all { it >= 0f })
        assertTrue("no leap: ${steps.max()} of ${steps.average()}", steps.max() < 1.6f * steps.average())
        // Both ends are the entry's own.
        assertEquals(focusEntry(1f).ink, focusEntry(1f, outward = true).ink, 0f)
        assertEquals(0f, focusEntry(0f, outward = true).ink, 0f)
    }

    @Test
    fun should_surfaceALineWithTheInk_butNeverWaitForAFarFront() {
        val line = FocusLineState(
            index = 3, rel = 0, cur = 1f, scale = 1f, y = 500f, yCenter = 520f, soak = 0f, start = 0f, entry = 0f,
            opacityIn = 1f, advX = 0f, advY = 0f, exitOn = false, trackEntry = false, tone = 0f, pos = 0f,
        )
        // early: the line waits for the colour ink
        val early = focusEntry(0.24f)
        val cover = focusEntryRect(rest, full, early)
        val foot = cover[1] + cover[3]
        assertEquals(0f, focusEntryLines(listOf(line), early, cover, inkFront = 0f, dir = 1f).single().entryOp, 1e-6f)
        assertTrue(focusEntryLines(listOf(line), early, cover, inkFront = 520f - foot + 200f, dir = 1f).single().entryOp > 0f)
        // later: it comes up wherever it is, even where the front hasn't got to (two columns' far column)
        val later = focusEntry(0.5f)
        val far = focusEntryLines(listOf(line), later, focusEntryRect(rest, full, later), inkFront = 0f, dir = 1f).single()
        assertTrue(far.entryOp > 0.5f && far.entry > 0f)
    }

    @Test
    fun should_alignPortraitAboutWithTheArtistAfterPlacement() {
        assertEquals(null, focusPortraitAbout(Float.NaN, 800f, 400f))
        assertEquals(null, focusPortraitAbout(44f, Float.NaN, 400f))
        val rect = focusPortraitAbout(44f, 800f, 400f)!!
        assertEquals(44f, rect[0], 0f)
        assertEquals(312f, rect[2], 0f)
        assertEquals(792f, rect[3], 0f)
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
        // as many lines as fit: they may run on down to the title (the transport's cut clears the controls)
        assertTrue(square.frame.emergeAt in square.frame.winTop + 80f..760f)
        // a short phone keeps the centred half-height cover and every upcoming line
        val short = focusStageGeometry(475f, 751f, false, 24f, 427f, 600f, 690f, Float.NaN, Float.NaN, 0f, 0f)
        assertEquals((475f - 375.5f) / 2f, short.coverFull[0], 0.5f)
        assertEquals(null, short.spine)
        assertEquals(Int.MAX_VALUE, short.frame.ahead)
    }

    @Test
    fun should_keepTheLyricsOffTheCover_when_theCoverIsSetDown() {
        for ((w, h) in listOf(411f to 914f, 427f to 952f, 360f to 640f, 480f to 1066f, 800f to 1280f)) {
            val inset = 0.05f * h
            val top = h * 0.48f
            val g = focusStageGeometry(w, h, false, 24f, w - 48f, h - 220f, h - 110f, top, h - 230f, 0f, 0f, inset)
            val foot = g.coverFull[1] + g.coverFull[3] + inset
            val f = g.frame
            assertTrue("$w x $h: the line just sung (${f.winTop}) clears the cover's foot ($foot)", f.winTop >= foot + FocusBigCoverLyricGap)
            assertEquals("$w x $h: a leaving line is gone at the foot", foot, f.topGone, 4.01f)
            assertTrue("$w x $h: the line just sung is whole", f.topGone < f.winTop)
            // a short phone's lyrics keep their half: the current line must still clear the controls
            if (w < FocusSpineMinWindow && w > h / 2f) assertEquals("$w x $h", h / 2f, foot, 0.01f)
        }
    }

    @Test
    fun should_leaveAirBetweenTheCoverAndTheLyrics_when_theWindowIsNearSquare() {
        // one column: the two lines keep their place, the cover gives them the air
        val square = focusStageGeometry(701f, 841f, false, 24f, 653f, 593f, 737f, 412f, Float.NaN, 0f, 0f, 42.05f)
        assertEquals(587f, square.frame.winTop, 0.01f)
        assertEquals(520.95f, square.coverFull[2], 0.01f)
        assertEquals(FocusCoverLyricGap, square.frame.winTop - square.coverFull[3] - 42.05f, 0.01f)
        assertTrue("a leaving line is gone off the cover", square.frame.topGone >= square.coverFull[3] + 42.05f)
        // two columns: the cover ends before them
        for ((w, h, left, width) in listOf(
            listOf(841f, 701f, 438f, 355f), listOf(800f, 840f, 480f, 272f), listOf(690f, 720f, 384f, 258f), listOf(1000f, 800f, 520f, 440f),
        )) {
            val g = focusStageGeometry(w, h, true, left, width, Float.NaN, Float.NaN, 40f, h - 90f, 300f, 300f)
            assertTrue("$w x $h: ${g.coverFull[2]} to ${g.frame.lyricX}", g.coverFull[2] <= g.frame.lyricX - FocusCoverLyricGap + 0.01f)
            // (its ink runs on past its edge: that ends before them too)
            if (w / h <= 1.3f) assertTrue("$w x $h: the ink of ${g.coverFull[2]}", g.coverFull[2] * 1.13f <= g.frame.lyricX - 11.9f)
        }
        // from near-square to a tablet's shape the cover grows without a step
        var wide = focusStageGeometry(1000f, 800f, true, 520f, 440f, Float.NaN, Float.NaN, 40f, 710f, 300f, 300f)
        for (w in 1001..1300) {
            val g = focusStageGeometry(w.toFloat(), 800f, true, w * 0.52f, w * 0.44f, Float.NaN, Float.NaN, 40f, 710f, 300f, 300f)
            assertTrue("$w: ${wide.coverFull[2]} to ${g.coverFull[2]}", abs(g.coverFull[2] - wide.coverFull[2]) <= 2.5f)
            wide = g
        }
        // growing the window never makes the air, or the cover, jump
        var last = focusStageGeometry(700f, 780f, false, 24f, 652f, 536f, 680f, Float.NaN, Float.NaN, 0f, 0f, 39f)
        for (h in 781..1100) {
            val g = focusStageGeometry(700f, h.toFloat(), false, 24f, 652f, h - 244f, h - 100f, Float.NaN, Float.NaN, 0f, 0f, h * 0.05f)
            assertTrue("$h: cover ${last.coverFull[2]} to ${g.coverFull[2]}", abs(g.coverFull[2] - last.coverFull[2]) <= 2.01f)
            val gap = g.frame.winTop - g.coverFull[3] - h * 0.05f
            assertTrue("$h: $gap", gap in FocusBigCoverLyricGap - 0.01f..FocusCoverLyricGap + 0.01f)
            last = g
        }
    }

    @Test
    fun should_endTheCoversInkAtTheLyrics_inEveryTwoColumns() {
        for ((w, h, left, width) in listOf(
            listOf(640f, 360f, 316f, 300f), listOf(780f, 360f, 316f, 440f), listOf(914f, 411f, 326f, 564f), listOf(841f, 701f, 438f, 355f),
            listOf(1000f, 800f, 520f, 440f), listOf(1280f, 800f, 638f, 540f), listOf(1000f, 480f, 420f, 556f),
        )) {
            val g = focusStageGeometry(w, h, true, left, width, Float.NaN, Float.NaN, 40f, h - 90f, h * 0.6f, h * 0.6f)
            for (fade in listOf(0.2f, 0.4f, 0.9f)) {
                val reach = focusCoverReach(g.coverFull, g.layout, fade, 1f)
                assertTrue("$w x $h: ink to ${reach[0] + reach[2]}, lyrics from ${g.frame.lyricX}", reach[0] + reach[2] <= g.frame.lyricX + 8.01f)
                assertTrue("$w x $h: the cover itself is whole", reach[0] + reach[2] > g.coverFull[0] + g.coverFull[2])
            }
            // without lyrics there is nothing to end at
            assertTrue(focusFloatingLayout(g.layout, 1f, floatArrayOf(1f, 0f, 0f, 0f)).inkEnd > 2f * w)
        }
    }

    @Test
    fun should_fitTabletLyricsInsideTheRightMargin() {
        val width = focusWideLyricWidth(1200f, 800f, 590f)
        val tablet = focusStageGeometry(1200f, 800f, true, 570f, width, 0f, 0f, 72f, 740f, 500f, 500f)
        assertEquals(636f, tablet.frame.lyricX, 0.01f)
        assertEquals(1176f, tablet.frame.lyricX + width, 0.01f)
        assertEquals(480f, focusWideLyricWidth(862f, 400f, 480f), 0f)
    }

    @Test
    fun should_putTheCoverTopLeftAndTheLyricsRight_inTwoColumns() {
        val g = focusStageGeometry(1280f, 800f, true, 724f, 480f, Float.NaN, Float.NaN, 150f, 716f, 600f, 600f)
        // Scale from the top left, keeping the current line near 40% of the height.
        assertTrue(g.coverFull.contentEquals(floatArrayOf(0f, 0f, 608f, 608f)))
        assertEquals(null, g.spine)
        val about = g.about!!
        assertTrue(about[1] < 608f && about[0] + about[2] <= 600f)
        assertEquals(724f, g.frame.lyricX, 0f)
        assertEquals(-1f, g.layout.dir, 0f)
        assertTrue(g.layout.general)
        // A narrower tablet ends the cover before the lyrics.
        val tight = focusStageGeometry(1000f, 800f, true, 520f, 440f, Float.NaN, Float.NaN, 150f, 716f, 700f, 700f)
        assertEquals((530f - FocusCoverLyricGap / 2f) / 1.13f, tight.coverFull[2], 0.01f)
        assertEquals(530f, tight.frame.lyricX, 0.01f)
        assertEquals(176f, tight.frame.winTop, 0.01f)
        assertEquals(716f, tight.frame.winBottom, 0.01f)
        assertEquals(3, tight.frame.history)
        val phone = focusStageGeometry(862f, 400f, true, 352f, 480f, 0f, 0f, 0f, 0f, 300f, 300f)
        assertEquals(300f, phone.coverFull[2], 0f)
        assertEquals(352f, phone.frame.lyricX, 0f)
        assertEquals(14f, phone.frame.winTop, 0f)
    }
}
