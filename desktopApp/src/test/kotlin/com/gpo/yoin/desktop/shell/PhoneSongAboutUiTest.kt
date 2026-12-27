package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SongAboutKey
import com.gpo.yoin.desktop.data.SongAboutRecord
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The right panel's About with the phone's rows: 「Genius ↗」 and the other sites at the end of the review
 * (YOI-154, YOI-169, Android's AboutLinksTest), opening each site's search in the browser, and nowhere else. PNGs, light and dark.
 */
@OptIn(ExperimentalTestApi::class)
class PhoneSongAboutUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private val opened = mutableListOf<String>()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun song(title: String = "Harbor Lights (Remastered)") = TrackItem(
        DesktopTrack("s-1", DesktopSource.SUBSONIC, title, "Lin Jian feat. Mo Chen", "Night Ferry", null, 247_000L), number = 3, year = 2024,
    )

    private fun row(song: TrackItem, kind: String, key: String, answer: String, title: String? = null): SongAboutRecord {
        val t = song.track
        val k = SongAboutKey.of(t.title, t.artist, t.album)
        return SongAboutRecord("en", k.title, k.artist, k.album, t.title, t.artist, t.album.orEmpty(), kind, key, title, title, answer, 1L, 2L)
    }

    private fun review(song: TrackItem) =
        row(song, "canonical", "review", "A slow song about the last boat home, built on a **warm Rhodes** loop and a brushed snare.")

    private fun ask(song: TrackItem) = row(song, "ask", "q1", "The harbour in Keelung, where the band rehearsed.", title = "Where was it written?")

    private fun app(song: TrackItem, rows: List<SongAboutRecord>): YoinApp {
        val store = LocalStore(null)
        store.update { it.copy(songAbouts = rows) }
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(song.track), index = 0, isPlaying = false, positionMs = 0, durationMs = 247_000))
        return YoinApp(store, InMemorySecretStore(), NoTokens, player, openExternal = { opened += it })
    }

    private fun show(song: TrackItem, rows: List<SongAboutRecord>, dark: Boolean = false, block: DesktopComposeUiTest.() -> Unit) {
        val app = app(song, rows)
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                    YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) { AboutTab(app, song) }
                    }
                }
            }
            waitForIdle()
            block()
        }
    }

    private fun DesktopComposeUiTest.links() = onAllNodesWithTag(PhoneSongAboutTags.link("genius"), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun should_openGeniusSearch_when_theLinkUnderTheReviewIsClicked() {
        val song = song()
        for (dark in listOf(false, true)) {
            opened.clear()
            show(song, listOf(row(song, "canonical", "producer", "Mo Chen"), review(song), ask(song)), dark) {
                assertEquals(1, links())
                val link = onNodeWithText("Genius").fetchSemanticsNode().boundsInRoot
                val question = onNodeWithText("Where was it written?").fetchSemanticsNode().boundsInRoot
                assertEquals(true, link.bottom < question.top, "under the review, over the questions")
                ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "about-genius-${if (dark) "dark" else "light"}.png"))
                onNodeWithTag(PhoneSongAboutTags.link("genius"), useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
                waitForIdle()
                for (site in listOf("wikipedia", "whosampled")) {
                    val tag = onNodeWithTag(PhoneSongAboutTags.link(site), useUnmergedTree = true)
                    assertEquals(link.top, tag.fetchSemanticsNode().boundsInRoot.top, 4f, "one row")
                    tag.performMouseInput { moveTo(center); press(); release() }
                    waitForIdle()
                }
                assertEquals(
                    listOf(
                        "https://genius.com/search?q=Harbor%20Lights%20Lin%20Jian",
                        "https://en.wikipedia.org/w/index.php?search=Harbor%20Lights%20Lin%20Jian",
                        "https://www.whosampled.com/search/?q=Harbor%20Lights%20Lin%20Jian",
                    ),
                    opened,
                )
            }
        }
    }

    @Test
    fun should_hideTheLink_when_thePhoneWroteNoReview() {
        val song = song()
        show(song, listOf(ask(song), row(song, "canonical", "producer", "Mo Chen"))) {
            onNodeWithText("The harbour in Keelung, where the band rehearsed.").assertExists()
            assertEquals(0, links())
        }
    }

    @Test
    fun should_hideTheLink_when_thePhoneWroteNothing() {
        show(song(), emptyList()) {
            assertEquals(0, onAllNodesWithTag(PhoneSongAboutTags.SECTION).fetchSemanticsNodes().size)
            assertEquals(0, links())
        }
    }

    @Test
    fun should_hideTheLink_when_theSongHasNoTitle() {
        val song = song(title = " ")
        show(song, listOf(review(song))) {
            assertEquals(1, onAllNodesWithText("A slow song about", substring = true).fetchSemanticsNodes().size)
            assertEquals(0, links())
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 380
        const val H = 620
        const val SEED = 0xFF6750A4.toInt()
    }
}
