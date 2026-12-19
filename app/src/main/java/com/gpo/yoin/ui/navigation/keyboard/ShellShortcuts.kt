package com.gpo.yoin.ui.navigation.keyboard

import android.view.KeyEvent
import androidx.annotation.StringRes
import com.gpo.yoin.R
import com.gpo.yoin.player.PlayMode

/**
 * The shell's keyboard shortcuts for a tablet keyboard or a desktop window:
 * iOS's set (YoinCommands.swift: Controls and Go), with Ctrl where iOS uses
 * ⌘ and Alt where it uses ⌥; Go follows the desktop app (Ctrl+3 Memories,
 * Ctrl+4 All Memories, as its ⌘3 / ⌘4), and Search takes the desktop's and
 * iOS's Ctrl+F besides the Ctrl+K it always had. Meta (⌘ on a Mac keyboard, the launcher key on
 * the Pixel Tablet's) cannot stand in for Ctrl: the window manager keeps every
 * Meta chord for the system (PhoneWindowManager, "Reserve all the META
 * modifier combos for system behavior"), so no app is sent one. Android has no
 * menu bar — the system's shortcut list (Meta + /) shows them, with Ctrl. Esc
 * is the platform's own back key already.
 */
enum class ShellShortcut {
    PlayPause,
    Next,
    Previous,
    SeekBack,
    SeekForward,
    Shuffle,
    Repeat,
    Like,
    NowPlaying,
    Lyrics,
    Queue,
    Search,
    Back,
    Settings,
    Home,
    Library,
    Memories,
    AllMemories,

    /** The desktop shell's full-window Focus. */
    Focus,

    /** The desktop shell's Note key: write a note at this second. */
    WriteNote,

    /** The desktop shell's library rail: covers ⇄ a list with names. */
    ToggleRail,
}

/** A key with exactly these modifiers held. */
data class ShortcutChord(
    val keyCode: Int,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
) {
    /** The chord as [android.view.KeyboardShortcutInfo] takes it. */
    val metaState: Int
        get() = (if (ctrl) KeyEvent.META_CTRL_ON else 0) or
            (if (alt) KeyEvent.META_ALT_ON else 0) or
            (if (shift) KeyEvent.META_SHIFT_ON else 0)
}

/**
 * Every chord that means [this], the one the system's list shows first. ← / → alone seek 5 s, as
 * on iOS and the desktop app (never while typing: [shellKeyRoute]). Ctrl+R steps repeat (iOS's ⌘R),
 * Ctrl+L opens the lyrics (iOS's ⌘L), Ctrl+Alt+U the queue (iOS's ⌥⌘U, Apple Music's Up Next).
 */
val ShellShortcut.chords: List<ShortcutChord>
    get() = when (this) {
        ShellShortcut.PlayPause -> listOf(ShortcutChord(KeyEvent.KEYCODE_SPACE))
        ShellShortcut.Next -> listOf(ShortcutChord(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = true))
        ShellShortcut.Previous -> listOf(ShortcutChord(KeyEvent.KEYCODE_DPAD_LEFT, ctrl = true))
        ShellShortcut.SeekBack -> listOf(ShortcutChord(KeyEvent.KEYCODE_DPAD_LEFT))
        ShellShortcut.SeekForward -> listOf(ShortcutChord(KeyEvent.KEYCODE_DPAD_RIGHT))
        ShellShortcut.Shuffle -> listOf(ShortcutChord(KeyEvent.KEYCODE_S, ctrl = true, alt = true))
        ShellShortcut.Repeat -> listOf(ShortcutChord(KeyEvent.KEYCODE_R, ctrl = true))
        ShellShortcut.Like -> listOf(ShortcutChord(KeyEvent.KEYCODE_D, ctrl = true))
        ShellShortcut.NowPlaying -> listOf(ShortcutChord(KeyEvent.KEYCODE_P, ctrl = true, shift = true))
        ShellShortcut.Lyrics -> listOf(ShortcutChord(KeyEvent.KEYCODE_L, ctrl = true))
        ShellShortcut.Queue -> listOf(ShortcutChord(KeyEvent.KEYCODE_U, ctrl = true, alt = true))
        ShellShortcut.Search -> listOf(
            ShortcutChord(KeyEvent.KEYCODE_F, ctrl = true),
            ShortcutChord(KeyEvent.KEYCODE_K, ctrl = true),
        )
        ShellShortcut.Back -> listOf(ShortcutChord(KeyEvent.KEYCODE_LEFT_BRACKET, ctrl = true))
        ShellShortcut.Settings -> listOf(ShortcutChord(KeyEvent.KEYCODE_COMMA, ctrl = true))
        ShellShortcut.Home -> listOf(ShortcutChord(KeyEvent.KEYCODE_1, ctrl = true))
        ShellShortcut.Library -> listOf(ShortcutChord(KeyEvent.KEYCODE_2, ctrl = true))
        ShellShortcut.Memories -> listOf(ShortcutChord(KeyEvent.KEYCODE_3, ctrl = true))
        ShellShortcut.AllMemories -> listOf(ShortcutChord(KeyEvent.KEYCODE_4, ctrl = true))
        // The desktop shell's Focus has no key of its own: Ctrl+L is Lyrics, and in the desktop shell Lyrics opens
        // Focus (as the desktop app's ⌘L).
        ShellShortcut.Focus -> emptyList()
        ShellShortcut.WriteNote -> listOf(ShortcutChord(KeyEvent.KEYCODE_N, ctrl = true))
        ShellShortcut.ToggleRail -> listOf(ShortcutChord(KeyEvent.KEYCODE_B, ctrl = true))
    }

/** The chord the system's shortcut list shows for [this]. */
val ShellShortcut.chord: ShortcutChord
    get() = chords.first()

/** The player's keys a window outside the shell (a detail page, Settings, All Memories) answers too. */
val PlaybackKeyShortcuts: Set<ShellShortcut> =
    setOf(ShellShortcut.PlayPause, ShellShortcut.Next, ShellShortcut.Previous)

/**
 * Every key a window outside the shell answers: the player's, and Search (YOI-146), which brings the shell
 * forward and opens its Search there.
 */
val OverShellShortcuts: Set<ShellShortcut> = PlaybackKeyShortcuts + ShellShortcut.Search

/**
 * Ctrl+R's label: the repeat mode the press turns on, as Shuffle On / Off is
 * named (iOS's Repeat All / One / Off). The press steps all → one → off → all,
 * the split pill's repeat segment ([PlayMode.nextRepeat]).
 */
@StringRes
fun repeatShortcutLabel(mode: PlayMode): Int {
    val next = mode.nextRepeat()
    return when {
        next.repeatOne -> R.string.shortcut_repeat_one
        next.repeatOff -> R.string.shortcut_repeat_off
        else -> R.string.shortcut_repeat_all
    }
}

/** Whether holding the key acts again on each repeat (seeking scrubs on); every other shortcut acts once. */
val ShellShortcut.actsOnRepeat: Boolean
    get() = this == ShellShortcut.SeekBack || this == ShellShortcut.SeekForward

/**
 * The shortcut a key press means, or null. Modifiers must match exactly
 * (Ctrl+Shift+→ is not Next). A chord with Meta is never one: the system keeps
 * them all, and on Android 17 (Pixel Tablet, 2026-11-13) it sends the app
 * neither the Meta key nor any key pressed while it is held.
 */
fun shellShortcutFor(
    keyCode: Int,
    ctrl: Boolean,
    alt: Boolean,
    shift: Boolean,
    meta: Boolean,
): ShellShortcut? {
    if (meta) return null
    val pressed = ShortcutChord(keyCode, ctrl = ctrl, alt = alt, shift = shift)
    return ShellShortcut.entries.firstOrNull { pressed in it.chords }
}

/** One key event as the shell window gets it, before anything in the window sees it. */
data class ShellKeyEvent(
    val keyCode: Int,
    val down: Boolean,
    val repeatCount: Int = 0,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
    val meta: Boolean = false,
)

/** Where the shell window sends a key event. */
sealed interface ShellKeyRoute {
    /** The window's own handling: a text field, Enter or D-pad on a focused control. */
    data object Window : ShellKeyRoute

    /** Taken with nothing done: the repeats and the release of a key a shortcut took. */
    data object Swallow : ShellKeyRoute

    /**
     * Offered to the shell before the window, so a focused control never turns it into a click.
     * [onRelease]: the window ate the press ([pressTakenByTouchMode]), so the shortcut acts on
     * the release, and nothing of that key is left to swallow.
     */
    data class Shortcut(
        val shortcut: ShellShortcut,
        val onRelease: Boolean = false,
        val repeat: Boolean = false,
    ) : ShellKeyRoute
}

/**
 * Whether the window ate the press of the key now being released to leave
 * touch mode. After a touch, the first Space, Enter, Tab or D-pad press
 * (ViewRootImpl's "navigation keys", unmodified) only takes the window out of
 * touch mode and hands keyboard focus to the first control; when that moves
 * focus the press is consumed before the Activity sees it, and only the
 * release arrives. [pressSeen]: the press with this [releaseDownTime] did
 * reach the shell. [leftTouchModeAt]: when the window last left touch mode.
 */
fun pressTakenByTouchMode(releaseDownTime: Long, pressSeen: Boolean, leftTouchModeAt: Long?): Boolean =
    !pressSeen && leftTouchModeAt != null && leftTouchModeAt >= releaseDownTime

/**
 * Routes [event] before the window's focus system sees it, as iOS does: a
 * shortcut, Space included, acts from anywhere in the shell unless the user
 * is [typing] (a text field has focus or an IME is composing), whatever
 * control holds keyboard focus. [heldKeyCode] is the key a shortcut took on
 * its press; its repeats and release are swallowed so it neither toggles
 * again nor clicks the focused control on key-up. [pressTaken]: the window
 * ate this release's press to leave touch mode ([pressTakenByTouchMode]), so
 * the release acts in its place: the first Space after a touch still toggles.
 * A held key whose shortcut [actsOnRepeat] (the seek arrows) acts again on
 * each repeat ([ShellKeyRoute.Shortcut.repeat]). [handles]: the shortcuts
 * this window answers ([PlaybackKeyShortcuts] outside the shell); every other
 * chord stays the window's.
 */
fun shellKeyRoute(
    event: ShellKeyEvent,
    heldKeyCode: Int?,
    typing: Boolean,
    pressTaken: Boolean = false,
    handles: (ShellShortcut) -> Boolean = { true },
): ShellKeyRoute {
    fun pressed(): ShellShortcut? = shellShortcutFor(
        keyCode = event.keyCode,
        ctrl = event.ctrl,
        alt = event.alt,
        shift = event.shift,
        meta = event.meta,
    )?.takeIf(handles)
    if (heldKeyCode != null && event.keyCode == heldKeyCode) {
        if (event.down && event.repeatCount != 0 && !typing) {
            val held = pressed()
            if (held != null && held.actsOnRepeat) return ShellKeyRoute.Shortcut(held, repeat = true)
        }
        return ShellKeyRoute.Swallow
    }
    if (event.repeatCount != 0 || typing) return ShellKeyRoute.Window
    if (!event.down && !pressTaken) return ShellKeyRoute.Window
    val shortcut = pressed() ?: return ShellKeyRoute.Window
    return ShellKeyRoute.Shortcut(shortcut, onRelease = !event.down)
}

/**
 * Whether [this] keeps its key when it does nothing now. Space is never a
 * click in the shell (Enter is), so with no song it is still taken; the
 * Ctrl chords go back to the window.
 */
val ShellShortcut.keepsKeyWhenIdle: Boolean
    get() = this == ShellShortcut.PlayPause

/**
 * Whether [this] does anything now; one that doesn't leaves the key to the
 * window (as iOS greys the menu item out). The player's keys need a song
 * (without one the arrows move keyboard focus as ever); Like needs a service
 * that keeps favorites; Back needs something open in the shell to close (at
 * the root it never leaves the app).
 */
fun ShellShortcut.isAvailable(
    hasTrack: Boolean,
    nowPlayingOpen: Boolean,
    canLike: Boolean,
    canGoBack: Boolean,
): Boolean = when (this) {
    ShellShortcut.PlayPause,
    ShellShortcut.Next,
    ShellShortcut.Previous,
    ShellShortcut.SeekBack,
    ShellShortcut.SeekForward,
    ShellShortcut.Shuffle,
    ShellShortcut.Repeat,
    ShellShortcut.Lyrics,
    ShellShortcut.Queue,
    ShellShortcut.Focus,
    ShellShortcut.WriteNote,
    -> hasTrack
    ShellShortcut.Like -> hasTrack && canLike
    ShellShortcut.NowPlaying -> hasTrack || nowPlayingOpen
    ShellShortcut.Back -> canGoBack
    ShellShortcut.Search,
    ShellShortcut.Settings,
    ShellShortcut.Home,
    ShellShortcut.Library,
    ShellShortcut.Memories,
    ShellShortcut.AllMemories,
    ShellShortcut.ToggleRail,
    -> true
}

/** What the shell does with a shortcut: true when it acted (the key is then consumed). */
fun interface ShellShortcutSink {
    fun perform(shortcut: ShellShortcut): Boolean
}

/** The shell window: the shell composition hands it its [ShellShortcutSink] while composed. */
interface ShellShortcutHost {
    var shellShortcutSink: ShellShortcutSink?
}
