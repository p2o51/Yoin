package com.gpo.yoin.data.blend

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BlendRepositoryTest {

    private lateinit var db: YoinDatabase
    private lateinit var profiles: FakeBlendProfiles
    private lateinit var repository: BlendRepository
    private var nowMs: Long = 1_000L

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
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, YoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        profiles = FakeBlendProfiles(
            initialProfiles = listOf(appleProfile, navidromeProfile, spotifyProfile),
            accountKeys = mapOf(
                appleProfile.id to "acc-apple-stable",
                navidromeProfile.id to "acc-nav-stable",
                spotifyProfile.id to "acc-spotify-stable",
            ),
        )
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
    }

    @Test
    fun should_addInterleavedBlocksAndReorderThem_when_combiningPlaylistsAndSingleTracks() = runTest {
        val blend = repository.createBlend("Morning Mix")
        val navPl = samplePlaylist(
            id = MediaId.subsonic("pl-nav"),
            name = "Navidrome Picks",
            tracks = listOf(
                sampleTrack(MediaId.subsonic("s1"), "Song 1"),
                sampleTrack(MediaId.subsonic("s2"), "Song 2"),
            ),
        )
        val applePl = samplePlaylist(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "pl-am"),
            name = "Apple Chill",
            tracks = listOf(sampleTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1001"), "AM Pl Track")),
        )
        profiles.registerPlaylist(navidromeProfile.id, navPl)
        profiles.registerPlaylist(appleProfile.id, applePl)

        val b1 = repository.addPlaylistBlock(blend.id, navPl.copy(tracks = emptyList()), navidromeProfile) as BlendAddResult.Added
        val b2 = repository.addTrackBlock(blend.id, sampleTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "2001"), "AM Single 1"), appleProfile) as BlendAddResult.Added
        val b3 = repository.addTrackBlock(blend.id, sampleTrack(MediaId.subsonic("s3"), "Nav Single 2"), navidromeProfile) as BlendAddResult.Added
        val b4 = repository.addPlaylistBlock(blend.id, applePl.copy(tracks = emptyList()), appleProfile) as BlendAddResult.Added

        assertEquals(2, b1.trackCount)
        assertEquals(1, b2.trackCount)
        assertEquals(1, b3.trackCount)
        assertEquals(1, b4.trackCount)

        // Reorder: Playlist(Apple) — Single(Nav) — Single(AM) — Playlist(Nav)
        repository.reorderBlocks(blend.id, listOf(b4.blockId, b3.blockId, b2.blockId, b1.blockId))

        val detail = requireNotNull(repository.getBlendDetail(blend.id))
        assertEquals(listOf(b4.blockId, b3.blockId, b2.blockId, b1.blockId), detail.blocks.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), detail.blocks.map { it.position })

        val flattened = repository.flattenPlayableQueue(detail)
        assertEquals(
            listOf("1001", "s3", "2001", "s1", "s2"),
            flattened.map { it.track.id.rawId },
        )
        assertEquals(
            listOf(appleProfile.id, navidromeProfile.id, appleProfile.id, navidromeProfile.id, navidromeProfile.id),
            flattened.map { it.profileId },
        )
    }

    @Test
    fun should_preserveIsHiddenFlagsAcrossPlaylistRefresh_when_sourceTracksChange() = runTest {
        val blend = repository.createBlend("Followed Mix")
        val initial = samplePlaylist(
            id = MediaId.subsonic("pl-follow"),
            name = "Weekly",
            tracks = listOf(
                sampleTrack(MediaId.subsonic("t1"), "Keep 1"),
                sampleTrack(MediaId.subsonic("t2"), "Hide Me"),
                sampleTrack(MediaId.subsonic("t3"), "Keep 3"),
            ),
        )
        profiles.registerPlaylist(navidromeProfile.id, initial)
        val added = repository.addPlaylistBlock(blend.id, initial, navidromeProfile) as BlendAddResult.Added

        // Hide t2 inside this Blend only.
        val beforeRefresh = requireNotNull(repository.getBlendDetail(blend.id))
        val rowT2 = beforeRefresh.blocks.single().tracks.first { it.track.id.rawId == "t2" }
        repository.setPlaylistTrackHidden(blend.id, rowT2.id, hidden = true)

        // Source playlist updates: t3 removed, t2 reordered, t4 added, renamed.
        val updated = samplePlaylist(
            id = MediaId.subsonic("pl-follow"),
            name = "Weekly Renamed",
            tracks = listOf(
                sampleTrack(MediaId.subsonic("t4"), "New Song 4"),
                sampleTrack(MediaId.subsonic("t2"), "Hide Me"),
                sampleTrack(MediaId.subsonic("t1"), "Keep 1"),
            ),
        )
        profiles.registerPlaylist(navidromeProfile.id, updated)
        nowMs += 10_000L

        val summary = repository.refreshBlend(blend.id)
        assertEquals(BlendRefreshSummary(checked = 1, updated = 1, skipped = 0), summary)

        val afterRefresh = requireNotNull(repository.getBlendDetail(blend.id))
        val block = afterRefresh.blocks.single()
        assertEquals("Weekly Renamed", block.title)
        assertEquals(listOf("t4", "t2", "t1"), block.tracks.map { it.track.id.rawId })
        assertEquals(listOf(false, true, false), block.tracks.map { it.isHidden })

        // Flattened queue omits hidden track t2.
        val queue = repository.flattenPlayableQueue(afterRefresh)
        assertEquals(listOf("t4", "t1"), queue.map { it.track.id.rawId })
    }

    @Test
    fun should_unlinkPlaylistBlockToIndependentTracks_skippingHiddenAndPreservingOrder() = runTest {
        val blend = repository.createBlend("Split Test")
        val pl = samplePlaylist(
            id = MediaId.subsonic("pl-split"),
            name = "To Split",
            tracks = listOf(
                sampleTrack(MediaId.subsonic("a"), "Track A"),
                sampleTrack(MediaId.subsonic("b"), "Track B (hidden)"),
                sampleTrack(MediaId.subsonic("c"), "Track C"),
            ),
        )
        profiles.registerPlaylist(navidromeProfile.id, pl)

        val head = repository.addTrackBlock(blend.id, sampleTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "10"), "Head"), appleProfile) as BlendAddResult.Added
        val mid = repository.addPlaylistBlock(blend.id, pl, navidromeProfile) as BlendAddResult.Added
        val tail = repository.addTrackBlock(blend.id, sampleTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "20"), "Tail"), appleProfile) as BlendAddResult.Added

        val midRowB = requireNotNull(repository.getBlendDetail(blend.id))
            .blocks.first { it.id == mid.blockId }
            .tracks.first { it.track.id.rawId == "b" }
        repository.setPlaylistTrackHidden(blend.id, midRowB.id, hidden = true)

        val splitCount = repository.unlinkPlaylistBlock(blend.id, mid.blockId)
        assertEquals(2, splitCount)

        val after = requireNotNull(repository.getBlendDetail(blend.id))
        assertEquals(4, after.blocks.size)
        assertTrue(after.blocks.all { it.kind == BlendBlockKind.TRACK })
        assertEquals(listOf("10", "a", "c", "20"), after.blocks.map { it.sourceId })
        assertEquals(listOf(0, 1, 2, 3), after.blocks.map { it.position })
        assertEquals(head.blockId, after.blocks[0].id)
        assertEquals(tail.blockId, after.blocks[3].id)
        // Original playlist block & its track snapshot rows were deleted atomically.
        assertNull(db.blendDao().getBlock(mid.blockId))
        assertTrue(db.blendDao().getTracksForBlock(mid.blockId).isEmpty())
    }

    @Test
    fun should_markMissingProfileUnavailableWithoutDeletingTracks_andFallbackByAccountKey() = runTest {
        val blend = repository.createBlend("Resilient Blend")
        val pl = samplePlaylist(
            id = MediaId.subsonic("pl-home"),
            name = "Home Server",
            tracks = listOf(sampleTrack(MediaId.subsonic("s1"), "Server Track")),
        )
        profiles.registerPlaylist(navidromeProfile.id, pl)
        repository.addPlaylistBlock(blend.id, pl, navidromeProfile)
        repository.addTrackBlock(blend.id, sampleTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "99"), "AM Track"), appleProfile)

        // Remove Navidrome profile -> block stays visible with tracks intact, marked PROFILE_MISSING.
        profiles.setProfiles(listOf(appleProfile))
        val degraded = requireNotNull(repository.observeBlendDetail(blend.id).first())
        val navBlock = degraded.blocks[0]
        assertEquals(BlendUnavailableReason.PROFILE_MISSING, navBlock.unavailableReason)
        assertNull(navBlock.resolvedProfileId)
        assertEquals(1, navBlock.tracks.size)
        assertEquals(BlendUnavailableReason.PROFILE_MISSING, navBlock.tracks.single().unavailableReason)
        assertFalse(navBlock.tracks.single().isPlayable)

        // Flattened queue cleanly skips unavailable Navidrome block and still yields Apple Music track.
        val degradedQueue = repository.flattenPlayableQueue(degraded)
        assertEquals(listOf("99"), degradedQueue.map { it.track.id.rawId })

        // Re-add Navidrome under a NEW localProfileId but the SAME stable accountKey -> fallback resolves it!
        val restoredNav = navidromeProfile.copy(id = "prof-nav-new-device", displayName = "Restored Navidrome")
        profiles.setProfiles(
            listOf(appleProfile, restoredNav),
            accountKeys = mapOf(
                appleProfile.id to "acc-apple-stable",
                restoredNav.id to "acc-nav-stable",
            ),
        )
        val recovered = requireNotNull(repository.observeBlendDetail(blend.id).first())
        val recoveredNav = recovered.blocks[0]
        assertNull(recoveredNav.unavailableReason)
        assertEquals("prof-nav-new-device", recoveredNav.resolvedProfileId)
        assertEquals("Restored Navidrome", recoveredNav.accountDisplayName)
        assertEquals(listOf("s1", "99"), repository.flattenPlayableQueue(recovered).map { it.track.id.rawId })
    }

    @Test
    fun should_rejectSpotifyTracksAndPlaylists_withUnsupportedProvider() = runTest {
        val blend = repository.createBlend("No Spotify")
        val spTrack = sampleTrack(MediaId.spotify("sp-1"), "Spotify Song")
        val spPlaylist = samplePlaylist(MediaId.spotify("sp-pl"), "Spotify Playlist", listOf(spTrack))

        val trackResult = repository.addTrackBlock(blend.id, spTrack, spotifyProfile)
        val playlistResult = repository.addPlaylistBlock(blend.id, spPlaylist, spotifyProfile)

        assertEquals(BlendAddResult.UnsupportedProvider(MediaId.PROVIDER_SPOTIFY), trackResult)
        assertEquals(BlendAddResult.UnsupportedProvider(MediaId.PROVIDER_SPOTIFY), playlistResult)
        assertTrue(requireNotNull(repository.getBlendDetail(blend.id)).blocks.isEmpty())
    }

    @Test
    fun should_respectSixHourCooldownAndGroupByProfile_when_followDueRuns() = runTest {
        val blend = repository.createBlend("Cooldown Blend")
        val pl1 = samplePlaylist(MediaId.subsonic("pl-1"), "List 1", listOf(sampleTrack(MediaId.subsonic("s1"), "S1")))
        val pl2 = samplePlaylist(MediaId.subsonic("pl-2"), "List 2", listOf(sampleTrack(MediaId.subsonic("s2"), "S2")))
        profiles.registerPlaylist(navidromeProfile.id, pl1)
        profiles.registerPlaylist(navidromeProfile.id, pl2)

        repository.addPlaylistBlock(blend.id, pl1, navidromeProfile)
        repository.addPlaylistBlock(blend.id, pl2, navidromeProfile)
        profiles.resetWithSourceCount()

        // Within 6h cooldown -> nothing checked.
        nowMs += BlendRepository.FOLLOW_INTERVAL_MS - 1L
        val tooSoon = repository.followDue()
        assertEquals(BlendRefreshSummary(checked = 0, updated = 0, skipped = 0), tooSoon)
        assertEquals(0, profiles.withSourceCallsFor(navidromeProfile.id))

        // Past 6h cooldown -> both playlists refreshed in ONE grouped withSource call for navidromeProfile!
        nowMs += 2L
        val due = repository.followDue()
        assertEquals(BlendRefreshSummary(checked = 2, updated = 2, skipped = 0), due)
        assertEquals(1, profiles.withSourceCallsFor(navidromeProfile.id))
        // Source playlists are read-only; no write calls ever invoked.
        coVerify(exactly = 0) { profiles.libraryFor(navidromeProfile.id).getPlaylists() }
    }

    @Test
    fun should_defaultFalseAndPersistToggle_inBlendLabsStore() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(BlendLabsStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        val store1 = BlendLabsStore(context)
        assertFalse(store1.isEnabled)
        assertFalse(store1.enabled.value)

        store1.setEnabled(true)
        assertTrue(store1.isEnabled)
        assertTrue(store1.enabled.value)

        val store2 = BlendLabsStore(context)
        assertTrue(store2.isEnabled)

        store2.setEnabled(false)
        assertFalse(BlendLabsStore(context).isEnabled)
    }

    private fun sampleTrack(id: MediaId, title: String) = Track(
        id = id,
        title = title,
        artist = "Artist",
        artistId = MediaId(id.provider, "ar-${id.rawId}"),
        album = "Album",
        albumId = MediaId(id.provider, "al-${id.rawId}"),
        coverArt = CoverRef.SourceRelative("cov-${id.rawId}"),
        durationSec = 180,
        trackNumber = 1,
        year = 2026,
        genre = "Pop",
        userRating = null,
        extras = if (id.provider == MediaId.PROVIDER_APPLE_MUSIC) {
            mapOf("appleMusicCatalogId" to id.rawId)
        } else {
            mapOf("subsonic.contentType" to "audio/flac")
        },
    )

    private fun samplePlaylist(id: MediaId, name: String, tracks: List<Track>) = Playlist(
        id = id,
        name = name,
        owner = "owner",
        coverArt = CoverRef.SourceRelative("pl-cov-${id.rawId}"),
        songCount = tracks.size,
        durationSec = tracks.sumOf { it.durationSec ?: 0 },
        tracks = tracks,
    )

    private class FakeBlendProfiles(
        initialProfiles: List<Profile>,
        private var accountKeys: Map<String, String?>,
    ) : BlendProfiles {
        private val flow = MutableStateFlow(initialProfiles)
        private val playlistsByProfile = mutableMapOf<String, MutableMap<MediaId, Playlist>>()
        private val librariesByProfile = mutableMapOf<String, MusicLibrary>()
        private val withSourceCounts = mutableMapOf<String, Int>()

        override val profiles: Flow<List<Profile>> = flow

        override suspend fun activeProfile(): Profile? = flow.value.firstOrNull()

        fun setProfiles(next: List<Profile>, accountKeys: Map<String, String?> = this.accountKeys) {
            this.accountKeys = accountKeys
            flow.value = next
        }

        fun registerPlaylist(profileId: String, playlist: Playlist) {
            playlistsByProfile.getOrPut(profileId) { mutableMapOf() }[playlist.id] = playlist
        }

        fun resetWithSourceCount() {
            withSourceCounts.clear()
        }

        fun withSourceCallsFor(profileId: String): Int = withSourceCounts[profileId] ?: 0

        fun libraryFor(profileId: String): MusicLibrary = librariesByProfile.getOrPut(profileId) {
            mockk<MusicLibrary>(relaxed = true).also { lib ->
                coEvery { lib.getPlaylistInFull(any()) } answers {
                    val id = firstArg<MediaId>()
                    playlistsByProfile[profileId]?.get(id)
                }
            }
        }

        override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? {
            val profile = flow.value.firstOrNull { it.id == profileId } ?: return null
            withSourceCounts[profileId] = (withSourceCounts[profileId] ?: 0) + 1
            val lib = libraryFor(profileId)
            val source = mockk<MusicSource>(relaxed = true)
            every { source.id } returns profile.provider
            every { source.profileId } returns profile.id
            every { source.library() } returns lib
            return block(source)
        }

        override suspend fun accountKey(profile: Profile): String? = accountKeys[profile.id]
    }
}
