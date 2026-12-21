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
    fun should_openTheFullPlayer_when_tabletPortraitOrFold() {
        // YOI-146: no side panel anywhere — every window opens its own full player.
        assertEquals(NowPlayingPresentation.Enlarged, nowPlayingFullPresentation(LayoutMode.Medium, 800.dp, 1280.dp))
        assertEquals(NowPlayingPresentation.DualPane, nowPlayingFullPresentation(LayoutMode.Medium, 832.dp, 750.dp))
    }

    @Test
    fun should_openThePhone_when_compact() {
        assertEquals(NowPlayingPresentation.Phone, nowPlayingFullPresentation(LayoutMode.Compact, 576.dp, 1280.dp))
    }

    @Test
    fun should_openTwoColumns_when_tabletLandscape() {
        // Pixel Tablet landscape: the full two-column player, never a half-screen panel (YOI-146).
        assertEquals(NowPlayingPresentation.DualPane, nowPlayingFullPresentation(LayoutMode.Wide, 1280.dp, 800.dp))
        assertEquals(NowPlayingPresentation.DualPane, nowPlayingFullPresentation(LayoutMode.Wide, 1104.dp, 800.dp))
    }

    @Test
    fun should_keepTwoColumns_when_wideButShort() {
        // A landscape handset is Wide by width but short: the dense two columns.
        assertEquals(NowPlayingPresentation.Landscape, nowPlayingFullPresentation(LayoutMode.Wide, 844.dp, 400.dp))
        // A short AND narrow split half stays on the phone column.
        assertEquals(NowPlayingPresentation.Phone, nowPlayingFullPresentation(LayoutMode.Compact, 411.dp, 400.dp))
    }

    @Test
    fun should_keepTheCoverMorph_when_tabletLandscapeRisesFromTheBottom() {
        // YOI-151: a 1280×800 landscape tablet's player rises from the bottom like the phone's (the
        // entrance is the same on every window, see MotionGuardrailTest); the pill's cover still
        // flies into the two-column player, both ends agreeing through the open and the close.
        val dualPane = nowPlayingFullPresentation(LayoutMode.Wide, 1280.dp, 800.dp)
        val latch = PillMorphLatch(expanded = false, presentation = dualPane)
        assertEquals(PillMorph.Cover, latch.morphFor(expanded = true, presentation = dualPane))
        assertEquals(PillMorph.Cover, latch.morphFor(expanded = false, presentation = dualPane))
    }

    @Test
    fun should_morphFromThePill_when_thePlayerCoversTheBar() {
        assertEquals(PillMorph.CoverAndText, NowPlayingPresentation.Phone.pillMorph)
        assertEquals(PillMorph.CoverAndText, NowPlayingPresentation.Enlarged.pillMorph)
        assertEquals(PillMorph.Cover, NowPlayingPresentation.DualPane.pillMorph)
        assertEquals(PillMorph.Cover, NowPlayingPresentation.Landscape.pillMorph)
    }

    @Test
    fun should_notMorph_when_onTheHinge() {
        assertEquals(PillMorph.None, NowPlayingPresentation.Tabletop.pillMorph)
    }

    @Test
    fun should_morph_when_thePlayerOpensOrClosesInAFullState() {
        val e = NowPlayingPresentation.Enlarged
        val latch = PillMorphLatch(expanded = false, presentation = NowPlayingPresentation.Phone)
        assertEquals(PillMorph.CoverAndText, latch.morphFor(expanded = true, presentation = e))
        assertEquals(PillMorph.CoverAndText, latch.morphFor(expanded = false, presentation = e))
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
