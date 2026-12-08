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
        DetailNav3Transitions.resetForTest(enabled = false)
    }

    @Test
    fun defaultFlagIsOff() {
        DetailNav3Transitions.resetForTest(enabled = false)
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
