package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkLayout
import com.gpo.yoin.ui.nowplaying.focusink.focusCoverReach
import com.gpo.yoin.ui.nowplaying.focusink.focusFloatingLayout
import com.gpo.yoin.ui.nowplaying.focusink.focusSoloEdges
import com.gpo.yoin.ui.nowplaying.focusink.focusTapOnControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 51's first-version notes on Focus (YOI-47). */
class FocusFirstNotesTest {

    @Test
    fun hiddenControlsComeBackWithTheCoverOnTheWayOut() {
        // (a back preview leaves the pose at 1: it moves the finished picture)
        assertEquals(1f, focusIdleAmount(1f, 1f), 0f)
        assertEquals(0.4f, focusIdleAmount(1f, 0.4f), 0f)
        assertEquals(0f, focusIdleAmount(0f, 0.9f), 0f)
        assertEquals(0f, focusIdleAmount(1f, 0f), 0f)
    }

    // ---- 1. the controls first ----

    @Test
    fun should_giveATapNearPlayToTheControls_whileTheyShowOrFade() {
        val controls = Rect(63f, 1700f, 1017f, 2030f)
        val margin = 42f
        // on PLAY, and just above the row (where the last lyric line's hit band reached)
        assertTrue(focusTapOnControls(300f, 1800f, controls, shown = 1f, marginPx = margin))
        assertTrue(focusTapOnControls(300f, 1670f, controls, shown = 1f, marginPx = margin))
        // fading out: still the controls'
        assertTrue(focusTapOnControls(300f, 1670f, controls, shown = 0.3f, marginPx = margin))
        // gone (at ease): the stage's again; and well above the row, always the stage's
        assertFalse(focusTapOnControls(300f, 1670f, controls, shown = 0f, marginPx = margin))
        assertFalse(focusTapOnControls(300f, 1500f, controls, shown = 1f, marginPx = margin))
        assertFalse(focusTapOnControls(300f, 1800f, null, shown = 1f, marginPx = margin))
    }

    @Test
    fun should_keepEveryTransportKeyAtLeast48dp_atPhoneAndFoldCoverWidths() {
        // 1080 × 2400 @ 420 (411 dp) and a Fold cover screen (~904 px @ 420, 344 dp), less the column's padding
        for (width in listOf(411.dp - 48.dp, 344.dp - 48.dp)) {
            for (prev in listOf(0f, 1f)) {
                val fit = fitPlaybackControls(width, 56.dp, playTextWidth = 72.dp, prevInTopRow = prev)
                assertTrue("$width prev $prev: ${fit.controlSize}", fit.controlSize >= 48.dp)
            }
        }
    }

    // ---- 2. no lyrics, late lyrics ----

    @Test
    fun should_layOutTheCentredComposition_whenASongHasNoLyrics() {
        assertEquals(1f, focusLyricsLaidTarget(hasLines = true, loading = false, loadingHeld = false, last = 0f))
        assertEquals(0f, focusLyricsLaidTarget(hasLines = false, loading = false, loadingHeld = false, last = 1f))
        // a quick fetch moves nothing; a slow one counts as none until the lines arrive
        assertEquals(1f, focusLyricsLaidTarget(hasLines = false, loading = true, loadingHeld = false, last = 1f))
        assertEquals(0f, focusLyricsLaidTarget(hasLines = false, loading = true, loadingHeld = false, last = 0f))
        assertEquals(0f, focusLyricsLaidTarget(hasLines = false, loading = true, loadingHeld = true, last = 1f))
    }

    @Test
    fun should_shiftTheColumnFocusPose_notPopIt_whenLyricsArriveLate() {
        fun pose(top: Int, cover: Int, lyric: Int) = StageColumnPose(
            topBar = top.dp, cover = cover.dp, coverGap = 12.dp, tabs = 0.dp, tabGap = 0.dp,
            lyricSlot = lyric.dp, lyricFrame = if (lyric > 0) LyricFrame.List else LyricFrame.Preview,
            controls = 130.dp, hero = 90.dp, accessory = 40.dp, lower = 0f, upper = 0f,
        )
        val rest = pose(56, 300, 120)
        val with = StageColumnBudget(stageWidth = 411.dp, rest = rest, focus = pose(0, 363, 260), focusStageWidth = 411.dp)
        val none = StageColumnBudget(stageWidth = 411.dp, rest = rest, focus = pose(150, 380, 0), focusStageWidth = 428.dp)
        val half = blendStageColumnBudget(none, with, 0.5f)
        assertEquals(75f, half.focus!!.topBar.value, 0.01f)
        assertEquals(130f, half.focus!!.lyricSlot.value, 0.01f)
        assertEquals(419.5f, half.focusStageWidth.value, 0.01f)
        assertEquals(with, blendStageColumnBudget(none, with, 1f))
        assertEquals(none, blendStageColumnBudget(none, with, 0f))
    }

    @Test
    fun should_onlyDissolveTowardTheText_whenTheCoverStandsInTheWindowsEdge() {
        val base = FocusInkLayout.wide(345f, 915f, 412f)
        val right = focusFloatingLayout(base, 1f, focusSoloEdges(side = 0f, short = false))
        assertTrue(right.edges.contentEquals(floatArrayOf(1f, 0f, 0f, 0f)))
        assertTrue(right.far.contentEquals(floatArrayOf(0f, 1f, 1f, 1f)))
        val left = focusFloatingLayout(base, 1f, focusSoloEdges(side = 1f, short = false))
        assertTrue(left.edges.contentEquals(floatArrayOf(0f, 0f, 1f, 0f)))
        // on its way across neither side is a hard edge
        assertTrue(focusSoloEdges(side = 0.5f, short = false).contentEquals(floatArrayOf(1f, 0f, 1f, 0f)))
        // less than the window's height: its foot goes into the ink too
        assertEquals(1f, focusSoloEdges(side = 0f, short = true)[3], 0f)
        assertEquals(base, focusFloatingLayout(base, 0f, focusSoloEdges(side = 0f, short = false)))
    }

    @Test
    fun should_easeEveryCoverEdgeIntoThePool_forTheCentredComposition() {
        val phone = FocusInkLayout.phone(412f, 915f)
        val half = focusFloatingLayout(phone, 0.5f)
        val full = focusFloatingLayout(phone, 1f)
        assertTrue(full.edges.all { it == 1f })
        assertEquals(0.5f, half.edges[1], 1e-4f)
        assertEquals(1f, full.layK, 1e-4f)
        // the pool's turn never changes (it would jump)
        assertEquals(phone.dir, full.dir)
        assertEquals(phone.patternScale, full.patternScale)
        // the dye runs on past the top too, as far as that edge has eased in
        val cover = floatArrayOf(24f, 150f, 364f, 364f)
        val reachNone = focusCoverReach(cover, phone, 0.3f, 1f)
        val reachFull = focusCoverReach(cover, full, 0.3f, 1f)
        assertTrue(reachFull[1] < reachNone[1] - 20f)
        assertTrue(reachFull[0] < reachNone[0] - 20f)
    }
}
