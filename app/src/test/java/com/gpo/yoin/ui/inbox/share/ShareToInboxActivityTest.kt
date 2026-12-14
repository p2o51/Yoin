package com.gpo.yoin.ui.inbox.share

import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.MainActivity
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.settings.backup.PlaylistBackupActivity
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The share sheet (YOI-46): what the shared text becomes, the sheet's states as the link is kept and read, its
 * leaving (idle after it settles, not while it reads, Done), and Open in Yoin handing the link to the app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w412dp-h915dp")
class ShareToInboxActivityTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val link: YoinMusicLink = YoinMusicLinkParser.findFirst("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!

    @After
    fun tearDown() {
        ShareToInboxActivity.testDependencies = null
    }

    private fun send(text: String? = null, subject: String? = null) = Intent(context, ShareToInboxActivity::class.java)
        .setAction(Intent.ACTION_SEND)
        .setType("text/plain")
        .apply {
            text?.let { putExtra(Intent.EXTRA_TEXT, it) }
            subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
        }

    // ── The activity ─────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_readTheTextAndTheSubject_when_shared() {
        assertEquals("Ajala\nhttps://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B", ShareToInboxActivity.sharedText(send("Ajala", "https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B")))
        assertEquals("x", ShareToInboxActivity.sharedText(send("  x ", " x")))
        assertNull(ShareToInboxActivity.sharedText(send()))
        assertNull(ShareToInboxActivity.sharedText(Intent(Intent.ACTION_VIEW)))
    }

    // Below API 30: enableYoinEdgeToEdge's display-mode request needs a display Robolectric's activities lack.
    @Config(sdk = [26])
    @Test
    fun should_keepTheShare_and_openNoApp_when_textComesIn() {
        val shared = mutableListOf<String>()
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Saving)
        ShareToInboxActivity.testDependencies = ShareToInboxActivity.Dependencies(
            share = { text -> shared += text; state },
            openKept = { _, _ -> OpenInWay.Routed },
            openText = {},
        )
        val activity = Robolectric.buildActivity(ShareToInboxActivity::class.java, send("我正在 Spotoolfy 听：${link.url}")).setup().get()

        assertEquals(listOf("我正在 Spotoolfy 听：${link.url}"), shared)
        assertFalse(activity.isFinishing)
        // The sheet only: Yoin itself isn't started.
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    // Below API 30: enableYoinEdgeToEdge's display-mode request needs a display Robolectric's activities lack.
    @Config(sdk = [26])
    @Test
    fun should_finishAtOnce_when_nothingWasShared() {
        ShareToInboxActivity.testDependencies = ShareToInboxActivity.Dependencies(
            share = { error("nothing to share") },
            openKept = { _, _ -> OpenInWay.Routed },
            openText = {},
        )
        val activity = Robolectric.buildActivity(ShareToInboxActivity::class.java, send()).setup().get()
        assertTrue(activity.isFinishing)
    }

    // ── The sheet ────────────────────────────────────────────────────────────────────────────────────

    private fun host(state: MutableStateFlow<ShareToInboxState>, onOpen: (ShareToInboxState) -> Unit = {}): () -> Boolean {
        var finished = false
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme { ShareToInboxHost(state = state, onOpen = onOpen, onFinished = { finished = true }) }
        }
        rule.mainClock.advanceTimeBy(1_000)
        return { finished }
    }

    @Test
    fun should_sayItIsSaved_whileTheLinkIsRead_and_showWhatItIsOnceRead() {
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Kept("e1", link, InboxKind.Playlist))
        val finished = host(state)

        rule.onNodeWithText("Saved to Inbox").assertIsDisplayed()
        rule.onNodeWithText("Reading the link…").assertIsDisplayed()
        rule.onNodeWithText("Spotify link").assertIsDisplayed()
        // Still reading: it stays past the idle time.
        rule.mainClock.advanceTimeBy(ShareToInboxActivity.IDLE_DISMISS_MS + 1_000)
        assertFalse(finished())

        state.value = ShareToInboxState.Kept("e1", link, InboxKind.Playlist, title = "City Pop Essentials", artist = "Spotify", resolving = false)
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("City Pop Essentials").assertIsDisplayed()
        rule.onNodeWithText("Playlist · Spotify").assertIsDisplayed()
        rule.onNodeWithText("Find it in Library › Inbox").assertIsDisplayed()
        assertFalse(finished())

        // Settled and untouched: it goes by itself.
        rule.mainClock.advanceTimeBy(ShareToInboxActivity.IDLE_DISMISS_MS + 2_000)
        assertTrue(finished())
    }

    @Test
    fun should_goAnyway_when_theReadTakesLongerThanItWaits() {
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Kept("e1", link, InboxKind.Playlist))
        val finished = host(state)
        rule.mainClock.advanceTimeBy(ShareToInboxActivity.READ_WAIT_MS + ShareToInboxActivity.IDLE_DISMISS_MS + 2_000)
        assertTrue(finished())
    }

    @Test
    fun should_sayItWillMatchLater_when_theLinkCannotBeRead() {
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Kept("e1", link, InboxKind.Playlist, resolving = false))
        host(state)
        rule.onNodeWithText("Saved to Inbox").assertIsDisplayed()
        rule.onNodeWithText("Will match later").assertIsDisplayed()
    }

    @Test
    fun should_sayItIsAlreadyThere_when_sharedAgain() {
        val state = MutableStateFlow<ShareToInboxState>(
            ShareToInboxState.Kept("e1", link, InboxKind.Playlist, title = "City Pop Essentials", resolving = false, alreadyListed = true),
        )
        host(state)
        rule.onNodeWithText("Already in your Inbox").assertIsDisplayed()
    }

    @Test
    fun should_offerSearch_when_theTextHoldsNoMusicLink() {
        val opened = mutableListOf<ShareToInboxState>()
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.NoLink("a band I heard"))
        host(state) { opened += it }
        rule.onNodeWithText("No music link found").assertIsDisplayed()
        rule.onNodeWithText("Search in Yoin").performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(listOf<ShareToInboxState>(ShareToInboxState.NoLink("a band I heard")), opened)
    }

    @Test
    fun should_openInYoin_when_asked() {
        val opened = mutableListOf<ShareToInboxState>()
        val read = ShareToInboxState.Kept(
            "e1", link, InboxKind.Playlist, title = "City Pop Essentials", resolving = false,
            metadata = MusicLinkMetadata(link.kind, "City Pop Essentials", "Spotify"),
        )
        host(MutableStateFlow(read)) { opened += it }
        rule.onNodeWithText("Open in Yoin").performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(listOf<ShareToInboxState>(read), opened)
    }

    @Test
    fun should_leave_when_done() {
        val finished = host(MutableStateFlow(ShareToInboxState.Kept("e1", link, InboxKind.Playlist, title = "City Pop Essentials", resolving = false)))
        rule.onNodeWithText("Done").performClick()
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue(finished())
    }

    // Below API 30: enableYoinEdgeToEdge's display-mode request needs a display Robolectric's activities lack.
    @Config(sdk = [26])
    @Test
    fun should_handTheLinkToYoin_and_bringItForward_when_openInYoinIsTapped() {
        val read = ShareToInboxState.Kept("e1", link, InboxKind.Playlist, title = "City Pop Essentials", resolving = false)
        val (activity, opened) = openFromSheet(read, OpenInWay.Hit(OpenInTarget.Hit("sp", "Spotify", MediaId.PROVIDER_SPOTIFY)))

        assertEquals(listOf(link to null), opened)
        assertEquals(MainActivity::class.java.name, shadowOf(activity).nextStartedActivity?.component?.className)
        assertTrue(activity.isFinishing)
    }

    // A playlist no account opens and Yoin can't read: its own app (or the browser), not a search, Yoin left behind.
    @Config(sdk = [26])
    @Test
    fun should_openTheLinkOutsideYoin_when_nothingInYoinOpensThePlaylist() {
        val read = ShareToInboxState.Kept("e1", link, InboxKind.Playlist, title = "City Pop Essentials", resolving = false)
        val (activity, _) = openFromSheet(read, OpenInWay.External(link.canonicalUrl))

        val started = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started?.action)
        assertEquals(link.canonicalUrl, started?.dataString)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertTrue(activity.isFinishing)
    }

    // A NetEase playlist no account opens: Yoin forward, on the Inbox's page of its songs (Copy to an account).
    @Config(sdk = [26])
    @Test
    fun should_openTheInboxPlaylistPage_when_yoinReadsThePlaylistsSongs() {
        val netEase = YoinMusicLinkParser.findFirst("https://music.163.com/playlist?id=19723756")!!
        val read = ShareToInboxState.Kept("e7", netEase, InboxKind.Playlist, title = "飙升榜", resolving = false)
        val (activity, _) = openFromSheet(read, OpenInWay.SharedPlaylist)

        // Robolectric pops started activities LIFO: PlaylistBackupActivity sits on top of MainActivity.
        val page = shadowOf(activity).nextStartedActivity
        assertEquals(PlaylistBackupActivity::class.java.name, page?.component?.className)
        assertEquals("e7", page?.getStringExtra("inbox_entry_id"))
        assertEquals(MainActivity::class.java.name, shadowOf(activity).nextStartedActivity?.component?.className)
        assertTrue(activity.isFinishing)
    }

    private fun openFromSheet(
        read: ShareToInboxState.Kept,
        way: OpenInWay,
    ): Pair<ShareToInboxActivity, List<Pair<YoinMusicLink, MusicLinkMetadata?>>> {
        val opened = mutableListOf<Pair<YoinMusicLink, MusicLinkMetadata?>>()
        ShareToInboxActivity.testDependencies = ShareToInboxActivity.Dependencies(
            share = { MutableStateFlow(read) },
            openKept = { l, m ->
                opened += l to m
                way
            },
            openText = {},
        )
        val controller = Robolectric.buildActivity(ShareToInboxActivity::class.java, send(read.link!!.url)).setup()
        val activity = controller.get()
        activity.open(read)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return activity to opened
    }
}
