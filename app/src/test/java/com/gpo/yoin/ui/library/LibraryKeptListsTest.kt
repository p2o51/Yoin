package com.gpo.yoin.ui.library

import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.library.LibraryLists
import com.gpo.yoin.data.library.LibrarySnapshotStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** YOI-234: Library opens with what the account's library held last time, and reads it again in place. */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryKeptListsTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    @get:Rule
    val temp = TemporaryFolder()

    private val viewModels = LibraryTestViewModelStore()
    private val writes = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val account = MutableStateFlow<String?>("first")

    /** Each list as the service answers it; one that is null doesn't answer. */
    private var artists: (suspend () -> List<Artist>)? = null
    private var albums: (suspend (offset: Int) -> List<Album>)? = null
    private var playlists: (suspend () -> List<Playlist>)? = null

    @After
    fun tearDown() {
        viewModels.clear()
        writes.cancel()
    }

    @Test
    fun should_listWhatWasKept_when_nothingHasAnsweredYet() = libraryTest {
        keep("first", LibraryLists(listOf(artist("Nina")), listOf(album("Blue")), listOf(playlist("Morning"))))
        val library = open()

        assertEquals(setOf("Nina", "Blue", "Morning"), names(library))
        assertEquals(listOf("Nina"), content(library).artists?.map(Artist::name))
        assertEquals(listOf("Blue"), content(library).albums?.map(Album::name))
        assertEquals(listOf("Morning"), content(library).playlists?.map(Playlist::name))
    }

    @Test
    fun should_replaceEachListAndKeepItForNextTime_when_itIsRead() = libraryTest {
        keep("first", LibraryLists(listOf(artist("Nina")), listOf(album("Blue")), listOf(playlist("Morning"))))
        artists = { listOf(artist("Nina"), artist("Alice")) }
        albums = { listOf(album("Karma")) }
        val library = open()

        // The playlists haven't answered: last time's stay.
        assertEquals(setOf("Nina", "Alice", "Karma", "Morning"), names(library))
        advanceTimeBy(HomeSnapshotStore.SETTLE_MS * 2)
        runCurrent()
        val next = store().read("first", MediaId.PROVIDER_SUBSONIC)
        assertEquals(listOf("Nina", "Alice"), next?.artists?.map(Artist::name))
        assertEquals(listOf("Karma"), next?.albums?.map(Album::name))
        assertEquals(listOf("Morning"), next?.playlists?.map(Playlist::name))
    }

    @Test
    fun should_notShrinkTheAlbums_when_onlyTheirFirstPagesAreIn() = libraryTest {
        val all = List(1_000) { album("Album $it") }
        val second = CompletableDeferred<Unit>()
        val end = CompletableDeferred<Unit>()
        keep("first", LibraryLists(albums = all))
        albums = { offset ->
            if (offset == 500) second.await()
            if (offset == 1_000) end.await()
            // The last page is a full one: only an empty answer after it says so.
            all.drop(offset).take(500)
        }
        val library = open()
        library.selectTab(LibraryTab.Albums)
        runCurrent()
        assertEquals(1_000, content(library).albums?.size)

        second.complete(Unit)
        runCurrent()
        assertEquals(1_000, content(library).albums?.size)
        end.complete(Unit)
        runCurrent()
        assertEquals(1_000, content(library).albums?.size)
    }

    @Test
    fun should_dropAnAlbumThatIsGone_when_theWholeListIsRead() = libraryTest {
        keep("first", LibraryLists(albums = List(501) { album("Album $it") }))
        albums = { offset -> List(500) { album("Album $it") }.drop(offset) }
        val library = open()

        assertEquals(500, content(library).albums?.size)
    }

    @Test
    fun should_keepListingWhatWasKept_when_theServiceCantBeReached() = libraryTest {
        keep("first", LibraryLists(listOf(artist("Nina")), listOf(album("Blue")), listOf(playlist("Morning"))))
        artists = { throw IOException("offline") }
        albums = { throw IOException("offline") }
        playlists = { throw IOException("offline") }
        val library = track()
        val said = mutableListOf<String>()
        val listening = writes.launch { library.messages.collect(said::add) }
        runCurrent()
        library.ensureSelectedTabLoaded()
        runCurrent()

        assertEquals(setOf("Nina", "Blue", "Morning"), names(library))
        assertNull(content(library).listsFailure)
        assertEquals("said once, as an aside", 1, said.size)

        library.selectTab(LibraryTab.Artists)
        runCurrent()
        assertEquals("a view with rows isn't left", LibraryTab.Artists, content(library).selectedTab)
        listening.cancel()
    }

    @Test
    fun should_listTheOtherAccountsLibrary_when_theAccountChanges() = libraryTest {
        keep("first", LibraryLists(artists = listOf(artist("Nina"))))
        keep("second", LibraryLists(artists = listOf(artist("Alice"))))
        val library = open()
        assertEquals(setOf("Nina"), names(library))

        account.value = "second"
        runCurrent()
        library.ensureSelectedTabLoaded()
        runCurrent()
        assertEquals(setOf("Alice"), names(library))

        // Neither account's lists were read, or went to the other's file.
        advanceTimeBy(HomeSnapshotStore.MIN_WRITE_INTERVAL_MS * 2)
        runCurrent()
        assertEquals(listOf("Nina"), store().read("first", MediaId.PROVIDER_SUBSONIC)?.artists?.map(Artist::name))
        assertEquals(listOf("Alice"), store().read("second", MediaId.PROVIDER_SUBSONIC)?.artists?.map(Artist::name))
    }

    @Test
    fun should_neverBeEmptyOrInAnotherOrder_when_anAccountIsGoneBackTo() = libraryTest {
        val pins = LibraryPinStore.InMemory()
        pins.setPinned("first", "artist:${artist("Nina").id}", pinned = true)
        artists = { listOf(artist("Alice"), artist("Bob"), artist("Nina")) }
        albums = { listOf(album("Blue")) }
        playlists = { listOf(playlist("Morning")) }
        val library = open(pins)
        advanceTimeBy(1_000)
        runCurrent()
        val left = content(library).allItems.orEmpty().map { it.key }
        assertTrue(left.first().endsWith("Nina"))

        account.value = "second"
        runCurrent()
        library.ensureSelectedTabLoaded()
        advanceTimeBy(1_000)
        runCurrent()
        artists = null
        albums = null
        playlists = null
        val pages = mutableListOf<List<String>?>()
        val watching = writes.launch {
            library.uiState.collect { state ->
                state as LibraryUiState.Content
                if (state.accountId == "first") pages += state.allItems?.map { it.key }
            }
        }
        account.value = "first"
        runCurrent()
        library.ensureSelectedTabLoaded()
        advanceTimeBy(5_000)
        runCurrent()

        assertTrue(pages.isNotEmpty())
        assertEquals(setOf(left), pages.toSet())
        watching.cancel()
    }

    @Test
    fun should_startFromNothing_when_theAccountsSignInWasReplaced() = libraryTest {
        artists = { listOf(artist("Nina")) }
        albums = { emptyList() }
        playlists = { emptyList() }
        val snapshots = store()
        val library = open(snapshots = snapshots)
        assertEquals(setOf("Nina"), names(library))

        // Another person's library may be behind it now.
        artists = null
        albums = null
        playlists = null
        snapshots.forget("first")
        library.refresh()
        runCurrent()
        library.ensureSelectedTabLoaded()
        advanceTimeBy(5_000)
        runCurrent()
        assertNull(content(library).allItems)
    }

    @Test
    fun should_stillReadThePlaylists_when_oneIsMadeBeforeTheyAreIn() = libraryTest {
        val answer = CompletableDeferred<List<Playlist>>()
        playlists = { answer.await() }
        val library = open()
        library.createPlaylist("New")
        runCurrent()
        assertTrue("New" in names(library))
        advanceTimeBy(HomeSnapshotStore.SETTLE_MS * 2)
        runCurrent()
        assertNull("one playlist is not the list", store().read("first", MediaId.PROVIDER_SUBSONIC)?.playlists)

        answer.complete(listOf(playlist("Morning"), playlist("New")))
        runCurrent()
        assertEquals(setOf("Morning", "New"), names(library))
    }

    private fun libraryTest(body: suspend TestScope.() -> Unit) = runTest(mainDispatcherRule.dispatcher, testBody = body)

    private fun store() = LibrarySnapshotStore(
        directory = { File(temp.root, LibrarySnapshotStore.DIRECTORY_NAME) },
        scope = writes,
        ioDispatcher = mainDispatcherRule.dispatcher,
    )

    /** As a process before this one left it. */
    private fun TestScope.keep(profileId: String, lists: LibraryLists) {
        store().save(profileId, MediaId.PROVIDER_SUBSONIC, lists)
        advanceTimeBy(HomeSnapshotStore.SETTLE_MS + 1)
        runCurrent()
    }

    private fun track(
        pins: LibraryPinStore = LibraryPinStore.InMemory(),
        snapshots: LibrarySnapshotStore = store(),
    ) = viewModels.track {
        LibraryViewModel(
            repository = repository(),
            sortDispatcher = mainDispatcherRule.dispatcher,
            nameOrder = { String.CASE_INSENSITIVE_ORDER },
            scrollIndex = { JvmLibraryScrollIndex },
            pinStore = pins,
            snapshots = snapshots,
        )
    }

    private fun TestScope.open(
        pins: LibraryPinStore = LibraryPinStore.InMemory(),
        snapshots: LibrarySnapshotStore = store(),
    ): LibraryViewModel = track(pins, snapshots).also { library ->
        runCurrent()
        library.ensureSelectedTabLoaded()
        runCurrent()
    }

    private fun content(library: LibraryViewModel) = library.uiState.value as LibraryUiState.Content

    private fun names(library: LibraryViewModel): Set<String> =
        content(library).allItems.orEmpty().mapTo(mutableSetOf()) { it.key.substringAfterLast(':') }

    private fun repository(): YoinRepository = mockk<YoinRepository>(relaxed = true).also { repository ->
        val capabilities = ServiceFeatureCatalog.subsonic.capabilities
        every { repository.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
        every { repository.activeProviderId } returns flowOf(MediaId.PROVIDER_SUBSONIC)
        every { repository.currentCapabilities() } returns capabilities
        every { repository.capabilities } returns flowOf(capabilities)
        every { repository.currentProfileId() } answers { account.value }
        every { repository.currentProfileIdFlow } returns account
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns flowOf(emptyMap())
        every { repository.libraryRevision } returns flowOf(0L)
        every { repository.libraryAlbumsRevision } returns flowOf(0L)
        every { repository.spotifyLibrarySynced } returns flowOf(0L)
        coEvery { repository.getArtists() } coAnswers { listOf(ArtistIndex("*", (artists ?: { awaitCancellation() })())) }
        coEvery { repository.getAlbumList(any(), any(), any()) } coAnswers { (albums ?: { awaitCancellation() })(thirdArg()) }
        coEvery { repository.getPlaylists() } coAnswers { (playlists ?: { awaitCancellation() })() }
        coEvery { repository.createPlaylist(any(), any()) } coAnswers { Result.success(playlist(firstArg())) }
    }

    private fun artist(name: String) = Artist(MediaId.subsonic(name), name, null, null)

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

    private fun playlist(name: String) = Playlist(
        id = MediaId.subsonic(name),
        name = name,
        owner = "me",
        coverArt = null,
        songCount = null,
        durationSec = null,
    )
}
