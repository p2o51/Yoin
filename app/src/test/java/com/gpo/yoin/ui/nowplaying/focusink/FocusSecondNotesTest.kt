package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 51's second round of YOI-47 notes on Focus. */
class FocusSecondNotesTest {

    private val lh = (FocusInkParams.FsActive * FocusInkParams.LineHeight).toFloat()
    private val frame = FocusLyricFrame(winTop = 442f, winBottom = 813f, row1 = 694f, lyricX = 24f, lyricWidth = 364f, emergeAt = 797f)
    private val clock = object : FocusSongClock {
        override val lineCount = 12
        override fun startSec(i: Int) = i * 4.0
    }
    private val metrics = List(clock.lineCount) { FocusLineMetric(heightDp = lh, widthDp = 300f) }

    // ---- 1. predictive back ----

    @Test
    fun should_followTheBackGesture_thenGoOnOut_orSettleBackIn() {
        fun inFocus() = FocusInkHandoff().apply { repeat(200) { step(1f, 1 / 60.0, false, null, Float.NaN) } }
        val h = inFocus()
        assertEquals(1f, h.e, 1e-4f)
        // the finger at 40 %: the exit is held there, on its own (outward) curve
        repeat(30) { h.step(1f, 1 / 60.0, false, null, Float.NaN, scrub = 0.4f) }
        assertEquals(1f - 0.4f * FocusBackScrubDepth, h.e, 0.01f)
        assertTrue(!h.inward)
        // cancelled: back in, on a short light settle (not the whole entry again)
        repeat(27) { h.step(1f, 1 / 60.0, false, null, Float.NaN) }
        assertEquals("settled within ~0.45 s", 1f, h.e, 1e-4f)
        // committed: the exit goes on from where the finger left it, never back in first
        val c = inFocus()
        repeat(30) { c.step(1f, 1 / 60.0, false, null, Float.NaN, scrub = 0.5f) }
        var last = c.e
        repeat(60) {
            c.step(0f, 1 / 60.0, false, null, Float.NaN)
            assertTrue("no bump back in", c.e <= last + 1e-5f)
            last = c.e
        }
        assertEquals(0f, c.e, 1e-4f)
    }

    // ---- 2. the column runs to the title, fading; dimmed under the shown controls ----

    @Test
    fun should_runTheLyricsDownToTheTitle_fadingOut_andDimThemUnderTheControls() {
        val atTop = focusLyricCut(frame.winTop + 10f, frame, 0f)
        val aboveControls = focusLyricCut(frame.row1 - 30f, frame, 0f)
        val underControls = focusLyricCut(frame.row1 + 40f, frame, 0f)
        val atTitle = focusLyricCut(frame.winBottom - 6f, frame, 0f)
        assertEquals(1f, atTop, 1e-4f)
        assertEquals(1f, aboveControls, 1e-4f)
        // at ease the lines run on under the controls' place, fainter and fainter to the title
        assertTrue(underControls in 0.2f..0.98f)
        assertTrue(atTitle < underControls)
        assertTrue(atTitle < 0.05f)
        // the controls showing dim the lines under them further
        assertTrue(focusLyricCut(frame.row1 + 40f, frame, 1f) < underControls * (1f - FocusControlsDim) + 0.02f)
        // upcoming lines show down there (not stopping at the controls)
        val lines = focusLineStates(clock, metrics, frame, 4.5)
        assertTrue(lines.any { it.y > frame.row1 })
    }

    @Test
    fun should_showWholePhrasesWithoutAMask_onPortraitPhones() {
        val phone = focusStageGeometry(400f, 890f, false, 40f, 320f, 694f, 813f, 428f, 813f, 0f, 0f).frame
        assertTrue(phone.wholePhraseEntry)
        assertEquals(1f, focusLyricCut(798f, phone, 0f), 0f)
        assertEquals(0f, focusLyricCut(734f, phone, 1f), 0f)
        val wrapped = metrics.mapIndexed { i, m -> if (i == 7) m.copy(heightDp = 2 * lh) else m }
        fun lines(sec: Double) = focusLineStates(clock, wrapped, phone, sec)
        assertTrue(lines(6.0).none { it.index == 7 })
        assertTrue(lines(8.5).any { it.index == 7 && it.entry > 0f })
        for (tick in 60..120) {
            for (line in lines(tick / 10.0).filter { it.rel > 0 && it.opacityIn > 0f }) {
                assertTrue(line.y + wrapped[line.index].heightDp * line.scale <= phone.winBottom)
            }
        }
        assertTrue(lines(10.0).any { it.index == 7 && it.opacityIn == 1f })
    }

    // ---- 3. the song's end, as Now Playing's list ends ----

    @Test
    fun should_stopTheLines_andWalkTheSungLineDown_atTheSongsEnd() {
        // mid-song: no shift
        assertEquals(0f, focusEndShift(442f, 700f, 480f, 900f), 0.01f)
        // the last row ending above the window's end: the lines come down so it ends there
        assertEquals(60f, focusEndShift(442f, 700f, 480f, 640f), 0.01f)
        // in the stage: the last line rests at the same place for the last lines, the current one moves down
        fun yOf(t: Double, i: Int) = focusLineStates(clock, metrics, frame, t).first { it.index == i }.y
        val lastA = yOf(clock.startSec(10) + 2.0, 11)
        val lastB = yOf(clock.startSec(11) + 2.0, 11)
        val curA = yOf(clock.startSec(10) + 2.0, 10)
        val curB = yOf(clock.startSec(11) + 2.0, 11)
        assertEquals("the list has stopped", lastA, lastB, lh * 0.5f)
        assertTrue("the sung line walks down", curB > curA + lh * 0.5f)
    }

    // ---- 4. the lyrics' own track change ----

    @Test
    fun should_carryTheLyricsAsNowPlayingDoes_atATrackChange() {
        val swap = FocusLyricSwap()
        val old = FocusTrackLyrics("a", doubleArrayOf(0.0, 4.0), listOf(layout(), layout()))
        swap.start(old, fromAtlas = null, fromSec = 5.0, toKey = "b", direction = 1)
        // no glyphs for the old song: nothing of it to draw, only the new one's rise
        assertTrue(swap.old == null)
        assertTrue(swap.entering("b"))
        // the new lines wait below, unseen, until their glyphs are ready, then rise and come in
        swap.step(0.2, inReady = false)
        assertEquals(1f, swap.inDrop(), 1e-4f)
        assertEquals(0f, swap.inAlpha(), 1e-4f)
        repeat(20) { swap.step(1 / 60.0, inReady = true) }
        assertTrue(swap.inDrop() < 1f && swap.inAlpha() > 0f)
        repeat(240) { swap.step(1 / 60.0, inReady = true) }
        assertTrue(!swap.entering("b"))
    }

    @Test
    fun should_keepEveryLeavingLine_whileTheComingSongWaitsUnseen() {
        // a long song leaving (12 lines on screen) and a long one coming, its lines laid out but not yet shown
        val leaving = List(12) { i -> line(i, y = 300f + i * 30f, alpha = 0.6f, set = 1) }
        val coming = List(14) { i -> line(i, y = 420f + i * 30f, alpha = 0f) }
        val packed = focusSwapLines(coming, leaving, FocusInkShaders.MaxLines)
        assertEquals(12, packed.size)
        assertTrue(packed.all { it.set == 1 })
        // the uniforms take every one of them (an unseen line takes no slot either)
        val u = focusInkUniforms(input(coming + leaving))
        assertEquals(12f, u.composite.getValue("uLineCount")[0])
        // once the coming song shows, both keep room: the leaving block at least half the slots
        val shown = List(14) { i -> line(i, y = 420f + i * 30f, alpha = 0.3f) }
        val both = focusSwapLines(shown, leaving, FocusInkShaders.MaxLines)
        assertEquals(FocusInkShaders.MaxLines, both.size)
        assertTrue(both.count { it.set == 1 } >= FocusInkShaders.MaxLines / 2)
        assertTrue(both.count { it.set == 0 } >= 1)
    }

    private fun line(i: Int, y: Float, alpha: Float, set: Int = 0) = FocusLineState(
        index = i, rel = i - 2, cur = 0f, scale = 0.8f, y = y, yCenter = y + 15f, soak = 0f, start = 0f, entry = 0f,
        opacityIn = 1f, advX = 0f, advY = 0f, exitOn = false, trackEntry = false, tone = 0.05f, pos = i.toFloat(),
        entryOp = alpha, set = set,
    )

    private fun input(lines: List<FocusLineState>): FocusInkFrameInput {
        val m = List(20) { FocusLineMetric(heightDp = lh, widthDp = 200f) }
        val slot = { i: Int -> FocusAtlasSlot(floatArrayOf(0f, i * 40f, 400f, 40f), null) }
        return FocusInkFrameInput(
            widthDp = 412f, heightDp = 915f, density = 2f, poolPx = 0.35f, dark = true,
            fieldTime = 1.0, spin = 0.0, poolSeed = 1f to 2f, shown = FocusInkShown(focusInkPalette(grey(), true)),
            lingering = null, paletteSpread = 2f, paletteSeed = 0f,
            cover = floatArrayOf(0f, 0f, 412f, 412f), coverOn = true, coverSizeA = 100f to 100f, coverSizeB = 100f to 100f,
            edge = FocusEdgeShape.of("x"), coverTopLuminance = 0.3f, track = null, trackSeed = 0f,
            frame = frame, lines = lines, metrics = m, slots = slot, metricsOld = m, slotsOld = slot,
            stirs = emptyList(),
        )
    }

    private fun grey() = FocusInkSource(IntArray(40 * 40) { 0xFF806040.toInt() }, IntArray(32 * 32) { 0xFF806040.toInt() }, 0.3f)

    private fun layout() = FocusLineLayout(listOf("x"), FocusLineMetric(heightDp = lh, widthDp = 100f))
}
