package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.SearchPage
import com.gpo.yoin.desktop.pages.SearchTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.spotify.SpotifyHttp
import com.gpo.yoin.desktop.spotify.SpotifyReply
import com.gpo.yoin.desktop.spotify.SpotifyRequest
import com.gpo.yoin.desktop.spotify.SpotifyTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.search.SearchFilter
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * What the Search page lists while the service answers, fails, or has more than one page, and the chip it comes back to.
 * A Spotify account whose Web API is [FakeSearchHttp] (no socket); its one liked song, "Night Ferry", is the local hit.
 */
@OptIn(ExperimentalTestApi::class)
class SearchResultsUiTest {
    private val http = FakeSearchHttp()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var savedLocale: Locale = Locale.getDefault()

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private data class Search(val query: String, val type: String, val limit: String?, val offset: Int, val token: String)

    private class FakeSearchHttp : SpotifyHttp {
        val searches = CopyOnWriteArrayList<Search>()

        /** The body of a search's answer; it may wait, or throw as a cut connection does. */
        @Volatile var answer: suspend (Search) -> String = { "{}" }

        override suspend fun send(request: SpotifyRequest): SpotifyReply {
            val uri = URI(request.url)
            val q = uri.rawQuery.orEmpty().split('&').filter { '=' in it }.associate {
                val (k, v) = it.split('=', limit = 2)
                k to URLDecoder.decode(v, Charsets.UTF_8)
            }
            val path = uri.path.substringAfter("/v1/")
            return when {
                path == "search" -> {
                    val s = Search(
                        q.getValue("q"), q["type"].orEmpty(), q["limit"], q["offset"]?.toInt() ?: 0,
                        request.headers["Authorization"].orEmpty().substringAfterLast(' '),
                    )
                    searches += s
                    SpotifyReply(200, answer(s))
                }
                path == "me/tracks" -> SpotifyReply(200, """{"items":[{"added_at":"2026-12-01T10:00:00Z","track":${track("ferry", "Night Ferry")}}],"total":1}""")
                path == "me/following" -> SpotifyReply(200, """{"artists":{"items":[]}}""")
                path == "me/player" -> SpotifyReply(204, "")
                path == "me/library/contains" -> SpotifyReply(200, q["uris"].orEmpty().split(',').map { false }.toString())
                path.startsWith("albums/") -> SpotifyReply(404, """{"error":{"status":404,"message":"Not found"}}""")
                else -> SpotifyReply(200, """{"id":"user1","items":[]}""")
            }
        }
    }

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        scope.cancel()
    }

    private fun app(): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore()
        listOf("sp1" to "at-1", "sp2" to "at-2").forEach { (id, token) ->
            secrets.put(id, SpotifyTokens(token, "rt", Long.MAX_VALUE, emptyList(), "c").encode())
        }
        store.update { d ->
            d.copy(
                accounts = listOf(Account("sp1", AccountKind.SPOTIFY, "Spotify · One"), Account("sp2", AccountKind.SPOTIFY, "Spotify · Two")),
                activeAccountId = "sp1",
            )
        }
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true) }
        return YoinApp(store, secrets, NoTokens, FakeDesktopPlayer(), scope, spotifyHttp = http, spotifyAuthBase = NOWHERE, spotifyApiBase = NOWHERE)
    }

    @Composable
    private fun Page(app: YoinApp) {
        YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                SearchPage(app, ShellLayout.compute(W.toFloat(), false, false))
            }
        }
    }

    private fun DesktopComposeUiTest.until(ok: () -> Boolean) = waitUntil(timeoutMillis = 10_000) {
        mainClock.advanceTimeBy(50)
        ok()
    }

    private fun DesktopComposeUiTest.count(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun DesktopComposeUiTest.shows(text: String) = count(text) > 0

    private fun DesktopComposeUiTest.scrolled(): Float =
        onNode(hasScrollAction()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun DesktopComposeUiTest.choose(f: SearchFilter) {
        until { onAllNodes(hasTestTag(SearchTags.filter(f))).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(SearchTags.filter(f)).performClick()
        mainClock.advanceTimeBy(100)
    }

    @Test
    fun theServicesRowsStayUntilTheNextAnswer() = runDesktopComposeUiTest(W, H) {
        mainClock.autoAdvance = false
        val next = CompletableDeferred<String>()
        http.answer = { s ->
            when (s.query) {
                "night" -> found(songs = listOf(track("shore", "Night Shore")), albums = listOf(album("tide", "Low Tide")))
                "night f" -> next.await()
                else -> found()
            }
        }
        val app = app()
        app.searchQuery = "night"
        setContent { Page(app) }
        until { shows("Night Shore") && shows("Night Ferry") }

        // One more letter: the liked song still matches, the service hasn't answered.
        app.searchQuery = "night f"
        until { http.searches.any { it.query == "night f" } }
        mainClock.advanceTimeBy(500)
        assertTrue(shows("Night Shore"), "the service's song stays while it answers")
        assertTrue(shows("Night Ferry"))
        // A chip nothing local answers isn't a blank page meanwhile.
        choose(SearchFilter.Albums)
        mainClock.advanceTimeBy(500)
        assertTrue(shows("Low Tide"), "the service's album stays while it answers")
        choose(SearchFilter.All)

        next.complete(found(songs = listOf(track("fog", "Night Fog"))))
        until { shows("Night Fog") }
        assertTrue(!shows("Night Shore") && !shows("Low Tide"), "the new answer takes the old one's place")

        // An answer with nothing in it leaves nothing of the last one.
        app.searchQuery = "night fz"
        until { shows("No results for “night fz”") }
        assertTrue(!shows("Night Fog") && !shows("Night Ferry"))
    }

    @Test
    fun anotherAccountNeverShowsTheLastOnesRows() = runDesktopComposeUiTest(W, H) {
        mainClock.autoAdvance = false
        val never = CompletableDeferred<String>()
        http.answer = { s -> if (s.token == "at-1") found(songs = listOf(track("shore", "Night Shore"))) else never.await() }
        val app = app()
        app.searchQuery = "night"
        setContent { Page(app) }
        until { shows("Night Shore") }
        app.switchAccount("sp2")
        until { http.searches.any { it.token == "at-2" } && shows("Night Ferry") }
        mainClock.advanceTimeBy(500)
        assertTrue(!shows("Night Shore"), "the first account's answer is gone")
    }

    @Test
    fun aFailedSearchSaysSoOverTheLocalRows_andTryAgainReadsIt() = runDesktopComposeUiTest(W, H) {
        mainClock.autoAdvance = false
        http.answer = { throw IOException("offline") }
        val app = app()
        app.searchQuery = "night"
        setContent { Page(app) }
        until { shows("Night Ferry") }
        until { shows("Try again") }
        assertTrue(shows("Couldn't reach the server"))
        assertTrue(shows("Night Ferry"), "what is kept here is still listed")

        http.answer = { found(songs = listOf(track("shore", "Night Shore"))) }
        onNodeWithText("Try again", useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
        until { shows("Night Shore") }
        assertTrue(!shows("Try again") && shows("Night Ferry"))
    }

    @Test
    fun aTypesChipReadsOnAsItScrolls_toTheEnd() = runDesktopComposeUiTest(W, H) {
        mainClock.autoAdvance = false
        http.answer = { songPage(it) }
        val app = app()
        app.searchQuery = "night"
        setContent { Page(app) }
        choose(SearchFilter.Songs)
        until { shows("Night 10") }
        // The first ten fill no window, so the second page comes by itself; the third waits for the scroll.
        until { shows("Night 19") }
        mainClock.advanceTimeBy(1_000)
        assertEquals(listOf(10), http.searches.map { it.offset }.filter { it > 0 })

        onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 5_000f) }
        until { shows("Night 23") }
        onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 5_000f) }
        mainClock.advanceTimeBy(1_000)
        val pages = http.searches.filter { it.offset > 0 }
        assertEquals(listOf(10, 20), pages.map { it.offset }, "each page once, and none after the last")
        assertTrue(pages.all { it.type == "track" && it.limit == "10" })
        assertEquals(1, count("Night 10"), "a song two pages list shows once")
        assertEquals(1, count("Night Ferry"))
    }

    @Test
    fun otherWordsStartAtTheTop() = runDesktopComposeUiTest(W, H) {
        mainClock.autoAdvance = false
        http.answer = { songPage(it) }
        val app = app()
        app.searchQuery = "night"
        setContent { Page(app) }
        choose(SearchFilter.Songs)
        until { shows("Night 19") }
        onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 400f) }
        mainClock.advanceTimeBy(200)
        assertTrue(scrolled() > 0f)
        app.searchQuery = "nights"
        until { http.searches.any { it.query == "nights" } }
        mainClock.advanceTimeBy(500)
        assertEquals(0f, scrolled())
    }

    @Test
    fun aLetterTypedAndTakenBackKeepsThePagesRead() = runDesktopComposeUiTest(W, H) {
        mainClock.autoAdvance = false
        val never = CompletableDeferred<String>()
        http.answer = { s -> if (s.query == "night") songPage(s) else never.await() }
        val app = app()
        app.searchQuery = "night"
        setContent { Page(app) }
        choose(SearchFilter.Songs)
        until { shows("Night 19") }
        val asked = http.searches.count { it.query == "night" }
        app.searchQuery = "nightx"
        until { http.searches.any { it.query == "nightx" } }
        app.searchQuery = "night"
        mainClock.advanceTimeBy(1_000)
        assertTrue(shows("Night 19"), "the second page is still listed")
        assertEquals(asked, http.searches.count { it.query == "night" }, "and nothing was read again")
    }

    @Test
    fun aPageStillOnItsWayNeverJoinsTheNextQuery() = runDesktopComposeUiTest(W, H) {
        mainClock.autoAdvance = false
        val late = CompletableDeferred<Unit>()
        http.answer = { s ->
            if (s.query == "day") {
                found(songs = listOf(track("day", "Day Break")))
            } else {
                if (s.offset > 0) late.await()
                songPage(s)
            }
        }
        val app = app()
        app.searchQuery = "night"
        setContent { Page(app) }
        choose(SearchFilter.Songs)
        until { http.searches.any { it.offset == 10 } }
        app.searchQuery = "day"
        until { shows("Day Break") }
        late.complete(Unit)
        mainClock.advanceTimeBy(1_000)
        assertTrue(!shows("Night 11") && !shows("Night 01"))
        assertEquals(1, count("Day Break"))
    }

    @Test
    fun backFromAResultKeepsTheChip() = runDesktopComposeUiTest(1280, 860) {
        mainClock.autoAdvance = false
        http.answer = { found(albums = listOf(album("na", "Night Album"))) }
        val app = app()
        app.search("night")
        setContent { YoinDesktopTheme(SEED, ThemeMode.LIGHT) { YoinShell(app) } }
        choose(SearchFilter.Albums)
        until { count("Night Album") == 1 }
        onNodeWithText("Night Album", useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
        until { app.nav.current is Route.Album }
        until { onAllNodes(hasTestTag(SearchTags.CHIPS)).fetchSemanticsNodes().isEmpty() }
        app.nav.back()
        until { onAllNodes(hasTestTag(SearchTags.CHIPS)).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasAnyAncestor(hasTestTag(SearchTags.filter(SearchFilter.Albums))) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
            .assertIsSelected()
    }

    @Test
    fun backFromAResultFindsEveryPageRead_whereTheListWas() = runDesktopComposeUiTest(1280, 760) {
        mainClock.autoAdvance = false
        http.answer = { songPage(it) }
        val app = app()
        app.search("night")
        setContent { YoinDesktopTheme(SEED, ThemeMode.LIGHT) { YoinShell(app) } }
        choose(SearchFilter.Songs)
        until { shows("Night 19") }
        fun list() = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText("Night 10")), useUnmergedTree = true).onFirst()
        fun at() = list().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        list().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 5_000f) }
        until { shows("Night 23") }
        list().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 5_000f) }
        mainClock.advanceTimeBy(1_000)
        val left = at()
        assertTrue(left > 0f)
        val asked = http.searches.size
        app.nav.go(Route.Album("na", DesktopSource.SPOTIFY_CONNECT))
        until { onAllNodes(hasTestTag(SearchTags.CHIPS)).fetchSemanticsNodes().isEmpty() }
        app.nav.back()
        until { shows("Night 10") }
        mainClock.advanceTimeBy(1_000)
        assertTrue(shows("Night 23"), "the last page read is still listed")
        assertEquals(left, at(), "where it was")
        assertEquals(asked, http.searches.size, "and nothing was read again")
    }

    private companion object {
        const val W = 1100
        const val H = 760
        const val SEED = 0xFF6750A4.toInt()
        const val NOWHERE = "http://127.0.0.1:9"

        fun track(id: String, name: String) =
            """{"id":"$id","name":"$name","uri":"spotify:track:$id","duration_ms":200000,"type":"track","artists":[{"id":"ar1","name":"Artist One"}]}"""

        fun album(id: String, name: String) =
            """{"id":"$id","name":"$name","uri":"spotify:album:$id","images":[],"artists":[{"id":"ar1","name":"Artist One"}],"release_date":"2024-01-01"}"""

        fun found(songs: List<String> = emptyList(), albums: List<String> = emptyList(), next: Boolean = false) =
            """{"tracks":{"items":[${songs.joinToString(",")}],"next":${if (next) "\"$NOWHERE/next\"" else "null"}},"albums":{"items":[${albums.joinToString(",")}],"next":null}}"""

        /** "Night 01" to "Night 23", ten a page; the second page lists the first one's last song again. */
        suspend fun songPage(s: Search): String {
            val ids = when (s.offset) {
                0 -> 1..10
                10 -> 10..19
                else -> 20..23
            }
            return found(songs = ids.map { track("n$it", "Night %02d".format(it)) }, next = s.offset < 20)
        }
    }
}
