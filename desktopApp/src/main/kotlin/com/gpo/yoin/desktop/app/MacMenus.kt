package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.player.sing.SingAvailability
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.mb_report_problem_win
import com.gpo.yoin.desktop.res.app_about_title
import com.gpo.yoin.desktop.res.mb_add_to_playlist
import com.gpo.yoin.desktop.res.mb_back
import com.gpo.yoin.desktop.res.mb_bring_all_to_front
import com.gpo.yoin.desktop.res.mb_close_window
import com.gpo.yoin.desktop.res.mb_collapse_rail
import com.gpo.yoin.desktop.res.mb_copy
import com.gpo.yoin.desktop.res.mb_cut
import com.gpo.yoin.desktop.res.mb_edit
import com.gpo.yoin.desktop.res.mb_expand_rail
import com.gpo.yoin.desktop.res.mb_file
import com.gpo.yoin.desktop.res.mb_focus
import com.gpo.yoin.desktop.res.mb_translate_lyrics
import com.gpo.yoin.desktop.res.mb_forward
import com.gpo.yoin.desktop.res.mb_help
import com.gpo.yoin.desktop.res.mb_help_site
import com.gpo.yoin.desktop.res.mb_hide_panel
import com.gpo.yoin.desktop.res.mb_home
import com.gpo.yoin.desktop.res.mb_library
import com.gpo.yoin.desktop.res.mb_memories
import com.gpo.yoin.desktop.res.mb_all_memories
import com.gpo.yoin.desktop.res.mb_like
import com.gpo.yoin.desktop.res.mb_licenses
import com.gpo.yoin.desktop.res.mb_main_window
import com.gpo.yoin.desktop.res.mb_edit_lyrics
import com.gpo.yoin.desktop.res.mb_find_lyrics
import com.gpo.yoin.desktop.res.mb_minimize
import com.gpo.yoin.desktop.res.mb_mute
import com.gpo.yoin.desktop.res.mb_next
import com.gpo.yoin.desktop.res.mb_paste
import com.gpo.yoin.desktop.res.mb_pause
import com.gpo.yoin.desktop.res.mb_play
import com.gpo.yoin.desktop.res.mb_playback
import com.gpo.yoin.desktop.res.mb_previous
import com.gpo.yoin.desktop.res.mb_redo
import com.gpo.yoin.desktop.res.mb_repeat
import com.gpo.yoin.desktop.res.mb_repeat_all
import com.gpo.yoin.desktop.res.mb_repeat_off
import com.gpo.yoin.desktop.res.mb_repeat_one
import com.gpo.yoin.desktop.res.mb_report_problem
import com.gpo.yoin.desktop.res.mb_search
import com.gpo.yoin.desktop.res.mb_select_lyrics
import com.gpo.yoin.desktop.res.mb_select_all
import com.gpo.yoin.desktop.res.mb_shortcuts
import com.gpo.yoin.desktop.res.mb_show_panel
import com.gpo.yoin.desktop.res.mb_shuffle
import com.gpo.yoin.desktop.res.mb_sing
import com.gpo.yoin.desktop.res.mb_undo
import com.gpo.yoin.desktop.res.mb_view
import com.gpo.yoin.desktop.res.mb_volume_down
import com.gpo.yoin.desktop.res.mb_volume_up
import com.gpo.yoin.desktop.res.mb_window
import com.gpo.yoin.desktop.res.mb_write_note
import com.gpo.yoin.desktop.res.mb_zoom
import java.awt.event.KeyEvent
import org.jetbrains.compose.resources.StringResource

/** A menu item's key equivalent: [keyCode] (AWT VK_*) with ⌘ unless [cmd] is false. */
data class MenuKey(val keyCode: Int, val cmd: Boolean = true, val shift: Boolean = false, val alt: Boolean = false)

/** One entry of the macOS menu bar (rendered by `shell/MacMenuBar.kt`; [MacMenus] builds them from the app's state). */
sealed interface MenuEntry {
    val id: String
}

/** A command. [checked] non-null makes it a check item (shuffle, repeat's choices, Focus, Mute). */
data class MenuCommand(
    override val id: String,
    val label: StringResource,
    val key: MenuKey? = null,
    val enabled: Boolean = true,
    val checked: Boolean? = null,
    val action: () -> Unit,
) : MenuEntry

data class MenuSeparator(override val id: String) : MenuEntry

data class MenuGroup(override val id: String, val label: StringResource, val entries: List<MenuEntry>) : MenuEntry

/** A menu of the bar (File, Edit, View, Playback, Window, Help). The app menu is macOS's own (see [WindowCommands]). */
data class TopMenu(val id: String, val title: StringResource, val entries: List<MenuEntry>)

/**
 * What the menu bar and the window shortcuts ask of the windows (Main.kt implements it). The app menu's About Yoin,
 * Settings…, Hide and Quit are macOS's own items, wired through java.awt.Desktop's handlers.
 */
interface WindowCommands {
    /** Shows the main window (it may be closed while music plays) and brings it to the front. */
    fun showMain()

    /** Closes the key window; the main one by [closeMainWindow]'s rule. */
    fun closeKeyWindow()
    fun minimizeKeyWindow()
    fun zoomKeyWindow()
    fun bringAllToFront()
    fun showAbout()
    fun showLicenses()

    /** Report a problem: the log folder in Finder (only from that click). */
    fun showLogs()

    /** Yoin's online docs in the browser (only from that click). */
    fun openHelp()

    /** Edit › Cut / Copy / Paste…: the key chord, sent to whatever holds keyboard focus (a text field takes it). */
    fun sendEditKey(keyCode: Int, shift: Boolean = false)

    /** Whether the main window is on screen. */
    val mainShown: Boolean
}

/**
 * Closing the main window, by its button or ⌘W / Ctrl+W. The Mac hides it and the music keeps playing (as Music.app does;
 * Quit is ⌘Q). Windows and Linux have no app menu or Dock icon to come back from: there it quits.
 */
fun closeMainWindow(app: YoinApp, hide: () -> Unit, exit: () -> Unit, mac: Boolean = com.gpo.yoin.desktop.DesktopOs.isMac) {
    if (mac) {
        hide()
        app.store.flush()
    } else {
        app.shutdown()
        exit()
    }
}

/** Until Main.kt sets the real ones (tests, previews). */
object NoWindowCommands : WindowCommands {
    override fun showMain() = Unit
    override fun closeKeyWindow() = Unit
    override fun minimizeKeyWindow() = Unit
    override fun zoomKeyWindow() = Unit
    override fun bringAllToFront() = Unit
    override fun showAbout() = Unit
    override fun showLicenses() = Unit
    override fun showLogs() = Unit
    override fun openHelp() = Unit
    override fun sendEditKey(keyCode: Int, shift: Boolean) = Unit
    override val mainShown: Boolean = true
}

/** Repeat as the menu shows it: Yoin's play modes are the phone's (shuffle always loops). */
enum class RepeatChoice { OFF, ALL, ONE }

val PlayMode.repeatChoice: RepeatChoice
    get() = when {
        repeatOne -> RepeatChoice.ONE
        loops -> RepeatChoice.ALL
        else -> RepeatChoice.OFF
    }

/** The mode for [shuffle] and [repeat]; shuffle with repeat off isn't one of the phone's modes, so it loops. */
fun playModeOf(shuffle: Boolean, repeat: RepeatChoice): PlayMode = when (repeat) {
    RepeatChoice.ONE -> if (shuffle) PlayMode.SHUFFLE_REPEAT_ONE else PlayMode.REPEAT_ONE
    RepeatChoice.ALL -> if (shuffle) PlayMode.SHUFFLE else PlayMode.REPEAT_ALL
    RepeatChoice.OFF -> if (shuffle) PlayMode.SHUFFLE else PlayMode.REPEAT_OFF
}

/**
 * The menu bar's contents for the app's state now: labels that follow it (Play / Pause, Show / Hide panel), check
 * marks (shuffle, repeat, Focus, Mute, Like) and what's enabled. Every key equivalent here is also taken by
 * [com.gpo.yoin.desktop.shell.handleShortcut] (MacMenusTest checks), which handles keys while a Yoin window is key; the
 * menu items act on clicks, and on their keys only when no window is (the main one closed).
 */
object MacMenus {
    const val VOLUME_STEP = 0.1f

    fun build(app: YoinApp): List<TopMenu> {
        val w = app.windows
        val s = app.playback.value
        val current = s.current
        val item = current?.let(app::itemFor)
        val mode = s.playMode
        /** A command that changes the main window's content shows it first. */
        fun main(block: () -> Unit): () -> Unit = { if (!w.mainShown) w.showMain(); block() }
        val liked = item?.let { (app.heartOf(it) as? Heart.Favorite)?.liked }
        return listOf(
            TopMenu(
                "file", Res.string.mb_file,
                listOf(MenuCommand("file.close", Res.string.mb_close_window, MenuKey(KeyEvent.VK_W), action = w::closeKeyWindow)),
            ),
            TopMenu(
                "edit", Res.string.mb_edit,
                listOf(
                    MenuCommand("edit.undo", Res.string.mb_undo, MenuKey(KeyEvent.VK_Z)) { w.sendEditKey(KeyEvent.VK_Z) },
                    MenuCommand("edit.redo", Res.string.mb_redo, MenuKey(KeyEvent.VK_Z, shift = true)) { w.sendEditKey(KeyEvent.VK_Z, shift = true) },
                    MenuSeparator("edit.s1"),
                    MenuCommand("edit.cut", Res.string.mb_cut, MenuKey(KeyEvent.VK_X)) { w.sendEditKey(KeyEvent.VK_X) },
                    MenuCommand("edit.copy", Res.string.mb_copy, MenuKey(KeyEvent.VK_C)) { w.sendEditKey(KeyEvent.VK_C) },
                    MenuCommand("edit.paste", Res.string.mb_paste, MenuKey(KeyEvent.VK_V)) { w.sendEditKey(KeyEvent.VK_V) },
                    MenuCommand("edit.selectAll", Res.string.mb_select_all, MenuKey(KeyEvent.VK_A)) { w.sendEditKey(KeyEvent.VK_A) },
                ),
            ),
            TopMenu(
                "view", Res.string.mb_view,
                listOf(
                    MenuCommand("view.home", Res.string.mb_home, MenuKey(KeyEvent.VK_1), action = main { app.showHome() }),
                    MenuCommand("view.library", Res.string.mb_library, MenuKey(KeyEvent.VK_2), action = main { app.showLibrary() }),
                    MenuCommand("view.memories", Res.string.mb_memories, MenuKey(KeyEvent.VK_3), action = main { app.nav.go(Route.Memories()) }),
                    MenuCommand("view.allMemories", Res.string.mb_all_memories, MenuKey(KeyEvent.VK_4), action = main { app.nav.go(Route.MemoryLedger) }),
                    MenuCommand("view.search", Res.string.mb_search, MenuKey(KeyEvent.VK_F), action = main { app.startSearch() }),
                    MenuSeparator("view.s1"),
                    MenuCommand("view.back", Res.string.mb_back, MenuKey(KeyEvent.VK_OPEN_BRACKET), enabled = app.nav.canGoBack, action = main { app.nav.back() }),
                    MenuCommand("view.forward", Res.string.mb_forward, MenuKey(KeyEvent.VK_CLOSE_BRACKET), enabled = app.nav.canGoForward, action = main { app.nav.forward() }),
                    MenuSeparator("view.s2"),
                    MenuCommand(
                        "view.rail", if (app.libraryOpen) Res.string.mb_collapse_rail else Res.string.mb_expand_rail, MenuKey(KeyEvent.VK_B),
                        action = main { app.toggleLibrary() },
                    ),
                    MenuCommand(
                        "view.panel", if (app.panelOpen) Res.string.mb_hide_panel else Res.string.mb_show_panel, MenuKey(KeyEvent.VK_P, shift = true),
                        action = main { app.togglePanel() },
                    ),
                    MenuCommand("view.focus", Res.string.mb_focus, MenuKey(KeyEvent.VK_L), checked = app.focusMode, action = main { app.focusMode = !app.focusMode }),
                    MenuCommand(
                        "view.translate", Res.string.mb_translate_lyrics, MenuKey(KeyEvent.VK_T),
                        enabled = app.translatesLyrics && (app.canTranslate || app.lyricsTranslated), checked = app.showTranslation, action = app::translateLyrics,
                    ),
                    // The lyric tools' Find, Select and Edit (no chords: ⌘⇧L / ⌘E are not the lyrics' anywhere else).
                    MenuCommand("view.findLyrics", Res.string.mb_find_lyrics, enabled = current != null, action = main { app.findLyrics() }),
                    MenuCommand(
                        "view.selectLyrics", Res.string.mb_select_lyrics, enabled = app.lyricTools.currentLines().isNotEmpty(),
                        checked = app.lyricTools.selecting, action = main { app.selectLyrics() },
                    ),
                    MenuCommand("view.editLyrics", Res.string.mb_edit_lyrics, enabled = current != null, action = main { app.editLyrics() }),
                ),
            ),
            TopMenu(
                "playback", Res.string.mb_playback,
                listOf(
                    MenuCommand(
                        "playback.playPause", if (s.isPlaying) Res.string.mb_pause else Res.string.mb_play, MenuKey(KeyEvent.VK_SPACE, cmd = false),
                        enabled = current != null, action = app::togglePlay,
                    ),
                    MenuCommand("playback.next", Res.string.mb_next, MenuKey(KeyEvent.VK_RIGHT), enabled = current != null) { app.player.next() },
                    MenuCommand("playback.previous", Res.string.mb_previous, MenuKey(KeyEvent.VK_LEFT), enabled = current != null) { app.player.previous() },
                    MenuSeparator("playback.s1"),
                    MenuCommand("playback.shuffle", Res.string.mb_shuffle, checked = mode.shuffle, action = app::toggleShuffle),
                    MenuGroup(
                        "playback.repeat", Res.string.mb_repeat,
                        listOf(
                            // Shuffle always loops (the phone's modes), so Off is there only without it.
                            MenuCommand("playback.repeat.off", Res.string.mb_repeat_off, enabled = !mode.shuffle, checked = mode.repeatChoice == RepeatChoice.OFF) {
                                app.setPlayMode(playModeOf(mode.shuffle, RepeatChoice.OFF))
                            },
                            MenuCommand("playback.repeat.all", Res.string.mb_repeat_all, checked = mode.repeatChoice == RepeatChoice.ALL) {
                                app.setPlayMode(playModeOf(mode.shuffle, RepeatChoice.ALL))
                            },
                            MenuCommand("playback.repeat.one", Res.string.mb_repeat_one, checked = mode.repeatChoice == RepeatChoice.ONE) {
                                app.setPlayMode(playModeOf(mode.shuffle, RepeatChoice.ONE))
                            },
                        ),
                    ),
                    MenuSeparator("playback.s2"),
                    MenuCommand("playback.volumeUp", Res.string.mb_volume_up, MenuKey(KeyEvent.VK_UP), enabled = s.volume < 1f) { app.stepVolume(VOLUME_STEP) },
                    MenuCommand("playback.volumeDown", Res.string.mb_volume_down, MenuKey(KeyEvent.VK_DOWN), enabled = s.volume > 0f) { app.stepVolume(-VOLUME_STEP) },
                    MenuCommand("playback.mute", Res.string.mb_mute, checked = s.volume <= 0f, action = app::toggleMute),
                    MenuSeparator("playback.s3"),
                    MenuCommand("playback.like", Res.string.mb_like, MenuKey(KeyEvent.VK_D), enabled = item != null, checked = liked ?: false) {
                        item?.let(app::toggleLike)
                    },
                    MenuCommand(
                        "playback.addToPlaylist", Res.string.mb_add_to_playlist, MenuKey(KeyEvent.VK_D, shift = true),
                        enabled = item != null && app.canAddToPlaylist(item),
                        action = main { item?.let { app.requestAddToPlaylist(it, Anchors.HEART) } },
                    ),
                    MenuCommand("playback.note", Res.string.mb_write_note, MenuKey(KeyEvent.VK_N), enabled = current != null, action = main { app.writeNoteNow() }),
                ) + singCommands(app),
            ),
            TopMenu(
                "window", Res.string.mb_window,
                listOf(
                    MenuCommand("window.minimize", Res.string.mb_minimize, MenuKey(KeyEvent.VK_M), action = w::minimizeKeyWindow),
                    MenuCommand("window.zoom", Res.string.mb_zoom, action = w::zoomKeyWindow),
                    MenuSeparator("window.s1"),
                    MenuCommand("window.main", Res.string.mb_main_window, MenuKey(KeyEvent.VK_0), checked = w.mainShown, action = w::showMain),
                    MenuSeparator("window.s2"),
                    MenuCommand("window.front", Res.string.mb_bring_all_to_front, action = w::bringAllToFront),
                ),
            ),
            TopMenu(
                "help", Res.string.mb_help,
                listOf(
                    MenuCommand("help.site", Res.string.mb_help_site, action = w::openHelp),
                    MenuCommand("help.shortcuts", Res.string.mb_shortcuts, action = main { app.overlay = Overlay.Shortcuts }),
                    MenuSeparator("help.s1"),
                    MenuCommand("help.licenses", Res.string.mb_licenses, action = w::showLicenses),
                    MenuCommand(
                        "help.report",
                        if (com.gpo.yoin.desktop.DesktopOs.isMac) Res.string.mb_report_problem else Res.string.mb_report_problem_win,
                        action = w::showLogs,
                    ),
                ) + if (com.gpo.yoin.desktop.DesktopOs.isMac) {
                    emptyList()
                } else {
                    // The Mac's About is in the app menu; Windows has none, so it closes Help (YOI-75).
                    listOf(MenuSeparator("help.s2"), MenuCommand("help.about", Res.string.app_about_title, action = w::showAbout))
                },
            ),
        )
    }

    /** Playback › Sing (the Mac's player only; nothing on Windows): on / off for the playing song, checked while on. */
    private fun singCommands(app: YoinApp): List<MenuEntry> {
        val sing = app.sing ?: return emptyList()
        return listOf(
            MenuSeparator("playback.s4"),
            MenuCommand(
                "playback.sing", Res.string.mb_sing, enabled = sing.enabled || sing.availability is SingAvailability.Available,
                checked = sing.enabled, action = app::toggleSing,
            ),
        )
    }

    /** Every command, submenus flattened (tests, and the renderer's lookups by id). */
    fun commands(menus: List<TopMenu>): List<MenuCommand> {
        fun flat(e: List<MenuEntry>): List<MenuCommand> = e.flatMap {
            when (it) {
                is MenuCommand -> listOf(it)
                is MenuGroup -> flat(it.entries)
                is MenuSeparator -> emptyList()
            }
        }
        return menus.flatMap { flat(it.entries) }
    }
}
