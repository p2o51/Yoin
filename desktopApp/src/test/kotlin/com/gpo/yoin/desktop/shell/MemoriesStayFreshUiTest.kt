package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.HomeLayoutRecord
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.ArtistPage
import com.gpo.yoin.desktop.pages.ArtistTags
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.pages.EchoesTags
import com.gpo.yoin.desktop.pages.HomeMemoriesTags
import com.gpo.yoin.desktop.pages.HomePage
import com.gpo.yoin.desktop.pages.LedgerTags
import com.gpo.yoin.desktop.pages.MemoriesPage
import com.gpo.yoin.desktop.pages.MemoriesTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.theme.ReduceMotion
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.home.HomeLayout
import com.gpo.yoin.shared.home.HomeLayoutCodec
import com.gpo.yoin.shared.home.HomeSection
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Memories follow what is rated and written while the app runs (Home's card, the Memories page), All Memories comes back
 * as it was left, and what moves on these pages and next to them keeps to the desktop's motion and to Reduce motion.
 */
@OptIn(ExperimentalTestApi::class)
class MemoriesStayFreshUiTest {
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        ReduceMotion.setForTest(false)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 4
            songsPerAlbum = 6
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono")
            looks["al-0001"] = FakeSubsonicServer.AlbumLook("Low Tide", "Kiri Ono")
            looks["al-0002"] = FakeSubsonicServer.AlbumLook("Night Market", "Mira Sato")
            looks["al-0003"] = FakeSubsonicServer.AlbumLook("Paper Boats", "The Pier")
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

    /** [reviewed]: albums with a review, scored 9, 8, 7… and written a day apart, the first the oldest. */
    private fun app(reviewed: List<String> = emptyList(), section: HomeSection = HomeSection.MemoryGrid): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        val only = HomeSection.entries.fold(HomeLayout.Default) { l, s -> l.withEnabled(s, s == section) }
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")),
                activeAccountId = "nav",
                albumRatings = reviewed.mapIndexed { i, album ->
                    val at = NOW - (reviewed.size - i) * DAY
                    AlbumRatingRecord("nav", "subsonic", album, 9f - i, "Words about $album.", at, at)
                },
                homeLayouts = mapOf("nav" to HomeLayoutRecord(HomeLayoutCodec.encode(only.toDocument()), 1_000L)),
            )
        }
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true) }
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
    }

    @Composable
    private fun Page(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    CompositionLocalProvider(LocalMainWidth provides W.toFloat()) { content() }
                }
            }
        }
    }

    private fun page(content: @Composable () -> Unit, test: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Page(content) }
            test()
        }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) =
        waitUntil(what, 15_000) {
            mainClock.advanceTimeBy(48)
            ok()
        }

    private fun DesktopComposeUiTest.nodes(tag: String): List<SemanticsNode> = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    private fun DesktopComposeUiTest.exists(tag: String) = nodes(tag).isNotEmpty()

    private fun DesktopComposeUiTest.hasText(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun textNodes(n: SemanticsNode): List<SemanticsNode> =
        (if (n.config.getOrNull(SemanticsProperties.Text) != null) listOf(n) else emptyList()) + n.children.flatMap(::textNodes)

    private fun DesktopComposeUiTest.texts(tag: String): String =
        nodes(tag).flatMap(::textNodes).joinToString(" | ") { n -> n.config[SemanticsProperties.Text].joinToString { it.text } }

    private fun DesktopComposeUiTest.click(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    private fun review(app: YoinApp, album: String) = app.store.setAlbumReview("nav", "subsonic", album, "Written just now about $album.", now = NOW)

    // ---- new writing joins

    @Test
    fun aReviewWrittenWhileHomeIsOpenBringsItsAlbumToHomesMemories() {
        val app = app()
        page({ HomePage(app) }) {
            until("the empty pool is read, and says so") { app.memories.pool?.isEmpty() == true && hasText("No memories yet") }
            assertFalse(exists(HomeMemoriesTags.DECK))
            review(app, "al-0000")
            until("the album on Home's Memories") { exists(HomeMemoriesTags.DECK) && "Harbor Lights" in texts(HomeMemoriesTags.DECK) }
            assertFalse(hasText("No memories yet"))
        }
    }

    @Test
    fun aReviewWrittenElsewhereEndsTheEmptyMemoriesPage() {
        val app = app()
        page({ MemoriesPage(app, Route.Memories()) }) {
            until("the empty page") { app.memories.pool?.isEmpty() == true && hasText("No memories yet") }
            review(app, "al-0000")
            until("the album's card") { exists(MemoriesTags.TITLE) }
            assertFalse(hasText("No memories yet"))
        }
    }

    @Test
    fun anAlbumJoinsTheDeckWithoutMovingItOrTheTitleBeingEdited() {
        val app = app(listOf("al-0000", "al-0001"))
        page({ MemoriesPage(app, Route.Memories(key("al-0000"))) }) {
            until("the deck, Harbor Lights first") { app.memories.deck.firstOrNull() == key("al-0000") && exists(MemoriesTags.TITLE) }
            click(MemoriesTags.NEXT)
            until("the second card") { app.memories.page == 1 && nodes(MemoriesTags.TITLE).size == 1 }
            mainClock.advanceTimeBy(600)
            click(MemoriesTags.TITLE)
            until("the title's field") { exists(MemoriesTags.TITLE_FIELD) }
            onNodeWithTag(MemoriesTags.TITLE_FIELD, useUnmergedTree = true).performTextInput("Half a title")
            val before = app.memories.deck
            review(app, "al-0002")
            until("Night Market in the deck") { key("al-0002") in app.memories.deck }
            mainClock.advanceTimeBy(600)
            assertEquals(before, app.memories.deck.take(before.size), "the cards dealt keep their places")
            assertEquals(1, app.memories.page, "the card shown stays")
            val field = nodes(MemoriesTags.TITLE_FIELD).single()
            assertTrue("Half a title" in field.config[SemanticsProperties.EditableText].text, "the title being written stays")
        }
    }

    // ---- All Memories comes back as it was left

    private fun ledgerAndBack(app: YoinApp, test: DesktopComposeUiTest.(back: () -> Unit) -> Unit) {
        app.store.settings { it.copy(memoryLedgerView = "List") }
        page({ YoinShell(app) }) {
            app.libraryFeed.open() // the albums' names
            until("the library") { app.libraryFeed.state.value.let { it.contents?.albums?.size == 4 && !it.refreshing } }
            app.nav.go(Route.MemoryLedger)
            until("the list") { exists(LedgerTags.item(ledgerKey("al-0000"))) }
            mainClock.advanceTimeBy(300)
            test {
                app.nav.go(Route.Album("al-0000", DesktopSource.SUBSONIC))
                until("the album") { !exists(LedgerTags.PAGE) }
                app.nav.back()
                until("All Memories again") { exists(LedgerTags.item(ledgerKey("al-0000"))) }
                mainClock.advanceTimeBy(300)
            }
        }
    }

    @Test
    fun allMemoriesKeepsThePickedStretchThroughAnAlbum() {
        ledgerAndBack(app(listOf("al-0000", "al-0001"))) { back ->
            click(LedgerTags.cell((0 until 12).last { exists(LedgerTags.cell(it)) }))
            until("the picked stretch's chip") { exists(LedgerTags.CLEAR) }
            val picked = texts(LedgerTags.CLEAR)
            back()
            assertTrue(exists(LedgerTags.CLEAR), "the stretch is still picked")
            assertEquals(picked, texts(LedgerTags.CLEAR))
        }
    }

    @Test
    fun allMemoriesKeepsItsSortThroughAnAlbum() {
        // Harbor Lights: scored higher, written earlier. Recent puts Low Tide first; Highest score, Harbor Lights.
        ledgerAndBack(app(listOf("al-0000", "al-0001"))) { back ->
            fun top(album: String) = nodes(LedgerTags.item(ledgerKey(album))).single().positionInRoot.y
            assertTrue(top("al-0001") < top("al-0000"), "Recent first")
            onAllNodesWithText("Highest score", useUnmergedTree = true).onFirst().performMouseInput { moveTo(center); press(); release() }
            until("by score") { top("al-0000") < top("al-0001") }
            back()
            assertTrue(top("al-0000") < top("al-0001"), "still by score")
        }
    }

    // ---- motion

    @Test
    fun homesMemoriesHoldStillUnderReduceMotion() {
        ReduceMotion.setForTest(true)
        val app = app(listOf("al-0000", "al-0001", "al-0002"))
        page({ HomePage(app) }) {
            until("three cards") { exists(HomeMemoriesTags.card(2)) }
            val front = texts(HomeMemoriesTags.card(0))
            repeat(6) {
                mainClock.advanceTimeBy(2_000)
                assertEquals(front, texts(HomeMemoriesTags.card(0)), "the front card after ${(it + 1) * 2} s")
            }
            // Turned off while Home is open: the deck moves again.
            ReduceMotion.setForTest(false)
            until("the next card") { texts(HomeMemoriesTags.card(0)) != front }
        }
    }

    /** The largest scale [tag]'s own text is drawn at over the next half second. */
    private fun DesktopComposeUiTest.largestScale(tag: String): Float = (1..32).maxOf {
        mainClock.advanceTimeByFrame()
        val text = nodes(tag).flatMap(::textNodes).first()
        text.boundsInRoot.width / text.size.width
    }

    @Test
    fun followDoesNotPopUnderReduceMotion() {
        val app = app()
        page({ ArtistPage(app, Route.Artist("ar-1", DesktopSource.SUBSONIC)) }) {
            until("the follow key") { exists(ArtistTags.FOLLOW) }
            mainClock.advanceTimeBy(600)
            click(ArtistTags.FOLLOW)
            assertTrue(largestScale(ArtistTags.FOLLOW) > 1.05f, "it pops with motion on")
            mainClock.advanceTimeBy(600)
            ReduceMotion.setForTest(true)
            click(ArtistTags.FOLLOW)
            assertEquals(1f, largestScale(ArtistTags.FOLLOW), 0.02f)
        }
    }

    @Test
    fun theAlbumsScoreDoesNotPopUnderReduceMotion() {
        val app = app(listOf("al-0000"))
        page({ AlbumPage(app, Route.Album("al-0000", DesktopSource.SUBSONIC)) }) {
            until("the score") { exists(AlbumRateTags.SCORE) && "9" in texts(AlbumRateTags.SCORE) }
            mainClock.advanceTimeBy(600)
            app.store.setAlbumRating("nav", "subsonic", "al-0000", 7.5f, now = NOW)
            assertTrue(largestScale(AlbumRateTags.SCORE) > 1.05f, "it pops with motion on")
            mainClock.advanceTimeBy(600)
            ReduceMotion.setForTest(true)
            app.store.setAlbumRating("nav", "subsonic", "al-0000", 8.5f, now = NOW)
            assertEquals(1f, largestScale(AlbumRateTags.SCORE), 0.02f)
            assertTrue("8.5" in texts(AlbumRateTags.SCORE), "the new score is there")
        }
    }

    @Test
    fun echoesTurnWithoutSlidingUnderReduceMotion() {
        ReduceMotion.setForTest(true)
        val app = app(section = HomeSection.Rediscover)
        // Written on this day in 2024 and 2023: two big cards.
        fun at(year: Int) = Instant.ofEpochMilli(NOW).atZone(ZoneOffset.UTC).withYear(year).toInstant().toEpochMilli()
        app.store.update {
            it.copy(
                plays = listOf(PlayRecord(TrackSnapshot("al-0000-2", DesktopSource.SUBSONIC, "Song 2", "Kiri Ono", "Harbor Lights", "al-0000", "ar-1", "al-0000"), "nav", at(2024))),
                localRatings = listOf(LocalRating("nav", "subsonic", "al-0000-2", 8.6f, 4, needsSync = false, updatedAt = at(2024))),
                notes = mapOf("subsonic:al-0000-2" to listOf(Note(id = "n1", atMs = 64_000, text = "The lanterns come in on the second verse.", createdAt = at(2024), accountId = "nav", title = "Song 2", artist = "Kiri Ono"))),
                albumNotes = mapOf("subsonic:album:al-0001" to listOf(Note(id = "a1", text = "Bought this the week it snowed.", createdAt = at(2023), accountId = "nav", title = "Low Tide", artist = "Kiri Ono"))),
            )
        }
        page({ HomePage(app) }) {
            until("two cards") { exists(EchoesTags.card(1)) && exists(EchoesTags.NEXT) }
            mainClock.advanceTimeBy(1_000)
            fun left(i: Int) = nodes(EchoesTags.card(i)).single().positionInRoot.x
            val shown = left(0)
            val waiting = left(1)
            assertTrue(waiting > shown)
            click(EchoesTags.NEXT)
            val seen = (1..30).map { mainClock.advanceTimeByFrame(); left(1) }
            assertEquals(shown, seen.last(), 1f, "the second card took the first one's place")
            val between = seen.filter { abs(it - shown) > 1f && abs(it - waiting) > 1f }
            assertTrue(between.isEmpty(), "it was drawn on the way: $between")
        }
    }

    @Test
    fun theNextMemoryIsSwappedInPlace() {
        val app = app(listOf("al-0000", "al-0001"))
        page({ MemoriesPage(app, Route.Memories(key("al-0000"))) }) {
            until("Harbor Lights") { app.memories.deck.firstOrNull() == key("al-0000") && exists(MemoriesTags.TITLE) }
            mainClock.advanceTimeBy(900)
            val place = nodes(MemoriesTags.EXCERPT).single().positionInRoot.x
            click(MemoriesTags.NEXT)
            val seen = (1..30).flatMap { mainClock.advanceTimeByFrame(); nodes(MemoriesTags.EXCERPT).map { n -> n.positionInRoot.x } }
            assertEquals(1, app.memories.page)
            assertTrue("al-0001" in texts(MemoriesTags.EXCERPT), texts(MemoriesTags.EXCERPT))
            assertTrue(seen.all { abs(it - place) <= 1f }, "the entry moved sideways: ${seen.distinct()}")
        }
    }

    @Test
    fun lastHeardUnfoldsAtTheDesktopsPace() {
        val app = app(listOf("al-0000", "al-0001"))
        // Only Low Tide was played here: "Last heard" joins the top bar when its card comes.
        app.store.update {
            it.copy(plays = listOf(PlayRecord(TrackSnapshot("al-0001-1", DesktopSource.SUBSONIC, "Song 1", "Kiri Ono", "Low Tide", "al-0001", "ar-1", "al-0001"), "nav", NOW - 20 * DAY)))
        }
        page({ MemoriesPage(app, Route.Memories(key("al-0000"))) }) {
            until("Harbor Lights") { app.memories.deck.firstOrNull() == key("al-0000") && exists(MemoriesTags.TITLE) }
            mainClock.advanceTimeBy(900)
            fun line() = onAllNodesWithText("Last heard", substring = true, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
            fun title() = onAllNodesWithText("Memories", useUnmergedTree = true).fetchSemanticsNodes().first()
            assertEquals(null, line())
            click(MemoriesTags.NEXT)
            var frames = 0
            while (line() == null && frames++ < 60) mainClock.advanceTimeByFrame()
            fun offset() = requireNotNull(line()).positionInRoot.y - title().positionInRoot.y
            repeat(8) { mainClock.advanceTimeByFrame() }
            val soon = offset()
            mainClock.advanceTimeBy(1_500)
            assertEquals(offset(), soon, 1.5f, "in place after 130 ms")
        }
    }

    private fun key(album: String) = "album:nav:subsonic:$album"

    private fun ledgerKey(album: String) = "album:nav|subsonic|$album"

    private companion object {
        const val SCALE = 2f
        const val W = 1280
        const val H = 1200
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_790_000_000_000L
        const val DAY = 86_400_000L
    }
}
