package com.gpo.yoin.ui.component

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The bar's playback keys (owner 2026-12-03, trimmed 2026-12-07 by YOI-52): whole in the centred bar's
 * nav and merged poses on Medium and Expanded windows alike, gone in the detail pose and on the phone's
 * portrait bar.
 */
class BarTransportTest {

    private fun pill(slotInner: Dp, morph: Float = 0f, pane: Float = 0f, promoted: Int = 0): Dp {
        val g = resolveBarGeometry(
            slotInner = slotInner,
            morph = morph,
            pane = pane,
            idle = 0f,
            edit = 0f,
            navOnly = 0f,
            homeAspect = 1.5f,
            libraryAspect = 1f,
            buttonHeight = 44.dp,
            centered = true,
            promotedCount = promoted,
            mergedCount = 1,
        )
        return g.surfaceInner - g.leftWidth - FloatingBarItemGap - g.extrasSlotWidth - g.rightWidth
    }

    @Test
    fun should_showTheKeys_when_theNavPose() {
        // 1280 landscape and 800 portrait alike: the 600dp bar less its 10dp row padding each side.
        val reveal = barTransportReveal(pill(580.dp), centered = true, hasTrack = true)
        assertEquals(1f, reveal.keys, 0f)
    }

    @Test
    fun should_leaveTheTitleRoom_when_theKeysAreWhole() {
        // The merged pose's pill is the narrowest that keeps them. With the keys 40dp apart and the
        // title running up to them, it keeps 140dp past the cover (102dp at a 48dp pitch).
        val merged = pill(700.dp, pane = 1f)
        val titleRoom = merged - 10.dp - BarKeysEnd - BarKeysWidth - 44.dp
        assert(titleRoom >= 136.dp) { "title squeezed to $titleRoom" }
    }

    @Test
    fun should_keepTheKeys_when_theBarSpansTheDetailColumn() {
        // The merged pose's 720dp bar: Home, Library, the pill, Play ▾ and Shuffle.
        val reveal = barTransportReveal(pill(700.dp, pane = 1f), centered = true, hasTrack = true)
        assertEquals(1f, reveal.keys, 0f)
    }

    @Test
    fun should_dropTheKeys_when_theDetailPosesFixedPill() {
        val detail = pill(580.dp, morph = 1f, promoted = 2)
        assertEquals(200f, detail.value, 0.5f)
        assertEquals(BarTransportReveal.None, barTransportReveal(detail, centered = true, hasTrack = true))
    }

    @Test
    fun should_neverShowTheKeys_when_thePhonesPortraitBarOrNothingPlays() {
        assertEquals(BarTransportReveal.None, barTransportReveal(600.dp, centered = false, hasTrack = true))
        assertEquals(BarTransportReveal.None, barTransportReveal(600.dp, centered = true, hasTrack = false))
    }

    @Test
    fun should_growInWithThePill_when_itNarrowsThroughTheMorph() {
        var last = 0f
        var width = 200.dp
        while (width <= 460.dp) {
            val reveal = barTransportReveal(width, centered = true, hasTrack = true)
            assert(reveal.keys >= last) { "keys shrank at $width" }
            last = reveal.keys
            width += 5.dp
        }
    }
}
