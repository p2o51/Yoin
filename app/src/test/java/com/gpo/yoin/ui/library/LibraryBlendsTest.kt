package com.gpo.yoin.ui.library

import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.repository.LibraryRecents
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.component.ReleaseKindFilter
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** YOI-162: a Blend is listed as a playlist is — in All, in Playlists, in its own view — while Labs' Blend is on. */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryBlendsTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val viewModels = LibraryTestViewModelStore()

    @After
    fun tearDown() {
        viewModels.clear()
    }

    private val sorter = LibrarySorter(String.CASE_INSENSITIVE_ORDER)
    private val zed = playlist("zed", added = "2024-01-01T00:00:00Z")
    private val ann = playlist("ann", added = "2020-01-01T00:00:00Z", owner = "ann", ownedByMe = false)
    private val mix = blend("mix", createdAt = parseLibraryDate("2022-01-01T00:00:00Z")!!)

    // ── Order ───────────────────────────────────────────────────────────

    @Test
    fun should_takeItsPlaceAmongPlaylists_when_sortedAnyWay() {
        val blends = listOf(LibraryItem.BlendItem(mix, owner = "me"))
        fun order(sort: LibrarySort, by: LibrarySorter = sorter) =
            by.playlistItems(listOf(zed, ann), blends, sort).map { it.name }

        assertEquals(listOf("ann", "mix", "zed"), order(LibrarySort.Alphabetical))
        assertEquals(listOf("zed", "mix", "ann"), order(LibrarySort.RecentlyAdded))
        // With no opens on record, Recents is Recently added; an opened Blend then leads.
        assertEquals(listOf("zed", "mix", "ann"), order(LibrarySort.Recents))
        val opened = LibrarySorter(String.CASE_INSENSITIVE_ORDER, LibraryRecents(blends = mapOf("mix" to 9L)))
        assertEquals(listOf("mix", "zed", "ann"), order(LibrarySort.Recents, opened))
        // By creator it stands with the playlists the listener made.
        assertEquals(listOf("ann", "mix", "zed"), order(LibrarySort.Creator))
    }

    @Test
    fun should_offerThreeOrders_when_onItsOwnView() {
        val features = com.gpo.yoin.data.source.ServiceFeatureCatalog.appleMusic
        assertEquals(
            listOf(LibrarySort.Recents, LibrarySort.RecentlyAdded, LibrarySort.Alphabetical),
            librarySortOptions(LibraryTab.Blends, features),
        )
        assertTrue(LibraryTab.Blends !in LibraryTab.Chips)
    }

    // ── Cells ───────────────────────────────────────────────────────────

    @Test
    fun should_keepOneKey_when_itShowsInThreeViews() {
        val state = content(blends = listOf(mix))
        listOf(LibraryTab.All, LibraryTab.Playlists, LibraryTab.Blends).forEach { tab ->
            assertTrue("in $tab", LibraryPinKey.blend("mix") in keys(state.copy(selectedTab = tab)))
        }
    }

    @Test
    fun should_keepBlends_when_playlistsAreNarrowedToByYou() {
        val state = content(blends = listOf(mix)).copy(
            selectedTab = LibraryTab.Playlists,
            playlistsByYou = PlaylistsByYou(available = true, selected = true),
        )
        assertEquals(listOf("playlist:${zed.id}", LibraryPinKey.blend("mix")), keys(state).drop(1))
    }

    @Test
    fun should_sayItIsEmpty_when_thereIsNoBlendYet() {
        val cells = libraryCollection(
            content(blends = emptyList()).copy(selectedTab = LibraryTab.Blends),
            emptyList(),
            ReleaseKindFilter.All,
        ).cells
        assertEquals(LibraryCell.Status(LibraryTab.Blends, loading = false), cells.last())
    }

    // ── View model ──────────────────────────────────────────────────────

    @Test
    fun should_listBlendsWithPlaylists_when_labsIsOn() = runTest {
        val viewModel = libraryViewModel(MutableStateFlow(listOf(mix)))
        advanceUntilIdle()
        viewModel.ensureSelectedTabLoaded()
        advanceUntilIdle()

        val state = viewModel.content()
        assertEquals(1, state.allItems.orEmpty().count { it is LibraryItem.BlendItem })
        assertEquals(listOf("zed", "mix", "ann"), state.playlistItems.orEmpty().map { it.name })
        // The plain playlists (search, pickers) stay playlists alone.
        assertEquals(listOf("zed", "ann"), state.playlists.orEmpty().map(Playlist::name))
        assertEquals("me", state.playlistItems.orEmpty().filterIsInstance<LibraryItem.BlendItem>().single().owner)
    }

    @Test
    fun should_showLibraryAsBefore_when_labsIsOff() = runTest {
        val viewModel = libraryViewModel(MutableStateFlow(null))
        advanceUntilIdle()
        viewModel.ensureSelectedTabLoaded()
        advanceUntilIdle()
        viewModel.selectTab(LibraryTab.Blends)
        advanceUntilIdle()

        val state = viewModel.content()
        assertEquals(LibraryTab.All, state.selectedTab)
        assertNull(state.blends)
        assertTrue(state.allItems.orEmpty().none { it is LibraryItem.BlendItem })
        assertEquals(listOf("zed", "ann"), state.playlistItems.orEmpty().map { it.name })
    }

    @Test
    fun should_goBackToAll_when_labsIsTurnedOffOnTheBlendsView() = runTest {
        val blends = MutableStateFlow<List<BlendSummary>?>(listOf(mix))
        val viewModel = libraryViewModel(blends)
        advanceUntilIdle()
        viewModel.selectTab(LibraryTab.Blends)
        advanceUntilIdle()
        assertEquals(LibraryTab.Blends, viewModel.content().selectedTab)
        assertEquals(listOf(mix), viewModel.content().blends)

        blends.value = null
        advanceUntilIdle()

        val state = viewModel.content()
        assertEquals(LibraryTab.All, state.selectedTab)
        assertTrue(state.allItems.orEmpty().none { it is LibraryItem.BlendItem })
    }

    @Test
    fun should_standWithTheOtherPins_when_pinned() {
        val other = blend("other", createdAt = parseLibraryDate("2023-01-01T00:00:00Z")!!)
        val inputs = LibraryListInputs(
            playlists = listOf(zed, ann),
            blends = listOf(other, mix),
            allSettled = true,
            allHoldsPlaylists = true,
            pins = LibraryPins(listOf("playlist:${ann.id}", LibraryPinKey.blend("mix"), "playlist:${zed.id}")),
        )
        for (sort in LibrarySort.entries) {
            val lists = pipeline().sortLists(inputs.copy(sorts = LibraryTab.entries.associateWith { sort })).lists
            // In the order pinned, whatever they are; the Blend that isn't comes after them.
            val order = listOf("ann", "mix", "zed", "other")
            assertEquals("$sort in All", order, lists.all.orEmpty().map { it.name })
            assertEquals("$sort in Playlists", order, lists.playlistItems.orEmpty().map { it.name })
            assertEquals("$sort in Blends", listOf(mix, other), lists.blends)
        }
    }

    @Test
    fun should_moveForEveryAccount_when_aBlendIsPinned() = runTest {
        val pins = LibraryPinStore.InMemory()
        val viewModel = libraryViewModel(MutableStateFlow(listOf(mix)), pins = pins)
        advanceUntilIdle()
        viewModel.ensureSelectedTabLoaded()
        advanceUntilIdle()
        assertEquals("zed", viewModel.content().playlistItems.orEmpty().first().name)

        // Pinned while another account was in use.
        val target = LibraryEntityMenuTarget.BlendTarget(mix, LibraryBlendSlot(LibraryBlendChip(selected = false) {}))
        pins.setPinned("another-profile", target.pinKey, pinned = true)
        advanceUntilIdle()

        val state = viewModel.content()
        assertEquals("mix", state.playlistItems.orEmpty().first().name)
        assertEquals("mix", state.allItems.orEmpty().first().name)
        assertTrue(target.pinKey in state.pins)
        assertTrue(state.lists(target))
    }

    @Test
    fun should_waitForTheLibrary_when_onlyTheBlendsAreRead() {
        val pipeline = pipeline()
        val waiting = LibraryListInputs(blends = listOf(mix), allHoldsPlaylists = true)
        assertNull(pipeline.sortLists(waiting).lists.all)
        assertEquals(1, pipeline.sortLists(waiting.copy(allSettled = true)).lists.all?.size)
    }

    @Test
    fun should_countForRecents_when_aBlendIsOpened() = runTest {
        val opens = LibraryOpenStore.InMemory()
        val viewModel = libraryViewModel(MutableStateFlow(listOf(mix)), opens)
        advanceUntilIdle()

        viewModel.recordBlendOpened("mix")
        advanceUntilIdle()

        val recorded = opens.observe("test-profile", MediaId.PROVIDER_SUBSONIC).first()
        assertEquals(mapOf("mix" to 77L), recorded.blends)
        assertTrue(recorded.playlists.isEmpty())
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private val LibraryItem.name: String
        get() = when (this) {
            is LibraryItem.PlaylistItem -> playlist.name
            is LibraryItem.BlendItem -> blend.title
            else -> key
        }

    private fun keys(state: LibraryUiState.Content): List<Any> =
        libraryCollection(state, emptyList(), ReleaseKindFilter.All).cells.map { it.key }

    private fun content(blends: List<BlendSummary>): LibraryUiState.Content {
        val items = sorter.playlistItems(listOf(zed, ann), blends.map { LibraryItem.BlendItem(it) }, LibrarySort.RecentlyAdded)
        return LibraryUiState.Content(
            selectedTab = LibraryTab.All,
            artists = emptyList(),
            albums = emptyList(),
            songs = emptyList(),
            playlists = listOf(zed, ann),
            favorites = null,
            searchQuery = "",
            searchResults = null,
            isSearching = false,
            allItems = items,
            playlistItems = items,
            blends = blends,
        )
    }

    private fun LibraryViewModel.content() = uiState.value as LibraryUiState.Content

    private fun blend(id: String, createdAt: Long) = BlendSummary(
        id = id,
        title = id,
        blockCount = 0,
        trackCount = 0,
        coverRefs = emptyList(),
        providers = emptySet(),
        createdAt = createdAt,
        updatedAt = createdAt,
        lastRefreshedAt = 0L,
    )

    private fun playlist(id: String, added: String, owner: String = "me", ownedByMe: Boolean = true) = Playlist(
        id = MediaId.subsonic(id),
        name = id,
        owner = owner,
        coverArt = null,
        songCount = null,
        durationSec = null,
        ownedByMe = ownedByMe,
        libraryAddedAt = added,
    )

    private fun pipeline() = LibrarySortPipeline(
        scope = kotlinx.coroutines.CoroutineScope(mainDispatcherRule.dispatcher),
        sortStore = LibrarySortStore.InMemory(),
        recentsSource = com.gpo.yoin.data.repository.LibraryRecentsSource.None,
        openStore = LibraryOpenStore.InMemory(),
        pinStore = LibraryPinStore.InMemory(),
        clock = { 0L },
        sortDispatcher = mainDispatcherRule.dispatcher,
        nameOrder = { String.CASE_INSENSITIVE_ORDER },
        scrollIndex = { JvmLibraryScrollIndex },
        currentProfileId = { "p" },
        currentProfileIdFlow = flowOf("p"),
        activeProviderIdFlow = flowOf(MediaId.PROVIDER_SUBSONIC),
        currentDataGeneration = { 0L },
        onSorted = {},
    )

    private fun libraryViewModel(
        blends: MutableStateFlow<List<BlendSummary>?>,
        opens: LibraryOpenStore = LibraryOpenStore.InMemory(),
        pins: LibraryPinStore = LibraryPinStore.InMemory(),
    ) = viewModels.track {
        LibraryViewModel(
            repository = subsonicLibrary(listOf(zed, ann)),
            openStore = opens,
            pinStore = pins,
            clock = { 77L },
            sortDispatcher = mainDispatcherRule.dispatcher,
            nameOrder = { String.CASE_INSENSITIVE_ORDER },
            scrollIndex = { JvmLibraryScrollIndex },
            blends = blends,
        )
    }

    private fun subsonicLibrary(playlists: List<Playlist>): YoinRepository =
        mockk<YoinRepository>(relaxed = true).also { repository ->
            val capabilities = setOf(Capability.FAVORITES, Capability.RANDOM_SONGS, Capability.PLAYLISTS_READ)
            every { repository.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
            every { repository.currentCapabilities() } returns capabilities
            every { repository.activeProviderId } returns flowOf(MediaId.PROVIDER_SUBSONIC)
            every { repository.capabilities } returns flowOf(capabilities)
            every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
            every { repository.trackLibraryStates } returns flowOf(emptyMap())
            every { repository.currentProfileId() } returns "test-profile"
            every { repository.currentProfileIdFlow } returns flowOf("test-profile")
            every { repository.libraryRevision } returns flowOf(0L)
            coEvery { repository.getArtists() } returns emptyList()
            coEvery { repository.getAlbumList("newest", size = 500) } returns emptyList<Album>()
            coEvery { repository.getPlaylists() } returns playlists
        }
}
