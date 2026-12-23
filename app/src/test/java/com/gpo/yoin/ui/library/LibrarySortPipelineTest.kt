package com.gpo.yoin.ui.library

import app.cash.turbine.test
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.LibraryRecents
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.component.FastScrollSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibrarySortPipelineTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_emitSortedListsAndSections_when_listsArePublished() = runTest {
        val received = mutableListOf<SortedLibraryLists>()
        val pipeline = pipeline(
            onSorted = { received += it },
        )
        pipeline.start()

        val settings = pipeline.sortSettings(MediaId.PROVIDER_SUBSONIC, "p1")
        pipeline.applySortSettings(
            settings = LibrarySortSettings(
                options = settings.options,
                sorts = settings.sorts + (LibraryTab.Artists to LibrarySort.Alphabetical),
                ignoredArticles = settings.ignoredArticles,
            ),
            capabilities = setOf(Capability.PLAYLISTS_READ),
        )

        pipeline.sortedLists.test {
            assertNull(awaitItem())

            pipeline.updateLists(
                generation = 1L,
                artists = listOf(artist("z", "Zedd"), artist("b", "The Beatles"), artist("a", "ABBA")),
                albums = listOf(album("al1", "Bloom", added = "2024-03-01T00:00:00Z")),
                playlists = listOf(playlist("p1", ownedByMe = true), playlist("p2", ownedByMe = false)),
                allSettled = true,
            )
            advanceUntilIdle()

            val sorted = expectMostRecentItem()!!
            assertEquals(listOf("ABBA", "The Beatles", "Zedd"), sorted.artists?.map(Artist::name))
            assertEquals(
                listOf(FastScrollSection("A", 0), FastScrollSection("B", 1), FastScrollSection("Z", 2)),
                sorted.sections[LibraryTab.Artists],
            )
            assertTrue(sorted.playlistsMixed)
            assertEquals(1L, sorted.generation)
            assertTrue(received.isNotEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_reuseMemoizedViews_when_onlyRecentsChangeForNonRecentsTabs() = runTest {
        var comparatorCalls = 0
        val pipeline = pipeline(
            nameOrder = {
                comparatorCalls += 1
                String.CASE_INSENSITIVE_ORDER
            },
        )
        val alphaSorts = mapOf(
            LibraryTab.All to LibrarySort.Alphabetical,
            LibraryTab.Artists to LibrarySort.Alphabetical,
            LibraryTab.Albums to LibrarySort.Alphabetical,
            LibraryTab.Playlists to LibrarySort.Alphabetical,
        )
        val firstInputs = LibraryListInputs(
            generation = 1L,
            artists = listOf(artist("a1", "Alpha")),
            albums = listOf(album("al1", "Beta")),
            playlists = listOf(playlist("pl1", ownedByMe = true)),
            allSettled = true,
            allHoldsPlaylists = true,
            sorts = alphaSorts,
            recents = LibraryRecents.None,
            day = 100L,
        )

        val firstPass = pipeline.sortLists(firstInputs, previous = null)
        val callsAfterFirst = comparatorCalls
        assertTrue(callsAfterFirst > 0)

        // Updating recents and day must not re-sort Alphabetical views.
        val secondPass = pipeline.sortLists(
            firstInputs.copy(
                recents = LibraryRecents(albums = mapOf("al1" to 999L)),
                day = 101L,
            ),
            previous = firstPass,
        )
        assertEquals(callsAfterFirst, comparatorCalls)
        assertEquals(firstPass.lists.albums, secondPass.lists.albums)

        // Switching Albums to Recents invalidates only Albums.
        pipeline.sortLists(
            firstInputs.copy(
                sorts = alphaSorts + (LibraryTab.Albums to LibrarySort.Recents),
                recents = LibraryRecents(albums = mapOf("al1" to 999L)),
            ),
            previous = secondPass,
        )
        assertEquals(callsAfterFirst + 1, comparatorCalls)
    }

    @Test
    fun should_dropStaleSortPass_when_generationAdvancesBeforeSortCompletes() = runTest {
        var currentGeneration = 1L
        val published = mutableListOf<SortedLibraryLists>()
        val pipeline = pipeline(
            currentDataGeneration = { currentGeneration },
            onSorted = { published += it },
        )
        pipeline.start()

        pipeline.updateLists(
            generation = 1L,
            artists = listOf(artist("a1", "Alpha")),
            albums = null,
            playlists = null,
            allSettled = false,
        )
        // Generation advances before the sort coroutine executes.
        currentGeneration = 2L
        advanceUntilIdle()

        assertTrue(published.isEmpty())
        assertNull(pipeline.lastSortedFor(1L))
        assertNull(pipeline.lastSortedFor(2L))
    }

    @Test
    fun should_fallBackToPlainSortedList_when_scrollIndexThrows() = runTest {
        val brokenIndex = object : LibraryScrollIndex {
            override fun <T> alphabetical(
                items: List<T>,
                name: (T) -> String,
                ignoredArticles: List<String>,
            ): LibraryIndex.Sorted<T> = throw IllegalStateException("ICU unavailable")

            override fun timeline(datesMs: List<Long?>): List<FastScrollSection> =
                throw IllegalStateException("ICU unavailable")

            override fun recents(lastSeenMs: List<Long?>, nowMs: Long): List<FastScrollSection> =
                throw IllegalStateException("ICU unavailable")
        }
        val pipeline = pipeline(scrollIndex = { brokenIndex })

        val pass = pipeline.sortLists(
            LibraryListInputs(
                artists = listOf(artist("b", "Beta"), artist("a", "Alpha")),
                sorts = mapOf(LibraryTab.Artists to LibrarySort.Alphabetical),
            ),
        )

        assertEquals(listOf("Alpha", "Beta"), pass.lists.artists?.map(Artist::name))
        assertEquals(emptyList<FastScrollSection>(), pass.lists.sections[LibraryTab.Artists])
    }

    @Test
    fun should_coalesceRapidLibraryShownSignals_when_observingRecents() = runTest {
        val recentsFlow = MutableStateFlow(LibraryRecents.None)
        val openStore = LibraryOpenStore.InMemory()
        var reads = 0
        val recentsSource = LibraryRecentsSource { _, _ ->
            reads += 1
            recentsFlow
        }
        val pipeline = pipeline(
            recentsSource = recentsSource,
            openStore = openStore,
        )
        pipeline.start()
        advanceUntilIdle()
        assertEquals(1, reads)

        // Rapid visibility signals within the debounce window trigger a single additional read.
        pipeline.onLibraryShown()
        pipeline.onLibraryShown()
        advanceTimeBy(LibrarySortPipeline.RECENTS_SHOW_DEBOUNCE_MS - 1)
        assertEquals(1, reads)

        advanceTimeBy(1)
        advanceUntilIdle()
        assertEquals(2, reads)
    }

    @Test
    fun should_recordOpenedOnlyForLibraryScope_when_fromSearch() = runTest {
        val openStore = LibraryOpenStore.InMemory()
        val pipeline = pipeline(
            openStore = openStore,
            clock = { 1234L },
        )

        pipeline.recordOpened(
            kind = LibraryOpenKind.Album,
            id = MediaId.subsonic("al-catalog").toString(),
            fromSearch = true,
            searchScope = LibrarySearchScope.SpotifyGlobal,
        )
        pipeline.recordOpened(
            kind = LibraryOpenKind.Album,
            id = MediaId.subsonic("al-lib").toString(),
            fromSearch = true,
            searchScope = LibrarySearchScope.CurrentLibrary,
        )
        advanceUntilIdle()

        val recorded = openStore.observe("p1", MediaId.PROVIDER_SUBSONIC).first()
        assertEquals(mapOf("al-lib" to 1234L), recorded.albums)
    }

    @Test
    fun should_persistSelectedSortAndNotifyBeforeApply_when_selectSortIsValid() = runTest {
        val sortStore = LibrarySortStore.InMemory()
        val pipeline = pipeline(sortStore = sortStore)
        val options = mapOf(LibraryTab.Albums to listOf(LibrarySort.Recents, LibrarySort.Alphabetical))
        val initial = mapOf(LibraryTab.Albums to LibrarySort.Recents)
        var notified: Map<LibraryTab, LibrarySort>? = null

        // Unsupported sort is ignored.
        pipeline.selectSort(LibraryTab.Albums, LibrarySort.Creator, initial, options) { notified = it }
        assertNull(notified)
        assertNull(sortStore.sortFor("p1", LibraryTab.Albums))

        // Valid sort persists and invokes callback.
        pipeline.selectSort(LibraryTab.Albums, LibrarySort.Alphabetical, initial, options) { notified = it }
        assertEquals(LibrarySort.Alphabetical, sortStore.sortFor("p1", LibraryTab.Albums))
        assertEquals(LibrarySort.Alphabetical, notified?.get(LibraryTab.Albums))
    }

    @Test
    fun should_sortSongsByTitleIgnoringArticles_when_sortSongsByTitleRuns() = runTest {
        val pipeline = pipeline()
        val tracks = listOf(
            track("1", "Zebra"),
            track("2", "The Apple"),
            track("3", "Banana"),
        )

        val sorted = pipeline.sortSongsByTitle(tracks, LibraryIgnoredArticles)

        assertEquals(listOf("The Apple", "Banana", "Zebra"), sorted.map(Track::title))
    }

    @Test
    fun should_listThePinnedFirstInEveryViewAndSort_when_somethingIsPinned() = runTest {
        val pipeline = pipeline()
        val inputs = LibraryListInputs(
            artists = listOf(artist("z", "Zedd"), artist("b", "The Beatles"), artist("a", "ABBA")),
            albums = listOf(album("al1", "Bloom", "2024-03-01T00:00:00Z"), album("al2", "Yes", "2020-03-01T00:00:00Z")),
            playlists = listOf(playlist("p1", ownedByMe = true), playlist("p2", ownedByMe = true)),
            allSettled = true,
            allHoldsPlaylists = true,
            pins = LibraryPins(
                listOf("album:subsonic:al2", "blend:elsewhere", "artist:subsonic:z", "playlist:subsonic:p2"),
            ),
        )
        for (sort in LibrarySort.entries) {
            val sorts = LibraryTab.entries.associateWith { sort }
            val plain = pipeline.sortLists(inputs.copy(sorts = sorts, pins = LibraryPins.None)).lists
            val pinned = pipeline.sortLists(inputs.copy(sorts = sorts)).lists

            assertEquals("$sort", listOf("album:subsonic:al2", "artist:subsonic:z", "playlist:subsonic:p2"), pinned.all!!.take(3).map { it.key })
            // The rest, exactly as without pins.
            assertEquals("$sort", plain.all!!.filterNot { it.key in inputs.pins }, pinned.all!!.drop(3))
            assertEquals("$sort", "z", pinned.artists!!.first().id.rawId)
            assertEquals("$sort", "al2", pinned.albums!!.first().id.rawId)
            assertEquals("$sort", "p2", pinned.playlists!!.first().id.rawId)
            assertEquals("$sort", plain.artists!!.filterNot { it.id.rawId == "z" }, pinned.artists!!.drop(1))
        }
    }

    @Test
    fun should_keepTheLettersOnTheirItems_when_anArtistIsPinned() = runTest {
        val lists = pipeline().sortLists(
            LibraryListInputs(
                artists = listOf(artist("z", "Zedd"), artist("b", "The Beatles"), artist("a", "ABBA")),
                ignoredArticles = LibraryIgnoredArticles,
                sorts = mapOf(LibraryTab.Artists to LibrarySort.Alphabetical),
                pins = LibraryPins(listOf("artist:subsonic:z")),
            ),
        ).lists

        assertEquals(listOf("Zedd", "ABBA", "The Beatles"), lists.artists?.map(Artist::name))
        assertEquals(
            listOf(FastScrollSection(RecentsLabel.Pinned.key, 0), FastScrollSection("A", 1), FastScrollSection("B", 2)),
            lists.sections[LibraryTab.Artists],
        )
    }

    @Test
    fun should_moveTheItemAndBack_when_pinnedAndUnpinned() = runTest {
        val pinStore = LibraryPinStore.InMemory()
        val pipeline = pipeline(pinStore = pinStore)
        pipeline.start()
        pipeline.applySortSettings(
            LibrarySortSettings(emptyMap(), mapOf(LibraryTab.Artists to LibrarySort.Alphabetical), emptyList()),
            capabilities = emptySet(),
        )
        pipeline.updateLists(1L, listOf(artist("a", "A"), artist("b", "B"), artist("c", "C")), null, null, allSettled = true)
        advanceUntilIdle()
        assertEquals(listOf("A", "B", "C"), pipeline.lastSorted?.artists?.map(Artist::name))

        pinStore.setPinned("p1", "artist:subsonic:c", true)
        advanceUntilIdle()
        assertEquals(listOf("C", "A", "B"), pipeline.lastSorted?.artists?.map(Artist::name))
        assertEquals(listOf("artist:subsonic:c"), pipeline.lastSorted?.pins?.keys)

        // Another account's pin moves nothing here.
        pinStore.setPinned("p2", "artist:subsonic:b", true)
        pinStore.setPinned("p1", "artist:subsonic:c", false)
        advanceUntilIdle()
        assertEquals(listOf("A", "B", "C"), pipeline.lastSorted?.artists?.map(Artist::name))
    }

    private fun pipeline(
        dispatcher: TestDispatcher = mainDispatcherRule.dispatcher,
        sortStore: LibrarySortStore = LibrarySortStore.InMemory(),
        recentsSource: LibraryRecentsSource = LibraryRecentsSource.None,
        openStore: LibraryOpenStore = LibraryOpenStore.InMemory(),
        pinStore: LibraryPinStore = LibraryPinStore.InMemory(),
        clock: () -> Long = { 0L },
        nameOrder: () -> Comparator<String> = { String.CASE_INSENSITIVE_ORDER },
        scrollIndex: () -> LibraryScrollIndex = { JvmLibraryScrollIndex },
        currentDataGeneration: () -> Long = { 1L },
        onSorted: (SortedLibraryLists) -> Unit = {},
    ): LibrarySortPipeline = LibrarySortPipeline(
        scope = testScope,
        sortStore = sortStore,
        recentsSource = recentsSource,
        openStore = openStore,
        pinStore = pinStore,
        clock = clock,
        sortDispatcher = dispatcher,
        nameOrder = nameOrder,
        scrollIndex = scrollIndex,
        currentProfileId = { "p1" },
        currentProfileIdFlow = flowOf("p1"),
        activeProviderIdFlow = flowOf(MediaId.PROVIDER_SUBSONIC),
        currentDataGeneration = currentDataGeneration,
        onSorted = onSorted,
    )

    private fun artist(id: String, name: String) = Artist(MediaId.subsonic(id), name, null, null)

    private fun album(id: String, name: String, added: String? = null) = Album(
        id = MediaId.subsonic(id),
        name = name,
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = null,
        durationSec = null,
        year = null,
        genre = null,
        libraryAddedAt = added,
    )

    private fun playlist(id: String, ownedByMe: Boolean?) = Playlist(
        id = MediaId.subsonic(id),
        name = id,
        owner = null,
        coverArt = null,
        songCount = null,
        durationSec = null,
        ownedByMe = ownedByMe,
    )

    private fun track(id: String, title: String) = Track(
        id = MediaId.subsonic(id),
        title = title,
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = null,
        durationSec = null,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )
}
