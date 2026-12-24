package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxHttp
import com.gpo.yoin.desktop.data.InboxHttpReply
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.InboxImageSongRecord
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.pages.InboxPane
import com.gpo.yoin.desktop.pages.InboxTags
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Inbox's field and an opened picture's search: the last hits stay while the next ones load, a server out of reach is
 * said (not "No results"), what opens under the field opens at the desktop's pace, and a field being typed in says so.
 */
@OptIn(ExperimentalTestApi::class)
class InboxSearchUiTest {
    private lateinit var home: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        home = FakeSubsonicServer().apply {
            albumCount = 1
            songsPerAlbum = 3
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide"))
        }
    }

    @AfterTest
    fun tearDown() {
        home.close()
        Locale.setDefault(savedLocale)
    }

    private object NoPages : InboxHttp {
        override suspend fun get(url: String) = InboxHttpReply(404, "")
    }

    private fun app(url: String = home.url, inbox: List<InboxEntryRecord> = emptyList()): YoinApp {
        val store = LocalStore(null)
        store.update {
            it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome", url, "demo")), activeAccountId = "nav", inbox = inbox)
        }
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        return YoinApp(
            store, secrets, NoAppleMusicTokens, FakeDesktopPlayer(), clock = { NOW }, zone = ZoneOffset.UTC,
            inboxHttp = NoPages, readClipboard = { null }, readClipboardThing = { null }, pictureText = null, pictureConverter = null,
        )
    }

    private fun inbox(app: YoinApp, block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1280, 900) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalMainWidth provides 1280f) {
                YoinDesktopTheme(0xFF6750A4.toInt(), ThemeMode.LIGHT) { Box(Modifier.fillMaxSize()) { InboxPane(app) } }
            }
        }
        until("the Inbox") { exists(InboxTags.FIELD) && app.library.value != null }
        frames(500)
        block()
    }

    private fun DesktopComposeUiTest.frames(ms: Long) {
        val end = mainClock.currentTime + ms
        while (mainClock.currentTime < end) mainClock.advanceTimeByFrame()
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) = waitUntil(what, 15_000) {
        mainClock.advanceTimeByFrame()
        ok()
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.says(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.type(text: String, tag: String = InboxTags.FIELD) = onNodeWithTag(tag, useUnmergedTree = true).performTextInput(text)

    private fun DesktopComposeUiTest.press(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    @Test
    fun theLastHitsStayWhileTypingOn() {
        val ferry = InboxTags.add("song:subsonic:al-0000-2")
        inbox(app()) {
            type("night")
            until("Night Ferry") { exists(ferry) }

            type(" f")
            frames(100) // the next search hasn't even been sent
            assertTrue(exists(ferry), "the hits stay until the new ones are in")
            frames(600)
            until("the new hits") { exists(ferry) }

            type("zzz")
            until("nothing by that name") { says("No results") }

            // Emptied: the next search starts without them.
            onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextClearance()
            frames(500)
            assertFalse(exists(InboxTags.RESULTS))
            type("slow")
            frames(100)
            assertFalse(says("No results") || exists(ferry))
        }
    }

    @Test
    fun aServerOutOfReachIsSaidAndTriedAgain() {
        FlakyServer().use { server ->
            inbox(app(server.url)) {
                type("night")
                until("an answer") { says("Couldn't reach the server") || says("No results") }
                assertTrue(says("Couldn't reach the server"), "out of reach isn't none")
                assertFalse(says("No results"))

                server.online = true
                onNodeWithText("Try again", useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
                until("found once it answers") { exists(InboxTags.add("song:subsonic:s1")) }
            }
        }
    }

    @Test
    fun aPicturesSearchSaysTheServerIsOutOfReach() {
        val name = InboxImageSongRecord(state = ImageVerdict.NotFound.code, candidateTitle = "Night Ferry")
        val image = InboxImageRecord("file:/nowhere/shot.png", 540, 1100, "hash", true, listOf(name), InboxImageRecord.TEXT_READ, songsChecked = true)
        val picture = InboxEntryRecord("p1", InboxEntries.KIND_IMAGE, "", "", addedAt = NOW - 1_000, image = image)
        inbox(app(url = "http://127.0.0.1:1", inbox = listOf(picture))) { // nobody listens there
            press(InboxTags.expand("p1"))
            until("the opened picture") { exists(InboxTags.pictureFind("p1", name.key)) }
            frames(300)
            press(InboxTags.pictureFind("p1", name.key))
            until("an answer") { says("Couldn't reach the server") || exists(InboxTags.pictureLibrary("p1")) }
            assertTrue(says("Couldn't reach the server"))
            assertTrue(says("Try again"))
            assertFalse(exists(InboxTags.pictureLibrary("p1")), "not: none found, look elsewhere")
        }
    }

    private val sticker = InboxEntryRecord("s1", InboxEntries.KIND_SONG, "Slow Tide", "Kiri Ono", addedAt = NOW - 1_000)

    @Test
    fun whatOpensUnderTheFieldIsInPlaceWithinAFewFrames() {
        inbox(app(inbox = listOf(sticker))) {
            until("the sticker") { exists(InboxTags.expand("s1")) }
            frames(800)
            fun top() = onNodeWithTag(InboxTags.expand("s1"), useUnmergedTree = true).getUnclippedBoundsInRoot().top.value
            val before = top()
            type("https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp")
            until("the offer") { exists(InboxTags.PASTE_ADD) }
            frames(150)
            val soon = top()
            frames(1_500)
            assertTrue(top() > before + 20f, "the offer pushed the scrapbook down")
            assertTrue(abs(top() - soon) < 1.5f, "still opening after 150 ms: $soon of ${top()}")
        }
    }

    @Test
    fun theArchiveKeyGoesWithThePointer() {
        inbox(app(inbox = listOf(sticker))) {
            until("the sticker") { exists(InboxTags.expand("s1")) }
            onNodeWithTag(InboxTags.expand("s1"), useUnmergedTree = true).performMouseInput { moveTo(center) }
            until("the key") { exists(InboxTags.archive("s1")) }
            frames(800)
            onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performMouseInput { moveTo(center) }
            frames(120)
            assertFalse(exists(InboxTags.archive("s1")), "still fading 120 ms after the pointer left")
        }
    }

    @Test
    fun namingASongListIsTyping() {
        val app = app()
        inbox(app) {
            type("1. Night Ferry - Kiri Ono\n2. Slow Tide - Kiri Ono\n3. Yellow - Coldplay")
            until("the split offer") { exists(InboxTags.PASTE_ADD) }
            frames(500)
            press(InboxTags.PASTE_ADD)
            until("the list") { exists(InboxTags.TEXT_LIST_NAME) }
            frames(900)
            type("!", InboxTags.TEXT_LIST_NAME)
            frames(100)
            assertTrue(app.typing, "Space and the arrows belong to the name")

            onNodeWithText("Cancel", useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
            until("the card gone") { !exists(InboxTags.TEXT_LIST_NAME) }
            frames(100)
            assertFalse(app.typing, "the player's again")
        }
    }

    /** A Subsonic server that hangs up on everything until [online], then finds one song. */
    private class FlakyServer : AutoCloseable {
        @Volatile
        var online = false
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url: String get() = "http://127.0.0.1:${server.address.port}"

        init {
            server.createContext("/rest/") { ex ->
                if (!online) {
                    ex.close()
                    return@createContext
                }
                val found = if ("search3" in ex.requestURI.path) {
                    ""","searchResult3":{"song":[{"id":"s1","title":"Night Ferry","artist":"Kiri Ono","album":"Harbor Lights","isDir":false,"duration":200}]}"""
                } else {
                    ""
                }
                val body = """{"subsonic-response":{"status":"ok","version":"1.16.1"$found}}""".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.start()
        }

        override fun close() = server.stop(0)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
