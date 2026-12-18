package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.jetbrains.JBR
import com.jetbrains.WindowDecorations
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Window

/**
 * The window's title bar, merged with Yoin's top row (owner 2026-12-03: traffic lights and the top
 * row's icons on one centre axis, like Spotify for Mac).
 *
 * On the JetBrains Runtime (Android Studio's JBR runs `gradle run`) the native title bar is made
 * [ShellLayout.TOP_ROW] tall, so macOS centres the traffic lights on the row; empty parts of the row
 * hand the press back to the system ([dragRegion]: drag to move, double-click to zoom). On other JDKs
 * the window keeps the full-size content view with the standard title bar, and [dragRegion] moves the
 * window itself.
 */
class TitleBarBridge(private val window: Window) {
    private val titleBar: WindowDecorations.CustomTitleBar? = runCatching {
        // The Mac, and Windows too (51, YOI-75: one row, like the Mac, with the system's own minimise / maximise /
        // close at the end; the row leaves them [rightInset]). Elsewhere, or on a JDK without JBR's API, the system
        // title bar stays.
        val os = com.gpo.yoin.desktop.DesktopOs
        if (!(os.isMac || os.isWindows) || !JBR.isWindowDecorationsSupported()) return@runCatching null
        val deco = JBR.getWindowDecorations()
        val tb = deco.createCustomTitleBar()
        tb.height = ShellLayout.TOP_ROW
        // Keep the system's title text out of the row; the traffic lights (Windows: caption buttons) stay.
        tb.putProperty("controls.visible", true)
        (window as? Frame)?.let { deco.setCustomTitleBar(it, tb) }
        tb
    }.onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("chrome", "custom title bar not set", it) }.getOrNull()
        .also {
            com.gpo.yoin.desktop.app.CrashLog.info(
                "chrome",
                if (it != null) "title bar: one row (JBR), insets ${it.leftInset}/${it.rightInset}" else "title bar: system (${System.getProperty("java.vm.vendor")})",
            )
        }

    init {
        // Diagnostics (YOI-80: on the tester's Surface the wheel didn't scroll; CI's real mouse did): log the first
        // few wheel events this window gets, so a log from that machine says whether they reach Java.
        if (com.gpo.yoin.desktop.DesktopOs.isWindows) {
            var seen = 0
            runCatching {
                java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(
                    { e ->
                        if (seen < 8 && e is java.awt.event.MouseWheelEvent) {
                            seen++
                            com.gpo.yoin.desktop.app.CrashLog.info(
                                "input",
                                "wheel ${e.preciseWheelRotation} at ${e.x},${e.y} on ${e.component?.javaClass?.simpleName}",
                            )
                        }
                    },
                    java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK,
                )
            }
        }
    }

    val isNative: Boolean get() = titleBar != null

    /** The traffic lights' width (left inset), for the row's leading space; none off the Mac. */
    val leftInset: Float get() = titleBar?.leftInset?.takeIf { it > 0f } ?: if (com.gpo.yoin.desktop.DesktopOs.isMac) 78f else 0f

    /** The space the system's caption buttons take at the row's end (Windows); none on the Mac. */
    val rightInset: Float get() = titleBar?.rightInset?.takeIf { it > 0f } ?: 0f

    /** Windows: the caption buttons' dark look for a dark row. */
    fun setControlsDark(dark: Boolean) {
        if (!com.gpo.yoin.desktop.DesktopOs.isWindows) return
        titleBar?.putProperty("controls.dark", dark)
    }

    /** Called from pointer handlers of the row's empty parts: the press belongs to the window. */
    fun passToSystem() {
        titleBar?.forceHitTest(false)
    }

    /** Called for events over the row's keys: they stay in the app (Windows' title bar takes them otherwise). */
    fun keepInApp() {
        titleBar?.forceHitTest(true)
    }


    fun manualDrag(start: Point, windowStart: Point) {
        val now = MouseInfo.getPointerInfo()?.location ?: return
        window.setLocation(windowStart.x + now.x - start.x, windowStart.y + now.y - start.y)
    }

    fun windowLocation(): Point = window.location

    fun toggleZoom() {
        val f = window as? Frame ?: return
        f.extendedState = if (f.extendedState and Frame.MAXIMIZED_BOTH != 0) Frame.NORMAL else Frame.MAXIMIZED_BOTH
    }
}

val LocalTitleBar = staticCompositionLocalOf<TitleBarBridge?> { null }

/**
 * Marks a part of the top row as window chrome: with the native title bar every pointer event there is
 * handed to the system; without it, a drag moves the window and a double-click zooms it.
 */
fun Modifier.dragRegion(bridge: TitleBarBridge?): Modifier = if (bridge == null) this else pointerInput(bridge) {
    if (bridge.isNative) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                bridge.passToSystem()
            }
        }
    } else {
        var lastDown = 0L
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            if (down.uptimeMillis - lastDown < 350) bridge.toggleZoom()
            lastDown = down.uptimeMillis
            val start = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
            val origin = bridge.windowLocation()
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                bridge.manualDrag(start, origin)
            }
        }
    }
}

/**
 * The row's keys (a group of them: Back / Forward, Home + search, the end keys): every pointer event over them stays
 * in the app. Windows asks JBR on each mouse move whether the point is caption or app, and a move over a key that
 * nobody claims counted as caption, so a press on the search box dragged the window (CI ui-checks, 51 YOI-75).
 * The empty space under them hands its events to the system ([dragRegion]).
 */
fun Modifier.titleKeys(bridge: TitleBarBridge?): Modifier =
    if (bridge == null || !bridge.isNative) this else pointerInput(bridge) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                bridge.keepInApp()
            }
        }
    }
