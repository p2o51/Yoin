package com.gpo.yoin.ui.blend

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendDetail
import com.gpo.yoin.data.blend.BlendProfiles
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.data.blend.BlendRepository
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BlendViewModelTest {

    private val mainDispatcher = StandardTestDispatcher()
    private lateinit var db: YoinDatabase
    private lateinit var profiles: FakeBlendProfiles
    private lateinit var repository: BlendRepository
    private var nowMs: Long = 10_000L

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

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, YoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        profiles = FakeBlendProfiles(listOf(appleProfile, navidromeProfile))
        var seq = 0
        repository = BlendRepository(
            dao = db.blendDao(),
            profiles = profiles,
            clock = { nowMs },
            newId = { "id-${++seq}" },
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun should_flattenPlayableQueueAndStartAtExactIndex_when_playingTracksAndPlaylists() = runTest(mainDispatcher) {
        val blend = repository.createBlend("Commute")
        val navPlaylist = samplePlaylist(
            id = MediaId.subsonic("pl-1"),
            name = "Morning Jazz",
            tracks = listOf(
                sampleTrack(MediaId.subsonic("s1"), "Track 1"),
                sampleTrack(MediaId.subsonic("s2"), "Track 2"),
            ),
        )
        profiles.registerSource(navidromeProfile.id, mockPlaylistSource(navPlaylist))
        repository.addPlaylistBlock(blend.id, navPlaylist, navidromeProfile)
        repository.addTrackBlock(
            blend.id,
            sampleTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1001"), "Apple Single"),
            appleProfile,
        )

        val playCalls = mutableListOf<PlayCall>()
        val viewModel = BlendViewModel(
            blendId = blend.id,
            blendRepository = repository,
            coverResolver = BlendCoverResolver.DirectOnly,
            onPlayBlend = { detail, entries, startIndex, shuffled ->
                playCalls += PlayCall(detail, entries, startIndex, shuffled)
            },
            clock = { nowMs },
        )

        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        val content = viewModel.uiState.first { it is BlendDetailUiState.Content } as BlendDetailUiState.Content
        assertEquals(3, content.playableEntries.size)

        val playlistBlock = content.detail.blocks[0]
        val singleBlock = content.detail.blocks[1]

        viewModel.playPlaylistTrack(playlistBlock.id, playlistBlock.tracks[1].id)
        viewModel.playTrackBlock(singleBlock.id)
        viewModel.playAll(shuffled = true)

        assertEquals(3, playCalls.size)
        assertEquals(1, playCalls[0].startIndex)
        assertFalse(playCalls[0].shuffled)
        assertEquals(2, playCalls[1].startIndex)
        assertFalse(playCalls[1].shuffled)
        assertEquals(0, playCalls[2].startIndex)
        assertTrue(playCalls[2].shuffled)

        collector.cancel()
    }

    @Test
    fun should_hideAndRestorePlaylistTrackAndUnlinkBlock_when_editingBlend() = runTest(mainDispatcher) {
        val blend = repository.createBlend("Focus")
        val navPlaylist = samplePlaylist(
            id = MediaId.subsonic("pl-focus"),
            name = "Deep Focus",
            tracks = listOf(
                sampleTrack(MediaId.subsonic("s1"), "One"),
                sampleTrack(MediaId.subsonic("s2"), "Two"),
                sampleTrack(MediaId.subsonic("s3"), "Three"),
            ),
        )
        profiles.registerSource(navidromeProfile.id, mockPlaylistSource(navPlaylist))
        repository.addPlaylistBlock(blend.id, navPlaylist, navidromeProfile)

        val viewModel = BlendViewModel(
            blendId = blend.id,
            blendRepository = repository,
            coverResolver = BlendCoverResolver.DirectOnly,
            onPlayBlend = { _, _, _, _ -> },
            clock = { nowMs },
        )

        val messages = MutableStateFlow(emptyList<UiText>())
        val collector = launch { viewModel.uiState.collect {} }
        val msgCollector = launch { viewModel.messages.collect { message -> messages.update { it + message } } }
        advanceUntilIdle()

        val initial = viewModel.uiState.first { it is BlendDetailUiState.Content } as BlendDetailUiState.Content
        val block = initial.detail.blocks.single()
        val secondTrackRowId = block.tracks[1].id

        // Skip second track
        viewModel.setPlaylistTrackHidden(secondTrackRowId, true)
        advanceUntilIdle()
        val afterSkip = viewModel.uiState.first {
            it is BlendDetailUiState.Content && it.playableEntries.size == 2
        } as BlendDetailUiState.Content
        assertEquals(listOf("One", "Three"), afterSkip.playableEntries.map { it.track.title })

        // Toggle visibility of skipped section
        viewModel.toggleHiddenTracksVisible(block.id)
        advanceUntilIdle()
        val expanded = viewModel.uiState.first {
            it is BlendDetailUiState.Content && block.id in it.expandedHiddenBlocks
        } as BlendDetailUiState.Content
        assertTrue(block.id in expanded.expandedHiddenBlocks)

        // Restore second track
        viewModel.setPlaylistTrackHidden(secondTrackRowId, false)
        advanceUntilIdle()
        val afterRestore = viewModel.uiState.first {
            it is BlendDetailUiState.Content && it.playableEntries.size == 3
        } as BlendDetailUiState.Content
        assertEquals(3, afterRestore.playableEntries.size)

        // Unlink playlist block -> 3 standalone TRACK blocks
        viewModel.unlinkPlaylistBlock(block.id)
        advanceUntilIdle()
        val afterUnlink = viewModel.uiState.first {
            it is BlendDetailUiState.Content && it.detail.blocks.size == 3
        } as BlendDetailUiState.Content
        assertTrue(afterUnlink.detail.blocks.all { it.kind == BlendBlockKind.TRACK })
        // The blocks change before unlink returns and sends its message (Room answers on its own thread): wait for it.
        messages.first { seen -> seen.any { it is UiText.Res && it.id == R.string.blend_msg_unlinked } }

        collector.cancel()
        msgCollector.cancel()
    }

    @Test
    fun should_reorderBlocksAndNotifyWhenAccountRemoved_when_usingDetailActions() = runTest(mainDispatcher) {
        val blend = repository.createBlend("Evening")
        repository.addTrackBlock(
            blend.id,
            sampleTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1001"), "First"),
            appleProfile,
        )
        repository.addTrackBlock(blend.id, sampleTrack(MediaId.subsonic("s1"), "Second"), navidromeProfile)

        val playCalls = mutableListOf<PlayCall>()
        val viewModel = BlendViewModel(
            blendId = blend.id,
            blendRepository = repository,
            coverResolver = BlendCoverResolver.DirectOnly,
            onPlayBlend = { detail, entries, startIndex, shuffled ->
                playCalls += PlayCall(detail, entries, startIndex, shuffled)
            },
            clock = { nowMs },
        )
        val messages = mutableListOf<UiText>()
        val collector = launch { viewModel.uiState.collect {} }
        val msgCollector = launch { viewModel.messages.collect { messages += it } }
        advanceUntilIdle()

        val initial = viewModel.uiState.first { it is BlendDetailUiState.Content } as BlendDetailUiState.Content
        val firstBlockId = initial.detail.blocks[0].id
        val secondBlockId = initial.detail.blocks[1].id

        // Move second block up
        viewModel.moveBlockByDelta(secondBlockId, -1)
        advanceUntilIdle()
        val reordered = viewModel.uiState.first {
            it is BlendDetailUiState.Content && it.detail.blocks.first().id == secondBlockId
        } as BlendDetailUiState.Content
        assertEquals(listOf(secondBlockId, firstBlockId), reordered.detail.blocks.map { it.id })

        // Remove Navidrome profile: its track remains visible but tapping posts unavailable snackbar instead of playing
        profiles.setProfiles(listOf(appleProfile))
        advanceUntilIdle()
        val afterProfileRemoved = viewModel.uiState.first {
            it is BlendDetailUiState.Content && !it.detail.blocks.first().isAvailable
        } as BlendDetailUiState.Content
        assertEquals(2, afterProfileRemoved.detail.blocks.size)
        assertEquals(1, afterProfileRemoved.playableEntries.size)

        viewModel.playTrackBlock(secondBlockId)
        advanceUntilIdle()
        assertTrue(playCalls.isEmpty())
        assertTrue(messages.any { it is UiText.Res && it.id == R.string.blend_block_unavailable_snackbar })

        collector.cancel()
        msgCollector.cancel()
    }

    @Test
    fun should_emitDeletedAndHandleRename_when_mutatingBlendMetadata() = runTest(mainDispatcher) {
        val blend = repository.createBlend("Old Name")
        val viewModel = BlendViewModel(
            blendId = blend.id,
            blendRepository = repository,
            coverResolver = BlendCoverResolver.DirectOnly,
            onPlayBlend = { _, _, _, _ -> },
            clock = { nowMs },
        )
        val deletedSignal = CompletableDeferred<Unit>()
        val collector = launch { viewModel.uiState.collect {} }
        val deleteCollector = launch {
            viewModel.deleted.collect { deletedSignal.complete(Unit) }
        }
        advanceUntilIdle()

        viewModel.rename("New Name")
        advanceUntilIdle()
        val renamed = viewModel.uiState.first {
            it is BlendDetailUiState.Content && it.detail.title == "New Name"
        } as BlendDetailUiState.Content
        assertEquals("New Name", renamed.detail.title)

        viewModel.delete()
        advanceUntilIdle()
        deletedSignal.await()
        assertTrue(deletedSignal.isCompleted)

        collector.cancel()
        deleteCollector.cancel()
    }

    private data class PlayCall(
        val detail: BlendDetail,
        val entries: List<BlendQueueEntry>,
        val startIndex: Int,
        val shuffled: Boolean,
    )

    private class FakeBlendProfiles(initial: List<Profile>) : BlendProfiles {
        private val flow = MutableStateFlow(initial)
        private val sources = mutableMapOf<String, MusicSource>()

        override val profiles: Flow<List<Profile>> get() = flow

        override suspend fun activeProfile(): Profile? = flow.value.firstOrNull()

        override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? {
            val source = sources[profileId] ?: return null
            return block(source)
        }

        fun setProfiles(next: List<Profile>) {
            flow.value = next
        }

        fun registerSource(profileId: String, source: MusicSource) {
            sources[profileId] = source
        }
    }

    private fun mockPlaylistSource(playlist: Playlist): MusicSource {
        val library = mockk<MusicLibrary>(relaxed = true)
        coEvery { library.getPlaylistInFull(playlist.id) } returns playlist
        val source = mockk<MusicSource>(relaxed = true)
        every { source.id } returns playlist.id.provider
        every { source.library() } returns library
        return source
    }

    private fun sampleTrack(id: MediaId, title: String): Track = Track(
        id = id,
        title = title,
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = CoverRef.Url("https://example.com/${id.rawId}.jpg"),
        durationSec = 200,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    private fun samplePlaylist(id: MediaId, name: String, tracks: List<Track>): Playlist = Playlist(
        id = id,
        name = name,
        owner = "Owner",
        songCount = tracks.size,
        durationSec = tracks.sumOf { it.durationSec ?: 0 },
        coverArt = CoverRef.Url("https://example.com/${id.rawId}.jpg"),
        tracks = tracks,
    )
}
