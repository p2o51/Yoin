package com.gpo.yoin.desktop.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Mac 0.8 WP7: the main window comes back where it was left, per display, and never off screen. */
class WindowFramesTest {
    private fun screen(x: Int, y: Int, w: Int, h: Int, menuBar: Int = 33, dock: Int = 0): ScreenArea {
        val b = WindowFrame(x, y, w, h)
        return ScreenArea(WindowFrames.screenId(b), b, WindowFrame(x, y + menuBar, w, h - menuBar - dock))
    }

    private val laptop = screen(0, 0, 1512, 982, dock = 60)
    private val external = screen(1512, -200, 2560, 1440, menuBar = 25)

    @Test
    fun should_restoreTheLastDisplaysFrame_when_thatDisplayIsConnected() {
        val onExternal = WindowFrame(1800, 0, 1600, 1000)
        val onLaptop = WindowFrame(40, 60, 1200, 800)
        val saved = mapOf(laptop.id to onLaptop, external.id to onExternal)
        assertEquals(onExternal, WindowFrames.restore(saved, external.id, listOf(laptop, external), 960, 620))
        assertEquals(onLaptop, WindowFrames.restore(saved, laptop.id, listOf(laptop, external), 960, 620))
    }

    @Test
    fun should_fallBackToAConnectedDisplaysFrame_when_theLastDisplayIsGone() {
        val saved = mapOf(laptop.id to WindowFrame(40, 60, 1200, 800), external.id to WindowFrame(1800, 0, 1600, 1000))
        assertEquals(WindowFrame(40, 60, 1200, 800), WindowFrames.restore(saved, external.id, listOf(laptop), 960, 620))
        assertNull(WindowFrames.restore(mapOf(external.id to WindowFrame(1800, 0, 1600, 1000)), external.id, listOf(laptop), 960, 620), "nothing for this display: the default")
        assertNull(WindowFrames.restore(emptyMap(), null, listOf(laptop), 960, 620))
    }

    @Test
    fun should_clampIntoTheUsableArea_when_theSavedFrameIsOffScreenOrTooBig() {
        val saved = mapOf(laptop.id to WindowFrame(1400, -50, 2000, 1200))
        val r = WindowFrames.restore(saved, laptop.id, listOf(laptop), 960, 620)!!
        assertEquals(WindowFrame(0, 33, 1512, 982 - 33 - 60), r, "fits under the menu bar and above the Dock")
        val small = WindowFrames.clamp(WindowFrame(100, 100, 300, 200), laptop.usable, 960, 620)
        assertEquals(960, small.width)
        assertEquals(620, small.height)
    }

    @Test
    fun should_keepTheFramePerDisplay_when_theWindowSettles() {
        val (frames, last) = WindowFrames.remember(emptyMap(), WindowFrame(1900, 100, 1400, 900), listOf(laptop, external))!!
        assertEquals(external.id, last)
        val (both, last2) = WindowFrames.remember(frames, WindowFrame(20, 40, 1100, 760), listOf(laptop, external))!!
        assertEquals(laptop.id, last2)
        assertEquals(setOf(laptop.id, external.id), both.keys, "the other display's frame is kept")
        assertNull(WindowFrames.remember(emptyMap(), WindowFrame(-5000, -5000, 100, 100), listOf(laptop)), "off every display: not kept")
    }

    @Test
    fun should_pickTheDisplayHoldingTheCentre_when_aWindowSpansTwo() {
        val spanning = WindowFrame(1000, 100, 1200, 800) // centre x 1600: on the external display
        assertEquals(external.id, WindowFrames.screenOf(spanning, listOf(laptop, external))?.id)
    }
}
