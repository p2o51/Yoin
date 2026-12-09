package com.gpo.yoin.desktop.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.app.DevHooks
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer

/**
 * How macOS wants scroll bars shown (YOI-61 phase 2), so Yoin's follow the system like AppKit's do:
 * - **overlay** (System Settings › Appearance › Show scroll bars: "When scrolling", or "Automatically" with a trackpad):
 *   hidden until the list scrolls or the pointer reaches the bar, gone again a moment after
 *   ([com.gpo.yoin.desktop.shell.PageScrollbar]);
 * - **always** ("Always", or "Automatically" with a mouse): always shown, as phase 1 had them.
 *
 * Read from AppKit's own answer, `+[NSScroller preferredScrollerStyle]` (0 legacy = always, 1 overlay), through the
 * Objective-C runtime; anything else (not a Mac, the call failing) keeps them always shown. Main.kt [refresh]es it at
 * launch, when a window gains focus and every few seconds (plugging in a mouse changes it). [overlay] is snapshot
 * state, so a change redraws the bars. Tests never read the system: they see the default (always) unless they set it.
 * `-Pyoin.dev.scrollbars=overlay|always` overrides it.
 */
object ScrollbarMode {
    var overlay by mutableStateOf(false)
        private set

    fun refresh() {
        val now = read() ?: return
        if (now != overlay) overlay = now
    }

    /** Tests: one mode without the system's. */
    fun setForTest(on: Boolean) {
        overlay = on
    }

    private fun read(): Boolean? {
        when (DevHooks.setting("yoin.dev.scrollbars")?.lowercase()) {
            "overlay" -> return true
            "always" -> return false
        }
        if (!System.getProperty("os.name").orEmpty().lowercase().contains("mac")) return null
        return runCatching {
            val objc = ObjC.lib ?: return null
            val cls = objc.objc_getClass("NSScroller") ?: return null
            val sel = objc.sel_registerName("preferredScrollerStyle") ?: return null
            objc.objc_msgSend(cls, sel) == NS_SCROLLER_STYLE_OVERLAY
        }.getOrNull()
    }

    private const val NS_SCROLLER_STYLE_OVERLAY = 1L

    @Suppress("FunctionName")
    private interface ObjC : Library {
        fun objc_getClass(name: String): Pointer?
        fun sel_registerName(name: String): Pointer?
        fun objc_msgSend(receiver: Pointer, selector: Pointer): Long

        companion object {
            val lib: ObjC? by lazy { runCatching { Native.load("objc", ObjC::class.java) }.getOrNull() }
        }
    }
}
