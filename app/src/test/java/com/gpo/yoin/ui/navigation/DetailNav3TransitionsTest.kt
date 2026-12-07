package com.gpo.yoin.ui.navigation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailNav3TransitionsTest {

    @After
    fun tearDown() {
        DetailNav3Transitions.resetForTest()
    }

    @Test
    fun should_defaultToZoom_when_nothingWasStored() {
        assertEquals(DetailTransitionStyle.Zoom, DetailNav3Transitions.resolveStoredStyle(stored = null, legacySlide = false))
    }

    @Test
    fun should_keepSlide_when_thePr468SwitchWasOn() {
        assertEquals(DetailTransitionStyle.Slide, DetailNav3Transitions.resolveStoredStyle(stored = null, legacySlide = true))
    }

    @Test
    fun should_preferTheStoredStyle_when_oneWasPicked() {
        assertEquals(
            DetailTransitionStyle.Standard,
            DetailNav3Transitions.resolveStoredStyle(stored = "standard", legacySlide = true),
        )
        assertEquals(DetailTransitionStyle.Zoom, DetailNav3Transitions.resolveStoredStyle(stored = "bogus", legacySlide = false))
    }

    @Test
    fun should_hostDetailsInWindow_when_zoomOrSlide() {
        DetailNav3Transitions.resetForTest(DetailTransitionStyle.Zoom)
        assertTrue(DetailNav3Transitions.enabled)
        assertTrue(DetailNav3Transitions.zoom)
        DetailNav3Transitions.resetForTest(DetailTransitionStyle.Slide)
        assertTrue(DetailNav3Transitions.enabled)
        assertFalse(DetailNav3Transitions.zoom)
        DetailNav3Transitions.resetForTest(DetailTransitionStyle.Standard)
        assertFalse(DetailNav3Transitions.enabled)
    }

    @Test
    fun stackZIndexPreservesDepthOrderForPushAndPop() {
        val shellZ = DetailNav3Transitions.stackZIndex(1)
        val albumZ = DetailNav3Transitions.stackZIndex(2)
        val artistZ = DetailNav3Transitions.stackZIndex(3)

        assertTrue(albumZ > shellZ)
        assertTrue(artistZ > albumZ)
        // Popping from depth 3 -> 2 places target at z=2 below exiting z=3.
        assertEquals(albumZ, DetailNav3Transitions.popTransform(2).targetContentZIndex)
        assertEquals(shellZ, DetailNav3Transitions.predictivePopTransform(1).targetContentZIndex)
        assertEquals(artistZ, DetailNav3Transitions.pushTransform(3).targetContentZIndex)
    }

    @Test
    fun nav3RoutesWithDistinctInstanceIdsAreDistinctKeys() {
        val first = YoinRoute.Album(albumId = "subsonic:alb-1", instanceId = 1L)
        val second = YoinRoute.Album(albumId = "subsonic:alb-1", instanceId = 2L)
        assertNotEquals(first, second)
        assertEquals(first.albumId, second.albumId)
    }

    @Test
    fun underlayParallaxAndDimStayWithinExpectedIosBounds() {
        assertEquals(0.30f, DetailNav3Transitions.UnderlayParallaxFraction, 0.001f)
        assertTrue(DetailNav3Transitions.UnderlayDimAlpha in 0.70f..0.95f)
        assertTrue(DetailNav3Transitions.PredictivePopDurationMs in 200..450)
    }
}
