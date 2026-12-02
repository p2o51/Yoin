package com.gpo.yoin.ui.home

import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.ui.memories.MemoryEntityType
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeWidgetGridBuilderTest {

    @Test
    fun should_fetchShuffleAndPersistPools_when_networkReadsSucceed() = runTest {
        var persisted: Triple<List<Album>, List<Track>, List<Playlist>>? = null
        val builder = builder(
            capabilities = setOf(Capability.RANDOM_SONGS),
            loadRandomAlbums = {
                listOf(album("a1", hasArt = true), album("a1", hasArt = true), album("a2", hasArt = true))
            },
            loadRandomSongs = { listOf(track("t1"), track("t1"), track("t2")) },
            persistPools = { albums, tracks, playlists -> persisted = Triple(albums, tracks, playlists) },
        )
        val playlists = CompletableDeferred(
            Result.success(
                listOf(
                    playlist("p-artless", hasArt = false),
                    playlist("p-art", hasArt = true),
                    playlist("p-art", hasArt = true),
                ),
            ),
        )

        val snapshot = builder.fetchAndPersistGridPools(playlists)

        assertNotNull(snapshot)
        assertEquals(NOW, snapshot!!.cachedAt)
        assertEquals(setOf("a1", "a2"), snapshot.albums.map { it.id.rawId }.toSet())
        assertEquals(listOf("t1", "t2"), snapshot.tracks.map { it.id.rawId })
        // Playlists with artwork sort ahead of artless playlists.
        assertEquals(listOf("p-art", "p-artless"), snapshot.playlists.map { it.id.rawId })
        assertEquals(snapshot.albums, persisted?.first)
        assertEquals(snapshot.tracks, persisted?.second)
        assertEquals(snapshot.playlists, persisted?.third)
    }

    @Test
    fun should_fallbackToStarredTracksAndIgnorePersistFailure_when_randomSongsUnsupported() = runTest {
        var randomSongCalls = 0
        val builder = builder(
            capabilities = emptySet(),
            loadRandomAlbums = { listOf(album("a1", hasArt = true)) },
            loadRandomSongs = {
                randomSongCalls++
                emptyList()
            },
            loadStarredTracks = { listOf(track("s1"), track("s2")) },
            persistPools = { _, _, _ -> throw IOException("disk full") },
        )

        val snapshot = builder.fetchAndPersistGridPools(CompletableDeferred(Result.success(emptyList())))

        assertNotNull(snapshot)
        assertEquals(0, randomSongCalls)
        assertEquals(setOf("s1", "s2"), snapshot!!.tracks.map { it.id.rawId }.toSet())
    }

    @Test
    fun should_returnNullAndSkipPersist_when_anyReadFailsAndNoItemsReturned() = runTest {
        var persistCalls = 0
        val builder = builder(
            loadRandomAlbums = { throw IOException("offline") },
            loadRandomSongs = { emptyList() },
            persistPools = { _, _, _ -> persistCalls++ },
        )

        val snapshot = builder.fetchAndPersistGridPools(CompletableDeferred(Result.success(emptyList())))

        assertNull(snapshot)
        assertEquals(0, persistCalls)
    }

    @Test
    fun should_propagateCancellationException_when_persistOrFetchCancelled() = runTest {
        val builder = builder(
            loadRandomAlbums = { listOf(album("a1", hasArt = true)) },
            persistPools = { _, _, _ -> throw CancellationException("cancelled") },
        )

        var caughtCancellation = false
        try {
            builder.fetchAndPersistGridPools(CompletableDeferred(Result.success(emptyList())))
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
    }

    @Test
    fun should_prioritizeArtworkDedupeWideCardsAndRespectHiddenRenamedDeleted_when_buildingGrid() {
        val hiddenStore = JbiHiddenStore.InMemory()
        val scopeKey = homeScopeKey(MediaId.PROVIDER_SUBSONIC, PROFILE)
        val hiddenAlbum = album("a-hidden", hasArt = true)
        hiddenStore.hide(scopeKey, jbiAlbumHideKey(hiddenAlbum.id.toString()), NOW + 60_000L)

        val builder = builder(
            jbiHiddenStore = hiddenStore,
            renamedPlaylistName = { _, id -> if (id.rawId == "p-renamed") "Renamed Mix" else null },
            isPlaylistDeleted = { _, id -> id.rawId == "p-deleted" },
        )
        val memoryAlbum = album("a-mem", hasArt = true)
        val notedTrack = track("t-note")
        val memoryCard = HomeWidgetCard(
            stableId = "${MEMORY_CARD_PREFIX}subsonic:a-mem",
            entityType = MemoryEntityType.ALBUM,
            title = "Memory",
            subtitle = "Artist",
            coverArtUrl = "https://img.example/a-mem.jpg",
            expanded = true,
            target = HomeWidgetTarget.MemoryFocus(1L, memoryAlbum.id),
        )
        val noteCard = HomeWidgetCard(
            stableId = "grid-note:1",
            entityType = MemoryEntityType.SONG,
            title = "Noted",
            subtitle = "Artist",
            coverArtUrl = "https://img.example/t-note.jpg",
            expanded = true,
            target = HomeWidgetTarget.PlaySong(notedTrack),
        )
        val pools = YoinRepository.HomeGridPoolSnapshot(
            albums = listOf(
                memoryAlbum,
                hiddenAlbum,
                album("a-artless", hasArt = false),
                album("a-art", hasArt = true),
            ),
            tracks = listOf(notedTrack, track("t-art", hasArt = true)),
            playlists = listOf(
                playlist("p-deleted", hasArt = true),
                playlist("p-renamed", hasArt = true),
            ),
            cachedAt = NOW,
        )

        val grid = builder.buildWidgetGrid(
            pools = pools,
            memory = memoryCard to memoryAlbum.id,
            note = noteCard to notedTrack.id,
        )

        // Wide cards come first; memory album, noted song, hidden album, and deleted playlist are excluded.
        assertEquals(listOf(memoryCard.stableId, noteCard.stableId), grid.take(2).map(HomeWidgetCard::stableId))
        val compactIds = grid.drop(2).map(HomeWidgetCard::stableId)
        assertFalse("grid-album:subsonic:a-mem" in compactIds)
        assertFalse("grid-album:subsonic:a-hidden" in compactIds)
        assertFalse("grid-song:subsonic:t-note" in compactIds)
        assertFalse("grid-playlist:subsonic:p-deleted" in compactIds)
        // Artless album trails all artwork-bearing compacts.
        assertEquals("grid-album:subsonic:a-artless", compactIds.last())
        assertEquals(
            "Renamed Mix",
            grid.single { it.stableId == "grid-playlist:subsonic:p-renamed" }.title,
        )
    }

    @Test
    fun should_repackCompactsDeduplicatingCoveredWideTargetsAndPreservingReferenceWhenUnchanged_when_repacking() {
        val builder = builder()
        val albumA = with(builder) { album("a1", hasArt = true).toWidgetCard() }
        val albumB = with(builder) { album("a2", hasArt = true).toWidgetCard() }
        val compactsOnly = listOf(albumA, albumB)

        // No wide cards and no hidden items returns the exact same list instance.
        assertSame(compactsOnly, builder.repackWidgetGrid(compactsOnly, memory = null, note = null))

        val memoryCard = HomeWidgetCard(
            stableId = "${MEMORY_CARD_PREFIX}subsonic:a1",
            entityType = MemoryEntityType.ALBUM,
            title = "Album a1",
            subtitle = "Artist",
            coverArtUrl = "https://img.example/a1.jpg",
            expanded = true,
            target = HomeWidgetTarget.MemoryFocus(1L, MediaId.subsonic("a1")),
        )
        val repacked = builder.repackWidgetGrid(
            current = compactsOnly,
            memory = memoryCard to MediaId.subsonic("a1"),
            note = null,
        )
        assertEquals(listOf(memoryCard.stableId, albumB.stableId), repacked.map(HomeWidgetCard::stableId))
    }

    @Test
    fun should_interleaveCardsAndSignalsInRankOrder_when_groupsHaveUnevenLengths() {
        val builder = builder()
        val a1 = with(builder) { album("a1", hasArt = true).toWidgetCard() }
        val a2 = with(builder) { album("a2", hasArt = true).toWidgetCard() }
        val t1 = with(builder) { track("t1").toWidgetCard() }
        val p1 = with(builder) { playlist("p1", hasArt = true).toWidgetCard() }

        assertEquals(listOf(a1, t1, p1, a2), interleaveCards(listOf(a1, a2), listOf(t1), listOf(p1)))

        val m1 = a1 to MediaId.subsonic("a1")
        val m2 = a2 to MediaId.subsonic("a2")
        val n1 = t1 to MediaId.subsonic("t1")
        assertEquals(listOf(m1, n1, m2), interleaveSignals(listOf(m1, m2), listOf(n1)))
    }

    @Test
    fun should_dealDeterministicRoundAndRespectAvoidRecentAndPrefer_when_pickingJbiMemoryCandidates() {
        val candidates = listOf("a", "b", "c", "d").map { id ->
            memoryCandidate(id, lastPlayedAt = if (id == "d") NOW - 1_000L else NOW - 10 * 3_600_000L)
        }

        // Across a full round (3 eligible after excluding avoid="a" and recent="d" -> wait: 2 eligible "b","c").
        val eligibleRound = (0L..1L).mapNotNull { turn ->
            pickJbiMemoryCandidate(
                candidates = candidates,
                avoidRawAlbumId = "a",
                turn = turn,
                recentlyPlayedBefore = NOW - JBI_RECENT_PLAY_MS,
            )?.albumId
        }
        assertEquals(setOf("b", "c"), eligibleRound.toSet())

        // Prefer keeps the currently shown album first without duplicating it.
        val preferred = pickJbiMemoryCandidates(
            candidates = candidates,
            avoidRawAlbumId = "a",
            preferRawAlbumId = "c",
            count = 2,
            turn = 0L,
            recentlyPlayedBefore = NOW - JBI_RECENT_PLAY_MS,
        )
        assertEquals("c", preferred.first().albumId)
        assertEquals(2, preferred.map { it.albumId }.distinct().size)
    }

    private fun builder(
        capabilities: Set<Capability> = setOf(Capability.RANDOM_SONGS),
        loadRandomAlbums: suspend (Int) -> List<Album> = { emptyList() },
        loadRandomSongs: suspend (Int) -> List<Track> = { emptyList() },
        loadStarredTracks: suspend () -> List<Track> = { emptyList() },
        persistPools: suspend (List<Album>, List<Track>, List<Playlist>) -> Unit = { _, _, _ -> },
        jbiHiddenStore: JbiHiddenStore = JbiHiddenStore.InMemory(),
        renamedPlaylistName: (String?, MediaId) -> String? = { _, _ -> null },
        isPlaylistDeleted: (String?, MediaId) -> Boolean = { _, _ -> false },
    ) = HomeWidgetGridBuilder(
        currentProviderId = { MediaId.PROVIDER_SUBSONIC },
        currentCapabilities = { capabilities },
        activeProfileId = { PROFILE },
        resolveCoverUrl = { ref, _ -> (ref as? CoverRef.Url)?.url },
        loadRandomAlbums = loadRandomAlbums,
        loadRandomSongs = loadRandomSongs,
        loadStarredTracks = loadStarredTracks,
        persistPools = persistPools,
        jbiHiddenStore = jbiHiddenStore,
        nowMillis = { NOW },
        renamedPlaylistName = renamedPlaylistName,
        isPlaylistDeleted = isPlaylistDeleted,
    )

    private fun album(rawId: String, hasArt: Boolean) = Album(
        id = MediaId.subsonic(rawId),
        name = "Album $rawId",
        artist = "Artist",
        artistId = null,
        coverArt = if (hasArt) CoverRef.Url("https://img.example/$rawId.jpg") else null,
        songCount = 10,
        durationSec = 2400,
        year = 2024,
        genre = null,
    )

    private fun track(rawId: String, hasArt: Boolean = true) = Track(
        id = MediaId.subsonic(rawId),
        title = "Track $rawId",
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = if (hasArt) CoverRef.Url("https://img.example/$rawId.jpg") else null,
        durationSec = 200,
        trackNumber = 1,
        year = 2024,
        genre = null,
        userRating = null,
    )

    private fun playlist(rawId: String, hasArt: Boolean) = Playlist(
        id = MediaId.subsonic(rawId),
        name = "Playlist $rawId",
        owner = "owner",
        coverArt = if (hasArt) CoverRef.Url("https://img.example/$rawId.jpg") else null,
        songCount = 5,
        durationSec = 600,
    )

    private fun memoryCandidate(albumId: String, lastPlayedAt: Long?) = AlbumMemoryCandidate(
        profileId = PROFILE,
        provider = MediaId.PROVIDER_SUBSONIC,
        albumId = albumId,
        albumName = "Album $albumId",
        artistName = "Artist",
        totalTracks = 10,
        ratedTrackCount = 5,
        ratingCoverage = 0.5f,
        averageSongRating = 8f,
        albumRating = 8.5f,
        hasAlbumReview = true,
        noteCount = 1,
        askAiCount = 0,
        firstPlayedAt = lastPlayedAt,
        lastPlayedAt = lastPlayedAt,
        playCount = 4,
        neoDbSynced = false,
        isMemoryEligible = true,
        year = 2024,
        durationSeconds = 2000,
        coverArtUrl = null,
    )

    private companion object {
        const val PROFILE = "subsonic-grid-test"
        const val NOW = 1_800_000_000_000L
    }
}
