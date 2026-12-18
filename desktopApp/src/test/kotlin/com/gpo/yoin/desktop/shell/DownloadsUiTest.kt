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
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.offline.AudioFetcher
import com.gpo.yoin.desktop.offline.DesktopDownloads
import com.gpo.yoin.desktop.offline.DownloadTags
import com.gpo.yoin.desktop.offline.OfflineCollection
import com.gpo.yoin.desktop.offline.OfflineStatus
import com.gpo.yoin.desktop.offline.downloadAccount
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.pages.LibraryFilter
import com.gpo.yoin.desktop.pages.LibraryPage
import com.gpo.yoin.desktop.pages.LibraryTags
import com.gpo.yoin.desktop.pages.PageTags
import com.gpo.yoin.desktop.pages.SettingsPage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.MacStreams
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.delay

/**
 * Downloads in the real composables, light and dark, with PNGs (`-Pyoin.shots=<dir>`): the album page's Download key
 * (the ring while the songs come down, the tick once they're here, the rows' marks), the album menu's Remove download,
 * Library › Downloaded, and Settings › Downloads and storage with Remove all (asks first). The songs come from an
 * in-test fetcher (no server, no network): one of them holds until the test lets it go, to show the progress.
 */
@OptIn(ExperimentalTestApi::class)
class DownloadsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private lateinit var dir: Path
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        dir = Files.createTempDirectory("yoin-dl-ui")
        subsonic = FakeSubsonicServer().apply {
            albumCount = 2
            songsPerAlbum = 5
            covers = true
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights"), """"year":2021""")
            looks["al-0001"] = FakeSubsonicServer.AlbumLook("Low Tide", "Kiri Ono", listOf("Tidepools", "Static", "Gull", "Shoal", "Brine"), """"year":2023""")
        }
    }

    @AfterTest
    fun tearDown() {
        subsonic.close()
        dir.toFile().deleteRecursively()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    /** Writes a few bytes per song; [held] songs report 40 % and wait for [release]. */
    private class Fetcher(val held: Set<String>) : AudioFetcher {
        val release = CountDownLatch(1)
        override suspend fun fetch(url: String, dest: Path, onProgress: (bytes: Long, total: Long?) -> Unit): String? {
            val id = url.substringAfter("id=").substringBefore('&')
            if (id in held) {
                onProgress(4L * 1024 * 1024, 10L * 1024 * 1024)
                while (!release.await(20, TimeUnit.MILLISECONDS)) delay(10)
            }
            val bytes = ByteArray(3 * 1024 * 1024 + id.length * 997)
            Files.write(dest, bytes)
            onProgress(bytes.size.toLong(), bytes.size.toLong())
            return "audio/mpeg"
        }
    }

    private fun app(fetcher: AudioFetcher, sub: String): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav") }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true, libraryTipShown = true, libraryFilter = "ALBUMS") }
        val downloads = DesktopDownloads(dir.resolve("$sub/Downloads"), dir.resolve("$sub/cache/audio"), fetcher, playable = MacStreams::avPlayable, saveDelayMs = 0)
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), downloads = downloads, clock = { NOW })
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(Modifier.fillMaxSize().padding(8.dp).clip(YoinShapeTokens.ExtraLarge).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { page() }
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
        repeat(250) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.click(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    private fun DesktopComposeUiTest.clickText(text: String) =
        onNodeWithText(text, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    private fun DesktopComposeUiTest.hasText(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private val albumKey = OfflineCollection.keyOf(OfflineCollection.Kind.ALBUM, "al-0000")

    @Test
    fun albumKeyLibraryAndSettings() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val fetcher = Fetcher(held = setOf("al-0000-3"))
            val app = app(fetcher, mode)
            fun status() = app.downloads.libraryOf("nav").statusOf(albumKey)
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { AlbumPage(app, Route.Album("al-0000", DesktopSource.SUBSONIC)) } }
                until("the songs") { exists(PageTags.row(4)) }
                until("a Navidrome account") { app.downloadAccount() == "nav" }
                frames(600)
                // D8: no key before a download (Download is in ⋯), so the header keeps to the score, Play, Shuffle, ⋯.
                assertTrue(!exists(DownloadTags.KEY))
                shot("download-album-$mode", this)

                // ⋯ › Download: the songs come down, one holds at 40 %: the key's ring and "Downloading 4 of 5".
                click(PageTags.MORE)
                until("the menu's Download") { exists(MenuTags.row("Download")) }
                click(MenuTags.row("Download"))
                until("four of five") { (status() as? OfflineStatus.Downloading)?.done == 4 }
                until("the toast") { hasText("Downloading 5 songs") }
                frames(600)
                shot("download-album-progress-$mode", this)

                // Done: the tick on the key and on every row.
                fetcher.release.countDown()
                until("downloaded") { status() == OfflineStatus.Downloaded }
                frames(700)
                assertTrue(exists(DownloadTags.KEY))
                assertEquals(5, onAllNodesWithContentDescription("Downloaded", useUnmergedTree = true).fetchSemanticsNodes().size, "a tick on every row")
                shot("download-album-done-$mode", this)

                // The album menu (⋯) has Remove download.
                click(PageTags.MORE)
                until("the menu") { hasText("Remove download") }
                frames(500)
                shot("download-album-menu-$mode", this)
                clickText("Remove download")
                until("removed") { status() == OfflineStatus.None }
                frames(500)
                assertTrue(app.downloads.index.value.songs.isEmpty())
                assertTrue(app.toasts.any { it.text == "Download removed" })

                // Download it again for the views below (and a second album through its menu's row).
                until("the key gone with the download") { !exists(DownloadTags.KEY) }
                click(PageTags.MORE)
                until("the menu's Download again") { exists(MenuTags.row("Download")) }
                click(MenuTags.row("Download"))
                until("downloaded again") { status() == OfflineStatus.Downloaded }
            }
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                app.toasts.clear() // the album page's notices; keep each shot to its own
                setContent { Harness(app, dark) { LibraryPage(app) } }
                until("the Downloaded chip") { exists(LibraryTags.chip(LibraryFilter.DOWNLOADED)) }
                click(LibraryTags.chip(LibraryFilter.DOWNLOADED))
                until("the downloads") { exists(DownloadTags.row(albumKey)) }
                frames(800)
                assertTrue(hasText("Harbor Lights") && hasText("5 tracks"))
                shot("download-library-$mode", this)
                // Double-click plays it from disk.
                onNodeWithTag(DownloadTags.row(albumKey), useUnmergedTree = true).performMouseInput { doubleClick(center) }
                until("playing") { app.playback.value.current?.id == "al-0000-1" }
            }
            runDesktopComposeUiTest((W * SCALE).toInt(), (TALL * SCALE).toInt()) {
                mainClock.autoAdvance = false
                app.toasts.clear() // the album page's notices; keep each shot to its own
                setContent { Harness(app, dark) { SettingsPage(app) } }
                until("Downloads and storage") { exists(DownloadTags.SETTINGS) && hasText("Downloads and storage") }
                frames(800)
                shot("download-settings-$mode", this)
                click(DownloadTags.quality("192"))
                frames(300)
                assertEquals("192", app.downloads.settings.quality)
                click(DownloadTags.cacheSize(1024))
                frames(300)
                assertEquals(1024, app.downloads.settings.cacheLimitMb)
                click(DownloadTags.REMOVE_ALL)
                until("asks first") { hasText("Remove all downloads?") }
                frames(600)
                shot("download-settings-remove-all-$mode", this)
                clickText("Remove")
                until("all gone") { app.downloads.index.value.songs.isEmpty() }
                frames(500)
                assertTrue(hasText("Nothing downloaded yet"))
            }
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                app.toasts.clear() // the album page's notices; keep each shot to its own
                setContent { Harness(app, dark) { LibraryPage(app) } }
                until("the empty Downloaded view") { exists(DownloadTags.EMPTY) }
                frames(600)
                shot("download-library-empty-$mode", this)
            }
            app.shutdown()
        }
    }

    private companion object {
        const val W = 1280
        const val H = 820
        const val TALL = 1700
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
    }
}
