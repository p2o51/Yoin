package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.InboxTags
import com.gpo.yoin.desktop.pages.LibraryFilter
import com.gpo.yoin.desktop.pages.LibraryTags
import com.gpo.yoin.desktop.pages.PageTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.theme.ReduceMotion
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.time.ZoneOffset
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YOI-93 (round 2) in the real shell: the Library is a panel beside the page whose gap drags to size it (kept; under
 * the snap it folds to the rail; a double-click folds / unfolds), its header has Search (filters the panel), Full
 * screen and Collapse; Home takes the rest and picks one or two columns by its width. PNGs (Chinese) into -Pyoin.shots,
 * named `yoi93b-*`: rail, medium (320), wide (480), full screen, search, a dark one and three frames of a drag.
 */
@OptIn(ExperimentalTestApi::class)
class LibraryPanelUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        ReduceMotion.setForTest(false)
        subsonic = FakeSubsonicServer().apply {
            coverArt = true
            albumCount = ALBUMS.size
            songsPerAlbum = 8
            artistName = "Kiri Ono"
            ALBUMS.forEachIndexed { i, (name, artist) -> looks["al-%04d".format(i)] = FakeSubsonicServer.AlbumLook(name, artist, extraJson = """"year":${2015 + i % 10}""") }
            playlists["pl-1"] = FakeSubsonicServer.Playlist("夜行", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("al-0000-1", "al-0001-2")))
            playlists["pl-2"] = FakeSubsonicServer.Playlist("Morning Static", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("al-0002-1")))
        }
    }

    @AfterTest
    fun tearDown() {
        ReduceMotion.setForTest(false)
        subsonic.close()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun app(open: Boolean = false, width: Float = 320f): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        val hour = 3_600_000L
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")),
                activeAccountId = "nav",
                plays = (0 until 6).map { i ->
                    val album = "al-%04d".format(i)
                    val (name, artist) = ALBUMS[i]
                    PlayRecord(TrackSnapshot("$album-1", DesktopSource.SUBSONIC, "Song 1", artist, name, album, "ar-1", album), "nav", NOW - (i * 7 + 1) * hour)
                },
            )
        }
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true, railExpanded = open, libraryWidth = width) }
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
    }

    @Composable
    private fun Window(app: YoinApp, dark: Boolean) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) { YoinShell(app) }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(16)
            Thread.sleep(3)
            t += 16
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(250) {
            if (ok()) return
            frames(48)
            Thread.sleep(12)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** A node's width in dp. */
    private fun DesktopComposeUiTest.widthOf(tag: String): Float =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().size.width / SCALE

    private fun DesktopComposeUiTest.click(tag: String) =
        onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performMouseInput { moveTo(center); press(); release() }

    private fun DesktopComposeUiTest.shot(name: String) =
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "yoi93b-$name.png"))

    /** Covers come over HTTP: give them time to land before a picture. */
    private fun DesktopComposeUiTest.settle(ms: Long = 1_600) {
        repeat((ms / 80).toInt()) {
            frames(48)
            Thread.sleep(30)
        }
    }

    /** Drags the gap by [dxDp] (pointer held between steps when [hold]). */
    private fun DesktopComposeUiTest.dragGutter(dxDp: Float, steps: Int = 4, between: () -> Unit = {}) {
        onNodeWithTag(ShellTags.GUTTER, useUnmergedTree = true).performMouseInput { moveTo(center); press() }
        frames(32)
        repeat(steps) {
            onNodeWithTag(ShellTags.GUTTER, useUnmergedTree = true).performMouseInput { moveBy(Offset(dxDp * SCALE / steps, 0f)) }
            frames(32)
            between()
        }
        onNodeWithTag(ShellTags.GUTTER, useUnmergedTree = true).performMouseInput { release() }
        frames(64)
    }

    @Test
    fun theLibraryPanelBesideHome_inPictures() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        fun scene(name: String, open: Boolean, width: Float = 320f, dark: Boolean = false, steps: DesktopComposeUiTest.(YoinApp) -> Unit = {}) {
            val app = app(open, width)
            runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Window(app, dark) }
                until("the Library") { exists(if (open) LibraryPanelTags.PANEL else RailTags.RAIL) }
                settle()
                steps(app)
                shot(name)
            }
        }
        scene("rail-light-1280", open = false)
        scene("medium-light-1280", open = true, width = 320f)
        scene("medium-dark-1280", open = true, width = 320f, dark = true)
        scene("wide-light-1280", open = true, width = 480f)
        scene("fullscreen-light-1280", open = true) {
            click(LibraryPanelTags.FULL_SCREEN)
            until("full screen") { exists(LibraryTags.EXIT_FULL_SCREEN) && !exists(LibraryPanelTags.PANEL) }
            settle()
        }
        scene("search-light-1280", open = true) {
            click(LibraryPanelTags.SEARCH)
            frames(64)
            onNodeWithTag(LibraryPanelTags.SEARCH_FIELD, useUnmergedTree = true).performTextInput("夜")
            settle(600)
        }
        // Three frames of a drag from 320 to 480, the pointer held.
        scene("drag-released-light-1280", open = true) {
            shot("drag-0-light-1280")
            var i = 0
            dragGutter(160f, steps = 3) {
                i++
                settle(320)
                shot("drag-$i-light-1280")
            }
        }
    }

    @Test
    fun theGapDragsTheLibrary_keepsTheWidth_andSnapsToTheRail() {
        Locale.setDefault(Locale.ENGLISH)
        val app = app(open = true, width = 320f)
        runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Window(app, dark = false) }
            until("the panel") { exists(LibraryPanelTags.PANEL) }
            assertEquals(320f, widthOf(ShellTags.LIBRARY), 1f)
            until("Home in one column") { !app.homeTwoColumns }

            dragGutter(100f)
            assertEquals(420f, widthOf(ShellTags.LIBRARY), 2f)
            assertEquals(420f, app.store.data.value.settings.libraryWidth, 2f, "the width is kept")
            assertFalse(app.nav.canGoBack, "resizing never enters the history")

            // Narrower than the snap: the rail; the open width is kept for next time.
            dragGutter(-(420f - ShellLayout.snapToRail + 20f))
            until("the rail") { exists(RailTags.RAIL) && !exists(LibraryPanelTags.PANEL) }
            assertEquals(ShellLayout.RAIL_COLLAPSED, widthOf(ShellTags.LIBRARY), 1f)
            assertFalse(app.store.data.value.settings.railExpanded)
            assertEquals(420f, app.store.data.value.settings.libraryWidth, 2f)
            until("Home in two columns beside the rail") { app.homeTwoColumns }

            // A double-click on the gap (or ⌘B) unfolds it to the kept width, gliding.
            onNodeWithTag(ShellTags.GUTTER, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
            mainClock.advanceTimeBy(40)
            onNodeWithTag(ShellTags.GUTTER, useUnmergedTree = true).performMouseInput { press(); release() }
            frames(48)
            val mid = widthOf(ShellTags.LIBRARY)
            assertTrue(mid > ShellLayout.RAIL_COLLAPSED + 10 && mid < 410f, "it glides (at $mid)")
            until("open again") { abs(widthOf(ShellTags.LIBRARY) - 420f) < 1f && exists(LibraryPanelTags.PANEL) }
            assertTrue(app.store.data.value.settings.railExpanded)
            until("Home in one column again") { !app.homeTwoColumns }

            // The panel's Collapse key folds it.
            click(LibraryPanelTags.COLLAPSE)
            until("folded") { exists(RailTags.RAIL) && abs(widthOf(ShellTags.LIBRARY) - ShellLayout.RAIL_COLLAPSED) < 1f }
        }
    }

    @Test
    fun fullScreenIsAStateOfThePlace_andSearchFiltersThePanel() {
        Locale.setDefault(Locale.ENGLISH)
        val app = app(open = true, width = 320f)
        runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Window(app, dark = false) }
            until("the panel's rows") { exists(LibraryPanelTags.row("subsonic:album:al-0000")) }

            // Search filters the panel (not the global search).
            click(LibraryPanelTags.SEARCH)
            frames(64)
            onNodeWithTag(LibraryPanelTags.SEARCH_FIELD, useUnmergedTree = true).performTextInput("夜")
            until("filtered") { !exists(LibraryPanelTags.row("subsonic:album:al-0000")) }
            assertTrue(exists(LibraryPanelTags.row("subsonic:album:al-0001")), "夜航船")
            assertTrue(exists(LibraryPanelTags.row("subsonic:playlist:pl-1")), "夜行")
            assertEquals(Route.Home, app.nav.current, "no search page")
            click(LibraryPanelTags.SEARCH)
            until("all again") { exists(LibraryPanelTags.row("subsonic:album:al-0000")) }

            // Full screen: the Library fills the content area; no new place.
            click(LibraryPanelTags.FULL_SCREEN)
            until("full screen") { exists(LibraryTags.EXIT_FULL_SCREEN) && !exists(ShellTags.PAGE) }
            assertEquals(1280f - 16f, widthOf(ShellTags.LIBRARY), 1f)
            assertFalse(app.nav.canGoBack)

            // An album from it opens as a page beside the panel; Back: full screen again.
            until("the Library's cells") { exists(LibraryTags.cell("subsonic:album:al-0001")) }
            click(LibraryTags.cell("subsonic:album:al-0001"))
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            assertFalse(app.libraryFullScreen)
            assertEquals(320f, widthOf(ShellTags.LIBRARY), 1f)
            until("the album page") { exists(PageTags.TITLE) }
            app.nav.back()
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            assertTrue(app.libraryFullScreen)

            // Exit full screen gives Home back.
            click(LibraryTags.EXIT_FULL_SCREEN)
            until("Home") { exists(ShellTags.PAGE) && exists(LibraryPanelTags.PANEL) && !exists(LibraryTags.EXIT_FULL_SCREEN) }

            // The panel's first chip is the Inbox, as on the phone: the Library full screen on it.
            click(LibraryPanelTags.INBOX)
            until("the Inbox, full screen") { exists(LibraryTags.EXIT_FULL_SCREEN) && exists(InboxTags.FIELD) }
            assertEquals(LibraryFilter.INBOX.name, app.store.data.value.settings.libraryFilter)
            click(LibraryTags.EXIT_FULL_SCREEN)
            until("Home again") { exists(ShellTags.PAGE) && exists(LibraryPanelTags.PANEL) }
        }
    }

    @Test
    fun reduceMotionFoldsAtOnce() {
        Locale.setDefault(Locale.ENGLISH)
        ReduceMotion.setForTest(true)
        val app = app(open = true, width = 400f)
        runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Window(app, dark = false) }
            until("the panel") { exists(LibraryPanelTags.PANEL) }
            app.toggleLibrary()
            frames(48)
            assertEquals(ShellLayout.RAIL_COLLAPSED, widthOf(ShellTags.LIBRARY), 1f)
        }
    }

    @Test
    fun theMinimumWindowFoldsAWideLibrary() {
        Locale.setDefault(Locale.ENGLISH)
        val app = app(open = true, width = 480f)
        runDesktopComposeUiTest((ShellLayout.MIN_WINDOW_W.toInt() * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Window(app, dark = false) }
            until("the panel") { exists(LibraryPanelTags.PANEL) }
            val m = ShellLayout.compute(ShellLayout.MIN_WINDOW_W, true, false, 480f)
            assertEquals(m.libraryWidth, widthOf(ShellTags.LIBRARY), 1f)
            assertTrue(widthOf(ShellTags.PAGE) >= ShellLayout.MIN_MAIN - 1f, "the page keeps its minimum")
        }
    }

    companion object {
        const val H = 800
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
        val ALBUMS = listOf(
            "Harbor Lights" to "Kiri Ono",
            "夜航船" to "陈绮贞",
            "Low Tide" to "Kiri Ono",
            "Night Market" to "Mira Sato",
            "城市慢板" to "万能青年旅店",
            "Paper Lanterns" to "Kiri Ono",
            "Slow Weather" to "Hana Ito",
            "山海" to "草东没有派对",
            "Glass Garden" to "Mira Sato",
            "Postcards" to "Tomo Aoki",
            "南方以南" to "陈粒",
            "Blue Hour" to "Hana Ito",
            "Small Rooms" to "Tomo Aoki",
            "June Rain" to "Kiri Ono",
            "Lighthouse" to "Mira Sato",
            "回声" to "陈绮贞",
        )
    }
}
