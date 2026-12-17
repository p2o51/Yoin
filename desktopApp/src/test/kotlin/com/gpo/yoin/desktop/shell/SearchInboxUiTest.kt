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
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.searchFromInbox
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.LibraryFilter
import com.gpo.yoin.desktop.pages.SearchPage
import com.gpo.yoin.desktop.pages.SearchTags
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.inbox.image.OcrLine
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * YOI-97: the Inbox is searched with everything else. Search lists what the Inbox keeps that holds the query — a
 * screenshot by the words read in it (the line lit), a song by its name — and a hit opens the Inbox on it; the picture's
 * own field hands its words to Search. PNGs into -Dyoin.shots (build/ui-shots).
 */
@OptIn(ExperimentalTestApi::class)
class SearchInboxUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private val now = System.currentTimeMillis()
    private val lines = listOf("On repeat all week:", "《Night Ferry》 by Kiri Ono", "from Harbor Lights. Put it on", "for the late bus home.")
    private val pictureFile = File.createTempFile("yoin-inbox-shot", ".png").also { file ->
        val img = BufferedImage(360, 520, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0xF4EFE6)
        g.fillRect(0, 0, 360, 520)
        g.color = Color(0x2B2B2B)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 20)
        lines.forEachIndexed { i, l -> g.drawString(l, 24, 60 + i * 36) }
        g.dispose()
        ImageIO.write(img, "png", file)
        file.deleteOnExit()
    }
    private val picture = InboxEntryRecord(
        id = "shot", kind = InboxEntries.KIND_IMAGE, title = "", artist = "", addedAt = now,
        image = InboxImageRecord(
            pictureFile.toURI().toString(), 360, 520, "shot", screenshot = true, textState = InboxImageRecord.TEXT_READ,
            lines = lines.map { OcrLine(it, 0, 0, 100, 10) },
        ),
    )
    private val song = InboxEntryRecord(id = "ferry", kind = InboxEntries.KIND_SONG, title = "Night Ferry (Live)", artist = "Kiri Ono", addedAt = now - 60_000)
    private val store = LocalStore(null).also { s ->
        s.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://127.0.0.1:9", "demo", createdAt = 1L)),
                activeAccountId = "nav",
                inbox = listOf(picture, song),
            )
        }
    }
    private val app = YoinApp(store, InMemorySecretStore(), NoTokens, FakeDesktopPlayer())

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
    }

    @Composable
    private fun Harness(dark: Boolean) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    SearchPage(app, ShellLayout.compute(W, false, false))
                }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 400) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(5)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, timeoutMs: Long = 8_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for $what")
            frames(100)
        }
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    @Test
    fun aPictureIsFoundByItsWords_andOpensInTheInbox() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            app.inboxReveal = null
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                // What a picture's field hands over: Search, searching the words (blank words do nothing).
                assertFalse(app.searchFromInbox("   "))
                assertTrue(app.searchFromInbox(" late bus "))
                assertEquals(Route.Search("late bus"), app.nav.current)
                setContent { Harness(dark) }
                // Nothing in the library has it, the Inbox does: no "No results", the Inbox's section with the line lit.
                until("the Inbox's hit") { exists(SearchTags.inboxHit(picture.id)) }
                assertFalse(exists(SearchTags.inboxHit(song.id)), "the song doesn't hold it")
                assertTrue(onAllNodes(hasText("No results", substring = true)).fetchSemanticsNodes().isEmpty())
                // The line holding the words, under the name (no label saying so).
                assertTrue(onAllNodes(hasText("the late bus home", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
                assertTrue(onAllNodes(hasText("In the picture")).fetchSemanticsNodes().isEmpty())
                frames(600)
                shoot("search-inbox-words-$mode")
                // A name finds the picture by its words and the song by its title.
                app.search("night ferry")
                until("both") { exists(SearchTags.inboxHit(song.id)) && exists(SearchTags.inboxHit(picture.id)) }
                frames(600)
                shoot("search-inbox-both-$mode")
                // A hit opens the Library full screen on the Inbox, the entry opened there.
                onNodeWithTag(SearchTags.inboxHit(song.id), useUnmergedTree = true).performClick()
                until("the Inbox") { app.nav.libraryFullScreen && app.inboxReveal == song.id }
                assertEquals(LibraryFilter.INBOX.name, app.store.data.value.settings.libraryFilter)
            }
        }
    }

    private companion object {
        const val W = 1280f
        const val H = 900
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
    }
}
