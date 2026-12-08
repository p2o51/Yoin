package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.DetailCache
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.pages.PageTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YOI-61 phase 2 in the real composables: an album page draws its head from the item it was opened from before the
 * server answers, a page read once (or rested on) opens with its songs in its first frame, and Back / Forward bring a
 * page back where it was scrolled to (the shell's per-place saved state).
 */
@OptIn(ExperimentalTestApi::class)
class DetailPagesUiTest {
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 3
            songsPerAlbum = 40
            artistName = "Kiri Ono"
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono")
        }
    }

    @AfterTest
    fun tearDown() {
        subsonic.albumGate?.countDown()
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
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav") }
        store.settings { it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true) }
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC)
    }

    private val harbor = LibraryItem("al-0000", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", subtitle = "Kiri Ono")

    @Composable
    private fun Theme(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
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

    private fun DesktopComposeUiTest.text(tag: String): String =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().let { n ->
            buildList {
                fun walk(x: SemanticsNode) {
                    x.config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
                    x.children.forEach(::walk)
                }
                walk(n)
            }.joinToString(" | ")
        }

    /** The first song row the list has composed (it composes only what's on screen). */
    private fun DesktopComposeUiTest.firstRow(): Int = (0 until 40).first { exists(PageTags.row(it)) }

    @Test
    fun theHeadDrawsAtOnceAndAPageReadOnceOpensWithItsSongs() {
        val app = app()
        val gate = CountDownLatch(1)
        subsonic.albumGate = gate
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            var shown by mutableStateOf(true)
            app.open(harbor)
            setContent {
                Theme {
                    CompositionLocalProvider(LocalMainWidth provides W.toFloat()) {
                        if (shown) AlbumPage(app, app.nav.current as Route.Album)
                    }
                }
            }
            frames(48)
            // The server hasn't answered: the head is there (from the card), the songs aren't.
            assertTrue("Harbor Lights" in text(PageTags.TITLE), text(PageTags.TITLE))
            assertFalse(exists(PageTags.row(0)))
            gate.countDown()
            until("the songs") { exists(PageTags.row(0)) }
            assertEquals(listOf("al-0000"), subsonic.albumCalls.toList())

            // Away and back (Back / Forward, a second click): the songs are in the page's first frame, no new read.
            shown = false
            frames(48)
            shown = true
            mainClock.advanceTimeByFrame()
            assertTrue(exists(PageTags.row(0)), "the kept page draws whole in its first frame")
            assertEquals(1, subsonic.albumCalls.size)
        }
    }

    @Test
    fun restingOnACardReadsItsPageBeforeTheClick() {
        val app = app()
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Theme { CompositionLocalProvider(LocalMainWidth provides W.toFloat()) { Box(Modifier.fillMaxSize()) } } }
            app.hoverPrefetch.enter(harbor)
            until("the hover read") { app.details.peek<Any>(DetailCache.Key(ItemKind.ALBUM, "al-0000")) != null }
            assertEquals(listOf("al-0000"), subsonic.albumCalls.toList())
            app.open(harbor)
            setContent { Theme { CompositionLocalProvider(LocalMainWidth provides W.toFloat()) { AlbumPage(app, app.nav.current as Route.Album) } } }
            mainClock.advanceTimeByFrame()
            assertTrue(exists(PageTags.row(0)), "the click draws the songs at once")
            assertEquals(1, subsonic.albumCalls.size, "the click used the hover's read")
        }
    }

    @Test
    fun backAndForwardComeBackWhereThePageWasScrolled() {
        val app = app()
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Theme { YoinShell(app) } }
            app.open(harbor)
            until("the songs") { exists(PageTags.row(0)) }
            onNode(hasScrollToIndexAction() and hasAnyDescendant(hasTestTag(PageTags.row(0))), useUnmergedTree = true).performScrollToIndex(20)
            until("scrolled") { firstRow() > 3 }
            frames(200)
            val scrolled = firstRow()
            app.nav.back()
            until("Home") { !exists(PageTags.TITLE) }
            app.nav.forward()
            mainClock.advanceTimeByFrame()
            assertEquals(scrolled, firstRow(), "Forward lands where the list was")

            // Opening the same album anew (not through the history) starts at the top, as a browser does.
            app.nav.back()
            until("Home again") { !exists(PageTags.TITLE) }
            app.open(harbor)
            mainClock.advanceTimeByFrame()
            assertEquals(0, firstRow())
        }
    }

    companion object {
        const val W = 1280
        const val H = 820
        const val SCALE = 1f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
    }
}
