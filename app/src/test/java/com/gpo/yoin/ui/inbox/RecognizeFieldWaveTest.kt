package com.gpo.yoin.ui.inbox

import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-67: the recognition field's alternating caustic ribbons leave generous calm space and sweep across time. */
class RecognizeFieldWaveTest {
    @Test
    fun `initial frame shows a ribbon with generous negative space and sweeps over time`() {
        val w = 400f
        val h = 480f
        var lit = 0
        var total = 0
        for (xi in 0 until 25) {
            for (yi in 0 until 30) {
                val x = (xi + .5f) * w / 25f
                val y = (yi + .5f) * h / 30f
                if (RecognizeFieldWave.waveAt(x, y, w, h, time = 0f) > .16f) lit++
                total++
            }
        }
        val share = lit.toFloat() / total
        assertTrue("expected live ribbon in initial frame, got $share", share > .12f)
        assertTrue("expected generous negative space around ribbon, got $share", share < .65f)

        val c0 = RecognizeFieldWave.waveAt(w * .5f, h * .5f, w, h, time = 0f)
        val cLater = RecognizeFieldWave.waveAt(w * .5f, h * .5f, w, h, time = 1.8f)
        assertTrue("expected center intensity to move across sweep: c0=$c0 cLater=$cLater", abs(c0 - cLater) > .1f)
    }

    @Test
    fun `microphone level gently blooms the ribbon`() {
        val quiet = RecognizeFieldWave.waveAt(200f, 240f, 400f, 480f, time = .3f, level = 0f)
        val loud = RecognizeFieldWave.waveAt(200f, 240f, 400f, 480f, time = .3f, level = 1f)
        assertTrue("expected loud >= quiet: loud=$loud quiet=$quiet", loud >= quiet)
    }

    @Test
    fun `gather pulls luminosity toward center and clears outer edge`() {
        val w = 400f
        val h = 480f
        val cx = 200f
        val cy = 200f
        val centerMid = RecognizeFieldWave.waveAt(cx, cy, w, h, time = .6f, markXDp = cx, markYDp = cy, gather = .5f)
        val cornerMid = RecognizeFieldWave.waveAt(18f, 460f, w, h, time = .6f, markXDp = cx, markYDp = cy, gather = .75f)
        assertTrue("expected bright converging pool at center, got $centerMid", centerMid > .35f)
        assertTrue("expected outer corner cleared late in gather, got $cornerMid", cornerMid < .08f)
    }
}
