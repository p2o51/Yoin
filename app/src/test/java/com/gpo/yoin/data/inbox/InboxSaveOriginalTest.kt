package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.PlaylistNotSavableException
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A linked playlist pulled into the library on its own service: the playlist itself, not a copy of it. */
@RunWith(RobolectricTestRunner::class)
class InboxSaveOriginalTest {
    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private val sources = listOf(
        "sp" to MediaId.PROVIDER_SPOTIFY,
        "am" to MediaId.PROVIDER_APPLE_MUSIC,
        "nav" to MediaId.PROVIDER_SUBSONIC,
    ).associate { (id, provider) ->
        id to FakeMusicSource(id = provider, capabilities = ServiceFeatureCatalog.forProvider(provider).capabilities)
    }
    private val accounts = sources.map { (id, source) -> testProfile(id = id, provider = source.id, displayName = id) }
    private var inUse = "sp"
    private val made = mutableListOf<String>()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = InboxRepository(database)
    }

    @After
    fun tearDown() = database.close()

    private fun TestScope.coordinator() = InboxCoordinator(
        scope = backgroundScope,
        repository = repository,
        accounts = object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = accounts
            override fun activeProfileId(): String = inUse
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(sources.getValue(profileId))
        },
        matcher = InboxMatcher(),
        writer = InboxLibraryWriter { _, _, _ -> error("Not a song or an album") },
        disk = StandardTestDispatcher(testScheduler),
    ).also { coordinator ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { coordinator.playlistsMade.collect { made += it } }
    }

    /** Someone's playlist, shared in as its link alone. */
    private suspend fun aLink(url: String = SPOTIFY_LINK) =
        repository.add(InboxDraft(InboxKind.Playlist, "City Pop", "", origin = InboxOrigin.Shared, linkUrl = url)).entryId

    /** What was found of its two songs in the account in use. */
    private suspend fun matched(entryId: String, second: String = InboxPlaylistTrackMatch.STATUS_MATCHED) {
        val provider = writes().first.id
        val tracks = listOf(InboxPlaylistTrackMatch.STATUS_MATCHED, second).mapIndexed { i, status ->
            InboxPlaylistTrackMatch.fromTrack(i, testTrack(id = MediaId(provider, "t$i")), status)
        }
        repository.savePlaylistMatch(InboxPlaylistMatch(entryId, inUse, provider, 2, 2, tracks, completed = true, updatedAt = 0))
        writes().second.createPlaylistResult = Result.success(
            Playlist(MediaId(provider, "copy"), "City Pop", owner = null, coverArt = null, songCount = 0, durationSec = null, tracks = emptyList()),
        )
        writes().second.addTracksResult = Result.success(null)
    }

    private fun writes() = sources.getValue(inUse).let { it to it.fakeWriteActions }

    private fun answers(answer: Result<LibraryMembership>) {
        writes().second.savePlaylistHandler = { answer }
    }

    private fun TestScope.soon(ok: suspend () -> Boolean) = runBlocking {
        withTimeout(5_000) {
            while (true) {
                runCurrent()
                if (ok()) break
                delay(20)
            }
        }
    }

    private suspend fun TestScope.pulled(held: InboxHeldAdd): Result<Unit>? {
        held.settle()
        soon { held.result.isCompleted }
        return held.result.await()
    }

    @Test
    fun should_saveTheOriginal_when_itsSongsCouldNotBeRead() = runTest(StandardTestDispatcher()) {
        for ((account, link, id) in listOf(
            Triple("sp", SPOTIFY_LINK, MediaId.spotify(SPOTIFY_ID)),
            Triple("am", APPLE_LINK, MediaId(MediaId.PROVIDER_APPLE_MUSIC, "pl.u-shared")),
        )) {
            inUse = account
            answers(Result.success(LibraryMembership.Added))
            val coordinator = coordinator()
            val entry = aLink(link)
            assertNull(repository.playlist(entry))

            assertTrue(pulled(coordinator.saveOriginalWithUndo(entry, undoMs = 5_000_000))!!.isSuccess)

            assertEquals(listOf(id), writes().second.savedPlaylists)
            assertTrue(repository.items.first().isEmpty())
            assertTrue(coordinator.adding.value.isEmpty())
        }
        assertEquals("the Library reads its playlists again", listOf("sp", "am"), made)
    }

    @Test
    fun should_makeNoCopy_when_everySongWasFoundOnItsOwnService() = runTest(StandardTestDispatcher()) {
        answers(Result.success(LibraryMembership.Added))
        val entry = aLink()
        matched(entry)

        assertTrue(pulled(coordinator().saveOriginalWithUndo(entry, undoMs = 5_000_000))!!.isSuccess)

        assertEquals(1, writes().second.savedPlaylists.size)
        assertNull(writes().second.lastAddedTracks)
    }

    @Test
    fun should_beDone_when_theServiceAcceptedItButCannotBeAskedYet() = runTest(StandardTestDispatcher()) {
        answers(Result.success(LibraryMembership.Pending))
        val entry = aLink()

        assertTrue(pulled(coordinator().saveOriginalWithUndo(entry, undoMs = 5_000_000))!!.isSuccess)
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_putTheEntryBack_when_theSaveFails() = runTest(StandardTestDispatcher()) {
        answers(Result.failure(IOException("offline")))
        val coordinator = coordinator()
        val entry = aLink()
        matched(entry)

        assertTrue(pulled(coordinator.saveOriginalWithUndo(entry, undoMs = 5_000_000))!!.isFailure)

        assertEquals(listOf(entry), repository.items.first().map { it.entry.id })
        assertTrue(made.isEmpty())
        assertNull("a lost connection is no reason for a copy", writes().second.lastAddedTracks)
        assertTrue(coordinator.unsavable.value.isEmpty())
        assertTrue(coordinator.adding.value.isEmpty())
    }

    @Test
    fun should_askTheServiceNothing_when_theSaveIsUndone() = runTest(StandardTestDispatcher()) {
        answers(Result.success(LibraryMembership.Added))
        val entry = aLink()

        val held = coordinator().saveOriginalWithUndo(entry, undoMs = 5_000_000)
        soon { repository.items.first().isEmpty() }
        assertTrue(held.undo())
        soon { held.result.isCompleted && repository.items.first().size == 1 }

        assertTrue(writes().second.savedPlaylists.isEmpty())
        assertTrue(made.isEmpty())
    }

    @Test
    fun should_makeACopy_when_theServiceCannotSaveIt_andEverySongWasFound() = runTest(StandardTestDispatcher()) {
        inUse = "am"
        answers(Result.failure(PlaylistNotSavableException()))
        val coordinator = coordinator()
        val entry = aLink(APPLE_LINK)
        matched(entry)

        assertTrue(pulled(coordinator.saveOriginalWithUndo(entry, undoMs = 5_000_000))!!.isSuccess)

        assertEquals(2, writes().second.lastAddedTracks?.size)
        assertEquals(listOf("am"), made)
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_comeBackToBeLookedOver_when_theServiceCannotSaveIt_andASongIsMissing() = runTest(StandardTestDispatcher()) {
        inUse = "am"
        answers(Result.failure(PlaylistNotSavableException()))
        val coordinator = coordinator()
        val entry = aLink(APPLE_LINK)
        matched(entry, second = InboxPlaylistTrackMatch.STATUS_NOT_FOUND)

        assertTrue(pulled(coordinator.saveOriginalWithUndo(entry, undoMs = 5_000_000))!!.isFailure)

        assertNull(writes().second.lastAddedTracks)
        assertEquals(setOf(InboxUnsavable(entry, "am")), coordinator.unsavable.value)
        assertEquals(1, repository.items.first().size)
    }

    @Test
    fun should_stillCopy_when_theAccountInUseIsOnAnotherService() = runTest(StandardTestDispatcher()) {
        for (account in listOf("nav", "am")) {
            inUse = account
            made.clear()
            val coordinator = coordinator()
            val entry = aLink()
            matched(entry)

            assertTrue(pulled(coordinator.saveOriginalWithUndo(entry, undoMs = 0))!!.isFailure)
            assertEquals("it stays where it is", 1, repository.items.first().size)
            assertTrue(pulled(coordinator.addPlaylistWithUndo(entry, undoMs = 5_000_000))!!.isSuccess)

            assertTrue(writes().second.savedPlaylists.isEmpty())
            assertEquals(2, writes().second.lastAddedTracks?.size)
            assertEquals(listOf(account), made)
        }
    }

    private companion object {
        const val SPOTIFY_ID = "3cEYpjA9oz9GiPac4AsH4n"
        const val SPOTIFY_LINK = "https://open.spotify.com/playlist/$SPOTIFY_ID"
        const val APPLE_LINK = "https://music.apple.com/jp/playlist/city-pop/pl.u-shared"
    }
}
