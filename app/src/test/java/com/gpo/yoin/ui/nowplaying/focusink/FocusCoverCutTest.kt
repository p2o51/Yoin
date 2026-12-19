package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * YOI-65: where a dissolving right edge stands on wide layouts — a narrow band at the cover's outer edge
 * (the device check: a wide band always left someone of a nine-person row half there); faces only shift it.
 */
class FocusCoverCutTest {

    private val band = FocusWideBand

    private fun assertMostlyClear(cut: FocusCoverCut) {
        assertTrue("at least ${FocusWideClear * 100}% clear: $cut", cut.k - band >= FocusWideClear - 1e-4f)
        assertTrue("never past the rect: $cut", cut.k <= 1.0001f)
        // fully clear up to there, whatever the cover
        assertEquals(1f, focusCutAlpha(FocusWideClear, cut.k, band), 1e-4f)
    }

    @Test
    fun should_softenOnlyTheOverlapAndKeepFacesClear() {
        val none = FocusCoverSubjects.None
        assertEquals(band, focusRightBand(none, 720f, 680f, 0.96f), 0f)
        assertTrue(focusRightBand(none, 520f, 680f, 0.96f) > 0.30f)
        val portrait = FocusCoverSubjects(listOf(FocusFace(0.75f, 0.42f, 0.06f)), FloatArray(0))
        assertEquals(0.15f, focusRightBand(portrait, 520f, 680f, 0.96f), 1e-4f)
    }

    @Test
    fun should_keepTheBandNarrowAtTheEdge_whenNothingIsKnownOfTheCover() {
        val cut = focusCoverCut(FocusCoverSubjects.None)
        assertEquals(FocusCutDefault, cut.k, 0.006f)
        assertMostlyClear(cut)
        assertTrue("the band is a narrow outer strip", band in 0.1f..0.15f)
    }

    @Test
    fun should_keepANineInARowGroupClear_exceptTheOuterStrip() {
        val nine = (0 until 9).map { FocusFace(0.06f + it * 0.11f, 0.45f, 0.035f) }
        val cut = focusCoverCut(FocusCoverSubjects(nine, FloatArray(0)))
        assertMostlyClear(cut)
        // the first eight are whole (persons 5–8 were fog and ghosts with the wide band)
        for (face in nine.dropLast(1)) {
            assertEquals("face at ${face.cx}", 1f, focusCutAlpha(face.cx + face.halfW, cut.k, band), 0.02f)
        }
    }

    @Test
    fun should_shiftTheBandOffAFaceAtTheEdge_neverWidenIt() {
        val face = FocusFace(0.86f, 0.4f, 0.04f)
        val plain = focusCoverCut(FocusCoverSubjects.None)
        val cut = focusCoverCut(FocusCoverSubjects(listOf(face), FloatArray(0)))
        assertMostlyClear(cut)
        assertTrue(cut.k > plain.k)
        assertTrue(
            focusCutAlpha(face.cx + face.halfW, cut.k, band) > focusCutAlpha(face.cx + face.halfW, plain.k, band),
        )
    }

    @Test
    fun should_readAQuietStretchOfTheCover_fromItsColumnDetail() {
        // a picture busy on the left and flat on the right: mean 1, a peak where the subjects are
        val w = 64
        val h = 64
        val argb = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (x < w / 2 && (x + y) % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF202020.toInt()
        }
        val cols = focusColumnDetail(argb, w, h)
        assertEquals(1f, cols.average().toFloat(), 1e-3f)
        assertTrue(cols.first() > 1.5f)
        assertTrue(cols.last() < 0.2f)
    }
}
