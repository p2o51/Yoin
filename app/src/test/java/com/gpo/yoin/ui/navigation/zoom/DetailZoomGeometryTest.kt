package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailZoomGeometryTest {

    private val page = Rect(0f, 0f, 1600f, 2560f)
    private val hero = Rect(320f, 200f, 1280f, 1160f)
    private val source = DetailZoomSourceRects(
        container = Rect(100f, 1400f, 340f, 1640f),
        cover = Rect(167f, 1467f, 340f, 1640f),
        coverCornerPx = 24f,
        visibleFraction = 1f,
    )

    /** Where a page-local point lands on screen under [frame]'s layer (origin top-left). */
    private fun onScreen(frame: DetailZoomFrame, local: Offset): Offset =
        page.topLeft + local * frame.scale + frame.translation

    private fun assertRect(expected: Rect, actual: Rect, tolerance: Float = 0.5f) {
        assertEquals(expected.left, actual.left, tolerance)
        assertEquals(expected.top, actual.top, tolerance)
        assertEquals(expected.right, actual.right, tolerance)
        assertEquals(expected.bottom, actual.bottom, tolerance)
    }

    @Test
    fun should_putThePagesHeroOnTheCardsCover_when_theZoomStarts() {
        val frame = DetailZoomGeometry.zoomFrame(0f, page, hero, source, endCornerPx = 80f)

        val heroOnScreen = Rect(onScreen(frame, hero.topLeft), onScreen(frame, hero.bottomRight))
        assertRect(source.cover, heroOnScreen)
        // The card's whole artwork (backdrop included) is the clip on screen, its picture fully over
        // it; the page's own clip is that, kept to the part of the page it covers.
        assertRect(source.container, frame.snapshotClip)
        val clipOnScreen = Rect(onScreen(frame, frame.clip.topLeft), onScreen(frame, frame.clip.bottomRight))
        assertTrue(clipOnScreen.left >= source.container.left - 0.5f && clipOnScreen.top >= source.container.top - 0.5f)
        assertTrue(clipOnScreen.right <= source.container.right + 0.5f && clipOnScreen.bottom <= source.container.bottom + 0.5f)
        assertEquals(1f, frame.snapshotAlpha, 0f)
        // Only the card's picture shows at first: the page fades up under it.
        assertEquals(0f, frame.alpha, 0f)
        assertEquals(1f, DetailZoomGeometry.zoomFrame(DetailZoomTokens.PageFadeInEnd, page, hero, source, 80f).alpha, 1e-4f)
        assertEquals(1f, frame.snapshotScale, 1e-4f)
        assertEquals(source.container.left, frame.snapshotOffset.x, 0.5f)
        assertEquals(source.container.top, frame.snapshotOffset.y, 0.5f)
        assertEquals(24f, frame.clipCornerPx * frame.scale, 0.01f)
        assertEquals(0f, frame.scrimAlpha, 0f)
    }

    @Test
    fun should_beAtRest_when_theZoomEnds() {
        assertEquals(DetailZoomFrame.Rest, DetailZoomGeometry.zoomFrame(1f, page, hero, source, 80f))
        assertEquals(DetailZoomFrame.Rest, DetailZoomGeometry.fallbackFrame(1f, page, 80f))
        assertEquals(DetailZoomFrame.Rest, DetailZoomGeometry.reducedFrame(1f))
        assertFalse(DetailZoomFrame.Rest.clips)
    }

    @Test
    fun should_growTheCoverAndOpenTheClipSteadily_when_progressRises() {
        var lastScale = 0f
        var lastClipWidth = 0f
        listOf(0f, 0.25f, 0.5f, 0.75f, 0.99f).forEach { t ->
            val frame = DetailZoomGeometry.zoomFrame(t, page, hero, source, 80f)
            val clipWidthOnScreen = frame.clip.width * frame.scale
            assertTrue("scale grows at $t", frame.scale > lastScale)
            assertTrue("clip opens at $t", clipWidthOnScreen > lastClipWidth)
            // The hero tracks the straight line from the card's cover to its rest.
            val heroLeft = onScreen(frame, hero.topLeft).x
            assertEquals(source.cover.left + (hero.left - source.cover.left) * t, heroLeft, 0.5f)
            lastScale = frame.scale
            lastClipWidth = clipWidthOnScreen
        }
    }

    @Test
    fun should_fadeTheCardsPictureOutEarly_when_zoomingOpen() {
        assertEquals(1f, DetailZoomGeometry.zoomFrame(0f, page, hero, source, 80f).snapshotAlpha, 0f)
        assertTrue(DetailZoomGeometry.zoomFrame(0.15f, page, hero, source, 80f).snapshotAlpha in 0.01f..0.99f)
        assertEquals(0f, DetailZoomGeometry.zoomFrame(DetailZoomTokens.SnapshotFadeEnd, page, hero, source, 80f).snapshotAlpha, 0f)
    }

    @Test
    fun should_anchorOnTheTopSquare_when_theHeroIsMissingOrDocked() {
        val topSquare = Rect(0f, 0f, 1600f, 1600f)
        assertEquals(topSquare, DetailZoomGeometry.anchorFor(page, null))
        // An album pulled up to its stamp: too small to carry the zoom.
        assertEquals(topSquare, DetailZoomGeometry.anchorFor(page, Rect(1400f, 100f, 1500f, 200f)))
        assertEquals(hero, DetailZoomGeometry.anchorFor(page, hero))
    }

    @Test
    fun should_refuseACard_when_itIsMostlyOffScreen() {
        assertTrue(DetailZoomGeometry.sourceUsable(source))
        assertFalse(DetailZoomGeometry.sourceUsable(source.copy(visibleFraction = 0.3f)))
        assertFalse(DetailZoomGeometry.sourceUsable(null))
    }

    @Test
    fun should_measureTheVisibleShare_when_aCardIsClippedByItsShelf() {
        val full = Rect(0f, 0f, 100f, 100f)
        assertEquals(1f, DetailZoomGeometry.visibleFraction(full, full), 0f)
        assertEquals(0.25f, DetailZoomGeometry.visibleFraction(full, Rect(75f, 0f, 100f, 100f)), 1e-4f)
        assertEquals(0f, DetailZoomGeometry.visibleFraction(full, Rect.Zero), 0f)
    }

    @Test
    fun should_growFromTheMiddleAndFadeIn_when_thereIsNoCard() {
        val start = DetailZoomGeometry.fallbackFrame(0f, page, 80f)
        assertEquals(DetailZoomTokens.FallbackScale, start.scale, 1e-4f)
        assertEquals(0f, start.alpha, 0f)
        // Scaled about the page's centre: the centre stays put.
        val center = Offset(page.width / 2f, page.height / 2f)
        val centerOnScreen = onScreen(start, center)
        assertEquals(center.x, centerOnScreen.x, 0.5f)
        assertEquals(center.y, centerOnScreen.y, 0.5f)
        assertEquals(1f, DetailZoomGeometry.fallbackFrame(DetailZoomTokens.FallbackFadeEnd, page, 80f).alpha, 1e-4f)
    }

    @Test
    fun should_onlyCrossfade_when_motionIsReduced() {
        val half = DetailZoomGeometry.reducedFrame(0.5f)
        assertEquals(1f, half.scale, 0f)
        assertEquals(Offset.Zero, half.translation)
        assertFalse(half.clips)
        assertEquals(0.5f, half.alpha, 0f)
    }

    @Test
    fun should_keepTheClipInsideThePage_when_theHeroSitsLowOnIt() {
        // Mid-way the clip on screen reaches above the page's scaled top: the clip stays on the page.
        listOf(0.25f, 0.5f, 0.75f).forEach { t ->
            val frame = DetailZoomGeometry.zoomFrame(t, page, hero, source, 80f)
            assertTrue(frame.clip.top >= 0f && frame.clip.left >= 0f)
            assertTrue(frame.clip.right <= page.width && frame.clip.bottom <= page.height)
        }
    }
}
