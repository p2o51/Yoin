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
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.InboxAudio
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxHttp
import com.gpo.yoin.desktop.data.InboxHttpReply
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.InboxPane
import com.gpo.yoin.desktop.pages.InboxTags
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
import kotlin.test.assertTrue

/**
 * Inbox phase 2 in the real composables, light and dark, with PNGs: Paste link (a Spotify link read from its page, through
 * a fake HTTP), a Navidrome public share typed in (kept with its own audio, played at once), a song list split from
 * pasted text (picked, swapped, saved), a search hit looked for in a second account and put in that account's library,
 * and the unlimited Inbox's Archived with Back to Inbox. Fakes only: two fake Subsonic servers, a fake HTTP.
 */
@OptIn(ExperimentalTestApi::class)
class InboxPhase2UiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var home: FakeSubsonicServer
    private lateinit var friend: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        InboxEntries.unlimited = true
        home = FakeSubsonicServer().apply {
            albumCount = 2
            songsPerAlbum = 4
            artistName = "Kiri Ono"
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns"))
            looks["al-0001"] = FakeSubsonicServer.AlbumLook("Low Tide", "Kiri Ono", listOf("Tidepools", "Static", "Gull", "Shoal"))
        }
        friend = FakeSubsonicServer().apply {
            albumCount = 1
            songsPerAlbum = 3
            artistName = "Kiri Ono"
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights (Live)", "Kiri Ono", listOf("Night Ferry", "Encore", "Outro"))
        }
    }

    @AfterTest
    fun tearDown() {
        InboxEntries.unlimited = false
        home.close()
        friend.close()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private val share = "https://friends.example.org/share/AbC123xyz0"
    private val track = "https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp"

    /** Public pages as a fake: Spotify's track page and a friend's Navidrome share of two songs on two albums. */
    private object Pages : InboxHttp {
        override suspend fun get(url: String): InboxHttpReply = when (url) {
            "https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp" -> InboxHttpReply(
                200,
                """<html><head><meta property="og:title" content="Mr. Brightside"/><meta property="og:description" content="The Killers · Hot Fuss · Song · 2004"/>""" +
                    """<meta name="music:musician_description" content="The Killers"/><meta name="music:duration" content="222"/></head></html>""",
            )
            "https://friends.example.org/share/AbC123xyz0" -> InboxHttpReply(
                200,
                """<html><head><meta property="og:title" content="Weekend"></head><body><script>
                window.__APP_CONFIG__ = "{\"version\":\"0.47.0\",\"shareInfo\":{\"id\":\"AbC123xyz0\",\"description\":\"Weekend\",\"downloadable\":false,\"tracks\":[{\"id\":\"t1\",\"title\":\"Yellow\",\"artist\":\"Coldplay\",\"album\":\"Parachutes\",\"duration\":266},{\"id\":\"t2\",\"title\":\"Clocks\",\"artist\":\"Coldplay\",\"album\":\"A Rush of Blood\",\"duration\":307}]}}"
                </script></body></html>""",
            )
            else -> InboxHttpReply(404, "")
        }
    }

    private fun app(): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply {
            put("nav", SubsonicSecret("token", "salt").encode())
            put("friend", SubsonicSecret("token", "salt").encode())
        }
        store.update {
            it.copy(
                accounts = listOf(
                    Account("nav", AccountKind.SUBSONIC, "Navidrome · home", home.url, "demo"),
                    Account("friend", AccountKind.SUBSONIC, "Navidrome · studio", friend.url, "demo"),
                ),
                activeAccountId = "nav",
            )
        }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true, libraryTipShown = true, inboxArchiveNoteSeen = true) }
        return YoinApp(
            store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), clock = { NOW }, zone = ZoneOffset.UTC,
            inboxHttp = Pages, readClipboard = { "Listen to this $track?si=abc" }, readClipboardThing = { null },
        )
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
        repeat(200) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.click(tag: String) =
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }

    private fun DesktopComposeUiTest.hasText(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.type(text: String) {
        onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextClearance()
        onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextInput(text)
    }

    @Test
    fun pasteShareTextListAccountsAndArchive() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            friend.writes.clear()
            val app = app()
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { InboxPane(app) } }
                until("the Inbox") { exists(InboxTags.FIELD) }

                // Paste link: the clipboard's Spotify link, read from its page.
                click(InboxTags.PASTE)
                until("the link kept") { app.store.data.value.inbox.any { it.title == "Mr. Brightside" } }
                val link = app.store.data.value.inbox.single { it.title == "Mr. Brightside" }
                assertEquals("The Killers", link.artist)
                assertEquals(InboxEntries.ORIGIN_LINK, link.origin)
                assertEquals(track, link.linkUrl)

                // A friend's Navidrome share typed into the field: Add keeps it with its own audio.
                type(share)
                until("the share offer") { exists(InboxTags.PASTE_ADD) }
                frames(400)
                shot("inbox-paste-offer-$mode", this)
                click(InboxTags.PASTE_ADD)
                until("the share kept") { app.store.data.value.inbox.any { it.origin == InboxEntries.ORIGIN_SHARED } }
                val shared = app.store.data.value.inbox.single { it.origin == InboxEntries.ORIGIN_SHARED }
                assertEquals(InboxEntries.KIND_PLAYLIST, shared.kind)
                assertEquals("Weekend", shared.title)
                assertEquals(2, shared.songs.size)

                // Text split into a song list: confirm (one unpicked, one swapped), Save keeps it as a playlist from text.
                type("1. Night Ferry - Kiri Ono\n2. Kiri Ono - Slow Tide\n3. Yellow - Coldplay")
                until("the split offer") { exists(InboxTags.PASTE_ADD) }
                click(InboxTags.PASTE_ADD)
                until("the song list") { exists(InboxTags.TEXT_LIST) }
                frames(900) // the card has finished opening: its rows are where they'll be clicked
                click(InboxTags.textSong(2))
                click(InboxTags.textSwap(1))
                frames(500)
                shot("inbox-textlist-$mode", this)
                click(InboxTags.TEXT_LIST_SAVE)
                until("the list kept") { app.store.data.value.inbox.any { it.origin == InboxEntries.ORIGIN_TEXT } }
                val text = app.store.data.value.inbox.single { it.origin == InboxEntries.ORIGIN_TEXT }
                assertEquals(2, text.songs.size, "the third was unpicked")
                assertEquals("Night Ferry", text.songs[0].title)
                assertEquals(setOf("Kiri Ono", "Slow Tide"), setOf(text.songs[1].title, text.songs[1].artist))

                // A search hit, then In your accounts: found in the studio account too, and put in its library there.
                type("Night Ferry")
                until("the hits") { exists(InboxTags.add("song:subsonic:al-0000-2")) }
                click(InboxTags.add("song:subsonic:al-0000-2"))
                until("added") { app.store.data.value.inbox.any { it.origin == InboxEntries.ORIGIN_SEARCHED } }
                val searched = app.store.data.value.inbox.single { it.origin == InboxEntries.ORIGIN_SEARCHED }
                onNodeWithTag(InboxTags.FIELD, useUnmergedTree = true).performTextClearance()
                until("the row's accounts key") { exists(InboxTags.expand(searched.id)) }
                click(InboxTags.expand(searched.id))
                until("found in the studio account") { app.store.data.value.inbox.single { it.id == searched.id }.matches["friend"]?.mediaId == "al-0000-1" }
                until("its Add to Library") { exists(InboxTags.matchLibrary(searched.id, "friend")) }
                frames(600)
                shot("inbox-accounts-$mode", this)
                click(InboxTags.matchLibrary(searched.id, "friend"))
                until("starred on the studio server") { friend.writes.any { it.endpoint == "star" && it.id == "al-0000-1" } }
                until("In Library there") { app.store.data.value.inbox.single { it.id == searched.id }.matches["friend"]?.inLibrary == true }
                click(InboxTags.expand(searched.id))
                frames(400)

                // The share plays its own audio at once, under Inbox ids (never scrobbled to a server).
                click(InboxTags.play(shared.id))
                until("playing the share") { app.player.state.value.current?.id?.let(InboxAudio::isInbox) == true }
                assertEquals("https://friends.example.org/share/s/t1", app.player.state.value.current?.streamUrl)
                frames(400)
                shot("inbox-phase2-$mode", this)

                // The unlimited Inbox keeps what's archived, under Archived, searchable, Back to Inbox.
                onNodeWithTag(InboxTags.row(link.id), useUnmergedTree = true).performMouseInput { moveTo(center) }
                until("Archive on hover") { exists(InboxTags.archive(link.id)) }
                click(InboxTags.archive(link.id))
                until("Archived") { exists(InboxTags.ARCHIVED) && exists(InboxTags.unarchive(link.id)) }
                assertEquals(link.id, InboxEntries.archived(app.store.data.value.inbox).single().id)
                frames(600)
                shot("inbox-archived-$mode", this)
                onNodeWithTag(InboxTags.ARCHIVED_SEARCH, useUnmergedTree = true).performTextInput("coldplay")
                until("nothing archived matches") { hasText("Nothing archived matches") }
                onNodeWithTag(InboxTags.ARCHIVED_SEARCH, useUnmergedTree = true).performTextClearance()
                until("back") { exists(InboxTags.unarchive(link.id)) }
                click(InboxTags.unarchive(link.id))
                until("listed again") { InboxEntries.listed(app.store.data.value.inbox).any { it.id == link.id } }
            }
        }
    }

    private companion object {
        const val W = 1280
        const val H = 900
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L
    }
}
