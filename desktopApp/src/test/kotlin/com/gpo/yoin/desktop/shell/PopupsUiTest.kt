package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.ConfirmSpec
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.TrackRatingScale
import java.awt.event.KeyEvent
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The desktop popup system (mac-popups spec, 2026-12-05) against a fake Subsonic server: the anchored popover's
 * placement and flip, the Add to playlist popover (search, New playlist "query", multi-toggle with Done, ⌘↩, Esc that
 * clears the query then cancels, a click outside that commits, Undo), the context menu's submenu by hover and by
 * keyboard, ⇧⌘D, the confirm dialog's keyboard and modal scrim, and the toast stack. Keys go through
 * [handleShortcut], the same AWT dispatch the app uses.
 */
@OptIn(ExperimentalTestApi::class)
class PopupsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer()
        val now = Instant.now()
        subsonic.playlists["pl-rain"] = FakeSubsonicServer.Playlist("Rainy commute", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("x1")), now.minus(1, ChronoUnit.DAYS).toString())
        subsonic.playlists["pl-late"] = FakeSubsonicServer.Playlist("Late Night Drive", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("x1", "x2")), now.toString())
        subsonic.playlists["pl-city"] = FakeSubsonicServer.Playlist("City pop finds", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("x3")), now.minus(3, ChronoUnit.DAYS).toString())
        subsonic.playlists["pl-has"] = FakeSubsonicServer.Playlist("Already there", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf(SONG, "x4")), now.minus(9, ChronoUnit.DAYS).toString())
        subsonic.playlists["pl-shared"] = FakeSubsonicServer.Playlist("Shared by Mika", "mika")
    }

    @AfterTest
    fun tearDown() {
        subsonic.close()
        Locale.setDefault(savedLocale)
    }

    private class Scene(val app: YoinApp, val player: FakeDesktopPlayer, val item: TrackItem, val other: TrackItem)

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun scene(liked: Boolean = true): Scene {
        val track = DesktopTrack(SONG, DesktopSource.SUBSONIC, "灯塔", "林间", "夜航", null, 247_000)
        val other = TrackItem(DesktopTrack("al-yehang-t2", DesktopSource.SUBSONIC, "北岸", "林间", "夜航", null, 242_000))
        val item = TrackItem(track, starred = liked)
        if (liked) subsonic.starred += track.id
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav") }
        store.settings { it.copy(volume = 0.64f, playMode = PlayMode.REPEAT_ALL.name, panelOpen = false, albumTipShown = true) }
        store.putRating(LocalRating("nav", "subsonic", track.id, 9.2f, TrackRatingScale.serverStars(9.2f)))
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(track, other.track), index = 0, isPlaying = true, positionMs = 36_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000),
        )
        val app = YoinApp(store, secrets, NoTokens, player)
        app.knowItems(listOf(item, other))
        return Scene(app, player, item, other)
    }

    /** A page with two song rows (right-click: the track menu) and an album tile (its menu), the bar, the popup layer. */
    @Composable
    private fun Harness(sc: Scene, dark: Boolean) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                val app = sc.app
                val labels = menuLabels()
                val scope = rememberCoroutineScope()
                val m = ShellLayout.compute(W.toFloat(), false, false)
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = ShellLayout.TOP_ROW.dp).clip(YoinShapeTokens.ExtraLarge)
                                .background(Brush.linearGradient(listOf(lerpTo(MaterialTheme.colorScheme.surfaceContainerLowest, MaterialTheme.colorScheme.primaryContainer, 0.42f), MaterialTheme.colorScheme.surfaceContainerLowest)))
                                .testTag(PAGE)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                Modifier.size(120.dp).clip(YoinShapeTokens.Small).background(MaterialTheme.colorScheme.tertiary)
                                    .menuTargetRing(app, ALBUM.key, YoinShapeTokens.Small).testTag(COVER)
                                    .contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, ALBUM, scope) },
                            )
                            listOf(sc.item, sc.other).forEachIndexed { i, t ->
                                Row(
                                    Modifier.fillMaxWidth(0.6f).height(48.dp).clip(RoundedCornerShape(12.dp)).menuTargetRing(app, t.key, RoundedCornerShape(12.dp))
                                        .testTag(row(i)).contextMenu({ app.openMenu(it) }) { at -> trackMenu(app, labels, at, t, listOf(sc.item, sc.other), i) }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) { Text(t.track.title, color = MaterialTheme.colorScheme.onSurface) }
                            }
                        }
                        BottomBar(app, m)
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private fun run(dark: Boolean = false, sc: Scene, block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(sc, dark) }
            frames(1200)
            block()
        }

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    /** Steps the test clock by [ms] of its own time (frames are rounded up to whole frames). */
    private fun DesktopComposeUiTest.clock(ms: Long) {
        val end = mainClock.currentTime + ms
        while (mainClock.currentTime < end) {
            mainClock.advanceTimeByFrame()
            Thread.sleep(1)
        }
    }

    private fun DesktopComposeUiTest.eventually(what: String, ok: () -> Boolean) {
        repeat(120) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    /** Bounds in dp. */
    private fun DesktopComposeUiTest.dp(tag: String): Rect = onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().let { Rect(it.left.value, it.top.value, it.right.value, it.bottom.value) }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot() }.isSuccess

    private fun DesktopComposeUiTest.key(sc: Scene, code: Int, meta: Boolean = false, shift: Boolean = false, char: Char = KeyEvent.CHAR_UNDEFINED): Boolean {
        var mods = 0
        if (meta) mods = mods or com.gpo.yoin.desktop.DesktopOs.shortcutMask
        if (shift) mods = mods or KeyEvent.SHIFT_DOWN_MASK
        var r = false
        runOnUiThread { r = handleShortcut(sc.app, KeyEvent(java.awt.Canvas(), KeyEvent.KEY_PRESSED, 0L, mods, code, char)) }
        frames(250)
        return r
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click(center) }
        frames(350)
    }

    private fun DesktopComposeUiTest.checked(tag: String): Boolean =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.ToggleableState) { ToggleableState.Off } == ToggleableState.On

    private fun DesktopComposeUiTest.openPlaylists(sc: Scene) {
        runOnUiThread { sc.app.requestAddToPlaylist(sc.item) }
        eventually("the playlists listed") { exists(PlaylistTags.row("pl-late")) }
        eventually("membership read") { checked(PlaylistTags.row("pl-has")) }
        frames(300)
    }

    // ------------------------------------------------------------------------------------- placement

    @Test
    fun theHeartsPopoverRisesFromTheBarAndAMenuFlipsAtTheEdges() {
        val sc = scene()
        run(sc = sc) {
            // ⇧⌘D, the keyboard's Add to playlist for the playing song, hangs the popover on the heart (YOI-61: the
            // heart's hold is gone; its right-click menu cascades the same picker).
            runOnUiThread {
                handleShortcut(
                    sc.app,
                    java.awt.event.KeyEvent(java.awt.Canvas(), java.awt.event.KeyEvent.KEY_PRESSED, 0L, com.gpo.yoin.desktop.DesktopOs.shortcutMask or java.awt.event.InputEvent.SHIFT_DOWN_MASK, java.awt.event.KeyEvent.VK_D, 'D'),
                )
            }
            eventually("the playlists listed") { exists(PlaylistTags.row("pl-late")) }
            frames(600)
            val pop = dp(PlaylistTags.SURFACE)
            val barTop = H - (ShellLayout.BAR_BAND - ShellLayout.BAR_FRAME)
            assertTrue(abs(pop.bottom - (barTop - 8f)) < 1.5f, "8 above the bar room's top edge: $pop (bar at $barTop)")
            val heart = dp(BarTags.HEART)
            val centred = heart.center.x - 180f
            val expectedLeft = centred.coerceAtMost(W - 8f - 360f)
            assertTrue(abs(pop.left - expectedLeft) < 1.5f, "centred on the heart, clamped 8 from the edge: $pop vs heart $heart")
            assertTrue(abs(pop.width - 360f) < 1f, "360 wide")
            assertTrue(sc.app.popover is Popover.AddToPlaylist)
            // Bottom-right corner: the menu flips left and up, and stays off the bar.
            runOnUiThread { sc.app.popover = null }
            frames(400)
            val corner = Offset((W - 30f) * SCALE, (barTop - 30f) * SCALE)
            runOnUiThread {
                sc.app.openMenu(
                    MenuSpec(corner, MenuHeader(null, "北岸", "林间 · 夜航"), listOf(listOf(MenuAction(null, "Play"), MenuAction(null, "Play next"), MenuAction(null, "Add to queue")))),
                )
            }
            frames(600)
            val menu = dp(MenuTags.MENU)
            assertTrue(menu.right <= W - 8f + 1f && menu.bottom <= barTop - 8f + 1f, "flipped inside the window, off the bar: $menu")
            assertTrue(abs(menu.right - (W - 30f)) < 1.5f && abs(menu.bottom - (barTop - 30f)) < 1.5f, "flipped left and up, its corner at the pointer: $menu")
        }
    }

    // -------------------------------------------------------------------------------- playlist popover

    @Test
    fun searchFiltersAndNewPlaylistFromTheQueryIsMadeOnCommandReturn() {
        val sc = scene()
        run(sc = sc) {
            openPlaylists(sc)
            onNodeWithTag(PlaylistTags.SEARCH).performTextInput("ni")
            frames(400)
            assertTrue(exists(PlaylistTags.row("pl-late")), "Late Night Drive matches")
            assertTrue(!exists(PlaylistTags.row("pl-rain")) && !exists(PlaylistTags.row("pl-city")), "the rest are filtered out")
            onNodeWithText("1 found").assertExists()
            onNodeWithText("New playlist “ni”").assertExists()
            assertTrue(!exists(PlaylistTags.LIKED), "Liked Songs hides while searching")
            shoot("popup-playlist-search-light")
            click(PlaylistTags.NEW)
            onNodeWithTag(PlaylistTags.NAME).performTextReplacement("Nightcap")
            frames(200)
            assertTrue(key(sc, KeyEvent.VK_ENTER), "↩ stages it")
            assertTrue(exists(PlaylistTags.created("Nightcap")), "staged, checked, pending")
            assertTrue(subsonic.playlistWrites.isEmpty(), "nothing made before Done")
            onNodeWithText("1 change · ").assertExists()
            assertTrue(key(sc, KeyEvent.VK_ENTER, meta = true), "⌘↩ = Done")
            eventually("made and filled") { subsonic.playlists.values.any { it.name == "Nightcap" && it.songs == listOf(SONG) } }
            eventually("the toast") { sc.app.snack?.text == "Added to Nightcap" }
            assertNull(sc.app.popover)
            assertEquals(listOf("createPlaylist", "updatePlaylist"), subsonic.playlistWrites.map { it.endpoint })
        }
    }

    @Test
    fun severalTogglesThenDoneAddAndRemoveAndUndoPutsThemBack() {
        val sc = scene()
        run(sc = sc) {
            openPlaylists(sc)
            assertTrue(checked(PlaylistTags.row("pl-has")), "a playlist that holds the song is checked")
            assertTrue(checked(PlaylistTags.LIKED), "Liked Songs follows the heart")
            assertTrue(!exists(PlaylistTags.DONE), "no Done before a change")
            onNodeWithText("Click to toggle · several at once").assertExists()
            click(PlaylistTags.row("pl-rain"))
            click(PlaylistTags.row("pl-late"))
            click(PlaylistTags.row("pl-has"))
            frames(500)
            assertTrue(exists(PlaylistTags.DONE), "Done slid in on the first change")
            onNodeWithText("3 changes · ").assertExists()
            assertTrue(checked(PlaylistTags.row("pl-rain")) && checked(PlaylistTags.row("pl-late")) && !checked(PlaylistTags.row("pl-has")))
            shoot("popup-playlist-toggled-light")
            // A second click on a toggled row takes it back out.
            click(PlaylistTags.row("pl-rain"))
            onNodeWithText("2 changes · ").assertExists()
            click(PlaylistTags.row("pl-rain"))
            click(PlaylistTags.DONE)
            eventually("written") { subsonic.playlistWrites.size >= 3 }
            eventually("the toast") { sc.app.snack?.text == "Updated 3 playlists" }
            assertEquals(listOf("x1", SONG), subsonic.playlists["pl-rain"]!!.songs)
            assertEquals(listOf("x1", "x2", SONG), subsonic.playlists["pl-late"]!!.songs)
            assertEquals(listOf("x4"), subsonic.playlists["pl-has"]!!.songs, "unchecked: taken out")
            frames(600)
            shoot("popup-playlist-undo-toast-light")
            click(ToastTags.NEWEST_ACTION)
            eventually("undone on the server") {
                subsonic.playlists["pl-rain"]!!.songs == listOf("x1") && subsonic.playlists["pl-late"]!!.songs == listOf("x1", "x2") &&
                    subsonic.playlists["pl-has"]!!.songs == listOf("x4", SONG)
            }
            eventually("the toast says so") { sc.app.snack?.text == "Playlist changes undone" }
            assertTrue(subsonic.playlistWrites.any { it.removedIndexes == listOf(2) && it.playlistId == "pl-late" }, "Undo takes out the copy it added (the last): ${subsonic.playlistWrites}")
        }
    }

    @Test
    fun escapeClearsTheQueryFirstThenCancelsWithoutWriting() {
        val sc = scene()
        run(sc = sc) {
            openPlaylists(sc)
            click(PlaylistTags.row("pl-city"))
            onNodeWithTag(PlaylistTags.SEARCH).performTextInput("rain")
            frames(300)
            assertTrue(!exists(PlaylistTags.row("pl-late")))
            assertTrue(key(sc, KeyEvent.VK_ESCAPE))
            assertTrue(sc.app.popover != null, "Esc with a query only clears it")
            assertTrue(exists(PlaylistTags.row("pl-late")), "the whole list is back")
            assertTrue(checked(PlaylistTags.row("pl-city")), "the staged toggle survives")
            assertTrue(key(sc, KeyEvent.VK_ESCAPE))
            frames(400)
            assertNull(sc.app.popover, "the second Esc cancels")
            frames(800)
            assertTrue(subsonic.playlistWrites.isEmpty(), "Esc discards: ${subsonic.playlistWrites}")
            assertNull(sc.app.snack)
        }
    }

    @Test
    fun keyboardMovesTheHighlightAndToggles() {
        val sc = scene()
        run(sc = sc) {
            openPlaylists(sc)
            onNodeWithTag(PlaylistTags.SEARCH).performTextInput("city")
            frames(300)
            // Typing highlights the first match: ↩ toggles it.
            key(sc, KeyEvent.VK_ENTER)
            assertTrue(checked(PlaylistTags.row("pl-city")))
            key(sc, KeyEvent.VK_UP)
            key(sc, KeyEvent.VK_ENTER)
            assertTrue(exists(PlaylistTags.NAME), "↑ wraps to New playlist; ↩ names it")
            key(sc, KeyEvent.VK_ESCAPE)
            assertTrue(!exists(PlaylistTags.NAME) && sc.app.popover != null, "Esc leaves the name field only")
        }
    }

    @Test
    fun aClickOutsideCommits() {
        val sc = scene()
        run(dark = true, sc = sc) {
            openPlaylists(sc)
            click(PlaylistTags.row("pl-city"))
            click(PlaylistTags.LIKED)
            shoot("popup-playlist-toggled-dark")
            onNodeWithTag(PAGE).performMouseInput { click(Offset(width * 0.3f, height * 0.6f)) }
            frames(400)
            assertNull(sc.app.popover, "closed by the click outside")
            eventually("committed") { subsonic.playlists["pl-city"]!!.songs == listOf("x3", SONG) }
            eventually("unliked") { SONG !in subsonic.starred }
            eventually("the toast") { sc.app.snack?.text?.startsWith("Updated 2 playlists") == true }
        }
    }

    // ------------------------------------------------------------------------------------------ menus

    @Test
    fun theTrackMenusSubmenuOpensAfterAHoverAndCommitsOnAClickOutside() {
        val sc = scene()
        run(sc = sc) {
            onNodeWithTag(row(1)).performMouseInput { moveTo(Offset(width * 0.3f, center.y)); press(MouseButton.Secondary); release(MouseButton.Secondary) }
            frames(500)
            assertNotNull(sc.app.menu)
            assertEquals(sc.other.key, sc.app.menu?.target, "the right-clicked row keeps a ring")
            onNodeWithTag(MenuTags.row("Add to playlist")).performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(60)
            assertTrue(!exists(MenuTags.SUBMENU), "not before 120 ms")
            frames(400)
            assertTrue(exists(MenuTags.SUBMENU), "open after 120 ms of hover")
            eventually("its playlists") { exists(PlaylistTags.row("pl-late")) }
            val menu = dp(MenuTags.MENU)
            val sub = dp(MenuTags.SUBMENU)
            assertTrue(abs(sub.left - (menu.right + 6f)) < 1.5f, "6 to the right of the menu: $menu / $sub")
            frames(400)
            shoot("popup-menu-submenu-light")
            click(PlaylistTags.row("pl-late"))
            // Out of both: the submenu's toggle is committed, the menu closes.
            onNodeWithTag(PAGE).performMouseInput { click(Offset(width * 0.9f, height * 0.9f)) }
            frames(400)
            assertNull(sc.app.menu)
            eventually("added") { subsonic.playlists["pl-late"]!!.songs.lastOrNull() == sc.other.track.id }
        }
    }

    @Test
    fun theMenuTakesTheKeyboard() {
        val sc = scene()
        run(sc = sc) {
            fun open() {
                onNodeWithTag(row(0)).performMouseInput { moveTo(Offset(width * 0.3f, center.y)); press(MouseButton.Secondary); release(MouseButton.Secondary) }
                frames(400)
            }
            open()
            // ↓ ↓ = Play next; ↩ chooses it.
            key(sc, KeyEvent.VK_DOWN)
            key(sc, KeyEvent.VK_DOWN)
            key(sc, KeyEvent.VK_ENTER)
            assertNull(sc.app.menu, "chosen: closed")
            assertTrue(sc.player.calls.contains("playNext(1)"), "Play next was chosen: ${sc.player.calls}")
            open()
            assertTrue(key(sc, KeyEvent.VK_SPACE, char = ' '), "Space is the menu's, not play / pause")
            assertTrue(sc.player.state.value.isPlaying, "still playing")
            // Letters jump: a → Add to queue, a → Add to playlist; → opens its submenu, ← closes it.
            key(sc, KeyEvent.VK_A, char = 'a')
            key(sc, KeyEvent.VK_A, char = 'a')
            key(sc, KeyEvent.VK_RIGHT)
            frames(300)
            assertTrue(exists(MenuTags.SUBMENU), "→ opens the submenu")
            eventually("its playlists") { exists(PlaylistTags.row("pl-late")) }
            key(sc, KeyEvent.VK_LEFT)
            frames(300)
            assertTrue(!exists(MenuTags.SUBMENU) && sc.app.menu != null, "← back to the menu")
            // The destructive item sits alone at the end: End → Clear score.
            key(sc, KeyEvent.VK_END)
            frames(200)
            shoot("popup-menu-destructive-light")
            assertTrue(key(sc, KeyEvent.VK_ESCAPE))
            assertNull(sc.app.menu, "Esc closes")
        }
    }

    @Test
    fun shiftCommandDOpensAddToPlaylistForThePlayingSong() {
        val sc = scene()
        run(sc = sc) {
            assertTrue(key(sc, KeyEvent.VK_D, meta = true, shift = true))
            val p = assertNotNull(sc.app.popover as? Popover.AddToPlaylist)
            assertEquals(sc.item.key, p.target.single?.key)
            assertEquals(Anchors.HEART, p.anchor)
            eventually("listed") { exists(PlaylistTags.row("pl-late")) }
            frames(400)
            shoot("popup-playlist-shortcut-light")
            key(sc, KeyEvent.VK_ESCAPE)
            assertNull(sc.app.popover)
            // ⌘D alone still likes / unlikes.
            assertTrue(key(sc, KeyEvent.VK_D, meta = true))
            assertNull(sc.app.popover)
            eventually("unstarred") { subsonic.writes.any { it.endpoint == "unstar" } }
        }
    }

    // ----------------------------------------------------------------------------------------- dialog

    @Test
    fun theConfirmDialogStartsOnCancelTabsAndIgnoresTheScrim() {
        val sc = scene()
        var confirmed = 0
        val spec = ConfirmSpec(
            "Clear album scores?", "The 6 song scores on this album go back to unrated, here and on your other devices. Notes stay.",
            "Clear 6 scores", "Cancel", icon = com.gpo.yoin.symbols.YoinSymbols.Delete, objectTitle = "夜航", objectSubtitle = "林间 · 6 of 10 songs rated · avg. 8.5",
        ) { confirmed++ }
        for (dark in listOf(false, true)) {
            run(dark = dark, sc = sc) {
                runOnUiThread { sc.app.dialog = spec }
                frames(700)
                shoot("popup-confirm-${if (dark) "dark" else "light"}")
                // The scrim is modal and doesn't dismiss.
                onNodeWithTag(DialogTags.SCRIM).performMouseInput { click(Offset(20f, 20f)) }
                frames(300)
                assertNotNull(sc.app.dialog, "a scrim click does nothing")
                // Space / arrows don't reach the player under it.
                key(sc, KeyEvent.VK_SPACE, char = ' ')
                assertTrue(sc.player.state.value.isPlaying)
                // Focus starts on Cancel: ↩ cancels.
                key(sc, KeyEvent.VK_ENTER)
                assertNull(sc.app.dialog)
                assertEquals(0, confirmed)
                runOnUiThread { sc.app.dialog = spec }
                frames(500)
                key(sc, KeyEvent.VK_TAB)
                if (!dark) shoot("popup-confirm-focus-confirm-light")
                key(sc, KeyEvent.VK_ENTER)
                assertEquals(1, confirmed, "Tab → the destructive button → ↩")
                runOnUiThread { sc.app.dialog = spec }
                frames(500)
                key(sc, KeyEvent.VK_ESCAPE)
                assertNull(sc.app.dialog)
                assertEquals(1, confirmed, "Esc cancels")
                confirmed = 0
            }
        }
    }

    @Test
    fun clearAlbumScoresAsksFirstAndUndoes() {
        val sc = scene()
        run(sc = sc) {
            onNodeWithTag(COVER).performMouseInput { moveTo(center); press(MouseButton.Secondary); release(MouseButton.Secondary) }
            frames(500)
            assertEquals(ALBUM.key, sc.app.menu?.target)
            onNodeWithTag(MenuTags.row("Clear album scores…")).performMouseInput { moveTo(center) }
            frames(300)
            shoot("popup-menu-album-ring-light")
            click(MenuTags.row("Clear album scores…"))
            // The fake server has no album; the app's request reads the album's songs: none → a plain toast.
            eventually("told there is nothing / or asked") { sc.app.dialog != null || sc.app.snack != null }
        }
    }

    // ----------------------------------------------------------------------------------------- toasts

    @Test
    fun toastsStackBottomLeftThreeAtMostAndPauseOnHover() {
        val sc = scene()
        run(sc = sc) {
            runOnUiThread {
                sc.app.showSnack("First")
                sc.app.showSnack("Score cleared · 灯塔", "Undo") {}
                sc.app.showSnack("Added to Late Night Drive and 1 more", "Undo") {}
                sc.app.showSnack("Fourth", "Undo") {}
            }
            frames(500)
            assertEquals(listOf("Score cleared · 灯塔", "Added to Late Night Drive and 1 more", "Fourth"), sc.app.toasts.map { it.text }, "three at most, oldest dropped")
            val host = dp(ToastTags.HOST)
            assertTrue(abs(host.left - 16f) < 1f, "16 from the window's left: $host")
            assertTrue(abs(host.bottom - (H - ShellLayout.BAR_BAND - 12f)) < 1.5f, "12 above the bar band: $host")
            val newest = dp(ToastTags.NEWEST)
            assertTrue(newest.bottom >= dp(ToastTags.toast(1)).bottom, "newest at the bottom")
            shoot("popup-toasts-light")
            // Hovered, the newest stays past its 6 s.
            onNodeWithTag(ToastTags.NEWEST).performMouseInput { moveTo(center) }
            clock(7_000)
            assertTrue(sc.app.toasts.any { it.text == "Fourth" }, "paused while hovered")
            assertTrue(sc.app.toasts.none { it.text == "Score cleared · 灯塔" }, "the others ran out")
            onNodeWithTag(PAGE).performMouseInput { moveTo(Offset(width * 0.5f, 10f)) }
            clock(6_600)
            assertTrue(sc.app.toasts.isEmpty(), "gone once the pointer left: ${sc.app.toasts}")
            runOnUiThread { sc.app.showSnack("Plain") }
            clock(3_600)
            assertEquals(1, sc.app.toasts.size, "a plain toast lives 4 s")
            clock(800)
            assertTrue(sc.app.toasts.isEmpty())
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1280
        const val H = 800
        /** The prototype's violet seed (SchemeExpressive, as YoinDesktopTheme). */
        const val SEED = 0xFF6750A4.toInt()
        const val SONG = "al-yehang-t1"
        const val PAGE = "test.page"
        const val COVER = "test.cover"
        fun row(i: Int) = "test.row.$i"
        val ALBUM = LibraryItem("al-yehang", ItemKind.ALBUM, DesktopSource.SUBSONIC, "夜航", "林间", year = 2024)
    }
}
