package com.gpo.yoin.ui.navigation.keyboard

import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager

/**
 * One window's side of the keyboard shortcuts: it reads each key before the
 * window's focus system does ([shellKeyRoute]) and hands the shortcuts it
 * [handles] to a [ShellShortcutSink]. The shell window takes them all; a
 * window over it (a detail page, Settings, All Memories) only the player's
 * keys ([PlaybackKeyShortcuts]), so a keyboard plays, pauses and skips from
 * anywhere in the app. Never while a text field takes the keyboard.
 *
 * [keepsIdleKeys]: whether a shortcut that does nothing now still takes its
 * key ([keepsKeyWhenIdle]). The shell keeps Space (never a click there); a
 * window over it gives every idle key back, so Space still works its
 * controls when nothing is playing.
 */
class ShellKeyDispatcher(
    private val activity: Activity,
    private val handles: (ShellShortcut) -> Boolean = { true },
    private val keepsIdleKeys: Boolean = true,
) {
    /** The key whose press a shortcut took: its repeats and release are taken too. */
    private var shortcutKeyDown: Int? = null

    /** The last press that reached [dispatch], by key and down time. */
    private var seenPressKeyCode: Int? = null
    private var seenPressDownTime = 0L

    /** When the window last left touch mode ([SystemClock.uptimeMillis], as key times are). */
    private var leftTouchModeAt: Long? = null

    /** Call once the window exists (onCreate, after super). */
    fun attach() {
        activity.window.decorView.viewTreeObserver.addOnTouchModeChangeListener { inTouchMode ->
            if (!inTouchMode) leftTouchModeAt = SystemClock.uptimeMillis()
        }
    }

    /**
     * Routes [event]: a shortcut goes to [sink] (null: none now, the window
     * keeps every key); anything else, or a shortcut that did nothing, to
     * [window] (the Activity's own `super.dispatchKeyEvent`).
     */
    fun dispatch(event: KeyEvent, sink: ShellShortcutSink?, window: (KeyEvent) -> Boolean): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down && event.repeatCount == 0) {
            seenPressKeyCode = event.keyCode
            seenPressDownTime = event.downTime
        }
        val pressTaken = event.action == KeyEvent.ACTION_UP &&
            pressTakenByTouchMode(
                releaseDownTime = event.downTime,
                pressSeen = seenPressKeyCode == event.keyCode && seenPressDownTime == event.downTime,
                leftTouchModeAt = leftTouchModeAt,
            )
        val route = shellKeyRoute(
            event = ShellKeyEvent(
                keyCode = event.keyCode,
                down = down,
                repeatCount = event.repeatCount,
                ctrl = event.isCtrlPressed,
                alt = event.isAltPressed,
                shift = event.isShiftPressed,
                meta = event.isMetaPressed,
            ),
            heldKeyCode = shortcutKeyDown,
            typing = (down || pressTaken) && isTypingText(),
            pressTaken = pressTaken,
            handles = handles,
        )
        when (route) {
            ShellKeyRoute.Swallow -> {
                if (event.action == KeyEvent.ACTION_UP) shortcutKeyDown = null
                return true
            }
            ShellKeyRoute.Window -> return window(event)
            is ShellKeyRoute.Shortcut -> {
                // A held seek arrow scrubs on; its repeats stay taken whatever the sink says.
                if (route.repeat) {
                    sink?.perform(route.shortcut)
                    return true
                }
                if (sink == null) return window(event)
                val keep = keepsIdleKeys && route.shortcut.keepsKeyWhenIdle
                if (!sink.perform(route.shortcut) && !keep) return window(event)
                if (!route.onRelease) shortcutKeyDown = event.keyCode
                return true
            }
        }
    }

    /** A shortcut that opened another window never sees its key come up here. */
    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) shortcutKeyDown = null
    }

    private fun isTypingText(): Boolean =
        activity.getSystemService(InputMethodManager::class.java)?.isAcceptingText == true
}
