package com.gpo.yoin.ui.blend

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.blend.BlendAddResult
import com.gpo.yoin.data.blend.BlendProfiles
import com.gpo.yoin.data.blend.BlendRepository
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BlendPickerAndHelpersTest {

    private val mainDispatcher = StandardTestDispatcher()
    private lateinit var db: YoinDatabase

    private val appleProfile = Profile(
        id = "prof-apple",
        provider = MediaId.PROVIDER_APPLE_MUSIC,
        displayName = "Apple Music",
        credentialsJson = "",
        createdAt = 1L,
    )
    private val navidromeProfile = Profile(
        id = "prof-nav",
        provider = MediaId.PROVIDER_SUBSONIC,
        displayName = "Home Navidrome",
        credentialsJson = "",
        createdAt = 2L,
    )
    private val spotifyProfile = Profile(
        id = "prof-spotify",
        provider = MediaId.PROVIDER_SPOTIFY,
        displayName = "Spotify",
        credentialsJson = "",
        createdAt = 3L,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, YoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun should_findAPlaylistByNameAndOwner_whateverTheAccents_when_filteringThePicker() {
        fun item(id: String, name: String, owner: String) = BlendPickerPlaylistItem(
            Playlist(MediaId(MediaId.PROVIDER_SPOTIFY, id), name, owner, coverArt = null, songCount = null, durationSec = null),
            coverUrl = null,
        )
        val rows = listOf(item("a", "Beyoncé Best", "Ann"), item("b", "Road Trip", "Ann"))
        assertEquals(listOf(rows[0]), filterPickerPlaylists(rows, "beyonce ann"))
        assertEquals(rows, filterPickerPlaylists(rows, " ann"))
        assertEquals(rows, filterPickerPlaylists(rows, " "))
    }

    @Test
    fun should_gateAddToBlendOnLabsToggleAndSupportedProvider() {
        assertFalse(canAddToBlend(blendLabsEnabled = false, provider = MediaId.PROVIDER_APPLE_MUSIC))
        assertFalse(canAddToBlend(blendLabsEnabled = false, provider = MediaId.PROVIDER_SUBSONIC))
        assertTrue(canAddToBlend(blendLabsEnabled = true, provider = MediaId.PROVIDER_APPLE_MUSIC))
        assertTrue(canAddToBlend(blendLabsEnabled = true, provider = MediaId.PROVIDER_SUBSONIC))
        assertFalse(canAddToBlend(blendLabsEnabled = true, provider = MediaId.PROVIDER_SPOTIFY))
        assertFalse(canAddToBlend(blendLabsEnabled = true, provider = null))
    }

    @Test
    fun should_keepSpotifyDisabledAndBrowseSupportedAccountsWithoutSwitchingActiveProfile() = runTest(mainDispatcher) {
        val profilesFlow = MutableStateFlow(listOf(spotifyProfile, appleProfile, navidromeProfile))
        var activeId = spotifyProfile.id

        val applePlaylist = Playlist(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "pl-am"),
            name = "Apple Chill",
            owner = "Me",
            songCount = 12,
            durationSec = 2400,
            coverArt = CoverRef.Url("https://example.com/am.jpg"),
        )
        val navTrack = Track(
            id = MediaId.subsonic("tr-nav"),
            title = "Midnight Rain",
            artist = "Nav Artist",
            artistId = null,
            album = "Nav Album",
            albumId = null,
            coverArt = CoverRef.SourceRelative("cov-1"),
            durationSec = 210,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )

        val appleLibrary = mockk<MusicLibrary>(relaxed = true)
        coEvery { appleLibrary.getPlaylists() } returns listOf(applePlaylist)
        val appleSource = mockk<MusicSource>(relaxed = true)
        every { appleSource.id } returns MediaId.PROVIDER_APPLE_MUSIC
        every { appleSource.capabilities } returns setOf(Capability.PLAYLISTS_READ, Capability.LIBRARY_SONGS)
        every { appleSource.library() } returns appleLibrary
        every { appleSource.resolveCoverUrl(any(), any()) } answers {
            (firstArg<CoverRef>() as? CoverRef.Url)?.url
        }

        val navLibrary = mockk<MusicLibrary>(relaxed = true)
        coEvery { navLibrary.getPlaylists() } returns emptyList()
        coEvery { navLibrary.getStarred() } returns Starred(tracks = listOf(navTrack))
        coEvery { navLibrary.searchLibrary("Midnight") } returns SearchResults(tracks = listOf(navTrack))
        val navSource = mockk<MusicSource>(relaxed = true)
        every { navSource.id } returns MediaId.PROVIDER_SUBSONIC
        every { navSource.capabilities } returns setOf(Capability.PLAYLISTS_READ, Capability.SEARCH)
        every { navSource.library() } returns navLibrary
        every { navSource.resolveCoverUrl(any(), any()) } returns "https://nav.local/cover/cov-1"

        val sources = mapOf(
            appleProfile.id to appleSource,
            navidromeProfile.id to navSource,
        )
        val addedPlaylists = mutableListOf<Pair<String, String>>()
        val addedTracks = mutableListOf<Pair<String, String>>()

        val controllerScope = CoroutineScope(SupervisorJob() + mainDispatcher)
        val controller = BlendPickerController(
            scope = controllerScope,
            profilesFlow = profilesFlow,
            activeProfileId = { activeId },
            withSourceFor = { profileId, block ->
                val src = sources[profileId] ?: return@BlendPickerController false
                block(src)
                true
            },
            onAddTrack = { track, profile ->
                addedTracks += profile.id to track.id.toString()
                BlendAddResult.Added("blk-t", 1)
            },
            onAddPlaylist = { playlist, profile ->
                addedPlaylists += profile.id to playlist.id.toString()
                BlendAddResult.Added("blk-p", 12)
            },
            searchDebounceMs = 0L,
        )

        advanceUntilIdle()
        val initial = controller.state.value
        // Active profile is Spotify, so picker skips Spotify and auto-selects Apple Music
        assertTrue("Expected unsupported Spotify in state=$initial", initial.hasUnsupportedSpotify)
        assertEquals(appleProfile.id, initial.selectedProfileId)
        assertEquals(1, initial.playlists.size)
        assertEquals("Apple Chill", initial.playlists.first().playlist.name)

        // Attempting to select Spotify is ignored
        controller.selectAccount(spotifyProfile.id)
        advanceUntilIdle()
        assertEquals(appleProfile.id, controller.state.value.selectedProfileId)

        // Add playlist from Apple Music
        controller.addPlaylist(applePlaylist)
        advanceUntilIdle()
        assertEquals(listOf(appleProfile.id to applePlaylist.id.toString()), addedPlaylists)
        assertTrue(playlistPickerKey(appleProfile.id, applePlaylist.id) in controller.state.value.addedKeys)

        // Switch picker to Navidrome and Songs tab without touching activeProfileId
        controller.selectAccount(navidromeProfile.id)
        controller.selectTab(BlendPickerTab.SONGS)
        advanceUntilIdle()
        assertEquals(spotifyProfile.id, activeId)
        assertEquals(1, controller.state.value.songs.size)
        assertEquals("https://nav.local/cover/cov-1", controller.state.value.songs.first().coverUrl)

        controller.updateQuery("Midnight")
        advanceUntilIdle()
        assertEquals(1, controller.state.value.songs.size)

        controller.addTrack(navTrack)
        advanceUntilIdle()
        assertEquals(listOf(navidromeProfile.id to navTrack.id.toString()), addedTracks)
        assertTrue(trackPickerKey(navidromeProfile.id, navTrack.id) in controller.state.value.addedKeys)
        controllerScope.cancel()
    }

    @Test
    fun should_offerRetry_when_theServiceFailsASongSearch() = runTest(mainDispatcher) {
        val library = mockk<MusicLibrary>()
        coEvery { library.searchLibrary(any()) } returns SearchResults()
        coEvery { library.search(any()) } throws IOException("unreachable")
        val source = mockk<MusicSource>()
        every { source.library() } returns library
        every { source.capabilities } returns emptySet()
        val controllerScope = CoroutineScope(SupervisorJob() + mainDispatcher)
        val controller = BlendPickerController(
            scope = controllerScope,
            profilesFlow = MutableStateFlow(listOf(navidromeProfile)),
            activeProfileId = { navidromeProfile.id },
            withSourceFor = { _, block ->
                block(source)
                true
            },
            onAddTrack = { _, _ -> error("not used") },
            onAddPlaylist = { _, _ -> error("not used") },
            searchDebounceMs = 0L,
        )
        controller.selectTab(BlendPickerTab.SONGS)
        controller.updateQuery("night")
        advanceUntilIdle()
        assertTrue(controller.state.value.loadError)
        assertFalse(controller.state.value.isLoading)

        coEvery { library.search(any()) } returns SearchResults()
        controller.retry()
        advanceUntilIdle()
        assertFalse(controller.state.value.loadError)
        controllerScope.cancel()
    }

    @Test
    fun should_createRenameAndDeleteBlends_when_usingBlendListViewModel() = runTest(mainDispatcher) {
        val profiles = object : BlendProfiles {
            override val profiles: Flow<List<Profile>> = MutableStateFlow(listOf(appleProfile))
            override suspend fun activeProfile(): Profile = appleProfile
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
        }
        val repo = BlendRepository(dao = db.blendDao(), profiles = profiles, clock = { 5_000L })
        val vm = BlendListViewModel(
            blendRepository = repo,
            coverResolver = BlendCoverResolver.DirectOnly,
        )

        val collector = launch { vm.uiState.collect {} }
        advanceUntilIdle()
        val empty = vm.uiState.first { it is BlendListUiState.Ready } as BlendListUiState.Ready
        assertTrue(empty.blends.isEmpty())

        var createdId: String? = null
        vm.createBlend("Road Trip") { createdId = it }
        advanceUntilIdle()
        val afterCreate = vm.uiState.first {
            it is BlendListUiState.Ready && it.blends.size == 1
        } as BlendListUiState.Ready
        assertEquals("Road Trip", afterCreate.blends.single().title)
        assertEquals(afterCreate.blends.single().id, createdId)

        val blendId = requireNotNull(createdId)
        vm.renameBlend(blendId, "Night Drive")
        advanceUntilIdle()
        val afterRename = vm.uiState.first {
            it is BlendListUiState.Ready && it.blends.singleOrNull()?.title == "Night Drive"
        } as BlendListUiState.Ready
        assertEquals("Night Drive", afterRename.blends.single().title)

        vm.deleteBlend(blendId, "Night Drive")
        advanceUntilIdle()
        val afterDelete = vm.uiState.first {
            it is BlendListUiState.Ready && it.blends.isEmpty()
        } as BlendListUiState.Ready
        assertTrue(afterDelete.blends.isEmpty())

        collector.cancel()
    }

    @Test
    fun should_keepTheListStill_when_aNewBlendsPageSlidesIn() = runTest(mainDispatcher) {
        val profiles = object : BlendProfiles {
            override val profiles: Flow<List<Profile>> = MutableStateFlow(listOf(appleProfile))
            override suspend fun activeProfile(): Profile = appleProfile
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
        }
        val repo = BlendRepository(dao = db.blendDao(), profiles = profiles, clock = { 5_000L })
        val vm = BlendListViewModel(blendRepository = repo, coverResolver = BlendCoverResolver.DirectOnly)
        var openedAt = -1L
        var listedAt = -1L
        val collector = launch {
            vm.uiState.collect { state ->
                val listed = (state as? BlendListUiState.Ready)?.blends.orEmpty().isNotEmpty()
                if (listed && listedAt < 0) listedAt = testScheduler.currentTime
            }
        }
        vm.uiState.first { it is BlendListUiState.Ready }
        vm.createBlend("Road Trip") { openedAt = testScheduler.currentTime }
        vm.uiState.first { it is BlendListUiState.Ready && it.blends.size == 1 }
        advanceUntilIdle()
        assertTrue("the page opened", openedAt >= 0)
        assertTrue("listed ${listedAt - openedAt} ms after the page", listedAt - openedAt >= 500)
        collector.cancel()
    }

    @Test
    fun should_stillDeleteABlend_when_thePageGoesWhileItsDialogFades() = runTest(mainDispatcher) {
        val profiles = object : BlendProfiles {
            override val profiles: Flow<List<Profile>> = MutableStateFlow(listOf(appleProfile))
            override suspend fun activeProfile(): Profile = appleProfile
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
        }
        val repo = BlendRepository(dao = db.blendDao(), profiles = profiles, clock = { 5_000L })
        val id = repo.createBlend("Road Trip").id
        val vm = BlendListViewModel(blendRepository = repo, coverResolver = BlendCoverResolver.DirectOnly)
        val store = ViewModelStore().apply { put("blends", vm) }
        vm.deleteBlend(id, "Road Trip")
        store.clear()
        advanceUntilIdle()
        assertTrue(repo.observeBlends().first { it.isEmpty() }.isEmpty())
    }

    @Test
    fun should_beLoadingAtOnce_when_theTabIsSwitched() = runTest(mainDispatcher) {
        val controllerScope = CoroutineScope(SupervisorJob() + mainDispatcher)
        val controller = BlendPickerController(
            scope = controllerScope,
            profilesFlow = MutableStateFlow(listOf(navidromeProfile)),
            activeProfileId = { navidromeProfile.id },
            withSourceFor = { _, _ -> true },
            onAddTrack = { _, _ -> error("not used") },
            onAddPlaylist = { _, _ -> error("not used") },
            searchDebounceMs = 0L,
        )
        advanceUntilIdle()
        assertFalse(controller.state.value.isLoading)
        controller.selectTab(BlendPickerTab.SONGS)
        assertTrue(controller.state.value.isLoading)
        advanceUntilIdle()
        assertFalse(controller.state.value.isLoading)
        controllerScope.cancel()
    }

    @Test
    fun should_handleReorderAndQuickAddHelpersCleanly() {
        assertEquals(listOf("b", "a", "c"), reorderBlockIds(listOf("a", "b", "c"), 0, 1))
        assertEquals(listOf("c", "a", "b"), reorderBlockIds(listOf("a", "b", "c"), 2, 0))
        assertNull(reorderBlockIds(listOf("a", "b"), 0, 0))
        assertNull(reorderBlockIds(listOf("a", "b"), -1, 1))
        assertNull(reorderBlockIds(listOf("a", "b"), 0, 5))

        assertEquals("Apple Music", providerBadgeLabel(MediaId.PROVIDER_APPLE_MUSIC, "Apple Music", "Apple Music"))
        assertEquals("Home NAS", providerBadgeLabel(MediaId.PROVIDER_SUBSONIC, "Navidrome", "Home NAS"))

        val host = BlendQuickAddHost()
        assertNull(host.pendingTarget.value)
        host.requestOpenBlend("blend-42")
        assertEquals("blend-42", host.openBlendRequest.value)
        host.consumeOpenBlend("blend-42")
        assertNull(host.openBlendRequest.value)
    }
}
