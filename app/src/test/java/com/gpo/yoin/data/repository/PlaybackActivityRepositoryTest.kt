package com.gpo.yoin.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testArtistDetail
import com.gpo.yoin.testutil.testTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
class PlaybackActivityRepositoryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private val activeProfileId = MutableStateFlow<String?>("p1")
    private val activeSource = MutableStateFlow<MusicSource?>(FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC))
    private var now = 50_000L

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

    private fun repository(): PlaybackActivityRepository = PlaybackActivityRepository(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        database = database,
        clock = { now },
    )

    @Test
    fun should_recordPlayHistoryActivityAndTrackLink_when_recordPlayCalled() = runTest {
        val repo = repository()
        val albumId = MediaId.subsonic("al1")
        val track = testTrack(
            id = MediaId.subsonic("t1"),
            title = "Track One",
            artist = "Artist One",
            album = "Album One",
            albumId = albumId,
            coverArt = CoverRef.SourceRelative("cov-1"),
        )

        repo.observeMostRecentPlay().test {
            assertNull(awaitItem())

            repo.recordPlay(
                track = track,
                durationMs = 180_000L,
                completedPercent = 0.9f,
                activityContext = ActivityContext.Album(albumId = "al1", albumName = "Album One", artistName = "Artist One"),
            )

            val recent = awaitItem()
            assertNotNull(recent)
            assertEquals("t1", recent?.songId)
            assertEquals(50_000L, recent?.playedAt)
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(50_000L, repo.getAlbumLastPlayed(albumId))
        assertEquals("t1", repo.getMostRecentPlay(track.id)?.songId)
        val link = database.trackAlbumLinkDao().get("p1", MediaId.PROVIDER_SUBSONIC, "t1")
        assertEquals("al1", link?.albumId)
    }

    @Test
    fun should_keepNoHistoryActivityOrLink_when_aTemporaryInboxTrackIsRecorded() = runTest {
        val repo = repository()
        val temporary = testTrack(
            id = MediaId(MediaId.PROVIDER_INBOX, "e1:0"),
            albumId = MediaId(MediaId.PROVIDER_INBOX, "al"),
            extras = mapOf(com.gpo.yoin.data.model.Track.EXTRA_INBOX_ENTRY to "e1"),
        )

        repo.recordPlay(temporary, durationMs = 100_000L, completedPercent = 1f, playedAtMs = 1_000L)

        assertNull(repo.getMostRecentPlay(temporary.id))
        assertEquals(0, database.playHistoryDao().countAt("e1:0", MediaId.PROVIDER_INBOX, "p1", 1_000L))
        assertTrue(database.activityEventDao().getRecentEvents("p1", MediaId.PROVIDER_INBOX, 50).first().isEmpty())
        assertNull(database.trackAlbumLinkDao().get("p1", MediaId.PROVIDER_INBOX, "e1:0"))
    }

    @Test
    fun should_skipDuplicateDelivery_when_sameTimedPlayRecordedTwice() = runTest {
        val repo = repository()
        val track = testTrack(id = MediaId.subsonic("t1"), albumId = MediaId.subsonic("al1"))

        repo.recordPlay(track, durationMs = 100_000L, completedPercent = 1f, playedAtMs = 123_456L)
        repo.recordPlay(track, durationMs = 100_000L, completedPercent = 1f, playedAtMs = 123_456L)

        val historyCount = database.playHistoryDao().countAt("t1", MediaId.PROVIDER_SUBSONIC, "p1", 123_456L)
        assertEquals(1, historyCount)
    }

    @Test
    fun should_collapseDuplicateActivitiesKeepingNewestUniqueEntry_when_collapseToLatestUniqueCalled() {
        val events = listOf(
            activity(ActivityActionType.PLAYED, ActivityEntityType.ALBUM, "al1", timestamp = 300L),
            activity(ActivityActionType.PLAYED, ActivityEntityType.ALBUM, "al1", timestamp = 200L),
            activity(ActivityActionType.VISITED, ActivityEntityType.ALBUM, "al1", timestamp = 250L),
            activity(ActivityActionType.PLAYED, ActivityEntityType.SONG, "s1", timestamp = 100L),
        )

        val collapsed = collapseToLatestUnique(events)

        assertEquals(3, collapsed.size)
        assertEquals(listOf(300L, 250L, 100L), collapsed.map { it.timestamp })
    }

    @Test
    fun should_aggregatePlaysAndRatingsPerAlbum_when_getAlbumEngagementCalled() = runTest {
        val repo = repository()
        val al1 = MediaId.subsonic("al1")
        val al2 = MediaId.subsonic("al2")
        val t1 = testTrack(id = MediaId.subsonic("t1"), albumId = al1)
        val t2 = testTrack(id = MediaId.subsonic("t2"), albumId = al2)

        repo.recordPlay(t1, durationMs = 100_000L, completedPercent = 1f, playedAtMs = 1_000L)
        repo.recordPlay(t1, durationMs = 100_000L, completedPercent = 1f, playedAtMs = 2_000L)
        database.trackAlbumLinkDao().upsert(
            com.gpo.yoin.data.local.TrackAlbumLink("p1", MediaId.PROVIDER_SUBSONIC, "t2", "al2", "detail", 1_000L),
        )
        database.localRatingDao().upsert(
            LocalRating(
                profileId = "p1",
                songId = t2.id.rawId,
                provider = MediaId.PROVIDER_SUBSONIC,
                rating = 8f,
                serverRating = 4,
            ),
        )

        val engagement = repo.getAlbumEngagement(listOf(al1, al2))
        assertEquals(AlbumEngagement(plays = 2, rated = false), engagement[al1])
        assertEquals(AlbumEngagement(plays = 0, rated = true), engagement[al2])
    }

    @Test
    fun should_returnPlayCountAndTopSongs_when_getArtistListeningCalled() = runTest {
        val repo = repository()
        val al1 = MediaId.subsonic("al1")
        val t1 = testTrack(id = MediaId.subsonic("t1"), title = "Hit Song", artist = "The Band", albumId = al1)
        repo.recordPlay(t1, durationMs = 120_000L, completedPercent = 1f, playedAtMs = 1_000L)
        repo.recordPlay(t1, durationMs = 120_000L, completedPercent = 1f, playedAtMs = 2_000L)

        val listening = repo.getArtistListening(
            artistId = MediaId.subsonic("ar1"),
            artistName = "The Band",
            albumIds = listOf(al1),
        )
        assertNotNull(listening)
        assertEquals(2, listening?.playCount)
        assertEquals(1, listening?.topSongs?.size)
        assertEquals("t1", listening?.topSongs?.first()?.songId)
    }

    @Test
    fun should_recordAlbumAndArtistVisitsInRecentActivities_when_visitsRecorded() = runTest {
        val repo = repository()
        val album = testAlbum(id = MediaId.subsonic("al1"), name = "Visited Album", artist = "Band")
        val artist = testArtistDetail(id = MediaId.subsonic("ar1"), name = "Visited Artist")

        repo.getRecentActivities(limit = 10).test {
            assertEquals(emptyList<ActivityEvent>(), awaitItem())

            repo.recordAlbumVisit(album)
            val afterAlbum = awaitItem()
            assertTrue(afterAlbum.any { it.entityType == ActivityEntityType.ALBUM.name && it.entityId == "al1" })

            repo.recordArtistVisit(artist)
            val afterArtist = awaitItem()
            assertTrue(afterArtist.any { it.entityType == ActivityEntityType.ARTIST.name && it.entityId == "ar1" })
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun activity(
        action: ActivityActionType,
        entity: ActivityEntityType,
        id: String,
        timestamp: Long,
    ): ActivityEvent = ActivityEvent(
        entityType = entity.name,
        actionType = action.name,
        entityId = id,
        profileId = "p1",
        provider = MediaId.PROVIDER_SUBSONIC,
        title = id,
        subtitle = "",
        timestamp = timestamp,
    )
}
