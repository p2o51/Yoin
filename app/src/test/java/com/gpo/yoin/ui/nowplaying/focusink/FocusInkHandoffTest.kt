package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

/**
 * Entering and leaving focus, frame by frame, the way FocusInkStage runs it: the app's own focus
 * spring (fast, ~¼ s) against the stage's hand-off. The stage's pixels can't be rendered here
 * (Robolectric runs no AGSL / RuntimeShader), so this checks the decisions that make them: from the
 * first frame of entering the stage draws and owns the cover — on exactly the app cover's resting rect,
 * fully opaque there — and the app's own focus pose (its growing cover, its enlarged list) is never on
 * screen; leaving runs the same frames back to the app's rest.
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

    private class Frame(val app: Float, val e: Float, val ho: FocusHandover, val cover: FloatArray, val tr: FocusTransition)

    private fun run(h: FocusInkHandoff, from: Float, to: Float, seconds: Double): List<Frame> {
        val out = ArrayList<Frame>()
        var t = 0.0
        while (t < seconds) {
            t += dt
            val app = appSpring(t, from, to)
            val e = h.step(app, dt, reduced = false, appCover = appCoverAt(app), appLyricsTop = 440f)
            val ho = focusHandover(e, artReady = true, hasLyrics = true, glyphsFailed = false, poolReady = true)
            val rest = h.restCover!!
            val full = floatArrayOf(0f, 0f, 412f, 412f)
            out += Frame(app, e, ho, FloatArray(4) { rest[it] + (full[it] - rest[it]) * e }, focusTransition(e, 2.625f, 1080f, 2400f))
        }
        return out
    }

    @Test
    fun should_drawTheStageOnTheAppCoverFromTheFirstFrame_andNeverShowTheAppsFocusPose() {
        val h = FocusInkHandoff()
        // at rest the stage latches where the app cover sits
        h.step(0f, dt, false, appCoverAt(0f), 520f)
        assertTrue(h.restCover!!.contentEquals(restCover))
        val frames = run(h, 0f, 1f, 1.5)
        val first = frames.first()
        assertTrue("the stage draws on frame 1", first.ho.drawing)
        assertEquals("it owns the cover on frame 1 (the app's is hidden)", 1f, first.ho.coverOwned, 0f)
        for (i in 0 until 4) assertEquals("frame 1 cover = the app cover's rest rect", restCover[i], first.cover[i], 1.5f)
        assertTrue("fully opaque on that rect (no melt yet)", first.tr.melt < 0.01f)
        assertEquals("the app cover's own 16 dp corners", 16f * 2.625f, first.tr.cornerPx, 1e-3f)
        for (f in frames) {
            if (f.app > 0.001f) {
                assertEquals("the app's own focus cover never shows", 1f, f.ho.coverOwned, 0f)
            }
            // the list and the ink lyrics overlap (list out over e 0 → .35, ink in over .20 → .65): the
            // lyric area is never empty, and never doubled at full strength
            val listShown = 1f - f.ho.lyricsOwned
            if (f.e > 0.001f && f.e < 0.999f) {
                assertTrue("lyrics present at e ${f.e}: list $listShown ink ${f.tr.lyricsAlpha}", listShown + f.tr.lyricsAlpha > 0.15f)
            }
            if (f.e >= ListOutTo) assertEquals("list gone by e .35", 1f, f.ho.lyricsOwned, 1e-6f)
        }
        // the stage takes its time: still well under way when the app's spring has settled
        val appSettled = frames.indexOfFirst { it.app > 0.99f }
        assertTrue(frames[appSettled].e < 0.8f)
        // and arrives: full-bleed, melted, the pool everywhere, the ink lyrics in
        val last = frames.last()
        assertEquals(1f, last.e, 0f)
        assertTrue(last.cover.contentEquals(floatArrayOf(0f, 0f, 412f, 412f)))
        assertEquals(1f, last.tr.lyricsAlpha, 0f)
        assertTrue(last.tr.reveal[0] >= 1e5f)
        // continuous: the cover never jumps more than a few dp a frame
        for (i in 1 until frames.size) {
            for (k in 0 until 4) assertTrue(kotlin.math.abs(frames[i].cover[k] - frames[i - 1].cover[k]) < 8f)
        }
    }

    @Test
    fun should_runTheSameFramesBack_onExit() {
        val h = FocusInkHandoff()
        h.step(0f, dt, false, appCoverAt(0f), 520f)
        run(h, 0f, 1f, 1.5)
        val back = run(h, 1f, 0f, 1.5)
        // the stage keeps the cover until it has shrunk back onto the app cover's rest rect
        val lastDrawn = back.last { it.ho.drawing }
        for (i in 0 until 4) assertEquals(restCover[i], lastDrawn.cover[i], 2f)
        assertTrue(back.all { !it.ho.drawing || it.ho.coverOwned == 1f })
        // the ink drains back monotonically
        for (i in 1 until back.size) assertTrue(back[i].tr.reveal[0] <= back[i - 1].tr.reveal[0] || back[i - 1].tr.reveal[0] >= 1e5f)
        // it is not a cut: the stage is still drawing well after the app's spring has gone home
        val appHome = back.indexOfFirst { it.app < 0.01f }
        assertTrue(back[appHome].ho.drawing)
        assertTrue(back.indexOf(lastDrawn) - appHome > 20)
        assertFalse(back.last().ho.drawing)
        assertEquals(0f, back.last().ho.coverOwned, 0f)
    }

    @Test
    fun should_turnRoundMidWay_withoutASeam() {
        val h = FocusInkHandoff()
        h.step(0f, dt, false, appCoverAt(0f), 520f)
        val enter = run(h, 0f, 1f, 0.15)
        val turned = run(h, enter.last().app, 0f, 1.5)
        assertTrue(kotlin.math.abs(turned.first().e - enter.last().e) < 0.05f)
        assertFalse(turned.last().ho.drawing)
    }

    @Test
    fun should_cutWithoutMotion_whenAnimationsAreOff() {
        val h = FocusInkHandoff()
        assertEquals(1f, h.step(0.4f, dt, reduced = true, appCover = restCover, appLyricsTop = 0f), 0f)
        assertEquals(0f, h.step(0.2f, dt, reduced = true, appCover = restCover, appLyricsTop = 0f), 0f)
    }
}
