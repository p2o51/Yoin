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
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.DesktopOs
import com.gpo.yoin.desktop.app.ScoreBadge
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.PageTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.desktop.offline.DesktopDownloads
import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * D8 (owner 2026-12-16) in the whole window, light and dark, with PNGs: the album page's header at a typical
 * 1280-wide window and at the narrowest window (960), Chinese copy (`d8-5-album-bar-<width>-<theme>.png`).
 * `-Pyoin.shots=<dir>` picks the folder.
 */
@OptIn(ExperimentalTestApi::class)
class D8ShotsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 3
            songsPerAlbum = 8
            artistName = "Kiri Ono"
            looks["al-0000"] = FakeSubsonicServer.AlbumLook(
                "Harbor Lights at Night (Deluxe Edition)", "Kiri Ono",
                listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights", "Postcards", "Low Sun", "Pier"),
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

    private fun app(panel: Boolean = false, albumTipShown: Boolean = true): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav") }
        store.settings { it.copy(volume = 0f, albumTipShown = albumTipShown, libraryTipShown = true, panelOpen = panel) }
        // As a real Navidrome album looks: your score and a review, and Download (songs kept on this computer).
        store.setAlbumRating("nav", "subsonic", "al-0000", 9.2f, now = NOW)
        store.setAlbumReview("nav", "subsonic", "al-0000", "Late-night ferry songs; the B-side is the reason to stay.", now = NOW)
        val dir = Files.createTempDirectory("d8-shots")
        val downloads = DesktopDownloads(dir.resolve("Downloads"), dir.resolve("cache/audio"), saveDelayMs = 0)
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), downloads = downloads, clock = { NOW }, zone = ZoneOffset.UTC)
    }

    private val harbor = LibraryItem("al-0000", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", subtitle = "Kiri Ono")

    @Composable
    private fun Theme(dark: Boolean, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) { content() }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 300) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(16)
            Thread.sleep(4)
            t += 16
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(300) {
            if (ok()) return
            frames(48)
            Thread.sleep(15)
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

    private fun shot(name: String, test: DesktopComposeUiTest) =
        ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))

    @Test
    fun albumHeaderAtTypicalAndNarrowWidths() {
        for ((width, panel) in listOf(1280 to false, 1280 to true, 960 to false)) {
            for (dark in listOf(false, true)) {
                val app = app(panel)
                val mode = if (dark) "dark" else "light"
                val name = if (panel) "$width-panel" else "$width"
                runDesktopComposeUiTest((width * SCALE).toInt(), (H * SCALE).toInt()) {
                    mainClock.autoAdvance = false
                    setContent { Theme(dark) { YoinShell(app) } }
                    app.open(harbor)
                    until("the album's songs") { exists(PageTags.row(0)) && exists(PageTags.TITLE) }
                    frames(900)
                    shot("d8-5-album-bar-$name-$mode", this)
                    if (width == 1280 && !panel) {
                        // ⋯: the scrapbook first, then the album's actions (Download among them); no Play / Shuffle.
                        onNodeWithTag(PageTags.MORE, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
                        until("the menu") { exists(MenuTags.MENU) }
                        frames(600)
                        assertTrue(exists(MenuTags.row("打开剪贴簿")) && exists(MenuTags.row("下载")), "scrapbook and Download in ⋯")
                        assertTrue(!exists(MenuTags.row("播放")), "Play is beside ⋯, not in it")
                        shot("d8-5-album-more-menu-$mode", this)
                    }
                }
            }
        }
    }

    /** D8 item 1 on the Mac: the rating toast is the score badge and the song's title. */
    @Test
    fun ratingToastIsTheBadgeAndTheTitle() {
        for (dark in listOf(false, true)) {
            val app = app()
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Theme(dark) { YoinShell(app) } }
                app.open(harbor)
                until("the album's songs") { exists(PageTags.row(0)) }
                app.showSnack("Night Ferry", badge = ScoreBadge(8.6f))
                until("the toast") { exists(ToastTags.BADGE) }
                frames(700)
                shot("d8-1-mac-rating-toast-$mode", this)
            }
        }
    }

    /** One-time 3-second bottom pill hint on the desktop album page (Android `AlbumDesktopHint` parity). */
    @Test
    fun albumOneTimeHintShowsForThreeSecondsAndNeverRepeats() {
        val cases = listOf(
            Locale.SIMPLIFIED_CHINESE to if (DesktopOs.isMac) "轻点以查看剪贴簿，双击以播放，辅助点按以查看更多" else "轻点以查看剪贴簿，双击以播放，右键点按以查看更多",
            Locale.ENGLISH to if (DesktopOs.isMac) "Click to open the scrapbook, double-click to play, secondary-click for more" else "Click to open the scrapbook, double-click to play, right-click for more",
        )
        for ((locale, expectedCopy) in cases) {
            Locale.setDefault(locale)
            val app = app(albumTipShown = false)
            runDesktopComposeUiTest((1280 * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Theme(dark = false) { YoinShell(app) } }
                app.open(harbor)
                until("the album's songs and one-time hint") { exists(PageTags.row(0)) && exists(PageTags.HINT) }
                assertTrue(app.store.data.value.settings.albumTipShown, "opening the first album marks albumTipShown")
                assertEquals(expectedCopy, texts(PageTags.HINT))
                // Still visible well inside the 3-second window, then disappears automatically after 3,000 ms.
                frames(1_000)
                assertTrue(exists(PageTags.HINT), "hint remains visible before 3 s")
                mainClock.advanceTimeBy(2_500)
                frames(500)
                assertFalse(exists(PageTags.HINT), "hint auto-dismisses after 3 s")

                // Re-opening the album must not show the hint again.
                app.nav.back()
                frames(300)
                app.open(harbor)
                until("re-opened album songs") { exists(PageTags.row(0)) }
                frames(1_000)
                assertFalse(exists(PageTags.HINT), "hint never repeats on re-opening an album")
            }
        }
    }

    companion object {
        const val H = 800
        const val SCALE = 1f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
    }
}
