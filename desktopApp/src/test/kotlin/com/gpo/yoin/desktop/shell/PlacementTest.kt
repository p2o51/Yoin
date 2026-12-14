package com.gpo.yoin.desktop.shell

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The popup spec's placement rules ([placePopup], 1 px = 1 dp here): rise above the bar, flip, clamp, grow from the anchor. */
class PlacementTest {
    // A 1440 × 900 window: top row 52, bar band 88 (bar room's top at 900 − 80 = 820).
    private val b = popBounds(1440f, 900f, 1f)

    private fun rect(x: Float, y: Float, w: Float, h: Float) = Rect(Offset(x, y), Size(w, h))

    @Test
    fun barPopoverRisesEightAboveTheBarCentredOnItsKey() {
        val heart = rect(1000f, 856f, 28f, 28f)
        val p = placePopup(heart, 360f, 400f, PopSide.ABOVE_BAR, PopAlign.CENTER, 8f, b)
        assertEquals(820f - 8f - 400f, p.y, "bottom 8 above the bar room's top edge")
        assertEquals(1014f - 180f, p.x, "centred on the key")
        assertEquals(180f, p.originX, "grows from the key's x")
        assertEquals(400f, p.originY, "at its bottom edge")
    }

    @Test
    fun barPopoverNearTheWindowEdgeIsClampedEightIn() {
        val key = rect(1400f, 856f, 28f, 28f)
        val p = placePopup(key, 360f, 300f, PopSide.ABOVE_BAR, PopAlign.CENTER, 8f, b)
        assertEquals(1440f - 8f - 360f, p.x)
        assertEquals(1414f - p.x, p.originX, "the origin still points at the key")
    }

    @Test
    fun aTallPopoverIsKeptUnderTheTopRow() {
        val key = rect(700f, 856f, 28f, 28f)
        val p = placePopup(key, 380f, 1000f, PopSide.ABOVE_BAR, PopAlign.CENTER, 8f, b)
        assertEquals(52f + 8f, p.y)
    }

    @Test
    fun belowFlipsAboveWhenThereIsNoRoom() {
        val more = rect(1300f, 700f, 32f, 32f)
        val below = placePopup(rect(1300f, 200f, 32f, 32f), 248f, 300f, PopSide.BELOW, PopAlign.END, 6f, b)
        assertEquals(238f, below.y, "below the button, 6 gap")
        assertEquals(1332f - 248f, below.x, "end-aligned")
        val flipped = placePopup(more, 248f, 300f, PopSide.BELOW, PopAlign.END, 6f, b)
        assertEquals(700f - 6f - 300f, flipped.y, "above it")
        assertEquals(300f, flipped.originY, "grows from its bottom edge, toward the button")
    }

    @Test
    fun aMenuAtThePointerFlipsLeftAndUpAtTheEdgesAndNeverCoversTheBar() {
        val p = placePopup(rect(400f, 300f, 0f, 0f), 248f, 360f, PopSide.POINT, PopAlign.START, 0f, b)
        assertEquals(400f, p.x)
        assertEquals(300f, p.y)
        assertEquals(0f, p.originX)
        assertEquals(0f, p.originY, "grows from the pointer's corner")
        val corner = placePopup(rect(1350f, 700f, 0f, 0f), 248f, 360f, PopSide.POINT, PopAlign.START, 0f, b)
        assertEquals(1350f - 248f, corner.x, "flipped left")
        assertEquals(700f - 360f, corner.y, "flipped up")
        assertEquals(248f, corner.originX)
        assertEquals(360f, corner.originY)
        assertTrue(corner.y + 360f <= 820f - 8f, "clear of the bar")
    }

    @Test
    fun aSubmenuGoesRightOfItsMenuAndFlipsLeftAtTheRightEdge() {
        val menu = rect(500f, 200f, 248f, 32f)
        val right = placePopup(menu, 360f, 380f, PopSide.RIGHT, PopAlign.START, 6f, b)
        assertEquals(500f + 248f + 6f, right.x)
        assertEquals(200f, right.y)
        assertEquals(0f, right.originX, "grows from the menu's side")
        val edge = rect(1000f, 200f, 248f, 32f)
        val left = placePopup(edge, 360f, 380f, PopSide.RIGHT, PopAlign.START, 6f, b)
        assertEquals(1000f - 6f - 360f, left.x, "flipped to the menu's left")
        assertEquals(360f, left.originX)
    }

    @Test
    fun theSafeTriangleHoldsPointsHeadingForTheSubmenu() {
        val apex = Offset(600f, 300f)
        val top = Offset(760f, 220f)
        val bottom = Offset(760f, 600f)
        assertTrue(pointInTriangle(Offset(680f, 320f), apex, top, bottom))
        assertTrue(!pointInTriangle(Offset(620f, 200f), apex, top, bottom), "straight up, to another row")
    }
}
