package com.gpo.yoin.ui.navigation.keyboard

import android.view.KeyEvent
import com.gpo.yoin.R
import com.gpo.yoin.player.PlayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellShortcutsTest {

    private fun press(
        keyCode: Int,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        meta: Boolean = false,
    ) = shellShortcutFor(keyCode, ctrl = ctrl, alt = alt, shift = shift, meta = meta)

    @Test
    fun should_mapEveryShortcut_when_itsChordIsPressed() {
        assertEquals(ShellShortcut.PlayPause, press(KeyEvent.KEYCODE_SPACE))
        assertEquals(ShellShortcut.Next, press(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = true))
        assertEquals(ShellShortcut.Previous, press(KeyEvent.KEYCODE_DPAD_LEFT, ctrl = true))
        assertEquals(ShellShortcut.SeekBack, press(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(ShellShortcut.SeekForward, press(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(ShellShortcut.Shuffle, press(KeyEvent.KEYCODE_S, ctrl = true, alt = true))
        assertEquals(ShellShortcut.Repeat, press(KeyEvent.KEYCODE_R, ctrl = true))
        assertEquals(ShellShortcut.Like, press(KeyEvent.KEYCODE_D, ctrl = true))
        assertEquals(ShellShortcut.NowPlaying, press(KeyEvent.KEYCODE_P, ctrl = true, shift = true))
        assertEquals(ShellShortcut.Lyrics, press(KeyEvent.KEYCODE_L, ctrl = true))
        assertEquals(ShellShortcut.Queue, press(KeyEvent.KEYCODE_U, ctrl = true, alt = true))
        assertEquals(ShellShortcut.Search, press(KeyEvent.KEYCODE_F, ctrl = true))
        assertEquals(ShellShortcut.Search, press(KeyEvent.KEYCODE_K, ctrl = true))
        assertEquals(ShellShortcut.Back, press(KeyEvent.KEYCODE_LEFT_BRACKET, ctrl = true))
        assertEquals(ShellShortcut.Settings, press(KeyEvent.KEYCODE_COMMA, ctrl = true))
        assertEquals(ShellShortcut.Home, press(KeyEvent.KEYCODE_1, ctrl = true))
        assertEquals(ShellShortcut.Library, press(KeyEvent.KEYCODE_2, ctrl = true))
        assertEquals(ShellShortcut.Memories, press(KeyEvent.KEYCODE_3, ctrl = true))
        assertEquals(ShellShortcut.AllMemories, press(KeyEvent.KEYCODE_4, ctrl = true))
    }

    @Test
    fun should_matchTheDesktopApp_when_goingToMemoriesOrAllMemories() {
        // The desktop's ⌘3 opens Memories and ⌘4 the All Memories page (YoinShell.handleShortcut).
        assertEquals(ShortcutChord(KeyEvent.KEYCODE_3, ctrl = true), ShellShortcut.Memories.chord)
        assertEquals(ShortcutChord(KeyEvent.KEYCODE_4, ctrl = true), ShellShortcut.AllMemories.chord)
    }

    @Test
    fun should_showCtrlFFirst_when_searchTakesTwoChords() {
        assertEquals(ShortcutChord(KeyEvent.KEYCODE_F, ctrl = true), ShellShortcut.Search.chord)
        assertEquals(2, ShellShortcut.Search.chords.size)
    }

    @Test
    fun should_giveEveryShortcutItsOwnChords_when_listed() {
        val chords = ShellShortcut.entries.flatMap { it.chords }
        assertEquals(chords.size, chords.toSet().size)
        ShellShortcut.entries.forEach { shortcut ->
            shortcut.chords.forEach { chord ->
                assertEquals(shortcut, press(chord.keyCode, chord.ctrl, chord.alt, chord.shift))
            }
        }
    }

    @Test
    fun should_leaveTheSystemsCtrlChordsAlone_when_listed() {
        // Ctrl+Space switches the keyboard language and Ctrl+Alt+Del / Ctrl+Alt+T are the system's.
        val reserved = listOf(
            ShortcutChord(KeyEvent.KEYCODE_SPACE, ctrl = true),
            ShortcutChord(KeyEvent.KEYCODE_SPACE, ctrl = true, shift = true),
            ShortcutChord(KeyEvent.KEYCODE_DEL, ctrl = true, alt = true),
            ShortcutChord(KeyEvent.KEYCODE_FORWARD_DEL, ctrl = true, alt = true),
            ShortcutChord(KeyEvent.KEYCODE_T, ctrl = true, alt = true),
        )
        ShellShortcut.entries.flatMap { it.chords }.forEach { assertFalse(it.toString(), it in reserved) }
    }

    @Test
    fun should_returnNull_when_modifiersDoNotMatchExactly() {
        assertNull(press(KeyEvent.KEYCODE_DPAD_RIGHT, shift = true))
        assertNull(press(KeyEvent.KEYCODE_DPAD_LEFT, alt = true))
        assertNull(press(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = true, shift = true))
        assertNull(press(KeyEvent.KEYCODE_R, ctrl = true, shift = true))
        assertNull(press(KeyEvent.KEYCODE_U, ctrl = true))
        assertNull(press(KeyEvent.KEYCODE_L))
        assertNull(press(KeyEvent.KEYCODE_SPACE, ctrl = true))
        assertNull(press(KeyEvent.KEYCODE_S, ctrl = true))
        assertNull(press(KeyEvent.KEYCODE_P, ctrl = true))
        assertNull(press(KeyEvent.KEYCODE_K))
        assertNull(press(KeyEvent.KEYCODE_5, ctrl = true))
    }

    @Test
    fun should_leaveEveryChordToTheSystem_when_metaIsHeld() {
        // The window manager keeps every Meta chord (PhoneWindowManager), so none may be a shortcut,
        // whether Meta stands in for Ctrl (⌘K) or comes on top of the chord.
        ShellShortcut.entries.flatMap { it.chords }.forEach { chord ->
            assertNull(press(chord.keyCode, alt = chord.alt, shift = chord.shift, meta = true))
            assertNull(
                press(chord.keyCode, ctrl = chord.ctrl, alt = chord.alt, shift = chord.shift, meta = true),
            )
        }
        assertNull(press(KeyEvent.KEYCODE_SLASH, meta = true))
        assertNull(press(KeyEvent.KEYCODE_TAB, meta = true))
    }

    @Test
    fun should_routeToTheWindow_when_aMetaChordArrives() {
        listOf(KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_DPAD_RIGHT).forEach {
            assertEquals(
                ShellKeyRoute.Window,
                shellKeyRoute(ShellKeyEvent(it, down = true, meta = true), heldKeyCode = null, typing = false),
            )
            // What the Pixel Tablet does send for ⌘K: only the key's release, after Meta's, with no
            // modifier and its press never seen. It is no shortcut either.
            assertEquals(
                ShellKeyRoute.Window,
                shellKeyRoute(ShellKeyEvent(it, down = false), heldKeyCode = null, typing = false),
            )
        }
    }

    @Test
    fun should_carryCtrlAltShiftInMetaState_when_shownInTheSystemList() {
        assertEquals(0, ShellShortcut.PlayPause.chord.metaState)
        assertEquals(
            KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON,
            ShellShortcut.Shuffle.chord.metaState,
        )
        assertEquals(
            KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON,
            ShellShortcut.NowPlaying.chord.metaState,
        )
    }

    @Test
    fun should_needASong_when_aPlayerShortcutIsPressed() {
        listOf(
            ShellShortcut.PlayPause,
            ShellShortcut.Next,
            ShellShortcut.Previous,
            ShellShortcut.SeekBack,
            ShellShortcut.SeekForward,
            ShellShortcut.Shuffle,
            ShellShortcut.Repeat,
            ShellShortcut.Like,
            ShellShortcut.NowPlaying,
            ShellShortcut.Lyrics,
            ShellShortcut.Queue,
        ).forEach { shortcut ->
            assertFalse(
                shortcut.name,
                shortcut.isAvailable(hasTrack = false, nowPlayingOpen = false, canLike = true, canGoBack = true),
            )
            assertTrue(
                shortcut.name,
                shortcut.isAvailable(hasTrack = true, nowPlayingOpen = false, canLike = true, canGoBack = true),
            )
        }
    }

    @Test
    fun should_skipLike_when_theServiceKeepsNoFavorites() {
        assertFalse(
            ShellShortcut.Like.isAvailable(hasTrack = true, nowPlayingOpen = true, canLike = false, canGoBack = true),
        )
    }

    @Test
    fun should_closeNowPlaying_when_itIsOpenWithoutASong() {
        assertTrue(
            ShellShortcut.NowPlaying.isAvailable(hasTrack = false, nowPlayingOpen = true, canLike = false, canGoBack = true),
        )
    }

    @Test
    fun should_leaveBackAlone_when_nothingInTheShellIsOpen() {
        assertFalse(
            ShellShortcut.Back.isAvailable(hasTrack = true, nowPlayingOpen = false, canLike = true, canGoBack = false),
        )
        assertTrue(
            ShellShortcut.Back.isAvailable(hasTrack = false, nowPlayingOpen = false, canLike = false, canGoBack = true),
        )
    }

    @Test
    fun should_alwaysAnswer_when_aGoShortcutIsPressed() {
        listOf(
            ShellShortcut.Search,
            ShellShortcut.Settings,
            ShellShortcut.Home,
            ShellShortcut.Library,
            ShellShortcut.Memories,
            ShellShortcut.AllMemories,
        ).forEach { shortcut ->
            assertTrue(
                shortcut.name,
                shortcut.isAvailable(hasTrack = false, nowPlayingOpen = false, canLike = false, canGoBack = false),
            )
        }
    }

    private fun space(down: Boolean = true, repeatCount: Int = 0) =
        ShellKeyEvent(KeyEvent.KEYCODE_SPACE, down = down, repeatCount = repeatCount)

    @Test
    fun should_togglePlayback_when_spaceIsPressedAndNothingIsTyping() {
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.PlayPause),
            shellKeyRoute(space(), heldKeyCode = null, typing = false),
        )
    }

    @Test
    fun should_leaveSpaceToTheWindow_when_theUserIsTyping() {
        assertEquals(ShellKeyRoute.Window, shellKeyRoute(space(), heldKeyCode = null, typing = true))
        assertEquals(
            ShellKeyRoute.Window,
            shellKeyRoute(space(repeatCount = 3), heldKeyCode = null, typing = true),
        )
        assertEquals(ShellKeyRoute.Window, shellKeyRoute(space(down = false), heldKeyCode = null, typing = true))
    }

    @Test
    fun should_toggleAndNotClick_when_aNonTextControlHoldsFocus() {
        // A focused card or button is not typing: the press is the shell's before the
        // window sees it, and its repeats and release are swallowed, so the control
        // never gets a press to turn into a click on key-up.
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.PlayPause),
            shellKeyRoute(space(), heldKeyCode = null, typing = false),
        )
        val held = KeyEvent.KEYCODE_SPACE
        assertEquals(ShellKeyRoute.Swallow, shellKeyRoute(space(repeatCount = 1), held, typing = false))
        assertEquals(ShellKeyRoute.Swallow, shellKeyRoute(space(repeatCount = 2), held, typing = false))
        assertEquals(ShellKeyRoute.Swallow, shellKeyRoute(space(down = false), held, typing = false))
        assertTrue(ShellShortcut.PlayPause.keepsKeyWhenIdle)
    }

    @Test
    fun should_notToggleAgain_when_spaceRepeatsWithoutAHeldShortcut() {
        assertEquals(ShellKeyRoute.Window, shellKeyRoute(space(repeatCount = 1), heldKeyCode = null, typing = false))
    }

    @Test
    fun should_leaveEnterAndDpadToTheFocusedControl_when_pressed() {
        listOf(
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_TAB,
        ).forEach { keyCode ->
            assertEquals(
                ShellKeyRoute.Window,
                shellKeyRoute(ShellKeyEvent(keyCode, down = true), heldKeyCode = null, typing = false),
            )
        }
        assertEquals(
            ShellKeyRoute.Window,
            shellKeyRoute(
                ShellKeyEvent(KeyEvent.KEYCODE_ENTER, down = true),
                heldKeyCode = KeyEvent.KEYCODE_SPACE,
                typing = false,
            ),
        )
    }

    @Test
    fun should_giveCtrlChordsBackToTheWindow_when_theyDoNothingNow() {
        ShellShortcut.entries.filter { it != ShellShortcut.PlayPause }.forEach { shortcut ->
            assertFalse(shortcut.name, shortcut.keepsKeyWhenIdle)
        }
    }

    @Test
    fun should_togglePlayback_when_theWindowAteSpacesPressToLeaveTouchMode() {
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.PlayPause, onRelease = true),
            shellKeyRoute(space(down = false), heldKeyCode = null, typing = false, pressTaken = true),
        )
    }

    @Test
    fun should_leaveTheTakenRelease_when_aTextFieldNowTakesTheKeyboard() {
        assertEquals(
            ShellKeyRoute.Window,
            shellKeyRoute(space(down = false), heldKeyCode = null, typing = true, pressTaken = true),
        )
    }

    @Test
    fun should_leaveATakenEnterOrDpadToTheWindow_when_released() {
        listOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_DOWN).forEach { keyCode ->
            assertEquals(
                ShellKeyRoute.Window,
                shellKeyRoute(
                    ShellKeyEvent(keyCode, down = false),
                    heldKeyCode = null,
                    typing = false,
                    pressTaken = true,
                ),
            )
        }
    }

    @Test
    fun should_seeAPressAsTaken_when_itsReleaseComesUnseenAfterLeavingTouchMode() {
        assertTrue(pressTakenByTouchMode(releaseDownTime = 1_000, pressSeen = false, leftTouchModeAt = 1_002))
        assertTrue(pressTakenByTouchMode(releaseDownTime = 1_000, pressSeen = false, leftTouchModeAt = 1_000))
    }

    @Test
    fun should_notSeeAPressAsTaken_when_itReachedTheShellOrTouchModeWasLeftBeforeIt() {
        // The press got here: its release is an ordinary one.
        assertFalse(pressTakenByTouchMode(releaseDownTime = 1_000, pressSeen = true, leftTouchModeAt = 1_002))
        // Touch mode was left by an earlier key; this press went somewhere else (another window).
        assertFalse(pressTakenByTouchMode(releaseDownTime = 1_000, pressSeen = false, leftTouchModeAt = 900))
        assertFalse(pressTakenByTouchMode(releaseDownTime = 1_000, pressSeen = false, leftTouchModeAt = null))
    }

    private fun arrow(keyCode: Int, down: Boolean = true, repeatCount: Int = 0) =
        ShellKeyEvent(keyCode, down = down, repeatCount = repeatCount)

    @Test
    fun should_seek_when_anArrowIsPressedAndNothingIsTyping() {
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.SeekBack),
            shellKeyRoute(arrow(KeyEvent.KEYCODE_DPAD_LEFT), heldKeyCode = null, typing = false),
        )
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.SeekForward),
            shellKeyRoute(arrow(KeyEvent.KEYCODE_DPAD_RIGHT), heldKeyCode = null, typing = false),
        )
    }

    @Test
    fun should_leaveArrowsToTheTextField_when_theUserIsTyping() {
        listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT).forEach { keyCode ->
            assertEquals(ShellKeyRoute.Window, shellKeyRoute(arrow(keyCode), heldKeyCode = null, typing = true))
            assertEquals(
                ShellKeyRoute.Window,
                shellKeyRoute(arrow(keyCode, repeatCount = 2), heldKeyCode = null, typing = true),
            )
        }
    }

    @Test
    fun should_seekAgainOnEachRepeat_when_anArrowIsHeld() {
        val held = KeyEvent.KEYCODE_DPAD_RIGHT
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.SeekForward, repeat = true),
            shellKeyRoute(arrow(held, repeatCount = 1), heldKeyCode = held, typing = false),
        )
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.SeekForward, repeat = true),
            shellKeyRoute(arrow(held, repeatCount = 7), heldKeyCode = held, typing = false),
        )
        // Its release is still taken, and a repeat while a field now types is too, doing nothing.
        assertEquals(ShellKeyRoute.Swallow, shellKeyRoute(arrow(held, down = false), held, typing = false))
        assertEquals(ShellKeyRoute.Swallow, shellKeyRoute(arrow(held, repeatCount = 3), held, typing = true))
    }

    @Test
    fun should_actOnce_when_aChordOtherThanSeekIsHeld() {
        listOf(ShellShortcut.PlayPause, ShellShortcut.Next, ShellShortcut.Repeat, ShellShortcut.Queue).forEach {
            assertFalse(it.name, it.actsOnRepeat)
            val chord = it.chord
            assertEquals(
                ShellKeyRoute.Swallow,
                shellKeyRoute(
                    ShellKeyEvent(chord.keyCode, down = true, repeatCount = 1, ctrl = chord.ctrl, alt = chord.alt),
                    heldKeyCode = chord.keyCode,
                    typing = false,
                ),
            )
        }
        assertTrue(ShellShortcut.SeekBack.actsOnRepeat)
        assertTrue(ShellShortcut.SeekForward.actsOnRepeat)
    }

    @Test
    fun should_seek_when_theWindowAteAnArrowsPressToLeaveTouchMode() {
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.SeekForward, onRelease = true),
            shellKeyRoute(
                arrow(KeyEvent.KEYCODE_DPAD_RIGHT, down = false),
                heldKeyCode = null,
                typing = false,
                pressTaken = true,
            ),
        )
    }

    @Test
    fun should_takeOnlyThePlayersKeysAndSearch_when_aWindowOverTheShellHandlesThem() {
        val handles: (ShellShortcut) -> Boolean = { it in OverShellShortcuts }
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.PlayPause),
            shellKeyRoute(space(), heldKeyCode = null, typing = false, handles = handles),
        )
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.Next),
            shellKeyRoute(
                ShellKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, down = true, ctrl = true),
                heldKeyCode = null,
                typing = false,
                handles = handles,
            ),
        )
        assertEquals(
            ShellKeyRoute.Shortcut(ShellShortcut.Previous),
            shellKeyRoute(
                ShellKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT, down = true, ctrl = true),
                heldKeyCode = null,
                typing = false,
                handles = handles,
            ),
        )
        // Search's keys bring the shell forward with its Search (YOI-146).
        listOf(KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_K).forEach { key ->
            assertEquals(
                ShellKeyRoute.Shortcut(ShellShortcut.Search),
                shellKeyRoute(ShellKeyEvent(key, down = true, ctrl = true), heldKeyCode = null, typing = false, handles = handles),
            )
        }
        // Plain arrows move focus there, and the shell's other chords are the window's.
        listOf(
            ShellKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, down = true),
            ShellKeyEvent(KeyEvent.KEYCODE_R, down = true, ctrl = true),
            ShellKeyEvent(KeyEvent.KEYCODE_COMMA, down = true, ctrl = true),
            ShellKeyEvent(KeyEvent.KEYCODE_3, down = true, ctrl = true),
        ).forEach { event ->
            assertEquals(ShellKeyRoute.Window, shellKeyRoute(event, heldKeyCode = null, typing = false, handles = handles))
        }
        // The same typing guard as the shell.
        assertEquals(ShellKeyRoute.Window, shellKeyRoute(space(), heldKeyCode = null, typing = true, handles = handles))
        assertEquals(
            setOf(ShellShortcut.PlayPause, ShellShortcut.Next, ShellShortcut.Previous),
            PlaybackKeyShortcuts,
        )
        assertEquals(PlaybackKeyShortcuts + ShellShortcut.Search, OverShellShortcuts)
        // Typing in a window's field, Ctrl+F is the field's.
        assertEquals(
            ShellKeyRoute.Window,
            shellKeyRoute(ShellKeyEvent(KeyEvent.KEYCODE_F, down = true, ctrl = true), heldKeyCode = null, typing = true, handles = handles),
        )
    }

    @Test
    fun should_nameTheRepeatModeCtrlRTurnsOn_when_listed() {
        assertEquals(R.string.shortcut_repeat_one, repeatShortcutLabel(PlayMode.RepeatAll))
        assertEquals(R.string.shortcut_repeat_one, repeatShortcutLabel(PlayMode.Shuffle))
        assertEquals(R.string.shortcut_repeat_off, repeatShortcutLabel(PlayMode.RepeatOne))
        assertEquals(R.string.shortcut_repeat_off, repeatShortcutLabel(PlayMode.ShuffleRepeatOne))
        assertEquals(R.string.shortcut_repeat_all, repeatShortcutLabel(PlayMode.RepeatOff))
        assertEquals(R.string.shortcut_repeat_all, repeatShortcutLabel(PlayMode.ShuffleRepeatOff))
    }

    @Test
    fun should_stepFiveSecondsInsideTheSong_when_seekingFromTheKeyboard() {
        var now = 0L
        val seek = KeyboardSeek { now }
        assertEquals(35_000L, seek.target("a", positionMs = 30_000, durationMs = 200_000, deltaMs = 5_000))
        now = 5_000
        assertEquals(0L, seek.target("a", positionMs = 3_000, durationMs = 200_000, deltaMs = -5_000))
        now = 10_000
        assertEquals(200_000L, seek.target("a", positionMs = 198_000, durationMs = 200_000, deltaMs = 5_000))
        now = 15_000
        // Duration not known yet: only the start bounds it.
        assertEquals(12_000L, seek.target("a", positionMs = 7_000, durationMs = 0, deltaMs = 5_000))
    }

    @Test
    fun should_goOnFromTheLastTarget_when_pressesFollowCloselyInTheSameSong() {
        var now = 1_000L
        val seek = KeyboardSeek { now }
        assertEquals(35_000L, seek.target("a", positionMs = 30_000, durationMs = 200_000, deltaMs = 5_000))
        // The player has not moved yet: a repeat 40 ms later still goes on from 35 s.
        now += 40
        assertEquals(40_000L, seek.target("a", positionMs = 30_000, durationMs = 200_000, deltaMs = 5_000))
        now += 40
        assertEquals(35_000L, seek.target("a", positionMs = 30_000, durationMs = 200_000, deltaMs = -5_000))
        // Another song, or a press long after: from the playhead.
        now += 40
        assertEquals(15_000L, seek.target("b", positionMs = 10_000, durationMs = 200_000, deltaMs = 5_000))
        now += KeyboardSeek.CHAIN_MS
        assertEquals(55_000L, seek.target("b", positionMs = 50_000, durationMs = 200_000, deltaMs = 5_000))
    }
}
