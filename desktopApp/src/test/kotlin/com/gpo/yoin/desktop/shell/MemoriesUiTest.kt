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
import androidx.compose.ui.test.performScrollTo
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
import com.gpo.yoin.desktop.pages.LedgerTags
import com.gpo.yoin.desktop.pages.MemoriesPage
import com.gpo.yoin.desktop.pages.MemoriesTags
import com.gpo.yoin.desktop.pages.MemoryLedgerPage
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
 * Mac 0.8 WP16 in the real composables, light and dark, with PNGs: Memories — the spread (card + diary) on a wide main
 * column, the card and its Diary on a narrow one, the title edited in place (Save writes your title, an emptied field
 * restores the phone's AI title) and the deck's dots — and All Memories: the figures, the wall, Timeline / Cards / List
 * and a picked stretch.
 */
@OptIn(ExperimentalTestApi::class)
class MemoriesUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 3
            songsPerAlbum = 6
            looks["al-0000"] = FakeSubsonicServer.AlbumLook(
                "Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights", "Postcards"),
                """"year":2021""",
            )
            looks["al-0001"] = FakeSubsonicServer.AlbumLook("Low Tide", "Kiri Ono", listOf("Tidepools", "Static", "Gull", "Shoal", "Brine", "Drift"), """"year":2019""")
            looks["al-0002"] = FakeSubsonicServer.AlbumLook("Night Market", "Mira Sato", emptyList(), """"year":2024""")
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

    private fun snap(album: String, name: String, n: Int, title: String) =
        TrackSnapshot("$album-$n", DesktopSource.SUBSONIC, title, "Kiri Ono", name, album, "ar-1", album)

    private fun app(): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        val day = 86_400_000L
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo"), Account("mika", AccountKind.SUBSONIC, "Navidrome · Mika", "http://127.0.0.1:1", "mika")),
                activeAccountId = "nav",
                // Harbor Lights: scored and reviewed, with the phone's AI title; two songs scored, notes on two.
                albumRatings = listOf(
                    AlbumRatingRecord("nav", "subsonic", "al-0000", 9.1f, "Written for the walk home along the water. Paper Lanterns and Night Ferry carry the record.", NOW - 3 * day, NOW - 3 * day),
                    AlbumRatingRecord("mika", "subsonic", "al-9", 8f, "Mika's favourite rainy-day record.", NOW - 9 * day, NOW - 9 * day),
                ),
                localRatings = listOf(
                    LocalRating("nav", "subsonic", "al-0000-2", 9.3f, 5, updatedAt = NOW - 2 * day),
                    LocalRating("nav", "subsonic", "al-0000-4", 8.8f, 4, updatedAt = NOW - 2 * day),
                    LocalRating("nav", "subsonic", "al-0001-1", 7.6f, 4, updatedAt = NOW - 30 * day),
                ),
                notes = mapOf(
                    "subsonic:al-0000-4" to listOf(Note(id = "n1", atMs = 74_000, text = "The lanterns come in on the second verse", accountId = "nav", createdAt = NOW - 5 * day, title = "Paper Lanterns")),
                    "subsonic:al-0001-1" to listOf(Note(id = "n2", atMs = 12_000, text = "Tidepools and static", accountId = "nav", createdAt = NOW - 40 * day, title = "Tidepools")),
                ),
                albumNotes = mapOf(
                    "subsonic:album:al-0001" to listOf(Note(id = "a1", text = "Low tide at six, nobody on the pier.", accountId = "nav", createdAt = NOW - 41 * day, title = "Low Tide", artist = "Kiri Ono")),
                    "subsonic:album:al-9" to listOf(Note(id = "a2", text = "Rain on the skylight.", accountId = "mika", createdAt = NOW - 70 * day, title = "Skylight", artist = "Mira Sato"), Note(id = "a3", text = "Again in March.", accountId = "mika", createdAt = NOW - 69 * day, title = "Skylight", artist = "Mira Sato")),
                ),
                memoryCopies = listOf(MemoryCopyRecord("nav", "subsonic", "album", "al-0000", title = "Lanterns over the harbor", titlePromptHash = "h")),
                plays = listOf(
                    PlayRecord(snap("al-0000", "Harbor Lights", 2, "Night Ferry"), "nav", NOW - day),
                    PlayRecord(snap("al-0000", "Harbor Lights", 4, "Paper Lanterns"), "nav", NOW - 20 * day),
                    PlayRecord(snap("al-0001", "Low Tide", 1, "Tidepools"), "nav", NOW - 45 * day),
                ),
            )
        }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true) }
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, width: Int, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(Modifier.fillMaxSize().padding(8.dp).clip(YoinShapeTokens.ExtraLarge).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        CompositionLocalProvider(LocalMainWidth provides (width - 16).toFloat()) { page() }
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

    private fun DesktopComposeUiTest.hasText(text: String) = runCatching { onNodeWithText(text, substring = true).fetchSemanticsNode() }.isSuccess

    private val harborKey = "album:nav:subsonic:al-0000"

    @Test
    fun memoriesSpreadCardDiaryAndTitleEditor() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            // Wide: the spread (card | diary).
            val app = app()
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, W) { MemoriesPage(app, Route.Memories(harborKey)) } }
                until("the deck dealt with Harbor Lights first") { app.memories.deck.firstOrNull() == harborKey && exists(MemoriesTags.TITLE) }
                frames(900)
                assertEquals(3, app.memories.pool?.size, "Harbor Lights, Low Tide (this account) and Mika's Skylight")
                val title = texts(MemoriesTags.TITLE)
                assertTrue("Lanterns over the harbor" in title, title)
                val excerpt = texts(MemoriesTags.EXCERPT)
                assertTrue("Written for the walk home" in excerpt && "Your review" in excerpt, excerpt)
                assertTrue(exists(MemoriesTags.DIARY), "the spread shows the diary beside the card")
                val diary = texts(MemoriesTags.DIARY)
                assertTrue("Paper Lanterns" in diary && "1:14" in diary && "The lanterns come in" in diary, diary)
                shot("memories-spread-$mode", this)

                // The title edited in place: Save writes your title (Android's album_title row).
                click(MemoriesTags.TITLE)
                until("the field") { exists(MemoriesTags.TITLE_FIELD) }
                onNodeWithTag(MemoriesTags.TITLE_FIELD, useUnmergedTree = true).performTextClearance()
                onNodeWithTag(MemoriesTags.TITLE_FIELD, useUnmergedTree = true).performTextInput("Walk home, lanterns")
                frames(400)
                shot("memories-title-edit-$mode", this)
                click(MemoriesTags.TITLE_SAVE)
                frames(600)
                assertEquals(AlbumTitleRecord("nav", "subsonic", "al-0000", "Walk home, lanterns", NOW), app.store.data.value.albumMemoryTitle("nav", "subsonic", "al-0000"))
                until("your title on the card") { runCatching { "Walk home, lanterns" in texts(MemoriesTags.TITLE) }.getOrDefault(false) }
                // Restore AI title: the row goes, the phone's title is back.
                click(MemoriesTags.TITLE)
                until("the field again") { exists(MemoriesTags.TITLE_RESTORE) }
                click(MemoriesTags.TITLE_RESTORE)
                frames(600)
                assertNull(app.store.data.value.albumMemoryTitle("nav", "subsonic", "al-0000"))
                until("the AI title back") { runCatching { "Lanterns over the harbor" in texts(MemoriesTags.TITLE) }.getOrDefault(false) }

                // The next card (a dot): Low Tide, no review — the note excerpt, and Yoin's words in the diary.
                val lowTide = app.memories.deck.indexOf("album:nav:subsonic:al-0001")
                click(MemoriesTags.dot(lowTide))
                until("Low Tide") { runCatching { "Low Tide" in texts(MemoriesTags.TITLE) }.getOrDefault(false) }
                frames(900)
                shot("memories-spread-note-$mode", this)

                // Low Tide has no review: the diary's blank Today page writes one (Android's diary writer).
                until("the blank page") { exists(MemoriesTags.REVIEW_WRITE) }
                onNodeWithTag(MemoriesTags.REVIEW_WRITE, useUnmergedTree = true).performScrollTo()
                frames(200)
                click(MemoriesTags.REVIEW_WRITE)
                until("the page to write on") { exists(MemoriesTags.REVIEW_FIELD) }
                onNodeWithTag(MemoriesTags.REVIEW_FIELD, useUnmergedTree = true).performTextInput("Six o'clock tide, the pier to myself.")
                frames(400)
                shot("memories-review-write-$mode", this)
                click(MemoriesTags.REVIEW_SAVE)
                frames(600)
                assertEquals("Six o'clock tide, the pier to myself.", app.store.data.value.albumRatings.first { it.accountId == "nav" && it.albumId == "al-0001" }.review)
                until("the review in the diary") { runCatching { "Six o'clock tide" in texts(MemoriesTags.DIARY) }.getOrDefault(false) }
                assertTrue(!exists(MemoriesTags.REVIEW_WRITE), "a review written: no blank page")
                frames(600)
                shot("memories-review-saved-$mode", this)
            }

            // Narrow: the card, then its diary.
            val narrow = app()
            runDesktopComposeUiTest((NARROW * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(narrow, dark, NARROW) { MemoriesPage(narrow, Route.Memories(harborKey)) } }
                until("the card") { exists(MemoriesTags.DIARY_KEY) }
                frames(900)
                assertTrue(!exists(MemoriesTags.DIARY), "narrow: the card alone")
                shot("memories-card-$mode", this)
                click(MemoriesTags.DIARY_KEY)
                until("the diary") { exists(MemoriesTags.DIARY) }
                frames(900)
                shot("memories-diary-$mode", this)
            }
        }
    }

    @Test
    fun allMemoriesLedger() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val app = app()
            runDesktopComposeUiTest((W * SCALE).toInt(), (TALL * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, W) { MemoryLedgerPage(app) } }
                until("the wall") { exists(LedgerTags.WALL) }
                frames(900)
                val page = texts(LedgerTags.PAGE)
                assertTrue("All Memories" in page && "Albums" in page && "Songs scored" in page, page)
                // The timeline's albums (another account's says whose); the page is tall enough to hold them all.
                until("the timeline's cards") { exists(LedgerTags.item("album:nav|subsonic|al-0000")) }
                assertTrue("Harbor Lights" in texts(LedgerTags.item("album:nav|subsonic|al-0000")))
                val timeline = texts(LedgerTags.PAGE)
                assertTrue("Skylight" in timeline && "From Navidrome · Mika" in timeline, timeline)
                shot("ledger-timeline-$mode", this)

                click(LedgerTags.view(MemoryLedgerView.Cards))
                frames(700)
                assertEquals("Cards", app.store.data.value.settings.memoryLedgerView)
                shot("ledger-cards-$mode", this)
                click(LedgerTags.view(MemoryLedgerView.List))
                frames(700)
                shot("ledger-list-$mode", this)

                // A month on the wall picked: only that stretch, with its chip.
                val cell = (0 until 12).last { exists(LedgerTags.cell(it)) }
                click(LedgerTags.cell(cell))
                frames(600)
                assertTrue(exists(LedgerTags.CLEAR), "the picked stretch's chip")
                click(LedgerTags.CLEAR)
                frames(400)
                assertTrue(!exists(LedgerTags.CLEAR))
                app.store.settings { it.copy(memoryLedgerView = "Timeline") }
            }
        }
    }

    private companion object {
        const val W = 1280
        const val NARROW = 860
        const val H = 820
        const val TALL = 1900
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_790_000_000_000L
    }
}
