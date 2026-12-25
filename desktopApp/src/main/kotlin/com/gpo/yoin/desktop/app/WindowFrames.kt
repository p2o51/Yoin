package com.gpo.yoin.desktop.app

import androidx.compose.ui.window.WindowPlacement
import com.gpo.yoin.desktop.data.Settings
import kotlinx.serialization.Serializable

/** The main window's frame in screen points (AWT's coordinates on macOS: the same numbers as dp). */
@Serializable
data class WindowFrame(val x: Int, val y: Int, val width: Int, val height: Int) {
    val centerX: Int get() = x + width / 2
    val centerY: Int get() = y + height / 2
}

/** One display: [id] from its bounds (stable across launches while the arrangement stays), [usable] without the menu bar and Dock. */
data class ScreenArea(val id: String, val bounds: WindowFrame, val usable: WindowFrame)

/** How the main window opens: over [frame] (null = the default size, centred), filling its display when [maximized]. */
data class WindowOpening(val frame: WindowFrame?, val maximized: Boolean)

/**
 * The main window's size and place, remembered per display (Settings.windowFrames, keyed by [screenId]) with the display
 * it was last on (Settings.windowScreen). At launch: that display's frame if it's still connected, else the frame saved
 * for a display that is, else nothing (the default size, centred); always clamped to the display's usable area and the
 * window's minimum size, so a window never comes back off screen or under the menu bar. Whether it was maximised is kept
 * beside the frame (Settings.windowMaximized), so it reopens maximised and un-maximises to the frame it had before.
 */
object WindowFrames {
    /** The window's size when nothing is saved. */
    const val DEFAULT_WIDTH = 1440
    const val DEFAULT_HEIGHT = 900

    fun screenId(bounds: WindowFrame): String = "${bounds.width}x${bounds.height}@${bounds.x},${bounds.y}"

    /** The display holding [frame]'s centre, else the one it overlaps most, else null. */
    fun screenOf(frame: WindowFrame, screens: List<ScreenArea>): ScreenArea? =
        screens.firstOrNull { s -> frame.centerX in s.bounds.x until s.bounds.x + s.bounds.width && frame.centerY in s.bounds.y until s.bounds.y + s.bounds.height }
            ?: screens.maxByOrNull { overlap(frame, it.bounds) }?.takeIf { overlap(frame, it.bounds) > 0 }

    private fun overlap(a: WindowFrame, b: WindowFrame): Long {
        val w = minOf(a.x + a.width, b.x + b.width) - maxOf(a.x, b.x)
        val h = minOf(a.y + a.height, b.y + b.height) - maxOf(a.y, b.y)
        return if (w > 0 && h > 0) w.toLong() * h else 0
    }

    /** [frame] moved and sized to fit [area] (no smaller than [minWidth] × [minHeight] unless the area is). */
    fun clamp(frame: WindowFrame, area: WindowFrame, minWidth: Int, minHeight: Int): WindowFrame {
        val w = frame.width.coerceAtLeast(minWidth).coerceAtMost(area.width)
        val h = frame.height.coerceAtLeast(minHeight).coerceAtMost(area.height)
        val x = frame.x.coerceIn(area.x, area.x + area.width - w)
        val y = frame.y.coerceIn(area.y, area.y + area.height - h)
        return WindowFrame(x, y, w, h)
    }

    /** The frame to open at, or null for the default. */
    fun restore(saved: Map<String, WindowFrame>, lastScreen: String?, screens: List<ScreenArea>, minWidth: Int, minHeight: Int): WindowFrame? {
        val screen = screens.firstOrNull { it.id == lastScreen && it.id in saved } ?: screens.firstOrNull { it.id in saved } ?: return null
        return clamp(saved.getValue(screen.id), screen.usable, minWidth, minHeight)
    }

    /** Settings after the window settled at [frame]: kept for the display it's on, which becomes the last one. */
    fun remember(saved: Map<String, WindowFrame>, frame: WindowFrame, screens: List<ScreenArea>): Pair<Map<String, WindowFrame>, String>? {
        val screen = screenOf(frame, screens) ?: return null
        return (saved + (screen.id to frame)) to screen.id
    }

    /**
     * How to open with [settings]: [restore]'s frame, maximised if it was left so. Left maximised on a connected display
     * that has no frame of its own, it opens there over the default size, not on another display.
     */
    fun opening(settings: Settings, screens: List<ScreenArea>, minWidth: Int, minHeight: Int): WindowOpening {
        val last = screens.firstOrNull { it.id == settings.windowScreen }
        val frame = if (settings.windowMaximized && last != null && last.id !in settings.windowFrames) {
            val w = minOf(DEFAULT_WIDTH, last.usable.width)
            val h = minOf(DEFAULT_HEIGHT, last.usable.height)
            val centred = WindowFrame(last.usable.centerX - w / 2, last.usable.centerY - h / 2, w, h)
            clamp(centred, last.usable, minWidth, minHeight)
        } else {
            restore(settings.windowFrames, settings.windowScreen, screens, minWidth, minHeight)
        }
        return WindowOpening(frame, settings.windowMaximized)
    }

    /**
     * [settings] after the window settled at [frame] in [placement]. Floating: the frame ([remember]), no longer maximised.
     * Maximised: only that and its display, the floating frame stays for un-maximising. Full screen changes nothing.
     */
    fun settled(settings: Settings, frame: WindowFrame, placement: WindowPlacement, screens: List<ScreenArea>): Settings = when (placement) {
        WindowPlacement.Fullscreen -> settings
        WindowPlacement.Maximized -> settings.copy(windowMaximized = true, windowScreen = screenOf(frame, screens)?.id ?: settings.windowScreen)
        WindowPlacement.Floating -> remember(settings.windowFrames, frame, screens)?.let { (frames, screen) ->
            settings.copy(windowFrames = frames, windowScreen = screen, windowMaximized = false)
        } ?: settings
    }

    /** The displays now (AWT). */
    fun screens(): List<ScreenArea> = runCatching {
        val ge = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
        val tk = java.awt.Toolkit.getDefaultToolkit()
        ge.screenDevices.map { d ->
            val c = d.defaultConfiguration
            val b = c.bounds
            val i = tk.getScreenInsets(c)
            val bounds = WindowFrame(b.x, b.y, b.width, b.height)
            ScreenArea(screenId(bounds), bounds, WindowFrame(b.x + i.left, b.y + i.top, b.width - i.left - i.right, b.height - i.top - i.bottom))
        }
    }.getOrDefault(emptyList())
}
