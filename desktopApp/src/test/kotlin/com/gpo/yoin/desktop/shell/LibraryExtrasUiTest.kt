package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.AlbumTitleRecord
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.MemoryCopyRecord
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.data.memories.MemoryLedgerView
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.ArtistPage
import com.gpo.yoin.desktop.pages.ArtistTags
import com.gpo.yoin.desktop.pages.InboxTags
import com.gpo.yoin.desktop.pages.LibraryFilter
import com.gpo.yoin.desktop.pages.LibraryPage
import com.gpo.yoin.desktop.pages.LibraryTags
import com.gpo.yoin.desktop.pages.SettingsPage
import com.gpo.yoin.shared.release.ReleaseKindFilter
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.time.ZoneOffset
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP17 in the real composables, light and dark, with PNGs: Library's one-time tip, the grid and the list (the
 * EP's plain label and the Explicit E), the sort menu writing the view's order, the Inbox (search → Add to Inbox → the
 * row; Add to Library stars the song; Archive with Undo), the artist page's kind filter and Favorite (a star with
 * artistId), and Settings' choice chips (selected with a check, unselected outlined).
 */
@OptIn(ExperimentalTestApi::class)
class LibraryExtrasUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 4
            songsPerAlbum = 5
            artistName = "Kiri Ono"
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights"), """"year":2021,"releaseTypes":["Album"],"explicitStatus":"explicit","created":"2026-09-01T10:00:00Z"""")
            looks["al-0001"] = FakeSubsonicServer.AlbumLook("Low Tide", "Kiri Ono", listOf("Tidepools", "Static", "Gull", "Shoal", "Brine"), """"year":2023,"releaseTypes":["EP"],"created":"2026-10-01T10:00:00Z"""")
            looks["al-0002"] = FakeSubsonicServer.AlbumLook("Night Market", "Kiri Ono", listOf("Night Market", "Lanterns", "Stalls", "Rain", "Home"), """"year":2024,"releaseTypes":["Single"],"created":"2026-08-01T10:00:00Z"""")
            looks["al-0003"] = FakeSubsonicServer.AlbumLook("Anthology", "Kiri Ono", listOf("A", "B", "C", "D", "E"), """"year":2025,"releaseTypes":["Compilation"],"created":"2026-07-01T10:00:00Z"""")
            explicitSongs += "al-0000-2"
        }
    }

    @AfterTest
    fun tearDown() {
        subsonic.close()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun app(tipShown: Boolean = true): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav") }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true, libraryTipShown = tipShown, libraryFilter = "ALBUMS") }
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(Modifier.fillMaxSize().padding(8.dp).clip(YoinShapeTokens.ExtraLarge).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { page() }
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private fun shot(name: String, test: DesktopComposeUiTest) =
        ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(200) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.texts(tag: String): String =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().let { n ->
            buildList {
                fun walk(x: SemanticsNode) {
                    x.config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
                    x.children.forEach(::walk)
                }
                walk(n)
            }.joinToString(" | ")
        }

    private fun DesktopComposeUiTest.click(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    private fun DesktopComposeUiTest.clickText(text: String) =
        onNodeWithText(text, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    private fun DesktopComposeUiTest.hasText(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun cellKey(id: String) = "subsonic:album:$id"

    /**
     * The fast scroller (Android's): 300 albums in Alphabetical order show the letters on the grid's edge (周 and 陈 under
     * Z and C, さくら under さ); pressing the track halfway moves the list there and the bubble names the section.
     */
    @Test
    fun fastScrollerLettersAndJump() {
        val words = listOf("Amber", "Blue", "Coral", "Dune", "Echo", "Fern", "周末", "陈年", "さくら", "Zephyr")
        subsonic.albumCount = 300
        repeat(300) { i -> subsonic.looks["al-%04d".format(i)] = FakeSubsonicServer.AlbumLook("${words[i % words.size]} $i", "Kiri Ono") }
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val app = app()
            app.store.settings { it.copy(librarySorts = it.librarySorts + ("nav/ALBUMS" to "Alphabetical")) }
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { LibraryPage(app) } }
                until("the fast scroller") { exists(com.gpo.yoin.desktop.pages.FastScrollTags.TRACK) }
                frames(600)
                for (l in listOf("A", "C", "Z", "さ")) assertTrue(exists(com.gpo.yoin.desktop.pages.FastScrollTags.tick(l)), "tick $l")
                shot("library-fastscroll-$mode", this)
                onNodeWithTag(com.gpo.yoin.desktop.pages.FastScrollTags.TRACK, useUnmergedTree = true).performMouseInput { moveTo(center); press() }
                frames(400)
                assertTrue(exists(com.gpo.yoin.desktop.pages.FastScrollTags.BUBBLE), "the bubble while held")
                shot("library-fastscroll-drag-$mode", this)
                onNodeWithTag(com.gpo.yoin.desktop.pages.FastScrollTags.TRACK, useUnmergedTree = true).performMouseInput { release() }
                frames(400)
                assertTrue(!exists(LibraryTags.cell(cellKey("al-0000"))), "the list moved away from the top")
            }
        }
    }

    @Test
    fun libraryListSortTipAndInbox() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            subsonic.starred.clear()
            subsonic.writes.clear()
            val app = app(tipShown = false)
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { LibraryPage(app) } }
                until("the albums") { exists(LibraryTags.cell(cellKey("al-0001"))) }
                until("the one-time tip") { exists(TipTags.CARD) }
                frames(900)
                shot("library-tip-$mode", this)
                click(TipTags.GOT_IT)
                frames(500)
                assertTrue(app.store.data.value.settings.libraryTipShown)

                // The grid: the EP's word and the explicit album's E beside the artist.
                val grid = texts(LibraryTags.cell(cellKey("al-0001")))
                assertTrue("Low Tide" in grid && "EP" in grid, grid)
                assertTrue(onAllNodesWithContentDescription("Explicit", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the explicit album's E")
                shot("library-grid-$mode", this)

                // The list: one switch for every view.
                click(LibraryTags.LAYOUT)
                frames(700)
                assertEquals("List", app.store.data.value.settings.libraryLayout)
                shot("library-list-$mode", this)

                // The sort menu: the view's options, Recents checked; Alphabetical is kept for this account and view.
                click(LibraryTags.SORT)
                until("the sort menu") { hasText("Recently added") && hasText("Creator") }
                frames(500)
                shot("library-sort-$mode", this)
                clickText("Alphabetical")
                frames(600)
                assertEquals("Alphabetical", app.store.data.value.settings.librarySorts["nav/ALBUMS"])
                val order = listOf("al-0003", "al-0000", "al-0001", "al-0002")
                val tops = order.map { onNodeWithTag(LibraryTags.cell(cellKey(it)), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.let { b -> b.top * 10_000 + b.left } }
                assertEquals(tops.sorted(), tops, "Anthology, Harbor Lights, Low Tide, Night Market")

                // The Inbox: search the account in use, add a song, the row; Add to Library stars it; Archive with Undo.
                click(LibraryTags.chip(LibraryFilter.INBOX))
                until("the Inbox") { exists(InboxTags.FIELD) }
                assertTrue(hasText("Any song you want to hear can wait here"))
                onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextInput("Night Ferry")
                until("the hits") { exists(InboxTags.add("song:subsonic:al-0000-2")) }
                frames(500)
                shot("inbox-search-$mode", this)
                click(InboxTags.add("song:subsonic:al-0000-2"))
                frames(500)
                val entry = app.store.data.value.inbox.single()
                assertEquals("Night Ferry", entry.title)
                assertEquals("al-0000-2", entry.matches["nav"]?.mediaId)
                onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextClearance()
                until("the row") { exists(InboxTags.row(entry.id)) && exists(InboxTags.library(entry.id)) }
                frames(600)
                shot("inbox-$mode", this)
                click(InboxTags.library(entry.id))
                until("starred on the server") { subsonic.writes.any { it.endpoint == "star" && it.id == "al-0000-2" } }
                until("In Library") { app.store.data.value.inbox.single().matches["nav"]?.inLibrary == true }
                onNodeWithTag(InboxTags.row(entry.id), useUnmergedTree = true).performMouseInput { moveTo(center) }
                until("Archive on hover") { exists(InboxTags.archive(entry.id)) }
                frames(300)
                click(InboxTags.archive(entry.id))
                frames(400)
                assertTrue(app.store.data.value.inbox.isEmpty(), "archived: the free Inbox lets it go")
                assertTrue(app.toasts.any { it.action == "Undo" }, "with Undo")
                app.toasts.first { it.action == "Undo" }.onAction?.invoke()
                frames(300)
                assertEquals(1, app.store.data.value.inbox.size, "Undo brings it back")
            }
        }
    }

    @Test
    fun artistFiltersFollowAndSettingsChips() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            subsonic.starred.clear()
            subsonic.writes.clear()
            val app = app()
            runDesktopComposeUiTest((W * SCALE).toInt(), (TALL * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { ArtistPage(app, Route.Artist("ar-1", DesktopSource.SUBSONIC)) } }
                until("the kind filter") { exists(ArtistTags.filter(ReleaseKindFilter.SinglesAndEps)) }
                frames(900)
                assertTrue(exists(ArtistTags.filter(ReleaseKindFilter.Compilations)) && exists(ArtistTags.filter(ReleaseKindFilter.Albums)), "chips")
                assertTrue(hasText("Harbor Lights") && hasText("Anthology"), "all releases")
                shot("artist-$mode", this)
                click(ArtistTags.filter(ReleaseKindFilter.SinglesAndEps))
                frames(700)
                assertTrue(hasText("Low Tide") && hasText("Night Market") && !hasText("Anthology"), "singles and EPs only: " + hasText("Low Tide") + hasText("Night Market") + hasText("Anthology"))
                // Favorite: a star with artistId, shown at once.
                click(ArtistTags.FOLLOW)
                until("starred") { subsonic.writes.any { it.endpoint == "star" && it.id == "ar-1" } }
                frames(700)
                assertTrue("Favorited" in texts(ArtistTags.FOLLOW), texts(ArtistTags.FOLLOW))
                shot("artist-singles-favorited-$mode", this)
            }
            val settings = app()
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(settings, dark) { SettingsPage(settings) } }
                until("Settings") { hasText("Streaming quality") }
                frames(900)
                shot("settings-chips-$mode", this)
            }
        }
    }

    private companion object {
        const val W = 1280
        const val H = 820
        const val TALL = 1640
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
    }
}
