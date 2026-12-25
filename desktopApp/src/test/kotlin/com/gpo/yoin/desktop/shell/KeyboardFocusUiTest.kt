package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryCache
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.SearchPage
import com.gpo.yoin.desktop.pages.SignInPage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Space, the arrows and Esc after a text field: they are the player's and the page's again once the field's page or
 * sheet is gone, and once a search result is opened or played; Esc in a search field is one step back.
 */
@OptIn(ExperimentalTestApi::class)
class KeyboardFocusUiTest {
    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private object NoLyrics : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?): LyricsResult? = null
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
    }

    private val album = LibraryItem("al-tide", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Tide Tables", "Kiri Ono")
    private val song = TrackItem(DesktopTrack("s-tide", DesktopSource.SUBSONIC, "Tidewater", "Kiri Ono", "Low Water", durationMs = 200_000, streamUrl = "https://example.invalid/s-tide"))
    private val playing = DesktopTrack("s-now", DesktopSource.SUBSONIC, "Night Ferry", "Kiri Ono", "Harbor Lights", durationMs = 240_000, streamUrl = "https://example.invalid/s-now")

    private val library = object : MusicLibrary {
        override val source = DesktopSource.SUBSONIC
        override val label = "Demo"
        override suspend fun recentlyAdded(count: Int) = emptyList<LibraryItem>()
        override suspend fun recentlyPlayed(count: Int) = emptyList<LibraryItem>()
        override suspend fun frequent(count: Int) = emptyList<LibraryItem>()
        override suspend fun albums(offset: Int, count: Int) = if (offset == 0) listOf(album) else emptyList()
        override suspend fun artists() = emptyList<LibraryItem>()
        override suspend fun playlists() = emptyList<LibraryItem>()
        override suspend fun songs(count: Int) = listOf(song)
        override suspend fun favorites() = SearchHits()
        override suspend fun album(id: String) = throw UnsupportedOperationException()
        override suspend fun playlist(id: String) = throw UnsupportedOperationException()
        override suspend fun artist(id: String) = throw UnsupportedOperationException()
        override suspend fun search(query: String) = SearchHits()
        override suspend fun lyrics(track: TrackItem) = null
        override fun coverUrl(coverRef: String?, sizePx: Int): String? = null
        override fun close() = Unit
    }

    private val player = FakeDesktopPlayer()

    private fun app(): YoinApp {
        val cache = LibraryCache(null)
        cache.write(
            "acc-1", DesktopSource.SUBSONIC,
            LibraryContents(emptyList(), listOf(album), emptyList(), emptyList(), listOf(song), SearchHits()),
            persist = false,
        )
        val app = YoinApp(LocalStore(null), InMemorySecretStore(), NoTokens, player, libraryCache = cache, lyricsProviders = NoLyrics)
        app.libraryFeed.attach("acc-1", library)
        player.play(listOf(playing), 0, 30_000)
        return app
    }

    private fun window(app: YoinApp, width: Int = 1280, content: @Composable () -> Unit, block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width, 760) {
            mainClock.autoAdvance = false
            setContent { YoinDesktopTheme(0xFF6750A4.toInt(), ThemeMode.LIGHT) { content() } }
            frames()
            block()
        }

    /** The top row over the page: Search itself, nothing for the others. */
    @Composable
    private fun TopRowAndSearch(app: YoinApp, width: Int) {
        val m = ShellLayout.compute(width.toFloat(), false, false)
        Column(Modifier.fillMaxSize()) {
            TitleRow(app, m)
            if (app.nav.current is Route.Search) SearchPage(app, m)
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 500) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(16)
            t += 16
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        waitUntil(conditionDescription = what, timeoutMillis = 10_000) {
            mainClock.advanceTimeByFrame()
            ok()
        }
        frames()
    }

    /** A key as the window's dispatcher hands it over. */
    private fun DesktopComposeUiTest.key(app: YoinApp, code: Int, char: Char = KeyEvent.CHAR_UNDEFINED): Boolean {
        var taken = false
        runOnUiThread { taken = handleShortcut(app, KeyEvent(java.awt.Canvas(), KeyEvent.KEY_PRESSED, 0L, 0, code, char)) }
        return taken
    }

    private fun DesktopComposeUiTest.spaceAndArrowsAreThePlayers(app: YoinApp) {
        assertTrue(player.state.value.isPlaying, "a song plays")
        assertTrue(key(app, KeyEvent.VK_SPACE, ' '), "Space is taken")
        assertFalse(player.state.value.isPlaying, "Space pauses")
        assertTrue(key(app, KeyEvent.VK_RIGHT), "→ is taken")
        assertTrue(key(app, KeyEvent.VK_LEFT), "← is taken")
    }

    private fun DesktopComposeUiTest.searchFor(app: YoinApp, query: String) {
        onNode(hasSetTextAction()).performTextInput(query)
        frames()
        assertTrue(app.typing, "typing in the field")
        assertTrue(app.nav.current is Route.Search)
    }

    private fun DesktopComposeUiTest.clickText(text: String) {
        onAllNodesWithText(text, useUnmergedTree = true).onFirst().performMouseInput { click() }
        frames()
    }

    // ------------------------------------------------------------------------------------- sign-in

    @Test
    fun afterSigningIn_spaceAndArrowsControlPlayback() = FakeSubsonicServer().use { server ->
        val app = app()
        app.nav.go(Route.SignIn)
        window(app, content = { if (app.nav.current == Route.SignIn) SignInPage(app) }) {
            val fields = onAllNodes(hasSetTextAction())
            fields[0].performTextInput(server.url)
            fields[1].performTextInput("demo")
            fields[2].performTextInput("secret")
            frames()
            assertTrue(app.typing, "typing in the form")
            assertFalse(key(app, KeyEvent.VK_SPACE, ' '), "Space types while a field has focus")
            fields[2].performImeAction()
            until("signed in") { app.nav.current == Route.Home }
            spaceAndArrowsAreThePlayers(app)
        }
    }

    @Test
    fun afterTheSpotifySheet_spaceAndArrowsControlPlayback() {
        val app = app()
        app.overlay = Overlay.AddSpotify()
        window(app, content = { if (app.overlay != null) AddSpotifySheet(app) }) {
            onNodeWithTag(SpotifyTags.CLIENT_ID).performTextInput("client-123")
            frames()
            assertTrue(app.typing, "typing in the field")
            runOnUiThread { app.overlay = null }
            frames()
            spaceAndArrowsAreThePlayers(app)
        }
    }

    // ------------------------------------------------------------------------------------- search

    @Test
    fun openingASearchResult_letsGoOfTheTopRowsField() {
        val app = app()
        window(app, content = { TopRowAndSearch(app, 1280) }) {
            searchFor(app, "tide")
            clickText("Tide Tables")
            assertEquals(Route.Album("al-tide", DesktopSource.SUBSONIC), app.nav.current)
            spaceAndArrowsAreThePlayers(app)
            assertEquals(Route.Album("al-tide", DesktopSource.SUBSONIC), app.nav.current, "still on the album")
        }
    }

    @Test
    fun playingASearchResult_letsGoOfTheTopRowsField() {
        val app = app()
        window(app, content = { TopRowAndSearch(app, 1280) }) {
            searchFor(app, "tide")
            clickText("Tidewater")
            assertEquals("s-tide", player.state.value.current?.id)
            spaceAndArrowsAreThePlayers(app)
        }
    }

    @Test
    fun playingASearchResult_letsGoOfTheNarrowWindowsField() {
        val app = app()
        app.nav.go(Route.Search())
        window(app, width = 960, content = { TopRowAndSearch(app, 960) }) {
            searchFor(app, "tide")
            clickText("Tidewater")
            assertEquals("s-tide", player.state.value.current?.id)
            spaceAndArrowsAreThePlayers(app)
            // ⌘F takes it up again.
            runOnUiThread { app.startSearch() }
            frames()
            assertTrue(app.typing, "typing in the field again")
        }
    }

    @Test
    fun backToSearchInANarrowWindow_leavesTheKeysToThePlayer() {
        val app = app()
        app.store.settings { it.copy(albumTipShown = true, libraryTipShown = true) }
        app.nav.go(Route.Search())
        window(app, width = 960, content = { YoinShell(app) }) {
            searchFor(app, "tide")
            clickText("Tide Tables")
            assertEquals(Route.Album("al-tide", DesktopSource.SUBSONIC), app.nav.current)
            runOnUiThread { app.nav.back() }
            until("Search again") { app.nav.current is Route.Search && onAllNodesWithText("Tide Tables", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            assertFalse(app.typing, "nobody asked to type")
            spaceAndArrowsAreThePlayers(app)
            assertEquals("tide", app.searchQuery)
        }
    }

    @Test
    fun findOverTheFullScreenLibrary_isReadyToTypeInANarrowWindow() {
        val app = app()
        app.store.settings { it.copy(albumTipShown = true, libraryTipShown = true) }
        app.nav.go(Route.Search())
        window(app, width = 960, content = { YoinShell(app) }) {
            until("typing") { app.typing }
            runOnUiThread { app.showLibrary() }
            frames(1_500)
            assertFalse(app.typing)
            runOnUiThread { app.startSearch() }
            until("typing again") { app.typing }
        }
    }

    @Test
    fun escInTheTopRowsField_goesBackOnePage() {
        val app = app()
        app.nav.go(Route.Album("al-tide", DesktopSource.SUBSONIC))
        window(app, content = { TopRowAndSearch(app, 1280) }) {
            searchFor(app, "tide")
            onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Escape) }
            frames()
            assertEquals(Route.Album("al-tide", DesktopSource.SUBSONIC), app.nav.current, "the page before the search")
            assertEquals("", app.searchQuery)
        }
    }

    @Test
    fun escInTheNarrowWindowsField_emptiesItAndGoesBackOnePage() {
        val app = app()
        app.nav.go(Route.Album("al-tide", DesktopSource.SUBSONIC))
        app.nav.go(Route.Search())
        window(app, width = 960, content = { TopRowAndSearch(app, 960) }) {
            searchFor(app, "tide")
            onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Escape) }
            frames()
            assertEquals(Route.Album("al-tide", DesktopSource.SUBSONIC), app.nav.current, "the page before the search")
            assertEquals("", app.searchQuery)
        }
    }

    @Test
    fun aPlayThatStartsLateLeavesTheFieldBeingTypedIn() {
        val app = app()
        window(app, content = { TopRowAndSearch(app, 1280) }) {
            searchFor(app, "tide")
            runOnUiThread { app.play(listOf(song)) }
            frames()
            assertTrue(app.typing, "still typing in the field")
        }
    }
}
