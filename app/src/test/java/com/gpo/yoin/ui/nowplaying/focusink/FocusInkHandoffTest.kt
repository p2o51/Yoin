package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

/**
 * Sample the same progress and pose that drive the on-device renderer at 120 Hz.
 */
class FocusInkHandoffTest {

    private val dt = 1 / 120.0
    private val restCover = floatArrayOf(24f, 110f, 300f, 300f)
    private val focusCover = floatArrayOf(52f, 70f, 308f, 308f)

    /** The app's stage settle spring: critically damped and stiff (settles in about a quarter second). */
    private fun appSpring(t: Double, from: Float, to: Float): Float {
        val w = 30.0
        return (to + (from - to) * (1 + w * t) * exp(-w * t)).toFloat()
    }

    /** The app cover's rect as its own layout animates (it is hidden by the stage; the stage latches its rest). */
    private fun appCoverAt(appFocus: Float) = FloatArray(4) { restCover[it] + (focusCover[it] - restCover[it]) * appFocus }

    private class Frame(val t: Double, val app: Float, val e: Float, val ho: FocusHandover, val cover: FloatArray, val en: FocusEntry)

    private val full = floatArrayOf(0f, 0f, 412f, 412f)

    private fun run(h: FocusInkHandoff, from: Float, to: Float, seconds: Double): List<Frame> {
        val out = ArrayList<Frame>()
        var t = 0.0
        while (t < seconds) {
            t += dt
            val app = appSpring(t, from, to)
            val e = h.step(app, dt, reduced = false, appCover = appCoverAt(app), appLyricsTop = 440f)
            val ho = focusHandover(e, artReady = true, hasLyrics = true, glyphsFailed = false, poolReady = true)
            val en = h.entry(reduced = false)
            out += Frame(t, app, e, ho, focusEntryRect(h.restCover!!, full, en), en)
        }
        return out
    }

    @Test
    fun should_sinkTheAppCardFromTheFirstFrame_neverGrowingFirst() {
        val h = FocusInkHandoff()
        h.step(0f, dt, false, appCoverAt(0f), 520f)
        assertTrue(h.restCover!!.contentEquals(restCover))
        val frames = run(h, 0f, 1f, 2.2)
        val first = frames.first()
        assertTrue("the stage draws on frame 1", first.ho.drawing)
        assertEquals("it owns the cover on frame 1", 1f, first.ho.coverOwned, 0f)
        for (i in 0 until 4) assertEquals("frame 1 cover = the app card", restCover[i], first.cover[i], 1f)
        for (f in frames) {
            if (f.app > 0.001f) assertEquals("the app's own focus cover never shows", 1f, f.ho.coverOwned, 0f)
            // touching the water: before the ink front opens the card only yields, inward and down
            if (f.t < 0.09) {
                assertTrue("never wider than the card at ${f.t}", f.cover[2] <= restCover[2] + 1e-3f)
                assertTrue("never above the card at ${f.t}", f.cover[1] >= restCover[1] - 1e-3f)
            }
        }
        // the app's lyric list is gone by the first third of a second
        assertTrue(frames.filter { it.t >= 0.33 }.all { it.ho.lyricsOwned >= 0.999f })
        // Cover reaches the edges first, leaving the ink a short tail to settle.
        val home = frames.first { it.e >= 1f }.t
        assertTrue("arrived at $home s", home in 0.52..0.60)
        assertTrue(frames.last().cover.contentEquals(full))
        // continuous: the cover never jumps more than a few dp a frame
        for (i in 1 until frames.size) {
            for (k in 0 until 4) assertTrue(kotlin.math.abs(frames[i].cover[k] - frames[i - 1].cover[k]) < 4f)
        }
    }

    @Test
    fun should_leaveFaster_runningTheScriptBack() {
        val h = FocusInkHandoff()
        h.step(0f, dt, false, appCoverAt(0f), 520f)
        run(h, 0f, 1f, 2.2)
        val back = run(h, 1f, 0f, 1.5)
        val lastDrawn = back.last { it.ho.drawing }
        for (i in 0 until 4) assertEquals(restCover[i], lastDrawn.cover[i], 2f)
        assertTrue(back.all { !it.ho.drawing || it.ho.coverOwned == 1f })
        // back to dry air on the stage's own settle spring, the cover moving from the first frame
        val gone = back.first { it.e <= 0f }.t
        assertTrue("left in $gone s", gone in 0.15..0.30)
        assertTrue("moving on frame 3", back[2].cover[2] < full[2] - 0.5f)
        // it is not a cut: the stage still draws after the app's spring has gone home
        val appHome = back.indexOfFirst { it.app < 0.01f }
        assertTrue(back[appHome].ho.drawing)
        assertFalse(back.last().ho.drawing)
    }

    @Test
    fun should_turnRoundMidWay_withoutASeam() {
        val h = FocusInkHandoff()
        h.step(0f, dt, false, appCoverAt(0f), 520f)
        val enter = run(h, 0f, 1f, 0.27)
        val turned = run(h, enter.last().app, 0f, 1.5)
        val all = enter + turned
        // one reversible progress: no frame moves it further than the exit's spring at its fastest (about 13 / s)
        for (i in 1 until all.size) {
            assertTrue(kotlin.math.abs(all[i].e - all[i - 1].e) <= dt.toFloat() * 14f)
        }
        assertFalse(turned.last().ho.drawing)
    }

    /** The exit's first frames can take 100 ms: they start it slowly, they don't throw it half-way home. */
    @Test
    fun should_moveNoFurther_when_anExitFrameIsLate() {
        fun first(seconds: Double): Float {
            val h = FocusInkHandoff()
            h.step(0f, dt, false, appCoverAt(0f), 520f)
            run(h, 0f, 1f, 2.2)
            return h.step(0f, seconds, false, appCoverAt(1f), 440f)
        }
        assertEquals(first(0.02), first(0.1), 0f)
        assertTrue("moved on at all", first(0.1) < 1f)
    }

    @Test
    fun should_neverShowTheLinesTwice_when_leaving() {
        for (i in 0..200) {
            val ho = focusHandover(i / 200f, true, true, false, true, outward = true)
            assertTrue("both at ${i / 200f}", minOf(ho.lyricsOwned, ho.listShown) < 0.15f)
        }
        assertEquals("in Focus the list is away", 0f, focusHandover(1f, true, true, false, true, outward = true).listShown, 0f)
        assertEquals("home, it is whole", 1f, focusHandover(0f, true, true, false, true, outward = true).listShown, 0f)
        assertEquals("no glyphs: the list stays", 1f, focusHandover(1f, true, true, true, true, outward = true).listShown, 0f)
        // on the way in the two cross as before
        val inward = focusHandover(0.3f, true, true, false, true)
        assertEquals(1f - inward.lyricsOwned, inward.listShown, 0f)
    }

    @Test
    fun should_readTheControlsLive_when_theLayoutGivesIts() {
        val host = FocusInkHost()
        host.controlsShown = 0.4f
        assertEquals(0.4f, host.controlsShown, 0f)
        var now = 0f
        host.liveControlsShown = { now }
        assertEquals(0f, host.controlsShown, 0f)
        now = 0.7f
        assertEquals(0.7f, host.controlsShown, 0f)
    }

    /** A side that ends on the screen's edge fades only while it is on its way there. */
    @Test
    fun should_leaveTheSettledSidesAlone_when_theCoverHasLanded() {
        fun sides(cover: FloatArray, to: FloatArray = full, melt: Float = 1f) = focusTravellingSides(cover, restCover, to, 412f, melt)
        assertTrue("landed", sides(full).all { it == 0f })
        assertTrue("at rest", sides(restCover, melt = 0f).all { it == 0f })
        assertTrue("on the way", sides(floatArrayOf(12f, 55f, 356f, 356f)).all { it in 12f..40f })
        // a side that stays inside the screen keeps its own dissolve
        assertTrue("inside", sides(restCover, to = floatArrayOf(40f, 0f, 332f, 332f)).all { it == 0f })
    }

    @Test
    fun should_crossFadeQuickly_whenAnimationsAreOff() {
        val h = FocusInkHandoff()
        var t = 0.0
        var e = 0f
        while (e < 1f && t < 2.0) {
            t += dt
            e = h.step(1f, dt, reduced = true, appCover = restCover, appLyricsTop = 0f)
        }
        assertTrue("a plain .35 s fade, took $t s", t in 0.33..0.5)
    }

    @Test
    fun should_keepItsProgress_andLatchTheNewWindow_when_theWindowTurns() {
        val h = FocusInkHandoff()
        h.step(0f, dt, reduced = false, appCover = restCover, appLyricsTop = 500f)
        repeat(120) { h.step(1f, dt, reduced = false, appCover = focusCover, appLyricsTop = 500f) }
        assertEquals(1f, h.e, 0f)
        assertEquals(500f, h.focusLyricsTop, 0f)
        h.relayout()
        assertEquals("the old window's card is no place to fly back to", null, h.restCover)
        h.step(1f, dt, reduced = false, appCover = focusCover, appLyricsTop = 96f)
        assertEquals("Focus stays open", 1f, h.e, 0f)
        assertEquals(96f, h.focusLyricsTop, 0f)
    }

    @Test
    fun should_wantTheShownCoverAgain_when_skippedAwayAndBack() {
        fun held(key: String, pending: String?, shown: String?) = focusHeldArt(key, pending, shown) { it }
        // the next song's cover is wanted and the first one still shows: back on the first song, that one is wanted
        assertEquals("first", held("first", pending = "next", shown = "first"))
        assertEquals("next", held("next", pending = "next", shown = "first"))
        assertEquals(null, held("third", pending = "next", shown = "first"))
    }
}
