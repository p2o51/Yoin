package com.gpo.yoin.desktop.app

import androidx.compose.ui.window.WindowPlacement
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Settings
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A window left maximised opens maximised, over the frame it un-maximises to. */
class WindowMaximizedNewApiTest {
    private fun screen(x: Int, y: Int, w: Int, h: Int): ScreenArea {
        val b = WindowFrame(x, y, w, h)
        return ScreenArea(WindowFrames.screenId(b), b, WindowFrame(x, y, w, h - 48))
    }

    private val main = screen(0, 0, 1920, 1080)
    private val external = screen(1920, 0, 2560, 1440)
    private val both = listOf(main, external)
    private val floating = WindowFrame(100, 80, 1200, 800)

    /** What Windows reports for a maximised window: a frame just past the display's edges. */
    private fun filling(s: ScreenArea) = WindowFrame(s.usable.x - 8, s.usable.y - 8, s.usable.width + 16, s.usable.height + 16)

    private fun Settings.settle(frame: WindowFrame, placement: WindowPlacement) = WindowFrames.settled(this, frame, placement, both)
    private fun Settings.open(screens: List<ScreenArea> = both) = WindowFrames.opening(this, screens, 960, 620)

    @Test
    fun leftMaximisedItOpensMaximisedOverItsFloatingFrame() {
        val s = Settings().settle(floating, WindowPlacement.Floating).settle(filling(main), WindowPlacement.Maximized)
        assertEquals(WindowOpening(floating, maximized = true), s.open())
        // Un-maximised and moved: a plain window again.
        val moved = floating.copy(x = 300)
        assertEquals(WindowOpening(moved, maximized = false), s.settle(moved, WindowPlacement.Floating).open())
    }

    @Test
    fun fullScreenIsNotKept() {
        val s = Settings().settle(floating, WindowPlacement.Floating)
        assertEquals(s, s.settle(main.bounds, WindowPlacement.Fullscreen))
        assertFalse(s.open().maximized)
    }

    @Test
    fun itOpensOnTheDisplayItFilledOrOnOneThatIsLeft() {
        val s = Settings().settle(floating, WindowPlacement.Floating).settle(filling(external), WindowPlacement.Maximized)
        val there = s.open()
        assertTrue(there.maximized)
        assertEquals(external.id, WindowFrames.screenOf(there.frame!!, both)?.id, "no frame was kept for it: the default size, there")
        assertEquals(WindowOpening(floating, maximized = true), s.open(listOf(main)), "that display is gone: the one that is left")
    }

    @Test
    fun aStoreFromBeforeOpensAsItDid() {
        val file = Files.createTempDirectory("yoin-window").resolve("store.json")
        file.writeText("""{"settings":{"windowFrames":{"${main.id}":{"x":100,"y":80,"width":1200,"height":800}},"windowScreen":"${main.id}"}}""")
        val s = LocalStore(file).data.value.settings
        assertEquals(WindowOpening(floating, maximized = false), s.open())
    }
}
