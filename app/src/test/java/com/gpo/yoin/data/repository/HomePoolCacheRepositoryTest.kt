package com.gpo.yoin.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testArtist
import com.gpo.yoin.testutil.testPlaylist
import com.gpo.yoin.testutil.testTrack
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HomePoolCacheRepositoryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private var now = 10_000_000L

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            YoinDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun should_roundTripAndDeduplicateSpotifyJumpBackIn_when_replaced() = runTest {
        val repo = HomePoolCacheRepository(
            database = database,
            activeSource = MutableStateFlow(sourceWithId(MediaId.PROVIDER_SPOTIFY)),
            activeProfileId = MutableStateFlow("p1"),
            clock = { now },
        )
        val a1 = testAlbum(
            id = MediaId(MediaId.PROVIDER_SPOTIFY, "al1"),
            name = "Album One",
            artist = "Artist One",
            artistId = MediaId(MediaId.PROVIDER_SPOTIFY, "ar1"),
            coverArt = CoverRef.Url("https://img/a1.jpg"),
            songCount = 10,
            year = 2024,
        )
        val a2 = testAlbum(id = MediaId(MediaId.PROVIDER_SPOTIFY, "al2"), name = "Album Two")
        val ar1 = testArtist(
            id = MediaId(MediaId.PROVIDER_SPOTIFY, "ar1"),
            name = "Artist One",
            coverArt = CoverRef.Url("https://img/ar1.jpg"),
        )

        repo.replaceSpotifyHomeJumpBackInCache(
            profileId = "p1",
            albums = listOf(a1, a1.copy(name = "Duplicate"), a2),
            artists = listOf(ar1, ar1.copy(name = "Duplicate Artist")),
            cachedAt = now,
        )

        val snapshot = repo.getCachedSpotifyHomeJumpBackIn(profileId = "p1", maxAgeMs = 60_000L)
        assertEquals(listOf("Album One", "Album Two"), snapshot.albums.map { it.name })
        assertEquals(CoverRef.Url("https://img/a1.jpg"), snapshot.albums.first().coverArt)
        assertEquals(10, snapshot.albums.first().songCount)
        assertEquals(2024, snapshot.albums.first().year)
        assertEquals(listOf("Artist One"), snapshot.artists.map { it.name })
        assertEquals(CoverRef.Url("https://img/ar1.jpg"), snapshot.artists.first().coverArt)
    }

    @Test
    fun should_excludeExpiredSpotifyJumpBackInEntries_when_exceedingMaxAge() = runTest {
        val repo = HomePoolCacheRepository(
            database = database,
            activeSource = MutableStateFlow(sourceWithId(MediaId.PROVIDER_SPOTIFY)),
            activeProfileId = MutableStateFlow("p1"),
            clock = { now },
        )
        repo.replaceSpotifyHomeJumpBackInCache(
            profileId = "p1",
            albums = listOf(testAlbum(id = MediaId(MediaId.PROVIDER_SPOTIFY, "al1"))),
            artists = listOf(testArtist(id = MediaId(MediaId.PROVIDER_SPOTIFY, "ar1"))),
            cachedAt = now,
        )

        now += 120_000L
        val expired = repo.getCachedSpotifyHomeJumpBackIn(profileId = "p1", maxAgeMs = 60_000L)
        assertTrue(expired.albums.isEmpty())
        assertTrue(expired.artists.isEmpty())
    }

    @Test
    fun should_roundTripHomeGridPoolsAndFilterForeignProviderItems_when_replaced() = runTest {
        val repo = HomePoolCacheRepository(
            database = database,
            activeSource = MutableStateFlow(sourceWithId(MediaId.PROVIDER_SUBSONIC)),
            activeProfileId = MutableStateFlow("p1"),
            clock = { now },
        )
        val subAlbum = testAlbum(id = MediaId.subsonic("al1"), name = "Sub Album")
        val foreignAlbum = testAlbum(id = MediaId(MediaId.PROVIDER_SPOTIFY, "sp1"), name = "Spotify Album")
        val subTrack = testTrack(id = MediaId.subsonic("t1"), title = "Sub Track", albumId = MediaId.subsonic("al1"))
        val foreignTrack = testTrack(id = MediaId(MediaId.PROVIDER_SPOTIFY, "st1"), title = "Spotify Track")
        val subPlaylist = testPlaylist(id = MediaId.subsonic("pl1"), name = "Sub Playlist")

        repo.replaceHomeGridPools(
            albums = listOf(subAlbum, foreignAlbum),
            tracks = listOf(subTrack, foreignTrack),
            playlists = listOf(subPlaylist),
        )

        val fresh = repo.getCachedHomeGridPools(maxAgeMs = 60_000L)
        assertNotNull(fresh)
        assertEquals(listOf(MediaId.subsonic("al1")), fresh!!.albums.map { it.id })
        assertEquals(listOf(MediaId.subsonic("t1")), fresh.tracks.map { it.id })
        assertEquals(listOf(MediaId.subsonic("pl1")), fresh.playlists.map { it.id })
        assertEquals(now, fresh.cachedAt)
    }

    @Test
    fun should_enforceMaxAgeOrAcceptAnyAge_when_readingHomeGridPools() = runTest {
        val repo = HomePoolCacheRepository(
            database = database,
            activeSource = MutableStateFlow(sourceWithId(MediaId.PROVIDER_SUBSONIC)),
            activeProfileId = MutableStateFlow("p1"),
            clock = { now },
        )
        repo.replaceHomeGridPools(
            albums = listOf(testAlbum(id = MediaId.subsonic("al1"))),
            tracks = emptyList(),
            playlists = emptyList(),
        )

        now += 120_000L
        assertNull(repo.getCachedHomeGridPools(maxAgeMs = 60_000L))
        assertNotNull(repo.getCachedHomeGridPools(maxAgeMs = null))
    }

    @Test
    fun should_returnNull_when_activeSourceOrProfileMissing() = runTest {
        val noSourceRepo = HomePoolCacheRepository(
            database = database,
            activeSource = MutableStateFlow(null),
            activeProfileId = MutableStateFlow("p1"),
            clock = { now },
        )
        assertNull(noSourceRepo.getCachedHomeGridPools(maxAgeMs = null))

        val noProfileRepo = HomePoolCacheRepository(
            database = database,
            activeSource = MutableStateFlow(sourceWithId(MediaId.PROVIDER_SUBSONIC)),
            activeProfileId = MutableStateFlow(null),
            clock = { now },
        )
        assertNull(noProfileRepo.getCachedHomeGridPools(maxAgeMs = null))
    }

    private fun sourceWithId(id: String): MusicSource = mockk<MusicSource>().also {
        every { it.id } returns id
    }
}
