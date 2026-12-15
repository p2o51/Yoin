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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.HomeLayoutRecord
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.HomePage
import com.gpo.yoin.desktop.pages.HomeTags
import com.gpo.yoin.desktop.pages.LibraryPage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.home.HomeLayout
import com.gpo.yoin.shared.home.HomeLayoutCodec
import com.gpo.yoin.shared.home.HomeSection
import androidx.compose.ui.test.onAllNodesWithText
import java.awt.image.BufferedImage
import java.io.File
import java.time.ZoneOffset
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * YOI-95, Home's cover cards in the real composables, light and dark, with PNGs into -Dyoin.shots:
 *  1. a card's text is never cut by the card's rounded hover shape (the owner's "aiai, homs" for "Haiai, homs" and
 *     "LLIT" for "ILLIT": the cell was clipped to a 12 dp rounded rectangle, which ate the first letter of the last line);
 *  2. no round play key on the cover: hovering the cover morphs its backdrop into the rounded Triangle (the rail's and
 *     Android's playing-song shape), a click on the cover plays, a click on the words opens.
 */
@OptIn(ExperimentalTestApi::class)
class HomeCardsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 12
            songsPerAlbum = 3
            covers = true
            LOOKS.forEachIndexed { i, (name, artist) -> looks["al-%04d".format(i)] = FakeSubsonicServer.AlbumLook(name, artist) }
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

    /** [only]: Home shows just these sections (the phone's layout document), so each album is on screen once. */
    private fun app(only: List<HomeSection>? = null): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav",
                homeLayouts = only?.let { o ->
                    val layout = HomeSection.entries.fold(HomeLayout.Default) { l, sec -> l.withEnabled(sec, sec in o) }
                    mapOf("nav" to HomeLayoutRecord(HomeLayoutCodec.encode(layout.toDocument()), 1_000L))
                }.orEmpty(),
            )
        }
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true) }
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(
                        Modifier.fillMaxSize().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    ) {
                        CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { page() }
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private fun DesktopComposeUiTest.image(): BufferedImage = onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()

    private fun DesktopComposeUiTest.shot(name: String) = ImageIO.write(image(), "png", File(shots, "$name.png"))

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

    private fun DesktopComposeUiTest.exists(text: String) = runCatching { onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.bounds(text: String) = onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun dist(a: Int, b: Int) =
        abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + abs((a and 0xFF) - (b and 0xFF))

    /**
     * How many pixels short of the line's baseline the first letter of [text] stops: the lowest ink in the line's
     * first 2.5 dp against the lowest ink of the next 4.5 dp (the next letters' baseline; no descenders there). A 12 dp
     * corner clip shaved the foot of the first letter (the owner's "LLIT"), leaving a gap of 2–3 px; whole, it's 0.
     */
    private fun DesktopComposeUiTest.firstLetterShortfall(text: String): Int {
        val b = bounds(text) // root px (the test density is SCALE)
        val img = image()
        val bg = img.getRGB((b.left - 6 * SCALE).toInt(), (b.top + b.height / 2).toInt())
        fun lowestInk(x0: Int, x1: Int): Int {
            for (y in (b.bottom.toInt() - 1) downTo b.top.toInt()) {
                for (x in x0 until x1) if (dist(img.getRGB(x, y), bg) > 150) return y
            }
            return -1
        }
        val line = lowestInk((b.left + 2.5f * SCALE).toInt(), (b.left + 7f * SCALE).toInt())
        val first = lowestInk(b.left.toInt(), (b.left + 2.5f * SCALE).toInt())
        assertTrue(line > 0 && first > 0, "\"$text\" has ink")
        return line - first
    }

    @Test
    fun cardTextIsNeverClippedByTheCardShape() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val app = app(only = listOf(HomeSection.JumpBackIn))
            runDesktopComposeUiTest(W * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { HomePage(app) } }
                until("Jump Back In's cards") { exists("ILLIT") && exists("Haiai, homs") }
                repeat(20) { frames(50); Thread.sleep(30) } // covers decode off the clock
                shot("home-cards-$mode")
                // Hovered: the cell's state layer shows, and still nothing of the words is cut.
                onNodeWithText("Riria.", useUnmergedTree = true).performMouseInput { moveTo(center) }
                frames(400)
                shot("home-cards-hover-text-$mode")
                for (artist in listOf("ILLIT", "Haiai, homs", "Riria.")) {
                    assertTrue(firstLetterShortfall(artist) <= 1, "the first letter of \"$artist\" is drawn whole ($mode)")
                }
            }
        }
    }

    @Test
    fun hoverMorphsTheCoverAndItsClickPlays() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val app = app(only = listOf(HomeSection.JumpBackIn))
            runDesktopComposeUiTest(W * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { HomePage(app) } }
                until("Jump Back In's cards") { exists("QUIZ") }
                repeat(20) { frames(50); Thread.sleep(30) }
                val cover = onNodeWithTag(HomeTags.cover("subsonic:album:al-0000"), useUnmergedTree = true)
                val box = cover.fetchSemanticsNode().boundsInRoot
                // Top-start of the backdrop: inside the Bun at rest, outside the Triangle once hovered.
                fun corner() = image().getRGB((box.left + box.width * 0.16f).toInt(), (box.top + box.height * 0.14f).toInt())
                val rest = corner()
                val page = image().getRGB((box.left - 4 * SCALE).toInt(), (box.top + box.height * 0.14f).toInt())
                assertTrue(dist(rest, page) > 30, "at rest the Bun fills the corner")
                cover.performMouseInput { moveTo(center) }
                frames(80)
                shot("home-cover-hover-mid-$mode")
                frames(600)
                shot("home-cover-hover-$mode")
                // The cell's hover layer reaches 6 dp past the cell: what's behind the Triangle, beside the cover.
                val layer = image().getRGB((box.left - 3 * SCALE).toInt(), (box.top + box.height * 0.14f).toInt())
                assertTrue(dist(corner(), layer) < 24, "hovered, the shape is the Triangle ($mode)")
                // No play key anywhere: the cover is the key.
                assertTrue(
                    runCatching { onNodeWithTag("cell.play.subsonic:album:al-0000", useUnmergedTree = true).fetchSemanticsNode() }.isFailure,
                    "no play key",
                )
                cover.performMouseInput { press(); release() }
                until("the album plays") { app.player.state.value.current?.id == "al-0000-1" }
                assertEquals(Route.Home, app.nav.current, "a click on the cover plays, it doesn't open")
                // The pointer gone (onto another card), the Bun comes back.
                onNodeWithText("ILLIT", useUnmergedTree = true).performMouseInput { moveTo(center) }
                frames(600)
                assertTrue(dist(corner(), rest) < 30, "the Bun again")
                // The words open the album.
                onNodeWithText("QUIZ", useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
                frames(300)
                assertEquals(Route.Album("al-0000", DesktopSource.SUBSONIC), app.nav.current)
            }
        }
    }

    /** All of Home (Activities, Jump Back In, Recently Added, Recently Played, …) for the eye, light and dark. */
    @Test
    fun wholeHomeShots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val app = app()
            runDesktopComposeUiTest(W * SCALE.toInt(), H_ALL * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { HomePage(app) } }
                until("Home's sections") { runCatching { onAllNodesWithText("ILLIT", useUnmergedTree = true).fetchSemanticsNodes().size >= 2 }.getOrDefault(false) }
                repeat(30) { frames(50); Thread.sleep(30) }
                shot("home-all-$mode")
            }
        }
    }

    @Test
    fun libraryGridShots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val app = app()
            runDesktopComposeUiTest(W * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { LibraryPage(app) } }
                until("Library's grid") { exists("ILLIT") }
                repeat(20) { frames(50); Thread.sleep(30) }
                onNodeWithText("Haiai, homs", useUnmergedTree = true).performMouseInput { moveTo(center + Offset(0f, -60f * SCALE)) }
                frames(600)
                shot("library-grid-hover-$mode")
                for (artist in listOf("ILLIT", "Haiai, homs")) assertTrue(firstLetterShortfall(artist) <= 1, "\"$artist\" whole in Library ($mode)")
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1280
        const val H = 900
        const val H_ALL = 1800
        const val SEED = 0xFF4A5C9A.toInt()
        const val NOW = 1_797_000_000_000L
        val LOOKS = listOf(
            "QUIZ" to "Haiai, homs",
            "MAMIHLAPINATAPAI" to "ILLIT",
            "Meet You Again" to "Unflirt",
            "記録" to "Riria.",
            "300 dreams" to "After",
            "Detour" to "Kim Petras",
            "BETWEEN 1&2" to "TWICE",
            "Sayonara Wild Hearts" to "Daniel Olsén, Jonathan Eng",
        )
    }
}
