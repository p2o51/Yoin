package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-65: where a dissolving right edge stands on wide layouts — less of the right side, never through a face. */
class FocusCoverCutTest {

    // two columns on a tablet: the side's dissolve ~0.73 of the cover's width, wandering ~0.13 either way
    private val depth = 0.73f
    private val wander = 0.13f

    private fun faceAlphas(cut: FocusCoverCut, face: FocusFace): Pair<Float, Float> {
        val sD = depth * cut.f
        return focusCutAlpha(face.cx - face.halfW, cut.k, sD) to focusCutAlpha(face.cx + face.halfW, cut.k, sD)
    }

    @Test
    fun should_showLessOfTheRightSide_whenNothingIsKnownOfTheCover() {
        val cut = focusCoverCut(FocusCoverSubjects.None, depth, wander)
        assertEquals(FocusCutDefault, cut.k, 0.011f)
        assertEquals(1f, cut.f, 1e-4f)
        assertTrue(cut.k < 1f)
        assertEquals(FocusCoverCut.Full, focusCoverCut(FocusCoverSubjects.None, 0f, wander))
    }

    @Test
    fun should_keepAFaceWhole_orDissolveItWholly_neverHalf() {
        val faces = listOf(
            listOf(FocusFace(0.6f, 0.4f, 0.06f)),
            listOf(FocusFace(0.8f, 0.4f, 0.06f)),
            listOf(FocusFace(0.3f, 0.4f, 0.08f), FocusFace(0.7f, 0.4f, 0.08f)),
            listOf(FocusFace(0.25f, 0.4f, 0.06f), FocusFace(0.5f, 0.4f, 0.06f), FocusFace(0.75f, 0.4f, 0.06f)),
        )
        for (set in faces) {
            val cut = focusCoverCut(FocusCoverSubjects(set, FloatArray(0)), depth, wander)
            for (face in set) {
                val (left, right) = faceAlphas(cut, face)
                val whole = left > 0.85f && right > 0.85f
                val gone = left < 0.15f && right < 0.15f
                assertTrue("$set → $cut: face at ${face.cx} is $left..$right", whole || gone)
            }
        }
    }

    @Test
    fun should_letTheRightmostOfFourGoIntoTheInk_ratherThanLeaveHalfAFace() {
        val four = listOf(0.15f, 0.38f, 0.62f, 0.85f).map { FocusFace(it, 0.4f, 0.06f) }
        val cut = focusCoverCut(FocusCoverSubjects(four, FloatArray(0)), depth, wander)
        val (l4, r4) = faceAlphas(cut, four[3])
        // the rightmost face is (nearly) gone — no half an eye
        assertTrue("rightmost $l4..$r4 at $cut", l4 < 0.35f && r4 < 0.05f)
        // the others are whole, the third at most a little soft at its far cheek
        for (face in four.take(2)) assertTrue(faceAlphas(cut, face).second > 0.95f)
        assertTrue(faceAlphas(cut, four[2]).first > 0.95f)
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
