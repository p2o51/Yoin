package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP14 in the real composables, light and dark, with PNGs: the album page's score (the songs' average with
 * "2/6 rated"), Rate and comment from it — the lying rating bar sets the album's score on release, the review field
 * counts a short comment, Done keeps the words — then your score in the header with your review under the facts, the
 * scrapbook's review clipping, and the bar back to its start clearing the score (the review stays).
 */
@OptIn(ExperimentalTestApi::class)
class AlbumRatingUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 1
            songsPerAlbum = 6
            looks["al-0000"] = FakeSubsonicServer.AlbumLook(
                "Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights", "Postcards"),
                """"year":2021,"releaseDate":{"year":2021,"month":5,"day":3},"recordLabels":[{"name":"Harbor Records"}]""",
            )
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

    private fun app(): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")),
                activeAccountId = "nav",
                // Two of the six songs scored: the page shows their average until the album has a score of its own.
                localRatings = listOf(
                    LocalRating("nav", "subsonic", "al-0000-2", 8.0f, 4, needsSync = false, updatedAt = 1_000L),
                    LocalRating("nav", "subsonic", "al-0000-4", 9.0f, 5, needsSync = false, updatedAt = 1_000L),
                ),
            )
        }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true) }
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW })
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.weight(1f).fillMaxWidth().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                        ) {
                            CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { page() }
                        }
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
        repeat(150) {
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

    private fun row(app: YoinApp) = app.store.data.value.albumRatingRow("nav", "subsonic", "al-0000")

    @Test
    fun rateAndCommentAnAlbum() {
        for (dark in listOf(false, true)) {
            val app = app()
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { AlbumPage(app, Route.Album("al-0000", DesktopSource.SUBSONIC)) } }
                until("the album and its score") { exists(AlbumRateTags.SCORE) && hasText("2/6 rated") }
                frames(600)
                shot("album-score-average-$mode", this)

                // The score opens Rate and comment.
                click(AlbumRateTags.SCORE)
                until("Rate and comment") { exists(AlbumRateTags.SURFACE) }
                frames(700)
                assertTrue(app.popover is Popover.RateAlbum)
                val sheet = texts(AlbumRateTags.SURFACE)
                assertTrue("Harbor Lights" in sheet && "8.5" in sheet && "Review" in sheet, sheet)
                shot("album-rate-open-$mode", this)

                // A press 86 % along the bar, held and let go: the album's score, saved on release.
                onNodeWithTag(AlbumRateTags.BAR, useUnmergedTree = true).performMouseInput {
                    moveTo(percentOffset(0.5f, 0.5f)); press(); moveTo(percentOffset(0.861f, 0.5f)); release()
                }
                frames(700)
                assertEquals(8.6f, row(app)?.rating)
                assertEquals(NOW, row(app)?.updatedAt)

                // The words: counted as a short comment under the field, kept on Done.
                onNodeWithTag(AlbumRateTags.FIELD, useUnmergedTree = true).performTextInput(REVIEW)
                frames(700)
                val count = texts(AlbumRateTags.COUNT)
                assertTrue("Short comment" in count && "${REVIEW.length} / 360" in count, count)
                assertNull(row(app)?.review, "the words are saved when it closes")
                shot("album-rate-review-$mode", this)
                click(AlbumRateTags.DONE)
                frames(900)
                assertNull(app.popover)
                assertEquals(REVIEW, row(app)?.review)
                assertEquals(NOW, row(app)?.reviewUpdatedAt)

                // The header now shows your score (no "rated" line) and your review under the facts.
                until("your review in the header") { exists(AlbumRateTags.REVIEW_LINE) }
                assertTrue(!hasText("2/6 rated"), "your own score stands alone")
                assertTrue(REVIEW in texts(AlbumRateTags.REVIEW_LINE))
                shot("album-rated-$mode", this)

                // The bar back to its start: the album's score is cleared (0), the review stays; the average returns.
                click(AlbumRateTags.SCORE)
                until("Rate and comment again") { exists(AlbumRateTags.SURFACE) }
                frames(600)
                onNodeWithTag(AlbumRateTags.BAR, useUnmergedTree = true).performMouseInput {
                    moveTo(percentOffset(0.3f, 0.5f)); press(); moveTo(percentOffset(0f, 0.5f)); release()
                }
                frames(600)
                assertEquals(0f, row(app)?.rating)
                assertEquals(REVIEW, row(app)?.review)
                click(AlbumRateTags.DONE)
                frames(800)
                until("the average again") { hasText("2/6 rated") }
            }
        }
    }

    @Test
    fun scrapbookReview() {
        for (dark in listOf(false, true)) {
            val app = app()
            app.store.setAlbumRating("nav", "subsonic", "al-0000", 9.2f, now = NOW)
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { AlbumPage(app, Route.Album("al-0000", DesktopSource.SUBSONIC, scrapbook = true)) } }
                frames(900)
                // A review the header's line shows whole isn't said again on the board (YOI-250); a longer one is there in full.
                app.store.setAlbumReview("nav", "subsonic", "al-0000", REVIEW, now = NOW)
                until("the header's line") { exists(AlbumRateTags.REVIEW_LINE) }
                frames(600)
                assertFalse(exists(AlbumRateTags.SCRAP_REVIEW))
                app.store.setAlbumReview("nav", "subsonic", "al-0000", LONG_REVIEW, now = NOW)
                until("the review clipping") { exists(AlbumRateTags.SCRAP_REVIEW) }
                frames(900)
                assertTrue(LONG_REVIEW in texts(AlbumRateTags.SCRAP_REVIEW))
                shot("album-scrap-review-$mode", this)
                // The clipping edits it: Rate and comment, under the clipping.
                click(AlbumRateTags.SCRAP_REVIEW)
                until("Rate and comment from the scrapbook") { exists(AlbumRateTags.SURFACE) }
                frames(700)
                assertEquals(com.gpo.yoin.desktop.app.Anchors.ALBUM_SCRAP_REVIEW, app.popover?.anchor)
                assertTrue("9.2" in texts(AlbumRateTags.SURFACE))
                shot("album-scrap-rate-$mode", this)
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1440
        const val H = 900
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
        const val REVIEW = "Written for the walk home along the water."
        const val LONG_REVIEW = "Written for the walk home along the water, when the last ferry has gone and the lamps on the pier come on one after another. The second side is the slower one; it took me a year to hear how much it holds back."
    }
}
