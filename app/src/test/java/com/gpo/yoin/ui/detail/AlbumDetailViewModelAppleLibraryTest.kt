package com.gpo.yoin.ui.detail

import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.AlbumInLibrary
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.testutil.testYoinRepository
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** An Apple Music album page over the real repository: its library row, and coming back from Apple Music's own app. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModelAppleLibraryTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val source = appleMusic()
    private val activeSource = MutableStateFlow<MusicSource?>(source)
    private val profileId = MutableStateFlow<String?>("a")
    private var now = 1_760_000_000_000L
    private val album = testAlbum(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440857781"),
        tracks = listOf("11", "12").map { testTrack(id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, it)) },
    )

    private fun libraryHasIt(whole: Boolean) {
        source.fakeWriteActions.albumInLibraryHandler = {
            Result.success(
                if (whole) {
                    AlbumInLibrary(LibraryMembership.Added, album.tracks.mapTo(HashSet()) { it.id })
                } else {
                    AlbumInLibrary(LibraryMembership.NotAdded)
                },
            )
        }
    }

    private fun TestScope.page(openedId: MediaId = album.id): AlbumDetailViewModel {
        // Opened from the library or the catalog, the page is the catalog album.
        source.fakeLibrary.albumsById[openedId] = album
        return AlbumDetailViewModel(
            albumId = openedId.toString(),
            repository = testYoinRepository(
                repositoryScope = backgroundScope,
                activeSource = activeSource,
                activeProfileId = profileId,
                clock = { now },
            ),
            scrapbookSource = AlbumScrapbookSource { flowOf(AlbumScrapbookData.Empty) },
            playback = null,
            clock = { now },
        ).also { runCurrent() }
    }

    private fun TestScope.comeBack(page: AlbumDetailViewModel) {
        now += 5_000
        page.onResumed()
        runCurrent()
    }

    private val AlbumDetailViewModel.content get() = uiState.value as AlbumDetailUiState.Content
    private val AlbumDetailViewModel.checks get() = content.songs.map { it.libraryMembership }
    private val AlbumDetailViewModel.goingIn get() = content.songs.map { it.libraryActionInFlight }

    @Test
    fun should_offerToSave_showItOnItsWay_thenOnlySayItIsThere() = runTest {
        libraryHasIt(false)
        val page = page()
        assertEquals(AlbumLibraryRow.Save, page.content.libraryRow)
        val answer = CompletableDeferred<Result<Unit>>()
        source.fakeWriteActions.pendingAlbumSave = answer

        page.toggleLibrarySaved()
        page.toggleLibrarySaved()
        runCurrent()
        assertEquals(AlbumLibraryRow.Saving, page.content.libraryRow)
        assertEquals(listOf(true, true), page.goingIn)
        page.toggleLibrarySaved()

        answer.complete(Result.success(Unit))
        runCurrent()
        assertEquals(listOf(false, false), page.goingIn)
        assertEquals(AlbumLibraryRow.InLibrary, page.content.libraryRow)
        assertEquals(listOf(LibraryMembership.Added, LibraryMembership.Added), page.checks)

        // It can't be taken out from here: a tap does nothing.
        page.toggleLibrarySaved()
        runCurrent()
        assertEquals(listOf(album.id to true), source.fakeWriteActions.albumSaves)
    }

    @Test
    fun should_stopShowingTheSongsGoingIn_when_theAddFails() = runTest {
        libraryHasIt(false)
        val page = page()
        val answer = CompletableDeferred<Result<Unit>>()
        source.fakeWriteActions.pendingAlbumSave = answer
        page.toggleLibrarySaved()
        runCurrent()
        assertEquals(listOf(true, true), page.goingIn)

        answer.complete(Result.failure(IOException("offline")))
        runCurrent()

        assertEquals(listOf(false, false), page.goingIn)
        assertEquals(AlbumLibraryRow.Save, page.content.libraryRow)
        assertEquals(listOf(LibraryMembership.NotAdded, LibraryMembership.NotAdded), page.checks)
    }

    @Test
    fun should_offerToSaveAgain_when_backFromRemovingItInAppleMusic() = runTest {
        libraryHasIt(true)
        val page = page(openedId = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "library:l.copy"))
        assertEquals(AlbumLibraryRow.InLibrary, page.content.libraryRow)

        libraryHasIt(false)
        comeBack(page)

        assertEquals(AlbumLibraryRow.Save, page.content.libraryRow)
        assertEquals(listOf(LibraryMembership.NotAdded, LibraryMembership.NotAdded), page.checks)
    }

    @Test
    fun should_showItInTheLibrary_when_backFromAddingItInAppleMusic() = runTest {
        libraryHasIt(false)
        val page = page()
        assertEquals(AlbumLibraryRow.Save, page.content.libraryRow)

        libraryHasIt(true)
        comeBack(page)

        assertEquals(AlbumLibraryRow.InLibrary, page.content.libraryRow)
        assertEquals(listOf(LibraryMembership.Added, LibraryMembership.Added), page.checks)
    }

    @Test
    fun should_writeToNoOtherAccount_when_theAccountChangesUnderThePage() = runTest {
        libraryHasIt(false)
        val page = page()
        val other = appleMusic().apply {
            fakeWriteActions.albumInLibraryHandler = { Result.success(AlbumInLibrary(LibraryMembership.NotAdded)) }
        }
        activeSource.value = other
        profileId.value = "b"
        page.toggleLibrarySaved()
        comeBack(page)

        assertNull(page.content.libraryRow)
        page.toggleLibrarySaved()
        runCurrent()
        assertTrue(source.fakeWriteActions.albumSaves.isEmpty())
        assertTrue(other.fakeWriteActions.albumSaves.isEmpty())
    }

    private fun appleMusic() =
        FakeMusicSource(id = MediaId.PROVIDER_APPLE_MUSIC, capabilities = ServiceFeatureCatalog.appleMusic.capabilities)
}
