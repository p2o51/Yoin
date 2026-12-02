package com.gpo.yoin.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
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
class NotesAndMemoriesRepositoryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: YoinDatabase
    private val neoDbSyncService = mockk<NeoDBSyncService>(relaxed = true)
    private val geminiService = mockk<GeminiService>(relaxed = true)
    private val activeProfileId = MutableStateFlow<String?>("p1")
    private val activeSource = MutableStateFlow<com.gpo.yoin.data.source.MusicSource?>(FakeMusicSource())
    private var now = 10_000L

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

    private fun TestScope.repository(): NotesAndMemoriesRepository = NotesAndMemoriesRepository(
        activeSource = activeSource,
        activeProfileId = activeProfileId,
        database = database,
        songNoteDao = database.songNoteDao(),
        albumNoteDao = database.albumNoteDao(),
        albumRatingDao = database.albumRatingDao(),
        songAboutEntryDao = database.songAboutEntryDao(),
        memoryCopyCacheDao = database.memoryCopyCacheDao(),
        neoDbSyncService = neoDbSyncService,
        geminiService = geminiService,
        aiSettings = AiSettingsResolver(database.geminiConfigDao(), aiProviderStore = null),
        repositoryScope = backgroundScope,
        clock = { now },
        getAlbum = { null },
        getArtist = { null },
        getCachedAlbumFor = { _, _ -> null },
        resolveCoverUrl = { _, _ -> null },
    )

    @Test
    fun should_addToggleChecklistEditAndRestoreSongNote_when_crudOperationsCalled() = runTest {
        val repo = repository()
        val track = testTrack(id = MediaId.subsonic("t1"), title = "Song", artist = "Artist")

        val added = repo.addNote(track, "- [ ] Listen again\nSecond line", positionMs = 42_000L)
        assertNotNull(added)
        assertEquals(42_000L, added!!.positionMs)

        now = 11_000L
        repo.toggleNoteChecklist(added.id, lineIndex = 0)
        val afterToggle = database.songNoteDao().getById(added.id)
        assertEquals("- [x] Listen again\nSecond line", afterToggle?.content)

        now = 12_000L
        val prior = repo.editNoteById(added.id, "   ")
        assertNotNull(prior)
        assertNull(database.songNoteDao().getById(added.id))

        now = 13_000L
        repo.restoreNote(prior!!)
        val restored = database.songNoteDao().getById(added.id)
        assertNotNull(restored)
        assertEquals(13_000L, restored!!.updatedAt)
    }

    @Test
    fun should_addToggleAlbumChecklistAndAggregateSongNotes_when_notesPresent() = runTest {
        val repo = repository()
        val t1 = testTrack(id = MediaId.subsonic("t1"), title = "One")
        val t2 = testTrack(id = MediaId.subsonic("t2"), title = "Two")
        val album = testAlbum(id = MediaId.subsonic("al1"), name = "Album", tracks = listOf(t1, t2))

        val albumNote = repo.addAlbumNote(album, "- [ ] Buy vinyl")
        assertNotNull(albumNote)
        now = 11_000L
        repo.toggleAlbumNoteChecklist(albumNote!!.id, lineIndex = 0)
        assertEquals("- [x] Buy vinyl", database.albumNoteDao().getById(albumNote.id)?.content)

        now = 12_000L
        repo.addNote(t1, "First impression")
        now = 13_000L
        repo.addNote(t2, "Second impression")

        assertEquals("First impression\n\nSecond impression", repo.aggregateSongNotesForAlbum(album))
    }

    @Test
    fun should_clampAlbumRatingTrackReviewTimestampAndBridgeNeoDb_when_called() = runTest {
        val repo = repository()
        val album = testAlbum(id = MediaId.subsonic("al1"), name = "Album")

        repo.setAlbumRating(album, 14f)
        val rated = repo.getAlbumRatingRow(album.id)
        assertEquals(10f, rated?.rating)
        assertTrue(rated?.ratingNeedsSync == true)

        now = 20_000L
        repo.setAlbumReview(album, "  Great album  ")
        assertEquals("Great album", repo.getAlbumRatingRow(album.id)?.review)
        assertEquals(20_000L, repo.getAlbumRatingRow(album.id)?.reviewUpdatedAt)

        // Saving identical review text preserves original reviewUpdatedAt.
        now = 25_000L
        repo.setAlbumReview(album, "Great album")
        assertEquals(20_000L, repo.getAlbumRatingRow(album.id)?.reviewUpdatedAt)

        // Clearing review clears reviewUpdatedAt.
        now = 30_000L
        repo.setAlbumReview(album, "   ")
        assertNull(repo.getAlbumRatingRow(album.id)?.review)
        assertNull(repo.getAlbumRatingRow(album.id)?.reviewUpdatedAt)

        val pulled = AlbumRating(
            profileId = "p1",
            albumId = "al1",
            provider = MediaId.PROVIDER_SUBSONIC,
            rating = 8.5f,
            review = "From NeoDB",
            neoDbReviewUuid = "uuid-1",
        )
        coEvery { neoDbSyncService.pushAlbum("p1", album) } returns Result.success(Unit)
        coEvery { neoDbSyncService.pullAlbum("p1", album) } returns Result.success(pulled)

        assertTrue(repo.pushAlbumToNeoDB(album).isSuccess)
        assertEquals(pulled, repo.pullAlbumFromNeoDB(album).getOrThrow())
        coVerify(exactly = 1) { neoDbSyncService.pushAlbum("p1", album) }

        activeProfileId.value = null
        assertTrue(repo.pushAlbumToNeoDB(album).isFailure)
        assertTrue(repo.pullAlbumFromNeoDB(album).isFailure)
    }

    @Test
    fun should_emitLiveUpdates_when_observingSongNotesAndAlbumRating() = runTest {
        val repo = repository()
        val track = testTrack(id = MediaId.subsonic("t1"))
        val album = testAlbum(id = MediaId.subsonic("al1"))

        repo.observeNotes(track.id).test {
            assertEquals(emptyList<String>(), awaitItem().map { it.content })
            repo.addNote(track, "Hello note")
            assertEquals(listOf("Hello note"), awaitItem().map { it.content })
            cancelAndIgnoreRemainingEvents()
        }

        repo.observeAlbumRating(album.id).test {
            assertNull(awaitItem())
            repo.setAlbumRating(album, 7.5f)
            assertEquals(7.5f, awaitItem()?.rating)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
