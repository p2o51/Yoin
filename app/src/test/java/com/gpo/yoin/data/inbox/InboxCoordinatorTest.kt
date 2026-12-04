package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InboxCoordinatorTest {

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private val spotify = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, capabilities = ServiceFeatureCatalog.spotify.capabilities)
    private val navidrome = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, capabilities = ServiceFeatureCatalog.subsonic.capabilities)
    private val profiles = listOf(
        testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY, displayName = "Spotify"),
        testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC, displayName = "Navidrome"),
    )
    private val writes = mutableListOf<Triple<String, InboxKind, MediaId>>()
    private var writeResult: Result<Unit> = Result.success(Unit)
    private var writeGate: CompletableDeferred<Unit>? = null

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
            override suspend fun profiles(): List<Profile> = profiles
            override fun activeProfileId(): String = "sp"
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? =
                block(if (profileId == "sp") spotify else navidrome)
        },
        matcher = InboxMatcher(),
        writer = InboxLibraryWriter { profileId, kind, id ->
            writeGate?.await()
            writes += Triple(profileId, kind, id)
            writeResult
        },
    )

    private val ajala = InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", album = "Where I'm Meant to Be", origin = InboxOrigin.Searched)

    @Test
    fun should_findTheNewEntryInEveryAccount_when_added() = runTest(StandardTestDispatcher()) {
        spotify.fakeLibrary.searchResults = SearchResults(
            tracks = listOf(testTrack(id = MediaId.spotify("t1"), title = "Ajala", artist = "Ezra Collective", album = "Where I'm Meant to Be")),
        )
        navidrome.fakeLibrary.searchResults = SearchResults()
        val coordinator = coordinator()

        val result = coordinator.add(ajala)
        // Room answers the background searches' writes off the test scheduler: wait for both on the clock.
        val matches = withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                while (true) {
                    advanceUntilIdle()
                    val now = repository.matches(result.entryId)
                    if (now.size == 2 && coordinator.searching.value.isEmpty()) return@withTimeout now
                    delay(20)
                }
                @Suppress("UNREACHABLE_CODE")
                emptyMap()
            }
        }
        assertEquals(setOf("sp", "nav"), matches.keys)
        assertEquals("t1", (matches.getValue("sp").state as InboxMatch.State.Found).mediaId)
        assertEquals(InboxMatch.State.NotFound, matches.getValue("nav").state)
        assertTrue(coordinator.searching.value.isEmpty())
    }

    @Test
    fun should_removeTheEntry_when_addedToTheLibraryOfTheAccountInUse() = runTest(StandardTestDispatcher()) {
        val coordinator = coordinator()
        val result = coordinator.add(
            ajala.copy(known = InboxKnownMatch("sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found("t1", "Ajala", null)))),
        )
        advanceUntilIdle()

        val outcome = coordinator.addToLibrary(result.entryId)

        assertTrue(outcome.isSuccess)
        assertEquals(listOf(Triple("sp", InboxKind.Song, MediaId.spotify("t1"))), writes)
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_leaveTheListAtOnce_and_comeBack_when_theLibraryWriteFails() = runTest(StandardTestDispatcher()) {
        val coordinator = coordinator()
        val result = coordinator.add(
            ajala.copy(known = InboxKnownMatch("sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found("t1", "Ajala", null)))),
        )
        advanceUntilIdle()
        writeResult = Result.failure(IllegalStateException("offline"))
        writeGate = CompletableDeferred()

        val pending = async { coordinator.addToLibrary(result.entryId) }
        advanceUntilIdle()
        // Out of the list while the write runs.
        assertTrue(repository.items.first().isEmpty())
        assertEquals(setOf(result.entryId), coordinator.adding.value)

        writeGate!!.complete(Unit)
        assertTrue(pending.await().isFailure)
        assertEquals(listOf("Ajala"), repository.items.first().map { it.entry.title })
    }

    @Test
    fun should_keepTheEntry_when_addedInAnotherAccount() = runTest(StandardTestDispatcher()) {
        val coordinator = coordinator()
        val result = coordinator.add(ajala)
        repository.saveMatch(result.entryId, "nav", InboxMatch(MediaId.PROVIDER_SUBSONIC, InboxMatch.State.Found("n1", "Ajala", null)))
        advanceUntilIdle()

        coordinator.addToLibrary(result.entryId, "nav")

        val item = repository.items.first().single()
        assertTrue((item.matches.getValue("nav").state as InboxMatch.State.Found).inLibrary)
    }

    @Test
    fun should_refuse_when_theAccountInUseHasNoMatch() = runTest(StandardTestDispatcher()) {
        val coordinator = coordinator()
        val result = coordinator.add(ajala)
        repository.saveMatch(result.entryId, "sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.NotFound))
        assertTrue(coordinator.addToLibrary(result.entryId).isFailure)
        assertTrue(writes.isEmpty())
        assertEquals(1, repository.items.first().size)
    }

    @Test
    fun should_favoriteSongs_and_saveAlbums_byWhatTheServiceCanDo() {
        val spotifyCaps = ServiceFeatureCatalog.spotify.capabilities
        val subsonicCaps = ServiceFeatureCatalog.subsonic.capabilities
        val appleCaps = ServiceFeatureCatalog.appleMusic.capabilities
        assertEquals(InboxLibraryRoute.Favorite, inboxLibraryRoute(InboxKind.Song, spotifyCaps))
        assertEquals(InboxLibraryRoute.SaveAlbum, inboxLibraryRoute(InboxKind.Album, spotifyCaps))
        assertEquals(InboxLibraryRoute.Favorite, inboxLibraryRoute(InboxKind.Song, subsonicCaps))
        assertEquals(InboxLibraryRoute.Favorite, inboxLibraryRoute(InboxKind.Album, subsonicCaps))
        assertEquals(InboxLibraryRoute.AddToLibrary, inboxLibraryRoute(InboxKind.Song, appleCaps))
        assertEquals(InboxLibraryRoute.AddAlbumTracks, inboxLibraryRoute(InboxKind.Album, appleCaps))
        assertEquals(InboxLibraryRoute.Unsupported, inboxLibraryRoute(InboxKind.Song, emptySet<Capability>()))
    }

    @Test
    fun should_saveTheAlbum_onASourceThatSavesAlbums() = runTest {
        val album = Album(MediaId.spotify("al1"), "Blue Rev", "Alvvays", null, null, 14, null, 2022, null)
        spotify.fakeLibrary.albumsById[album.id] = album
        assertTrue(spotify.addInboxEntry(InboxKind.Album, album.id).isSuccess)
        assertEquals(listOf(album.id to true), spotify.fakeWriteActions.albumSaves)
    }

    @Test
    fun should_addEverySong_ofAnAlbum_onASourceThatOnlyAddsSongs() = runTest {
        val apple = FakeMusicSource(id = MediaId.PROVIDER_APPLE_MUSIC, capabilities = ServiceFeatureCatalog.appleMusic.capabilities)
        val tracks = listOf(testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1")), testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "2")))
        val id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "al")
        apple.fakeLibrary.albumsById[id] = Album(id, "A", "B", null, null, 2, null, null, null, tracks = tracks)
        apple.fakeWriteActions.addToLibraryHandler = { Result.success(LibraryMembership.Added) }
        assertTrue(apple.addInboxEntry(InboxKind.Album, id).isSuccess)
        assertEquals(tracks.map { it.id }, apple.fakeWriteActions.addToLibraryCalls)
    }
}
