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
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.PanelTab
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.AlbumTitleRecord
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryCache
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.SearchPage
import com.gpo.yoin.desktop.pages.SearchTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.search.SearchFilter
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * YOI-81: Search's notes and memories on the Mac — :shared's search over every account's ledger (a review, an album
 * note in another account, a song note), Android's type chips, and every hit opening where it was written: a note on a
 * returned song plays it from the note's second with the Note panel open; a memory opens its album's scrapbook; another
 * account's asks to switch first. PNGs into -Dyoin.shots (build/ui-shots).
 */
@OptIn(ExperimentalTestApi::class)
class SearchMemoriesUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private val now = System.currentTimeMillis()
    private val day = 86_400_000L
    private val lanterns = TrackItem(DesktopTrack("h-t2", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", durationMs = 200_000), albumId = "h")
    private val walk = TrackItem(DesktopTrack("h-t3", DesktopSource.SUBSONIC, "Harbor Walk", "Kiri Ono", "Harbor Lights", durationMs = 180_000), albumId = "h")
    private val fog = TrackItem(DesktopTrack("h-t5", DesktopSource.SUBSONIC, "Harbour Fog", "Kiri Ono", "Harbor Lights", durationMs = 210_000), albumId = "h")
    private val harbor = LibraryItem("h", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono")

    private val store = LocalStore(null).also { s ->
        s.update {
            it.copy(
                accounts = listOf(
                    Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://127.0.0.1:9", "demo", createdAt = 1L),
                    Account("nav2", AccountKind.SUBSONIC, "Navidrome · Mika", "http://127.0.0.1:9", "mika", createdAt = 2L),
                ),
                activeAccountId = "nav",
                notes = mapOf("subsonic:h-t2" to listOf(Note(id = "sn", atMs = 74_000, text = "The kick finally lands at the bridge, paper lanterns over the harbour", accountId = "nav", createdAt = now - day, title = "Paper Lanterns"))),
                albumNotes = mapOf("subsonic:album:lt" to listOf(Note(id = "an", text = "Tidepools and harbour fog in Björk's light", accountId = "nav2", createdAt = now - 4 * day, title = "Low Tide", artist = "Mika"))),
                albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "h", 8.7f, "Walk home along the harbour, the long way", now - 3 * day, now - 3 * day)),
                albumMemoryTitles = listOf(AlbumTitleRecord("nav", "subsonic", "h", "Harbor at dusk", now - 2 * day)),
                plays = listOf(PlayRecord(TrackSnapshot("h-t2", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", "h", null, null), "nav", now - day)),
            )
        }
    }
    private val player = FakeDesktopPlayer()
    private val cache = LibraryCache(null).also {
        it.write("nav", DesktopSource.SUBSONIC, LibraryContents(emptyList(), listOf(harbor), emptyList(), emptyList(), listOf(lanterns, walk, fog), SearchHits()), persist = false)
    }
    private val app = YoinApp(store, InMemorySecretStore(), NoTokens, player, libraryCache = cache).also { a ->
        a.libraryFeed.attach("nav", Library())
    }

    private inner class Library : MusicLibrary {
        override val source = DesktopSource.SUBSONIC
        override val label = "Demo"
        override suspend fun recentlyAdded(count: Int) = emptyList<LibraryItem>()
        override suspend fun recentlyPlayed(count: Int) = emptyList<LibraryItem>()
        override suspend fun frequent(count: Int) = emptyList<LibraryItem>()
        override suspend fun albums(offset: Int, count: Int) = listOf(harbor)
        override suspend fun artists() = emptyList<LibraryItem>()
        override suspend fun playlists() = emptyList<LibraryItem>()
        override suspend fun songs(count: Int) = listOf(lanterns, walk, fog)
        override suspend fun favorites() = SearchHits()
        override suspend fun album(id: String) = throw UnsupportedOperationException()
        override suspend fun playlist(id: String) = throw UnsupportedOperationException()
        override suspend fun artist(id: String) = throw UnsupportedOperationException()
        override suspend fun search(query: String) = SearchHits()
        override suspend fun lyrics(track: TrackItem) = null
        override fun coverUrl(coverRef: String?, sizePx: Int): String? = null
    }

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
    }

    @Composable
    private fun Harness(dark: Boolean = false) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    SearchPage(app, ShellLayout.compute(W, false, false))
                }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 400) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(5)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, timeoutMs: Long = 8_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for $what")
            frames(100)
        }
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.hit(tag: String): SemanticsNodeInteraction {
        until(tag) { exists(tag) }
        return onNodeWithTag(tag)
    }

    /** A chip's own node (the one that says whether it is selected), inside its tagged box. */
    private fun DesktopComposeUiTest.chip(f: SearchFilter) =
        onNode(hasAnyAncestor(hasTestTag(SearchTags.filter(f))) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    private fun DesktopComposeUiTest.type(q: String) {
        app.search(q)
        frames(300)
    }

    /** A song you wrote a note on wears the note mark in the results (Android `hasNote`); the dark page's shot. */
    @Test
    fun aNotedSongWearsTheNoteMark() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        mainClock.autoAdvance = false
        app.searchQuery = "harbo"
        setContent { Harness(dark = true) }
        until("the noted song") { onAllNodes(hasTestTag(SearchTags.noted("subsonic:h-t2")), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        until("your notes and memories") { onAllNodes(hasText("Your notes and memories")).fetchSemanticsNodes().isNotEmpty() }
        frames(300)
        assertTrue(onAllNodes(hasTestTag(SearchTags.noted("subsonic:h-t5")), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no note, no mark")
        shoot("search-memories-all-dark")
    }

    @Test
    fun searchHits_openWhereTheyWereWritten_andTheChipsFilterThem() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        mainClock.autoAdvance = false
        app.searchQuery = "harbour"
        setContent { Harness() }
        // All: the library's song, then your notes and memories — the review on Harbor Lights, the song note, another
        // account's album note ("harbour" isn't in any of their names: the old search read song notes only).
        hit(SearchTags.hit("memory:nav|subsonic|h"))
        hit(SearchTags.hit("note:song-note:sn"))
        hit(SearchTags.hit("memory:nav2|subsonic|lt"))
        onNodeWithText("Harbour Fog").assertExists()
        onNodeWithText("Your notes and memories").assertExists()
        onNodeWithText("From Navidrome · Mika").assertExists()
        chip(SearchFilter.All).assertIsSelected()
        chip(SearchFilter.Memories).assertIsNotSelected()
        listOf(SearchFilter.Songs, SearchFilter.Albums, SearchFilter.Memories, SearchFilter.Artists, SearchFilter.Playlists).forEach {
            onNodeWithTag(SearchTags.filter(it)).assertExists()
        }
        shoot("search-memories-all-light")

        // A memory opens its album's page with the scrapbook.
        onNodeWithTag(SearchTags.hit("memory:nav|subsonic|h")).performClick()
        frames()
        assertEquals(Route.Album("h", DesktopSource.SUBSONIC, focusTrackId = null, scrapbook = true), app.nav.current)
        app.search("harbour")
        frames()

        // Memories: only what you wrote; the library's rows leave.
        onNodeWithTag(SearchTags.filter(SearchFilter.Memories)).performClick()
        frames()
        chip(SearchFilter.Memories).assertIsSelected()
        chip(SearchFilter.All).assertIsNotSelected()
        hit(SearchTags.hit("memory:nav2|subsonic|lt"))
        assertTrue(onAllNodes(hasText("Harbour Fog")).fetchSemanticsNodes().isEmpty(), "no library rows under Memories")
        shoot("search-memories-chip-light")

        // Another account's memory asks to switch first.
        onNodeWithTag(SearchTags.hit("memory:nav2|subsonic|lt")).performClick()
        until("the switch notice") { app.dialog != null }
        val dialog = assertNotNull(app.dialog)
        assertEquals("Switch to Navidrome · Mika?", dialog.title)
        app.dialog = null

        // A note on a song the library returned plays it from the note's second, with the Note panel open.
        type("lanterns")
        hit(SearchTags.hit("song:subsonic:h-t2")).performClick()
        until("the seek") { "seekTo(74000)" in player.calls }
        assertEquals("h-t2", player.state.value.current?.id)
        assertTrue(app.panelOpen)
        assertEquals(PanelTab.NOTE, app.panelTab)

        // Songs: the library's songs only; Memories with nothing written that matches says so.
        type("harbor walk")
        onNodeWithTag(SearchTags.filter(SearchFilter.Songs)).performClick()
        frames()
        onNodeWithText("Harbor Walk").assertExists()
        assertTrue(!exists(SearchTags.MEMORIES))
        onNodeWithTag(SearchTags.filter(SearchFilter.Memories)).performClick()
        frames()
        onNodeWithText("Nothing you've written matches.").assertExists()
        shoot("search-memories-none-light")
    }

    companion object {
        const val SEED = 0xFF6750A4.toInt()
        const val W = 1100f
        const val H = 760f
        const val SCALE = 2f
    }
}
