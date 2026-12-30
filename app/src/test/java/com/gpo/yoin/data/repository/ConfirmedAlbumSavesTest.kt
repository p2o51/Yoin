package com.gpo.yoin.data.repository

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.AlbumInLibrary
import com.gpo.yoin.data.source.LibraryAddUnconfirmedException
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.testutil.testYoinRepository
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** An Apple Music album in the repository: saved only once the library has it, and always asked anew. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfirmedAlbumSavesTest {
    private val source = appleMusic()
    private val writes = source.fakeWriteActions
    private val activeSource = MutableStateFlow<MusicSource?>(source)
    private val profileId = MutableStateFlow<String?>("a")
    private var now = 1_760_000_000_000L

    private val album = album("1440857781")
    private val songs = album.tracks.map { it.id }

    private fun TestScope.repository() = testYoinRepository(
        repositoryScope = backgroundScope,
        activeSource = activeSource,
        activeProfileId = profileId,
        clock = { now },
    )

    private fun libraryHas(vararg there: MediaId) {
        val whole = there.size == songs.size
        writes.albumInLibraryHandler = {
            Result.success(AlbumInLibrary(if (whole) LibraryMembership.Added else LibraryMembership.NotAdded, there.toSet()))
        }
    }

    private suspend fun YoinRepository.state(of: Album = album) = observeAlbumSaved(of.id).first()

    private suspend fun YoinRepository.songStates() = trackLibraryStates.first().let { states -> songs.map { states[it] } }

    /** Long enough after the last read not to be the same opening of the page. */
    private suspend fun YoinRepository.comeBack() {
        now += 5_000
        refreshAlbumInLibrary(album)
    }

    @Test
    fun should_showItOnItsWay_thenInTheLibraryWithItsSongs_when_saved() = runTest {
        val repository = repository()
        assertEquals(AlbumSavedState.Unknown, repository.state())
        libraryHas(songs[0])
        repository.refreshAlbumInLibrary(album)
        assertEquals(AlbumSavedState.NotSaved, repository.state())
        assertEquals(listOf(LibraryMembership.Added, LibraryMembership.NotAdded), repository.songStates())
        assertEquals(0L, repository.libraryRevision.first())

        val answer = CompletableDeferred<Result<Unit>>()
        writes.pendingAlbumSave = answer
        val saving = launch { assertTrue(repository.setAlbumSaved(album, saved = true).isSuccess) }
        runCurrent()
        assertEquals(AlbumSavedState.Saving, repository.state())

        answer.complete(Result.success(Unit))
        saving.join()
        assertEquals(AlbumSavedState.Saved, repository.state())
        assertEquals(listOf(LibraryMembership.Added, LibraryMembership.Added), repository.songStates())
        // Library reads its lists again.
        assertEquals(1L, repository.libraryRevision.first())
    }

    @Test
    fun should_sendOnce_when_tappedTwice() = runTest {
        val repository = repository()
        val answer = CompletableDeferred<Result<Unit>>()
        writes.pendingAlbumSave = answer
        val taps = List(2) { launch { assertTrue(repository.setAlbumSaved(album, saved = true).isSuccess) } }
        runCurrent()
        answer.complete(Result.success(Unit))
        taps.forEach { it.join() }
        assertEquals(listOf(album.id to true), writes.albumSaves)
    }

    @Test
    fun should_offerItAgain_when_theAddFails() = runTest {
        val repository = repository()
        libraryHas()
        repository.refreshAlbumInLibrary(album)

        writes.setAlbumSavedResult = Result.failure(IOException("offline"))
        assertTrue(repository.setAlbumSaved(album, saved = true).isFailure)
        assertEquals(AlbumSavedState.NotSaved, repository.state())

        // Accepted, and only a part came: its songs show, the album stays to be added.
        writes.setAlbumSavedResult = Result.failure(LibraryAddUnconfirmedException())
        libraryHas(songs[1])
        assertTrue(repository.setAlbumSaved(album, saved = true).isFailure)
        assertEquals(AlbumSavedState.NotSaved, repository.state())
        assertEquals(listOf(LibraryMembership.NotAdded, LibraryMembership.Added), repository.songStates())
    }

    @Test
    fun should_stayOnItsWayUntilAnAnswer_when_theLibraryCouldNotBeAsked() = runTest {
        val repository = repository()
        writes.saveAlbumMembership = LibraryMembership.Pending
        assertTrue(repository.setAlbumSaved(album, saved = true).isSuccess)
        assertEquals(AlbumSavedState.Saving, repository.state())
        assertEquals(0L, repository.libraryRevision.first())

        libraryHas(*songs.toTypedArray())
        repository.comeBack()
        assertEquals(AlbumSavedState.Saved, repository.state())
        assertEquals(1L, repository.libraryRevision.first())
    }

    @Test
    fun should_offerItAgain_when_itWasRemovedInApplesApp() = runTest {
        val repository = repository()
        assertTrue(repository.setAlbumSaved(album, saved = true).isSuccess)
        assertEquals(AlbumSavedState.Saved, repository.state())

        // Added a moment ago: that doesn't keep an old "in library" either.
        libraryHas()
        repository.comeBack()

        assertEquals(AlbumSavedState.NotSaved, repository.state())
        assertEquals(listOf(LibraryMembership.NotAdded, LibraryMembership.NotAdded), repository.songStates())
        assertEquals(2L, repository.libraryRevision.first())
    }

    @Test
    fun should_showIt_when_itWasAddedInApplesApp() = runTest {
        val repository = repository()
        libraryHas()
        repository.refreshAlbumInLibrary(album)
        assertEquals(AlbumSavedState.NotSaved, repository.state())

        libraryHas(*songs.toTypedArray())
        repository.comeBack()

        assertEquals(AlbumSavedState.Saved, repository.state())
        assertEquals(listOf(LibraryMembership.Added, LibraryMembership.Added), repository.songStates())
        assertEquals(1L, repository.libraryRevision.first())
    }

    @Test
    fun should_correctOldMarks_when_theKeptCopyOfThePageCarriesThem() = runTest {
        val repository = repository()
        val marked = album.copy(
            tracks = album.tracks.map {
                it.copy(extras = mapOf("appleMusicLibraryChecked" to "true", "appleMusicLibraryId" to "i.${it.id.rawId}"))
            },
        )
        source.fakeLibrary.albumsById[album.id] = marked
        repository.getAlbum(album.id)
        assertEquals(listOf(LibraryMembership.Added, LibraryMembership.Added), repository.songStates())

        libraryHas()
        repository.refreshAlbumInLibrary(marked)
        assertEquals(listOf(LibraryMembership.NotAdded, LibraryMembership.NotAdded), repository.songStates())
    }

    @Test
    fun should_askOnceAsAPageOpens_andKeepWhatIsKnown_when_aReadFails() = runTest {
        val repository = repository()
        libraryHas(*songs.toTypedArray())
        repeat(3) { repository.refreshAlbumInLibrary(album) }
        assertEquals(1, writes.albumReads.size)

        writes.albumInLibraryHandler = { Result.failure(IOException("offline")) }
        repository.comeBack()
        assertEquals(2, writes.albumReads.size)
        assertEquals(AlbumSavedState.Saved, repository.state())
    }

    @Test
    fun should_dropAnOldAnswer_when_aNewerOneOrAnAddCameFirst() = runTest {
        val repository = repository()
        val old = CompletableDeferred<Unit>()
        writes.albumInLibraryHandler = {
            old.await()
            Result.success(AlbumInLibrary(LibraryMembership.NotAdded))
        }
        val asking = launch { repository.refreshAlbumInLibrary(album) }
        runCurrent()
        assertTrue(repository.setAlbumSaved(album, saved = true).isSuccess)
        old.complete(Unit)
        asking.join()
        assertEquals(AlbumSavedState.Saved, repository.state())
    }

    @Test
    fun should_markOnlyTheAccountThatAdded_when_theAccountSwitchesMidway() = runTest {
        val repository = repository()
        val other = appleMusic()
        val answer = CompletableDeferred<Result<Unit>>()
        writes.pendingAlbumSave = answer
        val saving = launch { repository.setAlbumSaved(album, saved = true) }
        runCurrent()

        activeSource.value = other
        profileId.value = "b"
        assertEquals(AlbumSavedState.Unknown, repository.state())
        answer.complete(Result.success(Unit))
        saving.join()

        assertEquals(AlbumSavedState.Unknown, repository.state())
        assertEquals(listOf(null, null), repository.songStates())
        assertEquals(0L, repository.libraryRevision.first())
        assertTrue(other.fakeWriteActions.albumSaves.isEmpty())

        activeSource.value = source
        profileId.value = "a"
        assertEquals(AlbumSavedState.Saved, repository.state())
        assertEquals(1L, repository.libraryRevision.first())
    }

    @Test
    fun should_dropAnAnswer_when_theAccountSwitchedMeanwhile() = runTest {
        val repository = repository()
        val gate = CompletableDeferred<Unit>()
        writes.albumInLibraryHandler = {
            gate.await()
            Result.success(AlbumInLibrary(LibraryMembership.Added, songs.toSet()))
        }
        val asking = launch { repository.refreshAlbumInLibrary(album) }
        runCurrent()
        activeSource.value = appleMusic()
        profileId.value = "b"
        gate.complete(Unit)
        asking.join()
        assertEquals(AlbumSavedState.Unknown, repository.state())
        assertEquals(listOf(null, null), repository.songStates())
    }

    @Test
    fun should_finish_when_thePageIsLeftMidway() = runTest {
        val repository = repository()
        val answer = CompletableDeferred<Result<Unit>>()
        writes.pendingAlbumSave = answer
        val page = launch { repository.setAlbumSaved(album, saved = true) }
        runCurrent()
        page.cancel()
        answer.complete(Result.success(Unit))
        runCurrent()
        assertEquals(AlbumSavedState.Saved, repository.state())
    }

    @Test
    fun should_beThereAlready_when_theIdIsTheLibrarysOwn_andNeverRemove() = runTest {
        val repository = repository()
        val own = album("library:l.mine")
        repository.refreshAlbumInLibrary(own)
        assertEquals(AlbumSavedState.Saved, repository.state(own))
        assertTrue(writes.albumReads.isEmpty())

        assertTrue(repository.setAlbumSaved(album, saved = false).exceptionOrNull() is UnsupportedOperationException)
        assertTrue(writes.albumSaves.isEmpty())
    }

    private fun appleMusic() =
        FakeMusicSource(id = MediaId.PROVIDER_APPLE_MUSIC, capabilities = ServiceFeatureCatalog.appleMusic.capabilities)

    private fun album(raw: String): Album = testAlbum(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, raw),
        tracks = listOf("11", "12").map { testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, it)) },
    )
}
