package com.gpo.yoin.ui.library

import android.os.Looper
import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.library.LibraryLists
import com.gpo.yoin.data.library.LibrarySnapshotStore
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxInspection
import com.gpo.yoin.ui.inbox.InboxViewModel
import com.gpo.yoin.ui.theme.YoinTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * YOI-234 (owner: the Apple Music library takes far too long and keeps going into a full-screen loader when he only
 * wants the Inbox): Library's page is there from the start, on every service. Its lists load, fail and are read again
 * under the header and the chips, and the Inbox opens and stays open through all of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w412dp-h915dp")
class LibraryPageBeforeListsTest {

    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val temp = TemporaryFolder()

    private val viewModels = LibraryTestViewModelStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var database: YoinDatabase
    private val account = MutableStateFlow<String?>("first")

    @Before
    fun setUp() {
        InboxInspection.still = true
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        runBlocking {
            InboxRepository(database).add(InboxDraft(InboxKind.Song, IN_INBOX, "Ezra Collective", origin = InboxOrigin.Link))
        }
    }

    @After
    fun tearDown() {
        viewModels.clear()
        scope.cancel()
        database.close()
        InboxInspection.still = false
    }

    @Test
    fun should_haveThePageAndOpenTheInbox_when_noListHasAnswered() {
        val artists = CompletableDeferred<List<ArtistIndex>>()
        show(repository(artists = { artists.await() }, albums = { artists.await(); emptyList() }))

        rule.onNodeWithText("Playlists").assertIsDisplayed()
        rule.onNodeWithText("Search library").assertIsDisplayed()
        rule.onNodeWithText("Inbox").assertIsDisplayed().performClick()
        settle()
        rule.onNodeWithText(IN_INBOX).assertIsDisplayed()

        artists.complete(listOf(index("Nina Simone")))
        settle()

        rule.onNodeWithText(IN_INBOX).assertIsDisplayed()
        rule.onNode(selected("Inbox")).assertIsDisplayed()
        closeInbox()
        rule.onNodeWithText("Nina Simone").assertIsDisplayed()
    }

    @Test
    fun should_listTheAlbums_when_theArtistsAreStillBeingRead() {
        show(repository(artists = { CompletableDeferred<List<ArtistIndex>>().await() }, albums = { listOf(album("Kind of Blue")) }))
        rule.onNodeWithText("Kind of Blue").assertDoesNotExist()

        // All waits for them only so long.
        shadowOf(Looper.getMainLooper()).idleFor(LibraryTabDataLoader.ALL_WAIT_MS, TimeUnit.MILLISECONDS)
        settle()
        rule.onNodeWithText("Kind of Blue").assertIsDisplayed()
    }

    @Test
    fun should_keepTheInboxAndThePage_when_theLibraryCantBeRead() {
        var failing = true
        fun <T> answer(value: T): T = if (failing) throw java.io.IOException("offline") else value
        show(repository(artists = { answer(listOf(index("Nina Simone"))) }, albums = { answer(emptyList()) }, playlistsFail = { failing }))
        rule.onNodeWithText("Inbox").assertIsDisplayed()
        rule.onNodeWithText("Retry").assertIsDisplayed()

        rule.onNodeWithText("Inbox").performClick()
        settle()
        rule.onNodeWithText(IN_INBOX).assertIsDisplayed()

        closeInbox()
        failing = false
        rule.onNodeWithText("Retry").performClick()
        settle()
        rule.onNodeWithText("Nina Simone").assertIsDisplayed()
        rule.onAllNodesWithText("Retry").fetchSemanticsNodes().let { left -> check(left.isEmpty()) { "Retry is still there" } }
    }

    @Test
    fun should_stayInTheInbox_when_theAccountChanges() {
        val second = CompletableDeferred<List<ArtistIndex>>()
        show(
            repository(
                artists = { if (account.value == "first") listOf(index("Nina Simone")) else second.await() },
                albums = { emptyList() },
            ),
        )
        rule.onNodeWithText("Inbox").performClick()
        settle()

        account.value = "second"
        settle()
        rule.onNodeWithText(IN_INBOX).assertIsDisplayed()

        second.complete(listOf(index("Alice Coltrane")))
        settle()
        rule.onNodeWithText(IN_INBOX).assertIsDisplayed()
        closeInbox()
        rule.onNodeWithText("Alice Coltrane").assertIsDisplayed()
        rule.onAllNodesWithText("Nina Simone").fetchSemanticsNodes().let { left -> check(left.isEmpty()) { "the first account's" } }
    }

    /** The list kept from last time is up at once; what the service answers changes it where it stands. */
    @Test
    fun should_stayWhereItWasScrolledTo_when_theListIsReadAgain() {
        val last = List(90) { album("Album %03d".format(it)) }
        val snapshots = LibrarySnapshotStore(
            directory = { temp.root },
            scope = scope,
            ioDispatcher = Dispatchers.Main,
            settleMs = 0,
        )
        snapshots.save("first", MediaId.PROVIDER_SUBSONIC, LibraryLists(emptyList(), last, emptyList()))
        rule.waitForIdle()
        val answer = CompletableDeferred<List<Album>>()
        show(repository(artists = { emptyList() }, albums = { answer.await() }), snapshots)
        rule.onNodeWithText("Album 000").assertIsDisplayed()

        rule.onNode(verticallyScrollable).performScrollToNode(hasText("Album 060"))
        settle()
        val before = rule.onNodeWithText("Album 060").assertIsDisplayed().getBoundsInRoot()

        answer.complete(listOf(album("Album 000 A"), album("Album 001 A"), album("Album 002 A")) + last)
        settle()
        val after = rule.onNodeWithText("Album 060").assertIsDisplayed().getBoundsInRoot()
        assertEquals(before.top.value, after.top.value, 1f)
    }

    private fun show(repository: YoinRepository, snapshots: LibrarySnapshotStore? = null) {
        val library = viewModels.track {
            LibraryViewModel(
                repository = repository,
                sortDispatcher = Dispatchers.Main,
                nameOrder = { String.CASE_INSENSITIVE_ORDER },
                scrollIndex = { JvmLibraryScrollIndex },
                snapshots = snapshots,
            )
        }
        val inbox = viewModels.track { inboxViewModel() }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    LibraryScreen(
                        viewModel = library,
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        inboxViewModel = inbox,
                    )
                }
            }
        }
        settle()
    }

    private fun settle() {
        repeat(4) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
        }
    }

    private fun closeInbox() {
        rule.onNodeWithContentDescription("Clear filter").performClick()
        settle()
    }

    /** The lists; the chip row scrolls sideways. */
    private val verticallyScrollable: SemanticsMatcher =
        hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun selected(label: String): SemanticsMatcher =
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    private fun repository(
        artists: suspend () -> List<ArtistIndex>,
        albums: suspend () -> List<Album>,
        playlistsFail: () -> Boolean = { false },
    ): YoinRepository = mockk<YoinRepository>(relaxed = true).also { repository ->
        val features = ServiceFeatureCatalog.subsonic
        every { repository.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
        every { repository.currentCapabilities() } returns features.capabilities
        every { repository.activeProviderId } returns flowOf(MediaId.PROVIDER_SUBSONIC)
        every { repository.capabilities } returns flowOf(features.capabilities)
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns flowOf(emptyMap())
        every { repository.currentProfileId() } answers { account.value }
        every { repository.currentProfileIdFlow } returns account
        every { repository.libraryRevision } returns flowOf(0L)
        every { repository.libraryAlbumsRevision } returns flowOf(0L)
        every { repository.spotifyLibrarySynced } returns flowOf(0L)
        every { repository.resolveCoverUrl(any(), any()) } returns null
        coEvery { repository.getArtists() } coAnswers { artists() }
        coEvery { repository.getAlbumList(any(), any(), any()) } coAnswers { albums() }
        coEvery { repository.getPlaylists() } coAnswers {
            if (playlistsFail()) throw java.io.IOException("offline")
            emptyList()
        }
    }

    private fun index(name: String) = ArtistIndex("*", listOf(Artist(MediaId.subsonic(name), name, null, null)))

    private fun album(name: String) = Album(
        id = MediaId.subsonic(name),
        name = name,
        artist = "Someone",
        artistId = null,
        coverArt = null,
        songCount = null,
        durationSec = null,
        year = null,
        genre = null,
    )

    private fun inboxViewModel() = InboxViewModel(
        coordinator = InboxCoordinator(
            scope = scope,
            repository = InboxRepository(database),
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = emptyList()
                override fun activeProfileId(): String? = account.value
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        ),
        profiles = flowOf(emptyList()),
        activeProfileId = account,
        activeSource = MutableStateFlow(null),
        barcodeLookup = { null },
        notices = AppNotices(),
    )

    private companion object {
        const val IN_INBOX = "Ajala"
    }
}
