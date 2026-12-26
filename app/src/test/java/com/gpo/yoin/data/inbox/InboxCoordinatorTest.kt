package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun TestScope.coordinator(held: InboxHeldStore = InboxHeldStore.None, dropFiles: suspend () -> Unit = {}) = InboxCoordinator(
        scope = backgroundScope,
        repository = repository,
        accounts = object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = profiles
            override fun activeProfileId(): String = "sp"
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? {
                answers?.await()
                return block(if (profileId == "sp") spotify else navidrome)
            }
        },
        matcher = InboxMatcher(),
        writer = InboxLibraryWriter { profileId, kind, id ->
            writeGate?.await()
            writes += Triple(profileId, kind, id)
            writeResult
        },
        held = held,
        disk = StandardTestDispatcher(testScheduler),
        dropFiles = dropFiles,
    )

    private class HeldInMemory(start: Set<String> = emptySet()) : InboxHeldStore {
        var kept = start

        override fun ids() = kept

        override fun keep(id: String) {
            kept = kept + id
        }

        override fun drop(id: String) {
            kept = kept - id
        }
    }

    private suspend fun InboxCoordinator.addFound() = add(
        ajala.copy(known = InboxKnownMatch("sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found("t1", "Ajala", null)))),
    ).entryId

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
    fun should_leaveTheListAtOnce_and_tellTheAccountNothing_when_theAddIsUndone() = runTest(StandardTestDispatcher()) {
        val held = HeldInMemory()
        val coordinator = coordinator(held)
        val id = coordinator.addFound()

        val add = coordinator.addWithUndo(id, undoMs = 5_000)
        soon { repository.items.first().isEmpty() && held.kept == setOf(id) }
        assertTrue(writes.isEmpty())

        assertTrue(add.undo())
        soon { repository.items.first().size == 1 && held.kept.isEmpty() }
        advanceTimeBy(10_000)
        advanceUntilIdle()
        assertTrue(writes.isEmpty())
        assertTrue(coordinator.adding.value.isEmpty())
        assertEquals(null, add.result.await())
    }

    @Test
    fun should_tellTheAccountAtOnce_when_theUndoIsGivenUp() = runTest(StandardTestDispatcher()) {
        val held = HeldInMemory()
        val coordinator = coordinator(held)
        val id = coordinator.addFound()

        val add = coordinator.addWithUndo(id, undoMs = 5_000_000)
        add.settle()
        soon { writes.isNotEmpty() && held.kept.isEmpty() }

        assertEquals(listOf(Triple("sp", InboxKind.Song, MediaId.spotify("t1"))), writes)
        assertTrue(repository.items.first().isEmpty())
        // Too late to call back.
        assertFalse(add.undo())
    }

    /** A list of two songs, both looked for in Spotify; the second one's [status] there. */
    private suspend fun aPlaylist(status: String = InboxPlaylistTrackMatch.STATUS_MATCHED): String {
        val id = repository.keepTextPlaylist("Weekend", "", listOf("Harbour", "Saltwater").map { InboxPlaylistTrack(it, listOf("Mira Sol"), null, null) }).entry.id
        val tracks = listOf("t0" to InboxPlaylistTrackMatch.STATUS_MATCHED, "t1" to status).mapIndexed { i, (track, how) ->
            InboxPlaylistTrackMatch.fromTrack(i, testTrack(id = MediaId.spotify(track)), how)
        }
        repository.savePlaylistMatch(InboxPlaylistMatch(id, "sp", MediaId.PROVIDER_SPOTIFY, 2, 2, tracks, completed = true, updatedAt = 0))
        return id
    }

    /** The accounts answer once this is done; null: at once. */
    private var answers: CompletableDeferred<Unit>? = null

    private fun aService(added: Result<String?> = Result.success(null)) {
        spotify.fakeWriteActions.createPlaylistResult = Result.success(testPlaylist)
        spotify.fakeWriteActions.addTracksResult = added
    }

    private val testPlaylist = Playlist(
        id = MediaId.spotify("made"), name = "Weekend", owner = null, coverArt = null, songCount = 0, durationSec = null, tracks = emptyList(),
    )

    @Test
    fun should_makeThePlaylistOnlyOnceTheUndoIsOver_when_allItsSongsWereFound() = runTest(StandardTestDispatcher()) {
        aService()
        val coordinator = coordinator(HeldInMemory())
        val id = aPlaylist()

        val add = coordinator.addPlaylistWithUndo(id, undoMs = 5_000_000)
        soon { repository.items.first().isEmpty() }
        assertEquals(null, spotify.fakeWriteActions.lastAddedTracks)

        add.settle()
        soon { add.result.isCompleted }
        assertTrue(add.result.await()!!.isSuccess)
        assertEquals(listOf(MediaId.spotify("t0"), MediaId.spotify("t1")), spotify.fakeWriteActions.lastAddedTracks)
        assertTrue(repository.items.first().isEmpty())
        assertTrue(coordinator.adding.value.isEmpty())
    }

    @Test
    fun should_makeNothing_when_thePlaylistsAddIsUndone() = runTest(StandardTestDispatcher()) {
        aService()
        val coordinator = coordinator(HeldInMemory())
        val id = aPlaylist()

        val add = coordinator.addPlaylistWithUndo(id, undoMs = 5_000_000)
        soon { repository.items.first().isEmpty() }
        assertTrue(add.undo())
        soon { add.result.isCompleted && repository.items.first().size == 1 }

        assertEquals(null, spotify.fakeWriteActions.lastAddedTracks)
    }

    @Test
    fun should_leaveThePlaylistWhereItIs_when_oneOfItsSongsIsNotSure() = runTest(StandardTestDispatcher()) {
        aService()
        val coordinator = coordinator(HeldInMemory())
        val id = aPlaylist(InboxPlaylistTrackMatch.STATUS_UNCERTAIN)

        val add = coordinator.addPlaylistWithUndo(id, undoMs = 0)
        soon { add.result.isCompleted }

        assertTrue(add.result.await()!!.isFailure)
        assertEquals(1, repository.items.first().size)
        assertEquals(null, spotify.fakeWriteActions.lastAddedTracks)
    }

    @Test
    fun should_putThePlaylistBack_and_sayWhatWasMade_when_itIsCutShort() = runTest(StandardTestDispatcher()) {
        aService(added = Result.failure(IllegalStateException("offline")))
        val coordinator = coordinator(HeldInMemory())
        val id = aPlaylist()

        val add = coordinator.addPlaylistWithUndo(id, undoMs = 5_000_000)
        add.settle()
        soon { add.result.isCompleted }

        val cut = add.result.await()!!.exceptionOrNull() as InboxPlaylistCutShort
        assertEquals(InboxPlaylistSaved("sp", "Weekend", added = 0, requested = 2), cut.saved)
        assertEquals(1, repository.items.first().size)
    }

    @Test
    fun should_putTheRestIntoTheSamePlaylist_when_oneCutShortIsAskedForAgain() = runTest(StandardTestDispatcher()) {
        aService(added = Result.failure(IllegalStateException("offline")))
        val coordinator = coordinator(HeldInMemory())
        val id = aPlaylist()
        val on = InboxPlaylistOn(id, "sp")

        assertFalse(coordinator.savePlaylist(id, "sp").getOrThrow().whole)
        assertEquals("not made, as far as the page goes", null, coordinator.made.value[on])

        // Back online: another create would answer with another playlist.
        aService()
        spotify.fakeWriteActions.createPlaylistResult = Result.success(testPlaylist.copy(id = MediaId.spotify("second")))
        spotify.fakeLibrary.playlists = listOf(testPlaylist)
        assertEquals(InboxPlaylistSaved("sp", "Weekend", added = 2, requested = 2), coordinator.savePlaylist(id, "sp").getOrThrow())

        assertEquals(testPlaylist.id, spotify.fakeWriteActions.lastAddPlaylistId)
        assertEquals(listOf(MediaId.spotify("t0"), MediaId.spotify("t1")), spotify.fakeWriteActions.lastAddedTracks)
        assertEquals(listOf(MediaId.spotify("t0"), MediaId.spotify("t1")), coordinator.made.value[on])
    }

    @Test
    fun should_makeItAnew_when_theOneCutShortWasDeletedMeanwhile() = runTest(StandardTestDispatcher()) {
        aService(added = Result.failure(IllegalStateException("offline")))
        val coordinator = coordinator(HeldInMemory())
        val id = aPlaylist()
        coordinator.savePlaylist(id, "sp")

        aService()
        spotify.fakeWriteActions.createPlaylistResult = Result.success(testPlaylist.copy(id = MediaId.spotify("second")))
        spotify.fakeLibrary.playlists = emptyList()
        assertTrue(coordinator.savePlaylist(id, "sp").getOrThrow().whole)

        assertEquals(MediaId.spotify("second"), spotify.fakeWriteActions.lastAddPlaylistId)
    }

    @Test
    fun should_knowThePlaylistWasMade_when_thePageWasLeftMeanwhile() = runTest(StandardTestDispatcher()) {
        aService()
        val coordinator = coordinator(HeldInMemory())
        val id = aPlaylist()
        val on = InboxPlaylistOn(id, "sp")
        val made = mutableListOf<String>()
        backgroundScope.launch { coordinator.playlistsMade.collect { made += it } }
        runCurrent()

        // The page's own scope, gone before the account has answered.
        val answer = CompletableDeferred<Unit>().also { answers = it }
        val page = launch { coordinator.savePlaylist(id, "sp") }
        soon { on in coordinator.making.value }
        page.cancel()
        answer.complete(Unit)

        soon { coordinator.made.value[on] != null }
        assertTrue(coordinator.making.value.isEmpty())
        soon { made == listOf("sp") }
    }

    @Test
    fun should_keepTheEntryOnTheList_when_itIsAddedAgainWhileItsAddIsHeld() = runTest(StandardTestDispatcher()) {
        val held = HeldInMemory()
        val coordinator = coordinator(held)
        val id = coordinator.addFound()
        val add = coordinator.addWithUndo(id, undoMs = 5_000_000)
        soon { repository.items.first().isEmpty() }

        assertEquals(id, coordinator.addFound())
        soon { repository.items.first().size == 1 }
        add.settle()
        soon { writes.isNotEmpty() && held.kept.isEmpty() }

        // Its library has it, and the Inbox still does: that is what was asked for last.
        assertEquals(listOf(id), repository.items.first().map { it.entry.id })
    }

    @Test
    fun should_putTheEntryBack_when_theHeldAddFails() = runTest(StandardTestDispatcher()) {
        val coordinator = coordinator(HeldInMemory())
        val id = coordinator.addFound()
        writeResult = Result.failure(IllegalStateException("offline"))

        val add = coordinator.addWithUndo(id, undoMs = 5_000)
        add.settle()
        soon { add.result.isCompleted }

        assertTrue(add.result.await()!!.isFailure)
        assertEquals(1, repository.items.first().size)
    }

    @Test
    fun should_putTheEntryBack_when_itsMatchGoesWhileItsAddIsHeld() = runTest(StandardTestDispatcher()) {
        val held = HeldInMemory()
        val coordinator = coordinator(held)
        val id = coordinator.addFound()
        val add = coordinator.addWithUndo(id, undoMs = 5_000_000)
        soon { repository.items.first().isEmpty() }

        // 识别 gave it another name meanwhile: what the account had for the old one is forgotten.
        assertTrue(repository.rename(id, "Another Song", "Someone Else"))
        add.settle()
        soon { add.result.isCompleted }

        assertTrue(add.result.await()!!.isFailure)
        assertTrue(writes.isEmpty())
        assertEquals(listOf(id), repository.items.first().map { it.entry.id })
        assertTrue(held.kept.isEmpty())
        assertTrue(coordinator.adding.value.isEmpty())
    }

    @Test
    fun should_putWhatAProcessWasHoldingBack_intoTheListAgain_when_theNextOneStarts() = runTest(StandardTestDispatcher()) {
        val id = coordinator().addFound()
        repository.markInLibrary(id)
        assertTrue(repository.items.first().isEmpty())

        val held = HeldInMemory(setOf(id, "forgotten"))
        coordinator(held)

        soon { held.kept.isEmpty() }
        assertEquals(1, repository.items.first().size)
        assertTrue(writes.isEmpty())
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

    @Test
    fun should_putTheEntryBack_when_thePageIsLeftMidWrite_and_theWriteThenFails() = runTest(StandardTestDispatcher()) {
        val coordinator = coordinator()
        val result = coordinator.add(
            ajala.copy(known = InboxKnownMatch("sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found("t1", "Ajala", null)))),
        )
        advanceUntilIdle()
        writeGate = CompletableDeferred()
        writeResult = Result.failure(IllegalStateException("offline"))

        // The page's scope: left (cancelled) while the write is under way.
        val page = launch { coordinator.addToLibrary(result.entryId) }
        advanceUntilIdle()
        assertTrue(repository.items.first().isEmpty())
        page.cancel()
        advanceUntilIdle()

        // The write goes on without the page, fails, and its rollback still runs.
        writeGate!!.complete(Unit)
        waitFor { writes.size == 1 && repository.items.first().isNotEmpty() }
        assertEquals(listOf("Ajala"), repository.items.first().map { it.entry.title })
    }

    @Test
    fun should_finishTheWrite_when_thePageIsLeftMidWrite() = runTest(StandardTestDispatcher()) {
        val coordinator = coordinator()
        val result = coordinator.add(
            ajala.copy(known = InboxKnownMatch("sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found("t1", "Ajala", null)))),
        )
        advanceUntilIdle()
        writeGate = CompletableDeferred()

        val page = launch { coordinator.addToLibrary(result.entryId) }
        advanceUntilIdle()
        page.cancel()
        writeGate!!.complete(Unit)
        waitFor {
            writes.size == 1 &&
                (repository.matches(result.entryId)["sp"]?.state as? InboxMatch.State.Found)?.inLibrary == true
        }

        assertTrue(repository.items.first().isEmpty())
        assertTrue((repository.matches(result.entryId).getValue("sp").state as InboxMatch.State.Found).inLibrary)
    }

    @Test
    fun should_readOnlyAddedOrPending_asAWriteThatWent() {
        assertTrue(Result.success(LibraryMembership.Added).asInboxWrite().isSuccess)
        assertTrue(Result.success(LibraryMembership.Pending).asInboxWrite().isSuccess)
        assertTrue(Result.success(LibraryMembership.NotAdded).asInboxWrite().isFailure)
        assertTrue(Result.success(LibraryMembership.Unknown).asInboxWrite().isFailure)
        assertTrue(Result.failure<LibraryMembership>(IllegalStateException()).asInboxWrite().isFailure)
    }

    @Test
    fun should_stopAtTheFirstSongThatFails_when_addingAnAlbumSongBySong() = runTest {
        val sent = mutableListOf<Int>()
        val failed = addEveryTrack(listOf(1, 2, 3)) { i ->
            sent += i
            if (i == 1) Result.failure(IllegalStateException("401")) else Result.success(LibraryMembership.Added)
        }
        assertTrue(failed.isFailure)
        assertEquals(listOf(1), sent)

        sent.clear()
        val notAdded = addEveryTrack(listOf(1, 2, 3)) { i ->
            sent += i
            Result.success(if (i == 2) LibraryMembership.NotAdded else LibraryMembership.Added)
        }
        assertTrue(notAdded.isFailure)
        assertEquals(listOf(1, 2), sent)

        assertTrue(addEveryTrack(listOf(1, 2)) { Result.success(LibraryMembership.Added) }.isSuccess)
        assertTrue(addEveryTrack(emptyList<Int>()) { Result.success(LibraryMembership.Added) }.isFailure)
    }

    /** Like [waitFor] without letting the clock run (it blocks, or [runTest] would run ahead): an undo's time doesn't pass. */
    private fun TestScope.soon(ok: suspend () -> Boolean) = runBlocking {
        withTimeout(5_000) {
            while (true) {
                runCurrent()
                if (ok()) break
                delay(20)
            }
        }
    }

    /** Room answers off the test scheduler: run the scheduler and poll on the clock until [ok]. */
    private suspend fun TestScope.waitFor(ok: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            while (true) {
                advanceUntilIdle()
                if (ok()) break
                delay(20)
            }
        }
    }

    @Test
    fun should_finishADelete_atTheNextStart_when_theAppWentDuringItsUndo() = runTest {
        val id = coordinator().addFound()
        val stays = repository.add(InboxDraft(InboxKind.Song, "Image", "Magdalena Bay", origin = InboxOrigin.Searched)).entryId
        repository.delete(id)

        var dropped = 0
        val next = coordinator(HeldInMemory(), dropFiles = { dropped++ })
        // Another delete waits for that: it keeps its own Undo.
        val again = next.delete(stays)!!
        advanceUntilIdle()

        assertEquals(null, repository.entry(id))
        assertEquals(1, dropped)
        next.undoDelete(again)
        assertEquals(listOf(stays), repository.items.first().map { it.entry.id })
    }
}
