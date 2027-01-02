package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import com.gpo.yoin.desktop.app.latencyMark
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.KeyPress
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.notes.noteMentions
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.pages.ArtistPage
import com.gpo.yoin.desktop.pages.HomePage
import com.gpo.yoin.desktop.pages.PlaylistPage
import com.gpo.yoin.desktop.pages.SearchPage
import com.gpo.yoin.desktop.pages.SettingsPage
import com.gpo.yoin.desktop.pages.SignInPage
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinShapeTokens
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics

/** The main page's width, for pages that lay out by it. */
val LocalMainWidth = compositionLocalOf { 800f }

/**
 * The window (prototype V1 "Tinted rooms"): the top row, then the Library panel | the gap | the one main page
 * ([LibraryAndPage], YOI-93) and the optional right panel as cover-tinted rounded rooms, the bottom bar, and Focus over
 * everything.
 */
@Composable
fun YoinShell(app: YoinApp) {
    val labels = readMenuLabels()
    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        LocalMenuLabels provides labels,
        com.gpo.yoin.desktop.notes.LocalNoteMentions provides app.noteMentions,
    ) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        val m = ShellLayout.compute(
            maxWidth.value, app.libraryOpen, app.panelOpen, app.libraryWidth,
            titleEndInset = LocalTitleBar.current?.rightInset ?: 0f,
        )
        // Each place's saved state (YOI-61 phase 2), and the full-screen Library's (YOI-93: its scroll survives full
        // screen and the pages opened from it), held here so a room's content can leave composition and come back as it was.
        val pages = rememberSaveableStateHolder()
        DisposableEffect(app.nav, pages) {
            app.nav.onForget = { pages.removeState(it) }
            onDispose { app.nav.onForget = {} }
        }
        Column(Modifier.fillMaxSize().outOfReach(app.focusMode)) {
            TitleRow(app, m)
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = ShellLayout.GAP.dp)) {
                LibraryAndPage(app, m, pages, Modifier.weight(1f).fillMaxHeight()) {
                    run {
                        val current = app.nav.current
                        if (YoinMotion.desktop) {
                            // YOI-61: the new page replaces the old one in the next frame — no cross-fade, no scale,
                            // the old page out of composition at once (Spotify / AppKit). Search keeps one page across
                            // queries. Phase 2: each place in the history keeps its saved state (scroll positions,
                            // filters) under its own key, so Back / Forward land where the page was left; places that
                            // leave the history let theirs go.
                            val place = app.nav.currentKey
                            key(place) {
                                pages.SaveableStateProvider(place) {
                                    CompositionLocalProvider(com.gpo.yoin.desktop.app.LocalProbePage provides Pair({ 1f }, { true })) {
                                        Box(Modifier.fillMaxSize().latencyMark("page", probeKey(current))) { Page(app, current, m) }
                                    }
                                }
                            }
                        } else {
                            AnimatedContent(
                                current,
                                transitionSpec = {
                                    (fadeIn(YoinMotion.defaultEffectsSpec()) + scaleIn(YoinMotion.spatialSpring(), initialScale = YoinMotion.scaleFrom(0.98f))) togetherWith
                                        fadeOut(YoinMotion.fastEffectsSpec())
                                },
                                contentKey = ::pageKey,
                            ) { route ->
                                // YOI-61 latency probe: the page's fade, mirrored on the same transition and spec.
                                val probe = if (com.gpo.yoin.desktop.app.LatencyProbe.enabled) {
                                    val a = transition.animateFloat({ YoinMotion.defaultEffectsSpec() }) { s -> if (s == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
                                    Pair({ a.value }, { !transition.isRunning && a.value >= 0.99f })
                                } else {
                                    Pair({ 1f }, { true })
                                }
                                CompositionLocalProvider(com.gpo.yoin.desktop.app.LocalProbePage provides probe) {
                                    Box(Modifier.fillMaxSize().latencyMark("page", probeKey(route), probe.first, probe.second)) { Page(app, route, m) }
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    m.panelOpen,
                    enter = expandHorizontally(YoinMotion.spatialSpring(), expandFrom = Alignment.Start) + fadeIn(YoinMotion.defaultEffectsSpec()),
                    exit = shrinkHorizontally(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Start) + fadeOut(YoinMotion.fastEffectsSpec()),
                ) {
                    Row {
                        Spacer(Modifier.width(ShellLayout.GAP.dp))
                        // Kept as the pages are: a window too narrow for the panel gives it back where it was.
                        pages.SaveableStateProvider("panel") { RightPanel(app, m.panelWidth) }
                    }
                }
            }
            BottomBar(app, m)
        }
        AnimatedVisibility(
            app.focusMode,
            enter = fadeIn(YoinMotion.slowEffectsSpec()) + scaleIn(YoinMotion.spatialSpring(), initialScale = YoinMotion.scaleFrom(1.03f)),
            exit = fadeOut(YoinMotion.defaultEffectsSpec()) + scaleOut(YoinMotion.spatialSpring(), targetScale = YoinMotion.scaleFrom(1.03f)),
        ) {
            FocusMode(app, m)
        }
        PopupLayer(app)
    }
    }
}

/**
 * What lies under Focus stays as it is, out of reach: Tab doesn't walk into it and VoiceOver doesn't read it (its clicks
 * end at Focus). Nothing hidden may be hit.
 */
private fun Modifier.outOfReach(covered: Boolean): Modifier = this
    .focusProperties { onEnter = { if (covered) cancelFocusChange() } }
    .focusGroup()
    .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)

/** One page per route; Search is one page whatever the query. */
private fun pageKey(r: Route): Any = if (r is Route.Search) "search" else r

@Composable
private fun Page(app: YoinApp, route: Route, m: ShellLayout.Metrics) {
    when (route) {
        Route.Home -> HomePage(app)
        is Route.Album -> AlbumPage(app, route)
        is Route.Playlist -> PlaylistPage(app, route)
        is Route.Artist -> ArtistPage(app, route)
        is Route.Search -> SearchPage(app, m)
        is Route.Memories -> com.gpo.yoin.desktop.pages.MemoriesPage(app, route)
        Route.MemoryLedger -> com.gpo.yoin.desktop.pages.MemoryLedgerPage(app)
        Route.Settings -> SettingsPage(app)
        Route.SignIn -> SignInPage(app)
        is Route.SignInAgain -> SignInPage(app, route.accountId)
    }
}

/** A route as the latency probe names it. */
private fun probeKey(r: Route): String = when (r) {
    is Route.Album -> "album:${r.id}"
    is Route.Playlist -> "playlist:${r.id}"
    is Route.Artist -> "artist:${r.id}"
    is Route.Search -> "search"
    else -> r.toString().substringBefore('(').lowercase()
}

/** The open surface's view of an AWT key (null: not one a surface takes). */
fun keyPressOf(e: java.awt.event.KeyEvent): KeyPress? {
    val cmd = com.gpo.yoin.desktop.DesktopOs.isShortcutDown(e)
    return when (e.keyCode) {
        VK.VK_ENTER -> KeyPress(if (cmd) PopKey.CMD_ENTER else PopKey.ENTER)
        else -> if (cmd || e.isControlDown || e.isAltDown) {
            null
        } else {
            when (e.keyCode) {
                VK.VK_UP -> KeyPress(PopKey.UP)
                VK.VK_DOWN -> KeyPress(PopKey.DOWN)
                VK.VK_LEFT -> KeyPress(PopKey.LEFT)
                VK.VK_RIGHT -> KeyPress(PopKey.RIGHT)
                VK.VK_HOME -> KeyPress(PopKey.HOME)
                VK.VK_END -> KeyPress(PopKey.END)
                VK.VK_SPACE -> KeyPress(PopKey.SPACE)
                VK.VK_ESCAPE -> KeyPress(PopKey.ESCAPE)
                VK.VK_TAB -> KeyPress(if (e.isShiftDown) PopKey.SHIFT_TAB else PopKey.TAB)
                else -> e.keyChar.takeIf { it != java.awt.event.KeyEvent.CHAR_UNDEFINED && it.isLetterOrDigit() }?.let { KeyPress(PopKey.CHAR, it) }
            }
        }
    }
}

/**
 * The window's shortcuts (prototype DK_SHORTCUTS, ⌘ for Ctrl): Space, ← →, ⌘← ⌘→, ⌘F, ⌘B, ⌘⇧P, ⌘L,
 * ⌘1 / ⌘2, ⌘[ / ⌘], ⌘N, ⌘D, ⇧⌘D (Add to playlist… for the playing song), ⌘C (picked lyric lines), ⌘, , Esc, ?, and
 * Delete in the queue;
 * the menu bar's ⌘W ⌘M ⌘0 ⌘↑ ⌘↓ too (every key equivalent of [com.gpo.yoin.desktop.app.MacMenus] is taken here).
 * Space and the arrows type while a field has focus. The open surface (menu → popover → dialog → overlay, topmost
 * first) takes its keys before any of these; Esc then ends picking lyric lines, leaves Focus, then goes back.
 * Taken from AWT's key dispatch (Main.kt), so they work whatever Compose node has focus.
 */
fun handleShortcut(app: YoinApp, e: java.awt.event.KeyEvent): Boolean {
    if (e.id != java.awt.event.KeyEvent.KEY_PRESSED) return false
    val cmd = com.gpo.yoin.desktop.DesktopOs.isShortcutDown(e)
    val shift = e.isShiftDown
    val current = app.playback.value.current
    fun done(block: () -> Unit): Boolean { block(); return true }
    // A page lies under Focus: going to one leaves it.
    fun page(block: () -> Unit) = done { app.focusMode = false; block() }
    keyPressOf(e)?.let { k -> app.keyLayers.lastOrNull()?.let { layer -> if (layer.onKey(k)) return true } }
    if (cmd) {
        return when (e.keyCode) {
            VK.VK_F -> page { app.startSearch() }
            VK.VK_B -> done { app.toggleLibrary() }
            VK.VK_P -> if (shift) done { app.togglePanel() } else false
            VK.VK_L -> done { app.focusMode = !app.focusMode }
            VK.VK_1 -> page { app.showHome() }
            VK.VK_2 -> page { app.showLibrary() }
            VK.VK_3 -> page { app.nav.go(Route.Memories()) }
            VK.VK_4 -> page { app.nav.go(Route.MemoryLedger) }
            VK.VK_OPEN_BRACKET -> page { app.nav.back() }
            VK.VK_CLOSE_BRACKET -> page { app.nav.forward() }
            VK.VK_LEFT -> if (app.typing) false else done { app.player.previous() }
            VK.VK_RIGHT -> if (app.typing) false else done { app.player.next() }
            VK.VK_N -> if (current != null) done { app.writeNoteNow() } else false
            // ⌘T: the lyrics' Translate (fetch, then show / hide).
            VK.VK_T -> if (current != null && app.translatesLyrics) done { app.translateLyrics() } else false
            // ⌘C: the picked lyric lines (Android's Copy in the selection bar); otherwise the focused text keeps it.
            VK.VK_C -> if (!app.typing && app.lyricTools.selecting && app.lyricTools.selected.isNotEmpty()) done { app.lyricTools.copy() } else false
            // ⇧⌘D: Add to playlist… for the playing song (the keyboard twin of holding the heart).
            VK.VK_D -> when {
                current == null -> false
                shift -> done { app.requestAddToPlaylist(app.itemFor(current), Anchors.HEART) }
                else -> done { app.toggleLike(app.itemFor(current)) }
            }
            VK.VK_COMMA -> page { app.nav.go(Route.Settings) }
            // The menu bar's window and volume chords (MacMenus): Close Window, Minimize, the main window, Volume Up / Down.
            VK.VK_W -> done { app.windows.closeKeyWindow() }
            VK.VK_M -> done { app.windows.minimizeKeyWindow() }
            VK.VK_0 -> done { app.windows.showMain() }
            VK.VK_UP -> if (app.typing) false else done { app.stepVolume(com.gpo.yoin.desktop.app.MacMenus.VOLUME_STEP) }
            VK.VK_DOWN -> if (app.typing) false else done { app.stepVolume(-com.gpo.yoin.desktop.app.MacMenus.VOLUME_STEP) }
            else -> false
        }
    }
    if (e.keyCode == VK.VK_ESCAPE) {
        return when {
            app.menu != null -> done { app.menu = null }
            app.popover != null -> done { app.popover = null }
            app.dialog != null -> done { app.dialog = null }
            app.overlay != null -> done { app.overlay = null }
            app.lyricTools.selecting -> done { app.lyricTools.exitSelect() }
            app.focusMode -> done { app.focusMode = false }
            app.typing -> false
            app.nav.canGoBack -> done { app.nav.back() }
            else -> false
        }
    }
    if (app.typing) return false
    // The queue: Delete (⌫ or ⌦) takes out the song under the pointer.
    if ((e.keyCode == VK.VK_BACK_SPACE || e.keyCode == VK.VK_DELETE) && app.popover is Popover.Queue) {
        val id = app.queueHover ?: return false
        return done { app.removeQueueEntry(id) }
    }
    return when {
        e.keyCode == VK.VK_SPACE -> done { app.togglePlay() }
        e.keyCode == VK.VK_LEFT -> done { app.seekBy(-5_000) }
        e.keyCode == VK.VK_RIGHT -> done { app.seekBy(5_000) }
        e.keyCode == VK.VK_SLASH && shift -> done { app.overlay = if (app.overlay == Overlay.Shortcuts) null else Overlay.Shortcuts }
        else -> false
    }
}

/**
 * Keys in the About and licenses windows: the window chords (⌘W closes that window, ⌘M, ⌘0 the main window, ⌘, Settings)
 * and the playback ones (⌘← ⌘→ ⌘↑ ⌘↓ ⌘D). Everything else — ⌘C / ⌘A in a selected license text, Tab — stays with the window.
 * On Windows Esc closes them too, as it closes such windows there (YOI-167); a Mac window stays open.
 */
fun handleSideWindowShortcut(
    app: YoinApp,
    e: java.awt.event.KeyEvent,
    escCloses: Boolean = com.gpo.yoin.desktop.DesktopOs.isWindows,
): Boolean {
    if (e.id != java.awt.event.KeyEvent.KEY_PRESSED) return false
    if (escCloses && e.keyCode == VK.VK_ESCAPE && e.modifiersEx == 0) {
        app.windows.closeKeyWindow()
        return true
    }
    if (!com.gpo.yoin.desktop.DesktopOs.isShortcutDown(e)) return false
    val current = app.playback.value.current
    fun done(block: () -> Unit): Boolean { block(); return true }
    return when (e.keyCode) {
        VK.VK_W -> done { app.windows.closeKeyWindow() }
        VK.VK_M -> done { app.windows.minimizeKeyWindow() }
        VK.VK_0 -> done { app.windows.showMain() }
        VK.VK_COMMA -> done { app.windows.showMain(); app.nav.go(Route.Settings) }
        VK.VK_LEFT -> done { app.player.previous() }
        VK.VK_RIGHT -> done { app.player.next() }
        VK.VK_UP -> done { app.stepVolume(com.gpo.yoin.desktop.app.MacMenus.VOLUME_STEP) }
        VK.VK_DOWN -> done { app.stepVolume(-com.gpo.yoin.desktop.app.MacMenus.VOLUME_STEP) }
        VK.VK_D -> if (current != null && !e.isShiftDown) done { app.toggleLike(app.itemFor(current)) } else false
        else -> false
    }
}

private typealias VK = java.awt.event.KeyEvent
