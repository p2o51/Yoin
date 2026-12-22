package com.gpo.yoin.ui.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** YOI-70: the released seek's time holds until the player gets there, whatever the bar does with its preview. */
@RunWith(RobolectricTestRunner::class)
class ScrubHoldTest {
    @Test
    fun should_keepTheReleasedTime_when_theBarClearsItsPreviewBeforeTheSeekLands() {
        val signal = NowPlayingTransportSignal()
        signal.scrubPreview(120_000)
        signal.scrubReleased(120_000)
        // 650 ms later the bar clears its preview (Codex review on #556); a slow seek hasn't landed yet
        signal.scrubPreview(null)
        assertEquals(120_000L, signal.shownPositionMs(liveMs = 42_000))
        // once the player gets there, the live time shows
        assertEquals(119_800L, signal.shownPositionMs(liveMs = 119_800))
    }

    @Test
    fun should_keepShowingTheLiveTime_when_theSongPlaysOnAfterTheSeekLanded() {
        val signal = NowPlayingTransportSignal()
        signal.scrubPreview(120_000)
        signal.scrubReleased(120_000)
        assertEquals(120_050L, signal.shownPositionMs(liveMs = 120_050))
        // over 900 ms on, still inside the 2.5 s hold: the dragged time must not come back
        assertEquals(121_200L, signal.shownPositionMs(liveMs = 121_200))
        // the next drag holds again
        signal.scrubReleased(60_000)
        assertEquals(60_000L, signal.shownPositionMs(liveMs = 121_300))
    }

    @Test
    fun should_dropThePreview_when_theFingerGoesToTheXDuringADrag() {
        val signal = NowPlayingTransportSignal()
        signal.scrubPreview(90_000)
        signal.scrubPreview(null)
        assertEquals(42_000L, signal.shownPositionMs(liveMs = 42_000))
    }
}
