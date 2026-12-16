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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.HomeLayoutRecord
import com.gpo.yoin.desktop.data.HomeLayouts
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.EchoesTags
import com.gpo.yoin.desktop.pages.HomePage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.home.HomeLayout
import com.gpo.yoin.shared.home.HomeLayoutCodec
import com.gpo.yoin.shared.home.HomeSection
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import javax.imageio.ImageIO
import androidx.compose.ui.test.performScrollTo
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP13 in the real composables, light and dark, with PNGs: Home in the phone's layout (Android's document, as
 * cloud sync brings it), 回响 / Echoes' big cards, pager and row on a day with something from years past, Rediscover's
 * picks under 回响's title on a day without, Recently Played, and Edit Home writing Android's document back.
 */
@OptIn(ExperimentalTestApi::class)
class HomeEchoesUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 8
            songsPerAlbum = 5
            // Nothing added lately: Rediscover leaves Recently Added's albums out, and this keeps every album in.
            newestCount = 0
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Postcards"))
            looks["al-0001"] = FakeSubsonicServer.AlbumLook("Low Tide", "Kiri Ono")
            looks["al-0002"] = FakeSubsonicServer.AlbumLook("Slow Water", "Mika Hale")
            looks["al-0003"] = FakeSubsonicServer.AlbumLook("Paper Boats", "The Pier", extraJson = """"year":2016,"releaseDate":{"year":2016,"month":12,"day":5}""")
            looks["al-0004"] = FakeSubsonicServer.AlbumLook("Northbound", "Ono Studio")
            looks["al-0005"] = FakeSubsonicServer.AlbumLook("Glasshouse", "Mika Hale")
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

    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun song(album: Int, n: Int, title: String, albumName: String, artist: String = "Kiri Ono"): TrackSnapshot {
        val al = "al-%04d".format(album)
        return TrackSnapshot("$al-$n", DesktopSource.SUBSONIC, title, artist, albumName, al, null, al)
    }

    /** The phone's layout as Android writes it: 回响 first, then Recently Played, Recently Added hidden. */
    private val phoneLayout: String = HomeLayoutCodec.encode(
        HomeLayout.Default
            .moved(HomeSection.Rediscover, 0)
            .moved(HomeSection.RecentlyPlayed, 1)
            .withEnabled(HomeSection.RecentlyAdded, false)
            .toDocument(),
    )

    private fun app(now: Long): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        val ferry = song(0, 2, "Night Ferry", "Harbor Lights")
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")),
                activeAccountId = "nav",
                plays = listOf(
                    // This week (Activities).
                    PlayRecord(song(4, 1, "North", "Northbound", "Ono Studio"), "nav", now - 2 * HOUR),
                    PlayRecord(song(5, 3, "Panes", "Glasshouse", "Mika Hale"), "nav", now - 30 * HOUR),
                    // On this day two years ago, and four years ago.
                    PlayRecord(ferry, "nav", at("2024-12-05T12:00:00Z")),
                    PlayRecord(song(2, 1, "Shallows", "Slow Water", "Mika Hale"), "nav", at("2022-12-05T09:00:00Z")),
                    PlayRecord(song(2, 2, "Reeds", "Slow Water", "Mika Hale"), "nav", at("2022-12-05T09:05:00Z")),
                    PlayRecord(song(2, 3, "Estuary", "Slow Water", "Mika Hale"), "nav", at("2022-12-05T21:00:00Z")),
                ),
                notes = mapOf(
                    "subsonic:al-0000-2" to listOf(
                        Note(id = "n1", atMs = 64_000, text = "The lanterns come in on the second verse, every time, and the whole ferry seems to slow down for them.", createdAt = at("2024-12-05T10:00:00Z"), accountId = "nav", title = "Night Ferry", artist = "Kiri Ono"),
                    ),
                ),
                albumNotes = mapOf(
                    "subsonic:album:al-0001" to listOf(
                        Note(id = "an1", text = "Bought this the week it snowed. Still the record for the first cold morning.", createdAt = at("2023-12-05T08:00:00Z"), accountId = "nav", title = "Low Tide", artist = "Kiri Ono"),
                    ),
                ),
                localRatings = listOf(LocalRating("nav", "subsonic", "al-0000-2", 8.6f, 4, needsSync = false, updatedAt = at("2024-12-05T11:00:00Z"))),
                homeLayouts = mapOf("nav" to HomeLayoutRecord(phoneLayout, 1_000L)),
            )
        }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true) }
        // The real Mac player over the fake native layer: nothing is ever played.
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { now }, zone = ZoneOffset.UTC)
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, width: Int) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(
                        Modifier.fillMaxSize().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    ) {
                        CompositionLocalProvider(LocalMainWidth provides (width - 16).toFloat()) { HomePage(app) }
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

    private fun DesktopComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    private fun DesktopComposeUiTest.texts(tag: String): String =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().let { n ->
            buildList {
                fun walk(x: androidx.compose.ui.semantics.SemanticsNode) {
                    x.config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
                    x.children.forEach(::walk)
                }
                walk(n)
            }.joinToString(" | ")
        }

    private fun DesktopComposeUiTest.click(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    @Test
    fun echoesCardsInThePhonesLayout() {
        for (dark in listOf(false, true)) {
            val app = app(at("2026-12-05T12:00:00Z"))
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest(W * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, W) }
                // The day's anniversary needs the library's albums: read by Home, then the day is worded again.
                until("回响's cards and the anniversary") { exists(EchoesTags.card(0)) && texts(EchoesTags.SECTION).contains("Turns 10") }
                frames(1200)
                val section = texts(EchoesTags.SECTION)
                assertTrue("December 5" in section, section)
                assertTrue("2 years ago today · you wrote" in section && "Night Ferry" in section && "Note · 2024" in section, section)
                assertTrue("Also today" in section && "Paper Boats" in section && "4 years ago" in section && "3 plays that day" in section, section)
                // The phone's order: 回响 first, then Recently Played; Recently Added is off.
                onNodeWithText("Recently Played").assertExists()
                assertTrue(top(EchoesTags.SECTION) < onNodeWithText("Recently Played").fetchSemanticsNode().boundsInRoot.top)
                assertTrue(runCatching { onNodeWithText("Recently Added").fetchSemanticsNode() }.isFailure, "hidden on the phone")
                shot("home-echoes-cards-$mode", this)

                // The second card (the album note), then its Open album: the album's scrapbook.
                click(EchoesTags.NEXT)
                frames(1200)
                shot("home-echoes-card2-$mode", this)
                click(EchoesTags.card(1))
                frames(700)
                assertEquals(Route.Album("al-0001", DesktopSource.SUBSONIC, focusTrackId = null, scrapbook = true), app.nav.current)
                app.nav.back()
                frames(600)
                // The song note's card opens its album with the song in view.
                until("the first card again") { exists(EchoesTags.card(0)) }
                click(EchoesTags.PREV)
                frames(1200)
                click(EchoesTags.card(0))
                frames(700)
                assertEquals(Route.Album("al-0000", DesktopSource.SUBSONIC, focusTrackId = "al-0000-2", scrapbook = true), app.nav.current)
            }
        }
    }

    @Test
    fun rediscoverUnderEchoesOnAnEmptyDay() {
        for (dark in listOf(false, true)) {
            // July 1st: nothing on this day in past years. Rediscover's picks fill 回响's row.
            val app = app(at("2026-07-01T12:00:00Z"))
            val mode = if (dark) "dark" else "light"
            // One column (Home's two columns start at a 1,064-pt main area).
            runDesktopComposeUiTest(1000 * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, 1000) }
                until("回响's fallback row") { exists(EchoesTags.tile(0)) }
                frames(1200)
                val section = texts(EchoesTags.SECTION)
                assertTrue("Echoes" in section && "December" !in section, section)
                // Harbor Lights (a note and a score, unplayed since 2024) and Low Tide (written about, never played here).
                assertTrue("Harbor Lights" in section && "1 year away" in section, section)
                assertTrue("Low Tide" in section && "1 note" in section, section)
                shot("home-echoes-fallback-$mode", this)
                click(EchoesTags.tile(0))
                frames(700)
                assertEquals(Route.Album("al-0000", DesktopSource.SUBSONIC), app.nav.current)
            }
        }
    }

    @Test
    fun editHomeWritesAndroidsDocument() {
        for (dark in listOf(false, true)) {
            val app = app(at("2026-12-05T12:00:00Z"))
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest(W * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, W) }
                until("Home") { exists(EchoesTags.SECTION) }
                app.overlay = Overlay.EditHome
                frames(900)
                shot("home-edit-$mode", this)
                // Recently Played up to the top: the account's row is Android's document with it first.
                click(EditHomeTags.up(HomeSection.RecentlyPlayed.id))
                frames(400)
                val row = app.store.data.value.homeLayouts.getValue("nav")
                assertEquals(at("2026-12-05T12:00:00Z"), row.updatedAt)
                val doc = HomeLayoutCodec.decode(row.sectionsJson)!!
                assertEquals(listOf("recently_played", "rediscover"), doc.sections.take(2).map { it.id })
                // Drag by the handle (Android's long-press drag): Recently Played two rows down — the same move as ↓ ↓.
                val handle = EditHomeTags.handle(HomeSection.RecentlyPlayed.id)
                onNodeWithTag(handle, useUnmergedTree = true).performMouseInput { moveTo(center); press() }
                frames(100)
                val step = 92f * SCALE / 8f // a shown row: 92 dp (its size and width keys under the words)
                repeat(16) {
                    onNodeWithTag(handle, useUnmergedTree = true).performMouseInput { moveBy(androidx.compose.ui.geometry.Offset(0f, step)) }
                    frames(50)
                }
                frames(400)
                shot("home-edit-drag-$mode", this)
                onNodeWithTag(handle, useUnmergedTree = true).performMouseInput { release() }
                frames(600)
                val dragged = HomeLayouts.of(app.store.data.value, "nav").forTwoColumn(app.homeTwoColumns).enabledSections
                assertEquals(2, dragged.indexOf(HomeSection.RecentlyPlayed), dragged.toString())
                assertEquals(HomeSection.Rediscover, dragged.first())
                // Recently Added back on: it returns to its place, and Home shows it.
                // The list scrolls inside the dialog: Hidden is at its end (scrolling runs on the clock).
                onNodeWithTag(EditHomeTags.LIST, useUnmergedTree = true)
                    .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 2_000f) }
                frames(300)
                click(EditHomeTags.switch(HomeSection.RecentlyAdded.id))
                frames(400)
                assertTrue(HomeSection.RecentlyAdded in HomeLayouts.of(app.store.data.value, "nav").enabledSections)
                shot("home-edit-changed-$mode", this)
                // Restore default: the row goes (synced as a delete).
                click(EditHomeTags.RESET)
                frames(400)
                assertNull(app.store.data.value.homeLayouts["nav"])
            }
        }
    }

    /**
     * On Your Other Accounts: albums the Spotify account played here show under the Navidrome account's Home with the
     * account's name, and a click asks before switching (Android's notice). Edit Home's size and width keys: Recently
     * Played gets two rows, then goes beside 回响 and back to full width, each one edit of Android's document.
     */
    @Test
    fun otherAccountsShelfAndEditHomeSizes() {
        for (dark in listOf(false, true)) {
            val now = at("2026-12-05T12:00:00Z")
            val app = app(now)
            app.store.update {
                it.copy(
                    accounts = it.accounts + Account("sp", AccountKind.SPOTIFY, "Spotify · kiri"),
                    // The other accounts' row first, so it is on screen.
                    homeLayouts = mapOf(
                        "nav" to HomeLayoutRecord(
                            HomeLayoutCodec.encode(HomeLayout.fromDocument(HomeLayoutCodec.decode(phoneLayout)).moved(HomeSection.OtherProfiles, 0).toDocument()),
                            1_000L,
                        ),
                    ),
                    plays = it.plays + listOf(
                        PlayRecord(TrackSnapshot("spotify:track:1", DesktopSource.SPOTIFY_CONNECT, "Blue Hour", "Soda", "Soda Lights", "sp-al-1"), "sp", now - 3 * HOUR),
                        PlayRecord(TrackSnapshot("spotify:track:2", DesktopSource.SPOTIFY_CONNECT, "Fizz", "Soda", "Soda Lights", "sp-al-1"), "sp", now - 4 * HOUR),
                        PlayRecord(TrackSnapshot("spotify:track:3", DesktopSource.SPOTIFY_CONNECT, "Orchard", "Velvet Rooms", "Glass Orchard", "sp-al-2"), "sp", now - 5 * HOUR),
                    ),
                )
            }
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest(W * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, W) }
                until("Home") { exists(EchoesTags.SECTION) }
                val card = com.gpo.yoin.desktop.pages.HomeTags.other("sp", "sp-al-1")
                until("the other account's shelf") { exists(card) }
                onNodeWithTag(card, useUnmergedTree = true).performScrollTo()
                frames(300)
                shot("home-other-accounts-$mode", this)
                click(card)
                until("the switch notice") { app.dialog != null }
                assertEquals("Switch to Spotify · kiri?", app.dialog!!.title)
                assertEquals("Switch and open", app.dialog!!.confirm)
                app.dialog = null
                assertEquals("nav", app.store.data.value.activeAccountId, "nothing switches without the confirm")
                // Edit Home: Recently Played two rows; Your Playlists beside the section before it, then full width again.
                app.overlay = Overlay.EditHome
                frames(900)
                onNodeWithTag(EditHomeTags.more(HomeSection.RecentlyPlayed.id), useUnmergedTree = true).performScrollTo()
                frames(200)
                click(EditHomeTags.more(HomeSection.RecentlyPlayed.id))
                frames(400)
                var layout = HomeLayouts.of(app.store.data.value, "nav").forTwoColumn(app.homeTwoColumns)
                assertEquals(2, layout.unitsOf(HomeSection.RecentlyPlayed))
                onNodeWithTag(EditHomeTags.pair(HomeSection.RecentlyPlayed.id), useUnmergedTree = true).performScrollTo()
                frames(200)
                click(EditHomeTags.pair(HomeSection.RecentlyPlayed.id))
                frames(400)
                layout = HomeLayouts.of(app.store.data.value, "nav").forTwoColumn(app.homeTwoColumns)
                assertTrue(layout.partnerOf(HomeSection.RecentlyPlayed) != null, layout.pairs.toString())
                shot("home-edit-sizes-$mode", this)
                click(EditHomeTags.pair(HomeSection.RecentlyPlayed.id))
                frames(400)
                layout = HomeLayouts.of(app.store.data.value, "nav").forTwoColumn(app.homeTwoColumns)
                assertNull(layout.partnerOf(HomeSection.RecentlyPlayed))
                app.overlay = null
                frames(600)
                shot("home-sizes-$mode", this)
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1440
        const val H = 900
        const val SEED = 0xFF6750A4.toInt()
        const val HOUR = 60L * 60 * 1000
    }
}
