package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AppleMusicLibrary
import com.gpo.yoin.desktop.data.AppleMusicReply
import com.gpo.yoin.desktop.data.AppleMusicTransport
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.LibraryFilter
import com.gpo.yoin.desktop.pages.LibraryPage
import com.gpo.yoin.desktop.pages.LibraryTags
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ReduceMotion
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * The filter fields of the full-screen Library and the Library panel: songs further back than the rows read so far are
 * found (and "empty" is only said once the whole list was looked at), names match as in Search, and the words stay
 * while an album opened from the list is up, for their own account only.
 */
@OptIn(ExperimentalTestApi::class)
class LibraryFilterUiTest {
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        ReduceMotion.setForTest(true)
        subsonic = FakeSubsonicServer()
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

    private object Tokens : AppleMusicTokenSource {
        override suspend fun developerToken() = "dev"
        override suspend fun userToken() = "user"
    }

    /** An Apple Music library of [total] songs ("Song 0"…), 100 a page; [offsets] are the song pages asked for. */
    private class AppleSongs(private val total: Int) : AppleMusicTransport {
        val offsets = CopyOnWriteArrayList<Int>()

        override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply {
            val base = path.substringBefore('?')
            if (base != "/v1/me/library/songs") return if (base.startsWith("/v1/me/library/")) AppleMusicReply(200, """{"data":[]}""") else AppleMusicReply(404, "")
            val q = path.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
            val offset = q["offset"]?.toInt() ?: 0
            val end = minOf(total, offset + 100)
            offsets += offset
            val rows = (offset until end).joinToString(",") { """{"id":"i.$it","type":"library-songs","attributes":{"name":"Song $it","artistName":"X","durationInMillis":1000}}""" }
            return AppleMusicReply(200, """{"data":[$rows]${if (end < total) ""","next":"$base?offset=$end"""" else ""}}""")
        }
    }

    private fun navidrome(filter: LibraryFilter, open: Boolean = false): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore()
        val accounts = listOf("nav", "nav2").map { id ->
            secrets.put(id, SubsonicSecret("token", "salt").encode())
            Account(id, AccountKind.SUBSONIC, "Navidrome · $id", subsonic.url, id)
        }
        store.update { it.copy(accounts = accounts, activeAccountId = "nav") }
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true, libraryFilter = filter.name, railExpanded = open, libraryWidth = 320f) }
        return YoinApp(store, secrets, NoTokens, FakeDesktopPlayer())
    }

    private fun appleMusic(songs: AppleSongs): YoinApp {
        val store = LocalStore(null)
        store.settings { it.copy(volume = 0f, libraryTipShown = true, libraryFilter = LibraryFilter.SONGS.name) }
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, FakeDesktopPlayer())
        app.libraryFeed.attach("am", AppleMusicLibrary(Tokens, transport = songs, retryDelaysMs = listOf(0L)))
        return app
    }

    @Composable
    private fun Harness(content: @Composable () -> Unit) {
        YoinDesktopTheme(0xFF6750A4.toInt(), ThemeMode.LIGHT) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content() }
        }
    }

    /** One step of the test's clock, with a moment for the reads on other threads. */
    private fun DesktopComposeUiTest.step() {
        mainClock.advanceTimeBy(48)
        runBlocking { delay(10) }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(400) {
            if (ok()) return
            step()
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.says(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.click(tag: String) =
        onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performMouseInput { moveTo(center); press(); release() }

    /** The full-screen Library's field in the shell. */
    private fun DesktopComposeUiTest.libraryField() = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(ShellTags.LIBRARY)), useUnmergedTree = true)

    private fun SemanticsNodeInteraction.typed(): String = fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun cell(id: String) = LibraryTags.cell("subsonic:album:$id")

    private fun row(id: String) = LibraryPanelTags.row("subsonic:album:$id")

    private fun fourAlbums() {
        subsonic.albumCount = 4
        listOf("Harbor Lights", "Low Tide", "Night Market", "Harbor Walk").forEachIndexed { i, name ->
            subsonic.looks["al-%04d".format(i)] = FakeSubsonicServer.AlbumLook(name, "Kiri Ono")
        }
    }

    @Test
    fun aSongFurtherBackOnNavidromeIsFound_withoutOpeningEveryAlbum() {
        subsonic.albumCount = 80
        subsonic.looks["al-0075"] = FakeSubsonicServer.AlbumLook("Far Out", "Kiri Ono", listOf("Distant Shore", "Second", "Third"))
        val app = navidrome(LibraryFilter.SONGS)
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            setContent { Harness { LibraryPage(app) } }
            until("the first songs") { says("Song 1") }
            assertFalse(app.libraryFeed.state.value.contents!!.songs.any { it.track.title == "Distant Shore" }, "it isn't among the rows read so far")
            onNode(hasSetTextAction()).performTextInput("distant shore")
            var saidEmpty = false
            until("the song from the 76th album") {
                saidEmpty = saidEmpty || says(EMPTY)
                says("Distant Shore")
            }
            assertFalse(saidEmpty, "never called empty while it was looked for")
            assertTrue("al-0075" !in subsonic.albumCalls, "the server searched; the albums weren't opened one by one")
        }
    }

    @Test
    fun aSongFurtherBackOnAppleMusicIsFound() {
        val songs = AppleSongs(900)
        val app = appleMusic(songs)
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            setContent { Harness { LibraryPage(app) } }
            until("the first songs") { says("Song 1") }
            onNode(hasSetTextAction()).performTextInput("song 870")
            var saidEmpty = false
            until("song 870") {
                saidEmpty = saidEmpty || says(EMPTY)
                says("Song 870")
            }
            assertFalse(saidEmpty, "never called empty while it was looked for")
            assertEquals(songs.offsets.size, songs.offsets.toSet().size, "each page is read once: ${songs.offsets}")
        }
    }

    @Test
    fun appleMusicSongsAreCalledEmptyOnlyAfterTheLastPage() {
        val songs = AppleSongs(900)
        val app = appleMusic(songs)
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            setContent { Harness { LibraryPage(app) } }
            until("the first songs") { says("Song 1") }
            onNode(hasSetTextAction()).performTextInput("nowhere")
            until("nothing found") { says(EMPTY) }
            assertTrue(800 in songs.offsets, "the last page was looked at: ${songs.offsets}")
        }
    }

    @Test
    fun songsMatchInAnyWordOrderAndWithoutAccents() {
        subsonic.albumCount = 1
        subsonic.looks["al-0000"] = FakeSubsonicServer.AlbumLook("Demos", "Beyoncé", listOf("Déjà Vu", "Halo", "Listen"))
        val app = navidrome(LibraryFilter.SONGS)
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            setContent { Harness { LibraryPage(app) } }
            until("the songs") { says("Déjà Vu") && says("Halo") }
            onNode(hasSetTextAction()).performTextInput("vu beyonce")
            until("only the one song") { !says("Halo") }
            assertTrue(says("Déjà Vu"))
        }
    }

    @Test
    fun theFilterStaysWhileAnAlbumOpenedFromItIsUp() {
        fourAlbums()
        val app = navidrome(LibraryFilter.ALBUMS)
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            app.toggleLibraryFullScreen()
            setContent { Harness { YoinShell(app) } }
            until("the albums") { exists(cell("al-0001")) }
            libraryField().performTextInput("harbor")
            until("filtered") { !exists(cell("al-0001")) }

            click(cell("al-0000"))
            until("the album page") { app.nav.current is Route.Album && !app.libraryFullScreen && !exists(LibraryTags.EXIT_FULL_SCREEN) }
            app.nav.back()
            until("the Library again") { exists(cell("al-0000")) }
            assertEquals("harbor", libraryField().typed())
            assertTrue(exists(cell("al-0003")))
            assertFalse(exists(cell("al-0001")), "still filtered")

            // Left on an album, then another account: its Library isn't filtered by these words.
            click(cell("al-0000"))
            until("the album page again") { app.nav.current is Route.Album && !exists(LibraryTags.EXIT_FULL_SCREEN) }
            app.switchAccount("nav2")
            app.toggleLibraryFullScreen()
            until("every album of the other account") { exists(cell("al-0001")) }
            assertEquals("", libraryField().typed())
        }
    }

    @Test
    fun thePanelsFilterIsNotCarriedToAnotherAccount() {
        fourAlbums()
        val app = navidrome(LibraryFilter.ALBUMS, open = true)
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            setContent { Harness { YoinShell(app) } }
            until("the panel's rows") { exists(row("al-0001")) }
            click(LibraryPanelTags.SEARCH)
            until("the field") { exists(LibraryPanelTags.SEARCH_FIELD) }
            onNodeWithTag(LibraryPanelTags.SEARCH_FIELD, useUnmergedTree = true).performTextInput("harbor")
            until("filtered") { !exists(row("al-0001")) }

            app.switchAccount("nav2")
            until("every album of the other account") { exists(row("al-0001")) }
        }
    }

    @Test
    fun theFieldLetsGoOfTheKeysWhenTheLibraryCloses() {
        fourAlbums()
        val app = navidrome(LibraryFilter.ALBUMS)
        runDesktopComposeUiTest(1280, 800) {
            mainClock.autoAdvance = false
            app.toggleLibraryFullScreen()
            setContent { Harness { YoinShell(app) } }
            until("the albums") { exists(cell("al-0001")) }
            libraryField().performTextInput("harbor")
            until("typing") { app.typing }
            app.toggleLibraryFullScreen()
            until("Home") { !exists(LibraryTags.EXIT_FULL_SCREEN) }
            repeat(4) { step() }
            assertFalse(app.typing, "Space plays again")
        }
    }

    private companion object {
        const val EMPTY = "Nothing here yet"
    }
}
