package com.gpo.yoin.ui.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Test

/** The owner's back rule (YOI-65): closing Now Playing by back only previews about a fifth of the slide down. */
class NowPlayingBackPreviewTravelTest {

    @Test
    fun fullProgress_travelsAFifthOfTheWindow() {
        // Pixel Tablet portrait (2560px tall): 512px, not the old 1200px (47%).
        assertEquals(512f, nowPlayingBackPreviewTravelPx(1f, 2560f), 0.5f)
        // landscape (1600px)
        assertEquals(320f, nowPlayingBackPreviewTravelPx(1f, 1600f), 0.5f)
        // a phone (2400px)
        assertEquals(480f, nowPlayingBackPreviewTravelPx(1f, 2400f), 0.5f)
    }

    @Test
    fun followsProgress_andStaysWithinTheCap() {
        assertEquals(0f, nowPlayingBackPreviewTravelPx(0f, 2560f), 0f)
        assertEquals(256f, nowPlayingBackPreviewTravelPx(0.5f, 2560f), 0.5f)
        assertEquals(512f, nowPlayingBackPreviewTravelPx(1.4f, 2560f), 0.5f)
        assertEquals(0f, nowPlayingBackPreviewTravelPx(-0.2f, 2560f), 0f)
        assertEquals(NowPlayingBackPreviewMaxPx, nowPlayingBackPreviewTravelPx(1f, 100_000f), 0.5f)
    }
}
