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
import com.gpo.yoin.desktop.pages.CompactHomeTags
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
 * YOI-93 in the real shell: the Library expanded takes the large room and Home becomes the compact room beside it; the
 * swap is one gliding edge, toggles never fill the history, a page opened from either side shows large and Back brings
 * the expanded Library back; Reduce motion only cross-fades. PNGs (Chinese, light and dark, 1280 × 800 and the minimum
 * window, collapsed, expanded and three frames of the glide) into -Pyoin.shots, named `yoi93-*`.
 */
@OptIn(ExperimentalTestApi::class)
class LibraryExpandedUiTest {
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

    private fun app(expanded: Boolean = false): YoinApp {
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
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true, railExpanded = expanded) }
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
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "yoi93-$name.png"))

    /** Covers come over HTTP: give them time to land before a picture. */
    private fun DesktopComposeUiTest.settle(ms: Long = 1_600) {
        repeat((ms / 80).toInt()) {
            frames(48)
            Thread.sleep(30)
        }
    }

    @Test
    fun theLibraryTakesTheLargeRoomAndHomeTheCompactOne_inPictures() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        for (dark in listOf(false, true)) {
            for (w in listOf(1280, ShellLayout.MIN_WINDOW_W.toInt())) {
                val theme = if (dark) "dark" else "light"
                val app = app()
                runDesktopComposeUiTest((w * SCALE).toInt(), (H * SCALE).toInt()) {
                    mainClock.autoAdvance = false
                    setContent { Window(app, dark) }
                    until("the rail") { exists(RailTags.RAIL) }
                    settle()
                    shot("collapsed-$theme-$w")
                    app.toggleLibrary()
                    if (!dark && w == 1280) {
                        // Three frames of the glide (the edge at ≈ 25 %, 55 %, 85 %).
                        listOf(48L, 48L, 64L).forEachIndexed { i, ms ->
                            frames(ms)
                            shot("glide-${i + 1}-$theme-$w")
                        }
                    }
                    until("compact Home") { exists(CompactHomeTags.ROOT) && !exists(RailTags.RAIL) }
                    settle()
                    shot("expanded-$theme-$w")
                }
            }
        }
    }

    @Test
    fun theSwapIsAStateOfThePlace_andPagesOpenLargeFromEitherSide() {
        Locale.setDefault(Locale.ENGLISH)
        val app = app()
        runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Window(app, dark = false) }
            until("the rail") { exists(RailTags.RAIL) }
            val m = ShellLayout.compute(1280f, true, false)
            assertEquals(ShellLayout.RAIL_COLLAPSED, widthOf(RoomTags.LIBRARY), 1f)

            // The top row's Library key: the Library takes the large room, Home the compact one; no new place.
            click(TitleTags.LIBRARY)
            frames(48)
            val mid = widthOf(RoomTags.LIBRARY)
            assertTrue(mid > ShellLayout.RAIL_COLLAPSED + 20 && mid < m.libraryWidth - 20, "the edge glides (at $mid after 48 ms)")
            until("expanded") { abs(widthOf(RoomTags.LIBRARY) - m.libraryWidth) < 1f && !exists(RailTags.RAIL) }
            assertEquals(m.compactHomeWidth, widthOf(RoomTags.PAGE), 1f)
            assertTrue(exists(LibraryTags.GRID) || exists(LibraryTags.chip(com.gpo.yoin.desktop.pages.LibraryFilter.ALL)), "the whole Library")
            assertFalse(app.nav.canGoBack, "toggling never fills the history")
            assertTrue(app.store.data.value.settings.railExpanded, "kept for the next launch")

            // An album from compact Home opens large; the Library steps back to its rail at once (a page change).
            until("compact Home's covers") { exists(CompactHomeTags.item("subsonic:album:al-0000")) }
            click(CompactHomeTags.item("subsonic:album:al-0000"))
            mainClock.advanceTimeByFrame()
            assertEquals(Route.Album("al-0000", DesktopSource.SUBSONIC), app.nav.current.let { (it as Route.Album).copy(focusTrackId = null, scrapbook = false) })
            assertEquals(ShellLayout.RAIL_COLLAPSED, widthOf(RoomTags.LIBRARY), 1f)
            assertFalse(exists(CompactHomeTags.ROOT))

            // Back: the expanded Library, as it was left.
            app.nav.back()
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            assertTrue(app.libraryExpanded)
            assertEquals(m.libraryWidth, widthOf(RoomTags.LIBRARY), 1f)

            // An album from the Library itself: large too.
            until("the Library's cells") { exists(LibraryTags.cell("subsonic:album:al-0001")) }
            click(LibraryTags.cell("subsonic:album:al-0001"))
            mainClock.advanceTimeByFrame()
            assertFalse(app.libraryExpanded)
            until("the album page") { exists(PageTags.TITLE) }

            // ⌘1-style Home: Home large; Expand Home in compact Home does the same.
            app.showLibrary()
            until("expanded again") { exists(CompactHomeTags.EXPAND) }
            click(CompactHomeTags.EXPAND)
            until("collapsed") { exists(RailTags.RAIL) && !exists(CompactHomeTags.ROOT) }
            assertFalse(app.libraryExpanded)
            assertFalse(app.store.data.value.settings.railExpanded)
        }
    }

    @Test
    fun reduceMotionCrossFadesWithoutMovingTheEdge() {
        Locale.setDefault(Locale.ENGLISH)
        ReduceMotion.setForTest(true)
        val app = app()
        runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Window(app, dark = false) }
            until("the rail") { exists(RailTags.RAIL) }
            app.toggleLibrary()
            frames(48)
            val m = ShellLayout.compute(1280f, true, false)
            assertEquals(m.libraryWidth, widthOf(RoomTags.LIBRARY), 1f, "the rooms take their sizes at once")
            assertTrue(exists(RailTags.RAIL) && exists(CompactHomeTags.ROOT), "the contents cross-fade")
            until("settled") { !exists(RailTags.RAIL) }
        }
    }

    @Test
    fun theWindowOpensAsItWasLeft() {
        Locale.setDefault(Locale.ENGLISH)
        val app = app(expanded = true)
        assertTrue(app.libraryExpanded)
        runDesktopComposeUiTest((ShellLayout.MIN_WINDOW_W.toInt() * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Window(app, dark = false) }
            until("compact Home") { exists(CompactHomeTags.ROOT) }
            val m = ShellLayout.compute(ShellLayout.MIN_WINDOW_W, true, false)
            assertEquals(ShellLayout.COMPACT_HOME_MIN, widthOf(RoomTags.PAGE), 1f, "compact Home keeps its minimum on the minimum window")
            assertEquals(m.libraryWidth, widthOf(RoomTags.LIBRARY), 1f)
            assertFalse(exists(RailTags.RAIL))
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
