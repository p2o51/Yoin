package com.gpo.yoin.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window
import javax.swing.BorderFactory
import javax.swing.JMenu
import javax.swing.JMenuBar

/**
 * Windows' own window frame in the app's colours (YOI-75): Windows 11 paints the title bar (and the thin border)
 * in a colour the app gives it through DWM, so the title bar and the menu bar under it match the window's top row
 * instead of standing out white. Dark mode also switches the caption buttons to their dark look. Off Windows, or on
 * a Windows that doesn't take a caption colour (Windows 10), nothing changes.
 */
object WindowsChrome {
    // dwmapi's DWMWINDOWATTRIBUTE values.
    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    private const val DWMWA_BORDER_COLOR = 34
    private const val DWMWA_CAPTION_COLOR = 35
    private const val DWMWA_TEXT_COLOR = 36

    @Suppress("FunctionName")
    private interface Dwm : StdCallLibrary {
        fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: IntByReference, size: Int): Int
    }

    // uxtheme's SetWindowThemeAttribute(WTA_NONCLIENT) flags.
    private const val WTA_NONCLIENT = 1
    private const val WTNCA_NODRAWCAPTION = 0x1
    private const val WTNCA_NODRAWICON = 0x2

    @Suppress("FunctionName")
    private interface UxTheme : StdCallLibrary {
        fun SetWindowThemeAttribute(hwnd: Pointer, attribute: Int, options: Pointer, size: Int): Int
    }

    private val uxTheme: UxTheme? by lazy {
        if (!DesktopOs.isWindows) return@lazy null
        runCatching { Native.load("uxtheme", UxTheme::class.java) }
            .onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("chrome", "uxtheme not loaded", it) }.getOrNull()
    }

    private val dwm: Dwm? by lazy {
        if (!DesktopOs.isWindows) return@lazy null
        runCatching { Native.load("dwmapi", Dwm::class.java) }
            .onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("chrome", "dwmapi not loaded", it) }.getOrNull()
    }

    /** Windows' COLORREF: 0x00BBGGRR. */
    private fun colorRef(c: Color): Int {
        val argb = c.toArgb()
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (b shl 16) or (g shl 8) or r
    }

    /** Paints [window]'s title bar [caption] with [text] on it; [dark] for the dark caption buttons. */
    fun applyTitleBar(window: Window, caption: Color, text: Color, dark: Boolean) {
        val api = dwm ?: return
        if (!window.isDisplayable) return
        runCatching {
            val hwnd = Native.getWindowPointer(window) ?: return
            fun set(attr: Int, value: Int) = api.DwmSetWindowAttribute(hwnd, attr, IntByReference(value), 4)
            set(DWMWA_USE_IMMERSIVE_DARK_MODE, if (dark) 1 else 0)
            set(DWMWA_CAPTION_COLOR, colorRef(caption))
            set(DWMWA_BORDER_COLOR, colorRef(caption))
            set(DWMWA_TEXT_COLOR, colorRef(text))
            hideCaptionIconAndTitle(hwnd)
        }.onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("chrome", "title bar colour not set", it) }
    }

    /**
     * 51 (YOI-75): no icon and no "Yoin" at the title bar's left, like Windows' own Settings. Only the drawing goes:
     * the window keeps its icon for the taskbar and Alt+Tab, its title for those and screen readers, and its system
     * menu (Alt+Space).
     */
    private fun hideCaptionIconAndTitle(hwnd: Pointer) {
        val api = uxTheme ?: return
        val mask = WTNCA_NODRAWCAPTION or WTNCA_NODRAWICON
        val options = com.sun.jna.Memory(8).apply {
            setInt(0, mask) // dwFlags
            setInt(4, mask) // dwMask
        }
        val hr = api.SetWindowThemeAttribute(hwnd, WTA_NONCLIENT, options, 8)
        if (hr != 0) com.gpo.yoin.desktop.app.CrashLog.warn("chrome", "caption icon/title not hidden: 0x${hr.toUInt().toString(16)}", null)
    }

    /** The Swing menu bar under the title bar in the same colours, without its bottom line. */
    fun styleMenuBar(bar: JMenuBar, background: Color, foreground: Color) {
        if (!DesktopOs.isWindows) return
        val bg = java.awt.Color(background.toArgb(), true)
        val text = java.awt.Color(foreground.toArgb(), true)
        // Swing's default look (Metal, Ocean theme) paints the menu bar with its own white gradient whatever the
        // background (Leon's SurfacePro check of 0.8.5: a white bar under the tinted title bar). The basic UI paints
        // just the background.
        if (bar.ui == null || bar.ui.javaClass != javax.swing.plaf.basic.BasicMenuBarUI::class.java) {
            bar.setUI(javax.swing.plaf.basic.BasicMenuBarUI())
        }
        bar.isOpaque = true
        bar.background = bg
        bar.border = BorderFactory.createEmptyBorder(0, 4, 2, 4)
        for (i in 0 until bar.menuCount) {
            (bar.getMenu(i) as JMenu?)?.let { menu ->
                menu.isOpaque = false
                menu.foreground = text
                stylePopup(menu, bg, text)
            }
        }
        bar.repaint()
    }
}

/** A menu's drop-down and its items (submenus too) in the window's colours, so dark mode isn't white with pale text. */
private fun stylePopup(menu: JMenu, bg: java.awt.Color, text: java.awt.Color) {
    val popup = menu.popupMenu
    popup.background = bg
    popup.border = BorderFactory.createLineBorder(java.awt.Color(text.red, text.green, text.blue, 40))
    for (c in popup.components) {
        when (c) {
            is JMenu -> {
                c.isOpaque = true
                c.background = bg
                c.foreground = text
                stylePopup(c, bg, text)
            }
            is javax.swing.JMenuItem -> {
                c.isOpaque = true
                c.background = bg
                c.foreground = text
            }
            is javax.swing.JSeparator -> {
                c.background = bg
                c.foreground = java.awt.Color(text.red, text.green, text.blue, 60)
            }
        }
    }
}

/**
 * Keeps [window]'s Windows title bar (and its menu bar, if any) in the theme's window colour, surfaceContainer, as
 * the theme changes. Call inside the window's theme. Does nothing off Windows.
 */
@androidx.compose.runtime.Composable
fun WindowsChromeColors(window: Window) {
    if (!DesktopOs.isWindows) return
    val c = androidx.compose.material3.MaterialTheme.colorScheme
    val dark = c.surfaceContainer.luminance() < 0.5f
    androidx.compose.runtime.LaunchedEffect(window, c.surfaceContainer, c.onSurface) {
        WindowsChrome.applyTitleBar(window, c.surfaceContainer, c.onSurface, dark)
        (window as? javax.swing.JFrame)?.jMenuBar?.let { WindowsChrome.styleMenuBar(it, c.surfaceContainer, c.onSurface) }
    }
}
