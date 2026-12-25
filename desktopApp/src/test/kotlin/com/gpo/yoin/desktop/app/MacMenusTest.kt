package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.TranslationLanguages
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.mb_collapse_rail
import com.gpo.yoin.desktop.res.mb_expand_rail
import com.gpo.yoin.desktop.res.mb_pause
import com.gpo.yoin.desktop.res.mb_play
import com.gpo.yoin.desktop.shell.handleShortcut
import com.gpo.yoin.desktop.shell.handleSideWindowShortcut
import java.awt.event.KeyEvent
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP7: the menu bar's model (MacMenus). Its key equivalents are the window's shortcuts (handleShortcut takes
 * each one while a window is key, since the menu leaves keys to it), its commands reach the app and the windows, and
 * Shuffle / Repeat map onto the phone's play modes.
 */
class MacMenusTest {
    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private class RecordingWindows : WindowCommands {
        val calls = mutableListOf<String>()
        override var mainShown: Boolean = true
        override fun showMain() { calls += "showMain"; mainShown = true }
        override fun closeKeyWindow() { calls += "close" }
        override fun minimizeKeyWindow() { calls += "minimize" }
        override fun zoomKeyWindow() { calls += "zoom" }
        override fun bringAllToFront() { calls += "front" }
        override fun showAbout() { calls += "about" }
        override fun showLicenses() { calls += "licenses" }
        override fun showLogs() { calls += "logs" }
        override fun openHelp() { calls += "help" }
        override fun sendEditKey(keyCode: Int, shift: Boolean) { calls += "edit:${KeyEvent.getKeyText(keyCode)}${if (shift) "+shift" else ""}" }
    }

    private val track = DesktopTrack("s1", DesktopSource.SUBSONIC, "灯塔", "林间", "夜航", null, 247_000)
    private val other = DesktopTrack("s2", DesktopSource.SUBSONIC, "北岸", "林间", "夜航", null, 242_000)

    private fun app(playing: Boolean = true, volume: Float = 0.5f, mode: PlayMode = PlayMode.REPEAT_ALL): Pair<YoinApp, RecordingWindows> {
        val player = FakeDesktopPlayer(
            if (playing) {
                DesktopPlaybackState(queue = listOf(track, other), index = 0, isPlaying = true, positionMs = 1_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000, volume = volume, playMode = mode)
            } else {
                DesktopPlaybackState(volume = volume, playMode = mode)
            },
        )
        val store = LocalStore(null).apply { settings { it.copy(volume = volume, playMode = mode.name, translationLanguage = TranslationLanguages.SIMPLIFIED_CHINESE) } }
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, player)
        val w = RecordingWindows()
        app.windows = w
        return app to w
    }

    private fun command(app: YoinApp, id: String): MenuCommand = MacMenus.commands(MacMenus.build(app)).single { it.id == id }

    private fun keyEvent(k: MenuKey): KeyEvent {
        var mods = 0
        if (k.cmd) mods = mods or com.gpo.yoin.desktop.DesktopOs.shortcutMask
        if (k.shift) mods = mods or KeyEvent.SHIFT_DOWN_MASK
        if (k.alt) mods = mods or KeyEvent.ALT_DOWN_MASK
        val ch = if (k.keyCode == KeyEvent.VK_SPACE) ' ' else KeyEvent.CHAR_UNDEFINED
        return KeyEvent(java.awt.Canvas(), KeyEvent.KEY_PRESSED, 0L, mods, k.keyCode, ch)
    }

    @Test
    fun should_takeEveryMenuKeyEquivalentInTheWindow_when_aSongIsPlaying() {
        val (app, _) = app()
        val keyed = MacMenus.commands(MacMenus.build(app)).filter { it.key != null && !it.id.startsWith("edit.") }
        assertTrue(keyed.size >= 18, "${keyed.size} keyed commands")
        // Each key, on a fresh app (some change what the next one sees).
        keyed.forEach { c ->
            val (fresh, _) = app()
            assertTrue(handleShortcut(fresh, keyEvent(c.key!!)), "${c.id}'s key equivalent isn't taken by handleShortcut")
        }
    }

    @Test
    fun should_leaveTheEditMenusKeysToTheFocusedField_when_pressed() {
        val (app, _) = app()
        MacMenus.commands(MacMenus.build(app)).filter { it.id.startsWith("edit.") }.forEach { c ->
            assertFalse(handleShortcut(app, keyEvent(c.key!!)), "${c.id} must reach the text field")
        }
    }

    @Test
    fun should_haveUniqueKeyEquivalentsAndIds_when_built() {
        val (app, _) = app()
        val commands = MacMenus.commands(MacMenus.build(app))
        assertEquals(commands.size, commands.map { it.id }.toSet().size, "ids")
        val keys = commands.mapNotNull { it.key }
        assertEquals(keys.size, keys.toSet().size, "a key equivalent used twice: $keys")
        assertEquals(listOf("file", "edit", "view", "playback", "window", "help"), MacMenus.build(app).map { it.id })
    }

    @Test
    fun should_followThePlayer_when_playingPausedOrEmpty() {
        val (app, _) = app()
        assertEquals(Res.string.mb_pause, command(app, "playback.playPause").label)
        app.togglePlay()
        assertEquals(Res.string.mb_play, command(app, "playback.playPause").label)
        val (idle, _) = app(playing = false)
        listOf("playback.playPause", "playback.next", "playback.previous", "playback.like", "playback.addToPlaylist", "playback.note").forEach {
            assertFalse(command(idle, it).enabled, "$it with nothing playing")
        }
    }

    @Test
    fun should_setShuffleAndRepeatAsThePhonesModes_when_chosenFromTheMenu() {
        val (app, _) = app(mode = PlayMode.REPEAT_ALL)
        command(app, "playback.shuffle").action()
        assertEquals(PlayMode.SHUFFLE, app.playback.value.playMode)
        assertEquals("SHUFFLE", app.store.data.value.settings.playMode)
        assertTrue(command(app, "playback.shuffle").checked == true)
        assertFalse(command(app, "playback.repeat.off").enabled, "shuffle always loops")
        command(app, "playback.repeat.one").action()
        assertEquals(PlayMode.SHUFFLE_REPEAT_ONE, app.playback.value.playMode)
        command(app, "playback.shuffle").action()
        assertEquals(PlayMode.REPEAT_ONE, app.playback.value.playMode)
        command(app, "playback.repeat.off").action()
        assertEquals(PlayMode.REPEAT_OFF, app.playback.value.playMode)
        assertTrue(command(app, "playback.repeat.off").checked == true)
        command(app, "playback.shuffle").action()
        assertEquals(PlayMode.SHUFFLE, app.playback.value.playMode, "shuffle from repeat off loops")
    }

    @Test
    fun should_stepOneAxisEach_when_theBarsShuffleAndRepeatKeysAreClicked() {
        val (app, _) = app(mode = PlayMode.REPEAT_OFF)
        // Repeat: off → all → one → off, shuffle kept.
        app.cycleRepeat()
        assertEquals(PlayMode.REPEAT_ALL, app.playback.value.playMode)
        app.cycleRepeat()
        assertEquals(PlayMode.REPEAT_ONE, app.playback.value.playMode)
        app.cycleRepeat()
        assertEquals(PlayMode.REPEAT_OFF, app.playback.value.playMode)
        assertEquals("REPEAT_OFF", app.store.data.value.settings.playMode, "kept in settings")
        // Shuffle: on / off, repeat kept; shuffle always loops, so repeat off comes back as all.
        app.toggleShuffle()
        assertEquals(PlayMode.SHUFFLE, app.playback.value.playMode)
        app.cycleRepeat()
        assertEquals(PlayMode.SHUFFLE_REPEAT_ONE, app.playback.value.playMode)
        app.cycleRepeat()
        assertEquals(PlayMode.SHUFFLE, app.playback.value.playMode, "shuffled, repeat one steps back to all")
        app.cycleRepeat()
        app.toggleShuffle()
        assertEquals(PlayMode.REPEAT_ONE, app.playback.value.playMode)
        app.toggleShuffle()
        assertEquals(PlayMode.SHUFFLE_REPEAT_ONE, app.playback.value.playMode)
    }

    @Test
    fun should_mapEveryPlayModeBack_when_splitIntoShuffleAndRepeat() {
        PlayMode.entries.forEach { m -> assertEquals(m, playModeOf(m.shuffle, m.repeatChoice), "$m") }
    }

    @Test
    fun should_stepTheVolumeByATenth_when_volumeUpOrDown() {
        val (app, _) = app(volume = 0.5f)
        command(app, "playback.volumeUp").action()
        assertEquals(0.6f, app.playback.value.volume, 0.001f)
        command(app, "playback.volumeDown").action()
        command(app, "playback.volumeDown").action()
        assertEquals(0.4f, app.playback.value.volume, 0.001f)
        val (full, _) = app(volume = 1f)
        assertFalse(command(full, "playback.volumeUp").enabled)
        command(full, "playback.mute").action()
        assertTrue(command(full, "playback.mute").checked == true)
        assertFalse(command(full, "playback.volumeDown").enabled)
    }

    @Test
    fun should_reachTheWindows_when_fileWindowAndHelpCommandsRun() {
        val (app, w) = app()
        listOf("file.close", "window.minimize", "window.zoom", "window.main", "window.front", "help.site", "help.licenses", "help.report").forEach {
            command(app, it).action()
        }
        assertEquals(listOf("close", "minimize", "zoom", "showMain", "front", "help", "licenses", "logs"), w.calls)
        w.calls.clear()
        command(app, "edit.copy").action()
        command(app, "edit.redo").action()
        assertEquals(listOf("edit:C", "edit:Z+shift"), w.calls.map { it.replace("⌘", "") })
    }

    @Test
    fun should_showTheMainWindowFirst_when_aViewCommandRunsWithItClosed() {
        val (app, w) = app()
        w.mainShown = false
        command(app, "view.library").action()
        assertEquals(listOf("showMain"), w.calls)
        assertTrue(app.libraryFullScreen, "View › Library shows the one Library full screen (YOI-93)")
        assertEquals(Route.Home, app.nav.current)
        command(app, "view.home").action()
        assertFalse(app.libraryFullScreen, "View › Home gives Home back")
        w.mainShown = false
        command(app, "help.shortcuts").action()
        assertEquals(Overlay.Shortcuts, app.overlay)
        assertEquals(Res.string.mb_expand_rail, command(app, "view.rail").label)
        command(app, "view.rail").action()
        assertEquals(Res.string.mb_collapse_rail, command(app, "view.rail").label)
    }

    @Test
    fun should_closeTheWindowAndShowTheMainOne_when_windowChordsArePressed() {
        val (app, w) = app()
        assertTrue(handleShortcut(app, keyEvent(MenuKey(KeyEvent.VK_W))))
        assertTrue(handleShortcut(app, keyEvent(MenuKey(KeyEvent.VK_0))))
        assertEquals(listOf("close", "showMain"), w.calls)
        // ⌘↑ while typing stays with the text field (caret to the start).
        app.typing = true
        assertFalse(handleShortcut(app, keyEvent(MenuKey(KeyEvent.VK_UP))))
    }

    @Test
    fun should_closeTheSideWindowOnEsc_when_onWindowsOnly() {
        val (app, w) = app()
        val esc = keyEvent(MenuKey(KeyEvent.VK_ESCAPE, cmd = false))
        assertFalse(handleSideWindowShortcut(app, esc, escCloses = false), "a Mac About window stays open on Esc")
        assertTrue(handleSideWindowShortcut(app, esc, escCloses = true))
        assertEquals(listOf("close"), w.calls)
    }

    /** ⌘W / Ctrl+W and the close button alike ([closeMainWindow]): the Mac hides and plays on, Windows quits, both saved. */
    @Test
    fun should_hideOnTheMacAndQuitOnWindows_when_theMainWindowIsClosed() {
        for (mac in listOf(true, false)) {
            val file = Files.createTempDirectory("yoin-close").resolve("store.json")
            val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(track), index = 0, isPlaying = true, durationMs = 247_000))
            val app = YoinApp(LocalStore(file), InMemorySecretStore(), NoTokens, player)
            app.store.settings { it.copy(libraryWidth = 333f) }
            val calls = mutableListOf<String>()
            closeMainWindow(app, hide = { calls += "hide" }, exit = { calls += "exit:${player.released}" }, mac = mac)
            assertEquals(listOf(if (mac) "hide" else "exit:true"), calls)
            assertEquals(!mac, player.released, "the music plays on only on the Mac")
            assertTrue("333" in Files.readString(file), "the store is saved")
        }
    }
}
