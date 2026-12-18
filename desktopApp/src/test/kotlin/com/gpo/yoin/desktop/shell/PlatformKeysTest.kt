package com.gpo.yoin.desktop.shell

import kotlin.test.Test
import kotlin.test.assertEquals

/** YOI-75: key hints written the Mac's way read as Windows writes them off the Mac. */
class PlatformKeysTest {
    private fun win(keys: String) = platformKeys(keys, mac = false)

    @Test
    fun theMacKeepsItsSymbols() {
        assertEquals("⇧⌘ D", platformKeys("⇧⌘ D", mac = true))
        assertEquals("按 ⌘N", platformText("按 ⌘N", mac = true))
    }

    @Test
    fun modifiersBecomeWindowsNamesInWindowsOrder() {
        assertEquals("Ctrl", win("⌘"))
        assertEquals("Ctrl F", win("⌘ F"))
        assertEquals("Ctrl+←", win("⌘←"))
        assertEquals("Ctrl+Shift D", win("⇧⌘ D"))
        assertEquals("Ctrl Shift P", win("⌘ ⇧ P"))
        assertEquals("Ctrl Shift D", win("⇧ ⌘ D"))
        assertEquals("Ctrl+1 Ctrl+2", win("⌘1 ⌘2"))
        assertEquals("Ctrl ↵", win("⌘ ↵"))
        assertEquals("← →", win("← →"))
        assertEquals("Esc", win("Esc"))
    }

    @Test
    fun chordsInsideSentences() {
        assertEquals("播放时按 Ctrl+N，就能写", platformText("播放时按 ⌘N，就能写", mac = false))
        assertEquals("Press Ctrl+N while it plays.", platformText("Press ⌘N while it plays.", mac = false))
        assertEquals("翻译（Ctrl+T）使用", platformText("翻译（⌘T）使用", mac = false))
    }
}
