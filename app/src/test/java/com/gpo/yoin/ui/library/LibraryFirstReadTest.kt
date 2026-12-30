package com.gpo.yoin.ui.library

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
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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

/**
 * YOI-234: with nothing kept, All appears once its lists have answered, and what lands later goes under the rows on
 * screen until Library is next put in order. An Apple Music account, every view A–Z.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryFirstReadTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val viewModels = LibraryTestViewModelStore()
    private val account = MutableStateFlow<String?>("first")
    private val pins = LibraryPinStore.InMemory()

    private var artists: suspend () -> List<Artist> = { listOf(artist("M artist")) }
    private var playlists: suspend () -> List<Playlist> = { listOf(playlist("N playlist")) }
    private var albums: suspend (offset: Int) -> List<Album> = { emptyList() }
    private val albumsAsked = mutableListOf<Int>()

    @After
    fun tearDown() = viewModels.clear()

    @Test
    fun should_listAllOnceInItsOrder_when_theLastListAnswers() = libraryTest {
        val late = CompletableDeferred<List<Playlist>>()
        playlists = { late.await() }
        albums = { listOf(album("Z album")) }
        val library = open()
        assertNull(content(library).allItems)

        late.complete(listOf(playlist("A playlist")))
        runCurrent()
        assertEquals(listOf("A playlist", "M artist", "Z album"), all(library))
        assertTrue(content(library).scrollSections[LibraryTab.All].orEmpty().isNotEmpty())
    }

    @Test
    fun should_countAFailedListAsAnswered_when_allWaits() = libraryTest {
        val late = CompletableDeferred<List<Playlist>>()
        albums = { throw IOException("down") }
        playlists = { late.await() }
        val library = open()
        assertNull(content(library).allItems)

        late.complete(listOf(playlist("A playlist")))
        runCurrent()
        assertEquals(listOf("A playlist", "M artist"), all(library))
    }

    @Test
    fun should_putALateListUnderTheRows_when_theWaitRunsOut() = libraryTest {
        val late = CompletableDeferred<List<Playlist>>()
        playlists = { late.await() }
        albums = { listOf(album("Z album")) }
        val library = open()
        advanceTimeBy(LibraryTabDataLoader.ALL_WAIT_MS - 1)
        runCurrent()
        assertNull(content(library).allItems)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("M artist", "Z album"), all(library))

        late.complete(listOf(playlist("B playlist"), playlist("A playlist")))
        runCurrent()
        val inTwoParts = listOf("M artist", "Z album", "A playlist", "B playlist")
        assertEquals(inTwoParts, all(library))
        assertEquals("no section names rows that aren't there", emptyList<Any>(), sections(library))
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("nothing moves by itself", inTwoParts, all(library))

        library.onLibraryShown()
        runCurrent()
        assertEquals(listOf("A playlist", "B playlist", "M artist", "Z album"), all(library))
        assertTrue(sections(library).isNotEmpty())
    }

    @Test
    fun should_listTheFirstToAnswer_when_theWaitRanOutWithNothing() = libraryTest {
        val first = CompletableDeferred<List<Artist>>()
        artists = { first.await() }
        albums = { awaitCancellation() }
        playlists = { awaitCancellation() }
        val library = open()
        advanceTimeBy(LibraryTabDataLoader.ALL_WAIT_MS * 2)
        runCurrent()
        assertNull(content(library).allItems)

        first.complete(listOf(artist("M artist")))
        runCurrent()
        assertEquals(listOf("M artist"), all(library))
    }

    @Test
    fun should_putLaterAlbumPagesUnderTheRows_when_theyLand() = libraryTest {
        val pages = List(3) { CompletableDeferred<List<Album>>() }
        albums = { offset -> pages.getOrNull(offset / 100)?.await().orEmpty() }
        val library = open()
        pages[0].complete(page("P", 100))
        runCurrent()
        val shown = all(library)
        assertEquals(102, shown.size)
        assertEquals("one page, then four at once", listOf(0, 100, 200, 300, 400), albumsAsked)

        // The third page is in before the second: it waits for its turn.
        pages[2].complete(page("A", 30))
        runCurrent()
        assertEquals(shown, all(library))
        pages[1].complete(page("B", 100))
        runCurrent()
        assertEquals("landed together, sorted together", shown + names("A", 30) + names("B", 100), all(library))

        library.selectTab(LibraryTab.Albums)
        runCurrent()
        assertEquals(names("A", 30) + names("B", 100) + names("P", 100), albumNames(library))
        library.selectTab(LibraryTab.All)
        runCurrent()
        assertEquals(all(library).sorted(), all(library))
    }

    @Test
    fun should_keepTheAlbumsViewStill_when_itIsTheOneRead() = libraryTest {
        val second = CompletableDeferred<List<Album>>()
        albums = { offset ->
            when (offset) {
                0 -> page("P", 100)
                100 -> second.await()
                else -> emptyList()
            }
        }
        val library = track()
        runCurrent()
        library.selectTab(LibraryTab.Albums)
        runCurrent()
        assertEquals(names("P", 100), albumNames(library))

        second.complete(page("A", 10))
        runCurrent()
        assertEquals(names("P", 100) + names("A", 10), albumNames(library))
        library.onLibraryShown()
        runCurrent()
        assertEquals(names("A", 10) + names("P", 100), albumNames(library))
    }

    @Test
    fun should_putTheViewInOrder_when_itsSortChangesOrItIsPulled() = libraryTest {
        val library = openInTwoParts()
        library.pullRefresh()
        runCurrent()
        assertEquals(listOf("A playlist", "M artist", "Z album"), all(library))

        val other = openInTwoParts()
        other.selectSort(LibraryTab.All, LibrarySort.RecentlyAdded)
        runCurrent()
        other.selectSort(LibraryTab.All, LibrarySort.Alphabetical)
        runCurrent()
        assertEquals(listOf("A playlist", "M artist", "Z album"), all(other))
    }

    @Test
    fun should_moveWhatIsPinnedAtOnce_when_theListIsInTwoParts() = libraryTest {
        pins.setPinned("first", "playlist:${playlist("A playlist").id}", pinned = true)
        val library = openInTwoParts()
        // Pinned before, but it landed late: lifting it would push the rows down.
        assertEquals(listOf("M artist", "Z album", "A playlist"), all(library))

        pins.setPinned("first", "album:${album("Z album").id}", pinned = true)
        runCurrent()
        assertEquals(listOf("Z album", "M artist", "A playlist"), all(library))
        library.onLibraryShown()
        runCurrent()
        assertEquals(listOf("A playlist", "Z album", "M artist"), all(library))
    }

    @Test
    fun should_putAPlaylistJustMadeInItsPlace_when_listsAreStillLanding() = libraryTest {
        val late = CompletableDeferred<List<Playlist>>()
        playlists = { late.await() }
        albums = { listOf(album("Z album")) }
        val library = open()
        advanceTimeBy(LibraryTabDataLoader.ALL_WAIT_MS + 1)
        runCurrent()

        library.createPlaylist("P made")
        runCurrent()
        assertEquals(listOf("M artist", "P made", "Z album"), all(library))
        late.complete(listOf(playlist("A playlist"), playlist("P made")))
        runCurrent()
        assertEquals(listOf("M artist", "P made", "Z album", "A playlist"), all(library))
    }

    @Test
    fun should_listOnlyTheNewAccount_when_itChangesWhileTheFirstIsRead() = libraryTest {
        val old = CompletableDeferred<List<Album>>()
        albums = { offset -> if (offset == 0) page("P", 100) else old.await() }
        val library = open()
        assertEquals(102, all(library).size)

        val late = CompletableDeferred<List<Playlist>>()
        artists = { listOf(artist("B artist")) }
        albums = { emptyList() }
        playlists = { late.await() }
        account.value = "second"
        runCurrent()
        library.ensureSelectedTabLoaded()
        runCurrent()
        old.complete(page("A", 10))
        runCurrent()
        assertNull("it waits for its own lists", content(library).allItems)

        late.complete(listOf(playlist("A playlist")))
        runCurrent()
        assertEquals(listOf("A playlist", "B artist"), all(library))
    }

    @Test
    fun should_stopReading_when_theServerRepeatsItsFirstPage() = libraryTest {
        albums = { page("P", 100) }
        val library = open()
        assertEquals(names("P", 100), albumNames(library))
        val asked = albumsAsked.size

        library.ensureSelectedTabLoaded()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("the collection counts as read", asked, albumsAsked.size)
    }

    @Test
    fun should_readOnFromThePageThatFailed_when_libraryIsLookedAtAgain() = libraryTest {
        var failing = true
        albums = { offset ->
            when (offset) {
                0 -> page("P", 100)
                100 -> if (failing) throw IOException("down") else page("B", 100)
                200 -> page("A", 10)
                else -> emptyList()
            }
        }
        val library = open()
        assertEquals("a page past the failed one is not kept", names("P", 100), albumNames(library))

        failing = false
        albumsAsked.clear()
        library.ensureSelectedTabLoaded()
        runCurrent()
        assertEquals(100, albumsAsked.first())
        assertEquals(names("P", 100) + names("A", 10) + names("B", 100), albumNames(library))
    }

    @Test
    fun should_putWhatIsNewInItsPlace_when_everyListWasKept() = libraryTest {
        val kept = mockk<LibrarySnapshotStore>(relaxed = true)
        every { kept.held(any(), any()) } returns
            LibraryLists(listOf(artist("M artist")), listOf(album("Z album")), listOf(playlist("N playlist")))
        artists = { listOf(artist("M artist"), artist("B artist")) }
        albums = { awaitCancellation() }
        val library = open(kept)
        assertEquals(listOf("B artist", "M artist", "N playlist", "Z album"), all(library))
        assertTrue(sections(library).isNotEmpty())
    }

    /** M artist and Z album on screen, A playlist landed under them. */
    private fun TestScope.openInTwoParts(): LibraryViewModel {
        val late = CompletableDeferred<List<Playlist>>()
        playlists = { late.await() }
        albums = { listOf(album("Z album")) }
        val library = open()
        advanceTimeBy(LibraryTabDataLoader.ALL_WAIT_MS + 1)
        runCurrent()
        late.complete(listOf(playlist("A playlist")))
        runCurrent()
        assertEquals("A playlist", all(library).last())
        return library
    }

    private fun libraryTest(body: suspend TestScope.() -> Unit) = runTest(mainDispatcherRule.dispatcher, testBody = body)

    private fun track(snapshots: LibrarySnapshotStore? = null) = viewModels.track {
        LibraryViewModel(
            repository = repository(),
            sortStore = LibrarySortStore.InMemory().apply {
                for (profile in listOf("first", "second")) {
                    setSort(profile, LibraryTab.All, LibrarySort.Alphabetical)
                    setSort(profile, LibraryTab.Albums, LibrarySort.Alphabetical)
                }
            },
            sortDispatcher = mainDispatcherRule.dispatcher,
            nameOrder = { String.CASE_INSENSITIVE_ORDER },
            scrollIndex = { JvmLibraryScrollIndex },
            pinStore = pins,
            snapshots = snapshots,
        )
    }

    private fun TestScope.open(snapshots: LibrarySnapshotStore? = null): LibraryViewModel = track(snapshots).also { library ->
        runCurrent()
        library.onLibraryShown()
        library.ensureSelectedTabLoaded()
        runCurrent()
    }

    private fun content(library: LibraryViewModel) = library.uiState.value as LibraryUiState.Content

    private fun all(library: LibraryViewModel): List<String> =
        content(library).allItems.orEmpty().map { it.key.substringAfterLast(':') }

    private fun albumNames(library: LibraryViewModel): List<String> = content(library).albums.orEmpty().map(Album::name)

    private fun sections(library: LibraryViewModel) = content(library).scrollSections[LibraryTab.All].orEmpty()

    private fun names(letter: String, count: Int): List<String> = List(count) { "$letter %03d".format(it) }

    private fun page(letter: String, count: Int): List<Album> = names(letter, count).map(::album)

    private fun repository(): YoinRepository = mockk<YoinRepository>(relaxed = true).also { repository ->
        val capabilities = ServiceFeatureCatalog.appleMusic.capabilities
        every { repository.currentProviderId() } returns MediaId.PROVIDER_APPLE_MUSIC
        every { repository.activeProviderId } returns flowOf(MediaId.PROVIDER_APPLE_MUSIC)
        every { repository.currentCapabilities() } returns capabilities
        every { repository.capabilities } returns flowOf(capabilities)
        every { repository.currentProfileId() } answers { account.value }
        every { repository.currentProfileIdFlow } returns account
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns flowOf(emptyMap())
        every { repository.libraryRevision } returns flowOf(0L)
        every { repository.libraryAlbumsRevision } returns flowOf(0L)
        every { repository.spotifyLibrarySynced } returns flowOf(0L)
        coEvery { repository.getArtists() } coAnswers { listOf(ArtistIndex("*", artists())) }
        coEvery { repository.getAlbumList(any(), any(), any()) } coAnswers {
            albumsAsked += thirdArg<Int>()
            albums(thirdArg())
        }
        coEvery { repository.getPlaylists() } coAnswers { playlists() }
        coEvery { repository.createPlaylist(any(), any()) } coAnswers { Result.success(playlist(firstArg())) }
    }

    private fun id(name: String) = MediaId(MediaId.PROVIDER_APPLE_MUSIC, name)

    private fun artist(name: String) = Artist(id(name), name, null, null)

    private fun album(name: String) = Album(
        id = id(name),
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
        id = id(name),
        name = name,
        owner = "me",
        coverArt = null,
        songCount = null,
        durationSec = null,
    )
}
