package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LayoutMode
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingPresentationTest {

    @Test
    fun should_sizeThePanelLikeAPhone_when_foldOrTabletPortrait() {
        assertEquals(360.dp, nowPlayingPanelWidth(690.dp))
        assertEquals(400.dp, nowPlayingPanelWidth(800.dp))
        assertEquals(420.dp, nowPlayingPanelWidth(900.dp))
    }

    @Test
    fun should_neverOpenAPanel_when_under1104() {
        // Layout v4: fold inner screens, tablet portrait and split halves go straight to their Full player.
        for ((w, mode) in listOf(640 to LayoutMode.Medium, 800 to LayoutMode.Medium, 906 to LayoutMode.Wide, 1103 to LayoutMode.Wide)) {
            assertFalse("$w", canOpenNowPlayingPanel(mode, true, windowWidth = w.dp))
        }
        assertEquals(
            NowPlayingPresentation.Enlarged,
            resolveNowPlayingPresentation(LayoutMode.Medium, true, 800.dp, 1280.dp, fullscreen = false),
        )
        assertEquals(
            NowPlayingPresentation.DualPane,
            resolveNowPlayingPresentation(LayoutMode.Medium, true, 832.dp, 750.dp, fullscreen = false),
        )
    }

    @Test
    fun should_neverOpenAPanel_when_compact() {
        assertFalse(canOpenNowPlayingPanel(LayoutMode.Compact, true, windowWidth = 599.dp))
        assertEquals(
            NowPlayingPresentation.Phone,
            resolveNowPlayingPresentation(LayoutMode.Compact, true, 576.dp, 1280.dp, fullscreen = false),
        )
        // The flag is inert on a handset: there is no Full state to toggle to.
        assertEquals(
            NowPlayingPresentation.Phone,
            resolveNowPlayingPresentation(LayoutMode.Compact, true, 576.dp, 1280.dp, fullscreen = true),
        )
    }

    @Test
    fun should_offerThePanel_when_wideAndTall() {
        // Pixel Tablet landscape: 1280 − 420 = 860 beside the panel. Shown only when not full screen,
        // which a fresh open is unless the user keeps the panel.
        assertTrue(canOpenNowPlayingPanel(LayoutMode.Wide, true, windowWidth = 1280.dp))
        assertTrue(canOpenNowPlayingPanel(LayoutMode.Wide, true, windowWidth = 1104.dp))
        assertEquals(
            NowPlayingPresentation.Panel,
            resolveNowPlayingPresentation(LayoutMode.Wide, true, 1280.dp, 800.dp, fullscreen = false),
        )
        assertEquals(
            NowPlayingPresentation.DualPane,
            resolveNowPlayingPresentation(LayoutMode.Wide, true, 1280.dp, 800.dp, fullscreen = true),
        )
    }

    @Test
    fun should_keepTwoColumns_when_wideButShort() {
        // A landscape handset is Wide by width but short: the dense two columns, no panel.
        assertFalse(canOpenNowPlayingPanel(LayoutMode.Wide, false, windowWidth = 1200.dp))
        assertEquals(
            NowPlayingPresentation.Landscape,
            resolveNowPlayingPresentation(LayoutMode.Wide, false, 844.dp, 400.dp, fullscreen = false),
        )
        // A short AND narrow split half stays on the phone column.
        assertEquals(
            NowPlayingPresentation.Phone,
            resolveNowPlayingPresentation(LayoutMode.Compact, false, 411.dp, 400.dp, fullscreen = false),
        )
    }

    @Test
    fun should_keepTheUsersChoice_when_theWindowChanges() {
        // Growing out of Compact lands in the Full state; Medium ⇄ Wide keeps the user's choice.
        assertTrue(fullscreenAfterLayoutChange(LayoutMode.Compact, LayoutMode.Medium, expanded = true, wasFullscreen = false))
        assertTrue(fullscreenAfterLayoutChange(LayoutMode.Wide, LayoutMode.Medium, expanded = true, wasFullscreen = true))
        assertFalse(fullscreenAfterLayoutChange(LayoutMode.Medium, LayoutMode.Wide, expanded = true, wasFullscreen = false))
        // Any other arrival starts as the user keeps it: full window unless the panel is preferred.
        assertTrue(fullscreenAfterLayoutChange(LayoutMode.Tabletop, LayoutMode.Wide, expanded = true, wasFullscreen = false))
        assertFalse(
            fullscreenAfterLayoutChange(LayoutMode.Tabletop, LayoutMode.Wide, expanded = true, wasFullscreen = true, panelPreferred = true),
        )
        // Outside those tiers the flag is inert and kept as it was.
        assertTrue(fullscreenAfterLayoutChange(LayoutMode.Medium, LayoutMode.Compact, expanded = true, wasFullscreen = true))
    }

    @Test
    fun should_rememberThePanelChoice() {
        val pref = NowPlayingPanelPreference.InMemory()
        assertFalse(pref.panelPreferred())
        pref.setPanelPreferred(true)
        assertTrue(pref.panelPreferred())
    }

    @Test
    fun should_skipThePanel_when_twoColumnsCannotFitBesideIt() {
        // Pixel Tablet landscape: 1280 − 420 = 860 ≥ 744 → the panel fits beside the shell and the
        // detail column; a 1104 window (684 beside it) doesn't while a column is open.
        val twoColumns = 360.dp * 2 + 24.dp
        assertTrue(canOpenNowPlayingPanel(LayoutMode.Wide, true, windowWidth = 1280.dp, minContentWidth = twoColumns))
        assertFalse(canOpenNowPlayingPanel(LayoutMode.Wide, true, windowWidth = 1104.dp, minContentWidth = twoColumns))
        assertEquals(
            NowPlayingPresentation.DualPane,
            resolveNowPlayingPresentation(LayoutMode.Wide, true, 1104.dp, 800.dp, fullscreen = false, minContentWidth = twoColumns),
        )
    }

    @Test
    fun should_morphFromThePill_when_thePlayerCoversTheBar() {
        assertEquals(PillMorph.CoverAndText, NowPlayingPresentation.Phone.pillMorph)
        assertEquals(PillMorph.CoverAndText, NowPlayingPresentation.Enlarged.pillMorph)
        assertEquals(PillMorph.Cover, NowPlayingPresentation.DualPane.pillMorph)
        assertEquals(PillMorph.Cover, NowPlayingPresentation.Landscape.pillMorph)
    }

    @Test
    fun should_notMorph_when_thePanelOpensBesideTheBar_or_onTheHinge() {
        assertEquals(PillMorph.None, NowPlayingPresentation.Panel.pillMorph)
        assertEquals(PillMorph.None, NowPlayingPresentation.Tabletop.pillMorph)
    }

    @Test
    fun should_morph_when_thePlayerOpensOrClosesInAFullState() {
        val p = NowPlayingPresentation.Panel
        val e = NowPlayingPresentation.Enlarged
        val latch = PillMorphLatch(expanded = false, presentation = NowPlayingPresentation.Phone)
        // Opens straight into the enlarged phone (no panel fits).
        assertEquals(PillMorph.CoverAndText, latch.morphFor(expanded = true, presentation = e))
        // Closes from it.
        assertEquals(PillMorph.CoverAndText, latch.morphFor(expanded = false, presentation = e))
        // Opens as the panel, toggles to Full, then closes from Full.
        assertEquals(PillMorph.None, latch.morphFor(expanded = true, presentation = p))
        latch.morphFor(expanded = true, presentation = e)
        assertEquals(PillMorph.CoverAndText, latch.morphFor(expanded = false, presentation = e))
    }

    @Test
    fun should_notMorph_when_theCornerToggleMovesTheBar_withThePlayerOpen() {
        val p = NowPlayingPresentation.Panel
        val d = NowPlayingPresentation.DualPane
        val latch = PillMorphLatch(expanded = false, presentation = p)
        assertEquals(PillMorph.None, latch.morphFor(expanded = true, presentation = p))
        // Panel → two columns: the bar hides while the player stays open.
        assertEquals(PillMorph.None, latch.morphFor(expanded = true, presentation = d))
        // And back: the bar returns, still no morph.
        assertEquals(PillMorph.None, latch.morphFor(expanded = true, presentation = p))
    }

    @Test
    fun should_dropTheMorph_when_thePresentationChangesMidTransition() {
        val latch = PillMorphLatch(expanded = false, presentation = NowPlayingPresentation.Phone)
        assertEquals(PillMorph.CoverAndText, latch.morphFor(expanded = true, presentation = NowPlayingPresentation.Phone))
        // Rotated while open: both ends drop the morph until the next open or close.
        assertEquals(PillMorph.None, latch.morphFor(expanded = true, presentation = NowPlayingPresentation.Landscape))
        assertEquals(PillMorph.Cover, latch.morphFor(expanded = false, presentation = NowPlayingPresentation.Landscape))
    }

    @Test
    fun should_showTheLyricHint_atMostOnceADay() {
        val today = LocalDate.of(2026, 9, 30)
        assertTrue(lyricIdleHintAllowed(null, today))
        assertFalse(lyricIdleHintAllowed(today.toEpochDay(), today))
        assertTrue(lyricIdleHintAllowed(today.toEpochDay(), today.plusDays(1)))
    }

    @Test
    fun should_claimTheHintOnce_when_askedTwiceTheSameDay() {
        val store = LyricHintStore.InMemory()
        val today = LocalDate.of(2026, 9, 30)
        assertTrue(lyricIdleHintAllowed(store.lastShownEpochDay(), today))
        store.markShown(today.toEpochDay())
        assertFalse(lyricIdleHintAllowed(store.lastShownEpochDay(), today))
    }
}
