package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.shared.nowplaying.NowPlayingStage
import com.gpo.yoin.ui.experience.LayoutMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Layout v4 over the reference windows: which player each window gets, and the invariant the whole
 * redo rests on — the Focus cover is never smaller than the Now Playing cover of the same window.
 */
class NowPlayingLayoutV4Test {

    private val metrics = StageColumnMetrics(
        tabText = 20.dp,
        transport = 116.dp,
        hero = 70.dp,
        heroOneLine = 44.dp,
        pills = 44.dp,
        oneLineContent = 32.dp,
        lyric = LyricWindowMetrics(activeLine = 32.dp, inactiveLine = 28.dp),
        compactTransport = 96.dp,
    )
    private val dualMetrics = DualPaneMetrics(
        transport = 116.dp,
        titleOneLine = 26.dp + 36.dp,
        titleTwoLines = 26.dp + 72.dp,
        navBottom = 24.dp,
    )

    private data class Window(val id: String, val width: Int, val height: Int, val full: NowPlayingPresentation)

    private val presets = listOf(
        Window("pp", 412, 915, NowPlayingPresentation.Phone),
        Window("pl", 915, 412, NowPlayingPresentation.Landscape),
        Window("sp", 360, 780, NowPlayingPresentation.Phone),
        Window("pf", 874, 906, NowPlayingPresentation.DualPane),
        Window("pfl", 906, 874, NowPlayingPresentation.DualPane),
        Window("gf", 832, 750, NowPlayingPresentation.DualPane),
        Window("gfl", 750, 832, NowPlayingPresentation.DualPane),
        Window("gfo", 475, 750, NowPlayingPresentation.Phone),
        Window("tp", 800, 1280, NowPlayingPresentation.Enlarged),
        Window("tl", 1280, 800, NowPlayingPresentation.DualPane),
        Window("half", 640, 800, NowPlayingPresentation.Enlarged),
        Window("ipl", 1376, 1032, NowPlayingPresentation.DualPane),
        Window("d1", 1024, 700, NowPlayingPresentation.DualPane),
        Window("d2", 1440, 900, NowPlayingPresentation.DualPane),
        Window("split", 412, 450, NowPlayingPresentation.Phone),
        Window("744", 744, 600, NowPlayingPresentation.DualPane),
        Window("853", 853, 800, NowPlayingPresentation.DualPane),
        Window("1080p", 1920, 1080, NowPlayingPresentation.DualPane),
    )

    private fun layoutMode(width: Int) = when {
        width >= 840 -> LayoutMode.Wide
        width >= 600 -> LayoutMode.Medium
        else -> LayoutMode.Compact
    }

    /** (Now Playing cover, Focus cover) as each body resolves them; a null focus = no cover to tap. */
    private fun covers(w: Window): Pair<Dp, Dp?> {
        val width = w.width.dp
        return when (nowPlayingFullPresentation(layoutMode(w.width), width, w.height.dp)) {
            NowPlayingPresentation.DualPane -> {
                val budget = resolveDualPaneBudget(
                    rowWidth = minOf(width, NowPlayingStage.WIDE_MAX_CONTENT.dp) - 48.dp,
                    contentHeight = w.height.dp - 24.dp,
                    barHeight = 48.dp,
                    metrics = dualMetrics,
                    wide = NowPlayingStage.isWide(w.width.toFloat()),
                )
                budget.rest.cover to budget.focus.cover
            }
            NowPlayingPresentation.Landscape -> {
                val dense = resolveDenseTwoColumn(width - 32.dp, w.height.dp - 56.dp, 140.dp, 140.dp)
                dense.restCover to dense.focusCover
            }
            else -> {
                val budget = stackedBudget(width, w.height.dp)
                budget.rest.cover to budget.focus?.cover
            }
        }
    }

    /** The single column as CompactPlayingContent picks it: the enlarged one only where its cover wins. */
    private fun stackedBudget(width: Dp, windowHeight: Dp): StageColumnBudget {
        val height = windowHeight - 48.dp
        val spec = if (width >= 600.dp) nowPlayingEnlargedSpec(width) else null
        val column = spec?.takeIf { enlargedColumnWins(width, height, metrics, it) }
        return resolveStageColumnBudget(width, height, metrics, column)
    }

    @Test
    fun should_giveEachReferenceWindowItsPlayer() {
        for (w in presets) {
            assertEquals(w.id, w.full, nowPlayingFullPresentation(layoutMode(w.width), w.width.dp, w.height.dp))
        }
    }

    @Test
    fun should_neverShrinkTheCoverInFocus_when_everyReferenceWindow() {
        for (w in presets) {
            val (np, focus) = covers(w)
            println("${w.id} ${w.width}×${w.height}: NP ${np.value} → Focus ${focus?.value}")
            if (np <= 0.dp) continue
            assertNotNull("${w.id}: focus offered", focus)
            assertTrue("${w.id}: focus ${focus!!.value} < NP ${np.value}", focus >= np - 0.5.dp)
        }
    }

    @Test
    fun should_neverShrinkTheCover_when_aStackedWindowWidens() {
        for (h in listOf(700, 780, 833, 900, 1000, 1280)) {
            var last = 0.dp
            var w = 360
            while (!NowPlayingStage.sideBySide(w.toFloat(), h.toFloat())) {
                val budget = stackedBudget(w.dp, h.dp)
                val cover = budget.rest.cover
                assertTrue("${w}×$h: ${cover.value} after ${last.value}", cover >= last - 0.5.dp)
                budget.focus?.let { assertTrue("${w}×$h focus", it.cover >= cover - 0.5.dp) }
                last = cover
                w += 7
            }
        }
    }

    @Test
    fun should_keepThePhoneColumn_when_theEnlargedOneWouldShrinkTheCover() {
        // The tablet's split half and a 687 × 833 window keep the phone column and its 312 cover.
        for ((w, h) in listOf(640 to 800, 687 to 833)) {
            assertEquals(312f, stackedBudget(w.dp, h.dp).rest.cover.value, 0.5f)
        }
        // Tablet portrait: the enlarged column's cover is far bigger.
        assertTrue(stackedBudget(800.dp, 1280.dp).rest.cover > 312.dp)
    }

    @Test
    fun should_liftTheCoverCap_when_aWideWindow() {
        val (np, focus) = covers(Window("d2", 1440, 900, NowPlayingPresentation.DualPane))
        assertTrue(np > 312.dp && np <= 440.dp)
        assertTrue(focus!! > np && focus <= 520.dp)
        // Fold inner screens keep 312 at rest and grow in focus.
        val (foldNp, foldFocus) = covers(Window("gf", 832, 750, NowPlayingPresentation.DualPane))
        assertEquals(312f, foldNp.value, 0.5f)
        assertTrue(foldFocus!! > 400.dp)
    }

    @Test
    fun should_centreTheWideFocusStack_only_when_wide() {
        fun lift(width: Int, height: Int) = resolveDualPaneBudget(
            minOf(width.dp, NowPlayingStage.WIDE_MAX_CONTENT.dp) - 48.dp,
            height.dp - 24.dp,
            48.dp,
            dualMetrics,
            wide = NowPlayingStage.isWide(width.toFloat()),
        ).focusLift
        assertTrue(lift(1440, 900) > 0.dp)
        assertEquals(0f, lift(832, 750).value, 0f)
    }

    @Test
    fun should_offerFocus_when_theCoverHardlyGrows() {
        // 1024 × 700 and 744 × 600 couldn't enter focus before (the 40dp / 12% gate).
        for ((w, h) in listOf(1024 to 700, 744 to 600)) {
            val (np, focus) = covers(Window("$w", w, h, NowPlayingPresentation.DualPane))
            assertTrue(focus!! >= np)
        }
    }

    @Test
    fun should_focusOnABigCover_when_noLyrics() {
        val withLyrics = resolveStageColumnBudget(412.dp, 867.dp, metrics)
        val noLyrics = resolveStageColumnBudget(412.dp, 867.dp, metrics, lyrics = false)
        val focus = noLyrics.focus!!
        assertTrue(focus.cover >= withLyrics.focus!!.cover)
        assertEquals(0f, focus.lyricSlot.value, 0f)
        // Centred top to bottom: as much air over the cover as under the title.
        assertEquals(focus.topBar.value, (focus.accessory - 20.dp).value, 1f)
        assertEquals(867f, focus.total.value, 0.5f)
    }

    @Test
    fun should_fillTheGapWithTheSpine_when_wide() {
        // A wide gap: 12dp clear on each side; a narrow one keeps the ribbon (Fold 8 outer: 59 → 47).
        assertEquals(176f, spineBand(200.dp).value, 0f)
        assertEquals(60f, spineBand(84.dp).value, 0f)
        assertEquals(47f, spineBand(59.dp).value, 0f)
    }
}
