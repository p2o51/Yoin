package com.gpo.yoin.ui.openin

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.data.inbox.InboxAddResult
import com.gpo.yoin.data.inbox.OpenInInbox
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInCoordinator
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the Open in Yoin card says for each kind of link is what its tap does (YOI-233). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h900dp")
class OpenInCardWordsTest {

    @get:Rule
    val rule = createComposeRule()

    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private var followed: YoinMusicLink? = null

    private val nav = Profile("nav", MediaId.PROVIDER_SUBSONIC, "Navidrome", "{}", createdAt = 0)

    @After
    fun tearDown() = scope.cancel()

    private val sp = Profile("sp", MediaId.PROVIDER_SPOTIFY, "Okto", "{}", createdAt = 0)
    private var gate = CompletableDeferred(Unit)
    private var added by mutableStateOf<OpenInInbox.Added?>(null)
    private var kept = 0

    private fun show(url: String, vararg accounts: Profile, title: String? = "Late Trains") {
        val openIn = OpenInCoordinator(
            scope = scope,
            lookup = object : MusicLinkLookup {
                override suspend fun resolve(link: YoinMusicLink): YoinMusicLink? {
                    if (!link.needsRedirectResolution) return link
                    gate.await()
                    return followed
                }

                override suspend fun metadata(link: YoinMusicLink) = title?.let { MusicLinkMetadata(link.kind, it, "Mira Sol") }
            },
            profiles = { accounts.toList() },
            activeProfileId = { accounts.first().id },
        )
        runBlocking { openIn.offerClipboard(YoinMusicLinkParser.findFirst(url)!!) }
        rule.setContent {
            val prompt by openIn.prompt.collectAsState()
            YoinTheme {
                OpenInCard(
                    prompt = prompt,
                    onAccept = openIn::accept,
                    onDismiss = openIn::dismiss,
                    onAcceptProfile = openIn::acceptProfile,
                    inbox = OpenInCardInbox(
                        added = added,
                        canAdd = { it.link.kind != YoinMusicLinkKind.ShortLink },
                        onAdd = { prompt, _ ->
                            kept++
                            added = OpenInInbox.Added(prompt.serial, title.orEmpty(), "", InboxAddResult("e1", true, null, emptyList()))
                        },
                        onUndo = { added = null },
                    ),
                )
            }
        }
    }

    private fun assertNoMenu() = rule.onNodeWithContentDescription("More account options").assertDoesNotExist()

    @Test
    fun should_sayOpen_and_offerNoAccountToSearch_when_aQqPlaylistIsCopiedOnSubsonic() {
        show(QQ_PLAYLIST, nav)
        rule.onNodeWithText("Late Trains").assertIsDisplayed()
        rule.onNodeWithText("Search").assertDoesNotExist()
        rule.onNodeWithText("Open").assertIsDisplayed().assertHasClickAction()
        assertNoMenu()
    }

    @Test
    fun should_becomeTheReceipt_andComeBack_when_aPlaylistIsAddedAndUndone() {
        // Before its title is read, or when it never is: the link by its service's name.
        show(QQ_PLAYLIST, nav, title = null)
        rule.onNodeWithText("QQ Music link in clipboard").assertIsDisplayed()
        rule.onNodeWithText("Add to Inbox").performClick()
        rule.onNodeWithText("In your Inbox").assertIsDisplayed()
        rule.onNodeWithText("QQ Music link").assertIsDisplayed()
        assertEquals(1, kept)

        rule.onNodeWithText("Undo").performClick()
        rule.onNodeWithText("Open").assertIsDisplayed()
        rule.onNodeWithText("Add to Inbox").assertIsDisplayed()
    }

    @Test
    fun should_offerOnlyTheServicesAccount_when_aSpotifyPlaylistIsCopiedOnSubsonic() {
        show("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d", nav, sp)
        rule.onNodeWithText("Open").assertIsDisplayed()
        rule.onNodeWithContentDescription("More account options").performClick()
        rule.onNodeWithText("Okto").assertIsDisplayed()
        rule.onNodeWithText("Navidrome").assertDoesNotExist()
        rule.onNodeWithText("Current account").assertDoesNotExist()
        rule.onNodeWithText("Search").assertDoesNotExist()
    }

    @Test
    fun should_sayWhereItGoes_when_theTapLeavesYoin() {
        show("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d", nav)
        rule.onNodeWithText("Open in Spotify").assertIsDisplayed()
        assertNoMenu()
    }

    @Test
    fun should_sayTheBrowser_when_theTapLeavesYoinForAServiceWithNoWordOfItsOwn() {
        show("https://www.deezer.com/playlist/1111111111", nav, sp)
        rule.onNodeWithText("Open in browser").assertIsDisplayed()
        assertNoMenu()
    }

    @Test
    fun should_stillSearchASong_namedToTalkBack_withItsMenu() {
        show("https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b", nav, sp)
        val search = rule.onNodeWithText("Search").assertIsDisplayed()
        assertEquals("Search on Subsonic", search.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        rule.onNodeWithContentDescription("More account options").assertIsDisplayed()
    }

    @Test
    fun should_changeInPlace_when_aShortLinkTurnsOutAPlaylist() {
        gate = CompletableDeferred()
        followed = YoinMusicLinkParser.parse(QQ_PLAYLIST)
        show("https://spotify.link/ZbMi8QkTZDb", nav, sp, title = null)
        rule.onNodeWithText("Search").assertIsDisplayed()
        rule.onNodeWithText("Add to Inbox").assertDoesNotExist()
        rule.mainClock.advanceTimeBy(SETTLED_MS)
        val top = rule.onNodeWithText("From clipboard").getBoundsInRoot().top

        gate.complete(Unit)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(SETTLED_MS)

        rule.onNodeWithText("Open").assertIsDisplayed()
        rule.onNodeWithText("Search").assertDoesNotExist()
        rule.onNodeWithText("Add to Inbox").assertIsDisplayed()
        assertNoMenu()
        assertEquals("the card keeps its height", top, rule.onNodeWithText("From clipboard").getBoundsInRoot().top)
    }

    private companion object {
        /** The card's entrance, or its words and buttons changing, over. */
        const val SETTLED_MS = 1_500L

        const val QQ_PLAYLIST = "https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?" +
            "platform=11&appshare=android_qq&hosteuin=oSynthetic0000**&id=7326220501&ADTAG=h5_share_personalized_playlist"
    }
}
