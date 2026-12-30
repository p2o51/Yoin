package com.gpo.yoin.data.library

import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ArtistCredit
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LibrarySnapshotStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val directory: File by lazy { File(temp.root, LibrarySnapshotStore.DIRECTORY_NAME) }

    private fun TestScope.store() = LibrarySnapshotStore(
        directory = { directory },
        scope = backgroundScope,
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.settle() {
        advanceTimeBy(HomeSnapshotStore.SETTLE_MS + 1)
        runCurrent()
    }

    private fun fileOf(profileId: String) = File(directory, "$profileId.json")

    private fun artist(name: String) = Artist(MediaId.subsonic(name), name, 3, CoverRef.SourceRelative("ar-$name"), true)

    /** Everything Library lists, sorts and groups an album by. */
    private fun album(name: String) = Album(
        id = MediaId.subsonic(name),
        name = name,
        artist = "Artist",
        artistId = MediaId.subsonic("artist"),
        coverArt = CoverRef.SourceRelative("al-$name"),
        songCount = 9,
        durationSec = 2_700,
        year = 1959,
        genre = "Jazz",
        isStarred = true,
        addedAt = "2026-01-02T00:00:00Z",
        releaseType = ReleaseType.entries.first(),
        libraryAddedAt = "2026-01-01T00:00:00Z",
        version = "Deluxe",
        releaseDate = ReleaseDate(1959, 8, 17),
        recordLabels = listOf("Columbia"),
        originalReleaseDate = ReleaseDate(1959),
        contentRating = ContentRating.Explicit,
        artistCredits = listOf(ArtistCredit("Artist", MediaId.subsonic("artist"))),
    )

    private fun playlist(name: String) = Playlist(
        id = MediaId.subsonic(name),
        name = name,
        owner = "me",
        coverArt = CoverRef.Url("https://images.test/$name.jpg"),
        songCount = 12,
        durationSec = 3_600,
        canWrite = true,
        snapshotId = "s1",
        comment = "Notes",
        libraryAddedAt = "2026-01-01T00:00:00Z",
        ownedByMe = true,
        updatedAt = "2026-02-01T00:00:00Z",
        collaborative = true,
        entryCount = 13,
    )

    private val library = LibraryLists(listOf(artist("Nina")), listOf(album("Blue")), listOf(playlist("Morning")))

    @Test
    fun should_readTheListsBackAsTheyWere_when_theyWereSaved() = runTest {
        store().save(PROFILE, SUBSONIC, library)
        settle()

        // A fresh store (a new process) reads the same file: a refresh that brings the same changes nothing on screen.
        assertEquals(library, store().read(PROFILE, SUBSONIC))
    }

    @Test
    fun should_readWhatWaitsToBeWritten_when_itIsNewerThanTheFile() = runTest {
        val store = store()
        store.save(PROFILE, SUBSONIC, library)
        settle()
        store.save(PROFILE, SUBSONIC, LibraryLists(playlists = emptyList()))

        assertEquals(library.copy(playlists = emptyList()), store.read(PROFILE, SUBSONIC))
    }

    @Test
    fun should_keepTheFilesLists_when_aLaterReadBroughtOnlySome() = runTest {
        store().save(PROFILE, SUBSONIC, library)
        settle()

        // The next process: its artists came, its albums and playlists didn't.
        store().save(PROFILE, SUBSONIC, LibraryLists(artists = listOf(artist("Alice"))))
        settle()

        assertEquals(library.copy(artists = listOf(artist("Alice"))), store().read(PROFILE, SUBSONIC))
    }

    @Test
    fun should_readNothing_when_theProfileUsesAnotherServiceNow() = runTest {
        store().save(PROFILE, SUBSONIC, library)
        settle()
        assertNull(store().read(PROFILE, MediaId.PROVIDER_PLEX))
    }

    @Test
    fun should_writeNoCredentials_when_aCoverIsASignedAddress() = runTest {
        val signed = CoverRef.Url("https://music.test/rest/getCoverArt?id=1&u=me&t=secret&s=salt")
        store().save(
            PROFILE,
            SUBSONIC,
            LibraryLists(
                artists = listOf(artist("Nina").copy(coverArt = signed)),
                albums = listOf(album("Blue").copy(coverArt = signed)),
                playlists = listOf(playlist("Morning").copy(coverArt = signed)),
            ),
        )
        settle()
        assertFalse(fileOf(PROFILE).readText().contains("secret"))
        assertNull(store().read(PROFILE, SUBSONIC)?.albums?.single()?.coverArt)
    }

    @Test
    fun should_dropTheFile_when_itIsCorruptOfAnotherVersionOrAnotherProfiles() = runTest {
        store().save(PROFILE, SUBSONIC, library)
        settle()
        val good = fileOf(PROFILE).readText()
        val bad = listOf(
            good.dropLast(20),
            "[1, 2]",
            good.replace("\"version\":1", "\"version\":99"),
            good.replace("\"profileId\":\"$PROFILE\"", "\"profileId\":\"other\""),
            good.replace("subsonic:Nina", "nobody"),
        )
        for (text in bad) {
            fileOf(PROFILE).writeText(text)
            assertNull(text.take(60), store().read(PROFILE, SUBSONIC))
            assertFalse(fileOf(PROFILE).exists())
        }
    }

    @Test
    fun should_leaveNothingAndWriteNothingMore_when_theAccountIsRemoved() = runTest {
        val store = store()
        store.save(PROFILE, SUBSONIC, library)
        store.save(OTHER, SUBSONIC, library)
        settle()
        store.save(PROFILE, SUBSONIC, LibraryLists(playlists = emptyList()))

        store.delete(PROFILE)
        store.save(PROFILE, SUBSONIC, library)
        advanceTimeBy(HomeSnapshotStore.MIN_WRITE_INTERVAL_MS * 2)
        runCurrent()

        assertEquals(listOf("$OTHER.json"), directory.list()?.toList())
        assertNull(store.read(PROFILE, SUBSONIC))
    }

    @Test
    fun should_startOver_when_theLibraryIsForgotten() = runTest {
        val store = store()
        store.save(PROFILE, SUBSONIC, library)
        settle()
        store.save(PROFILE, SUBSONIC, LibraryLists(playlists = emptyList()))

        store.forget(PROFILE)
        assertNull(store.read(PROFILE, SUBSONIC))

        // Its lists under their new names are kept again.
        store.save(PROFILE, SUBSONIC, LibraryLists(artists = listOf(artist("ニーナ"))))
        settle()
        assertEquals(LibraryLists(artists = listOf(artist("ニーナ"))), store().read(PROFILE, SUBSONIC))
    }

    @Test
    fun should_writeOnceForABurst_when_theListsArriveOneByOne() = runTest {
        val store = store()
        store.save(PROFILE, SUBSONIC, LibraryLists(playlists = library.playlists))
        advanceTimeBy(HomeSnapshotStore.SETTLE_MS - 1)
        store.save(PROFILE, SUBSONIC, library)
        runCurrent()
        assertFalse(fileOf(PROFILE).exists())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(library, store().read(PROFILE, SUBSONIC))
    }

    @Test
    fun should_writeTheLastListsSoon_when_theFirstWereWrittenWithoutThem() = runTest {
        val store = store()
        store.save(PROFILE, SUBSONIC, LibraryLists(playlists = library.playlists))
        settle()
        store.save(PROFILE, SUBSONIC, library)
        settle()
        settle()
        assertEquals(library, store().read(PROFILE, SUBSONIC))

        // From here on it is only news, and waits its turn.
        store.save(PROFILE, SUBSONIC, LibraryLists(playlists = emptyList()))
        settle()
        assertEquals(library, store().read(PROFILE, SUBSONIC))
        advanceTimeBy(HomeSnapshotStore.MIN_WRITE_INTERVAL_MS + HomeSnapshotStore.SETTLE_MS)
        runCurrent()
        assertEquals(library.copy(playlists = emptyList()), store().read(PROFILE, SUBSONIC))
    }

    private companion object {
        const val PROFILE = "profile-a"
        const val OTHER = "profile-b"
        const val SUBSONIC = MediaId.PROVIDER_SUBSONIC
    }
}
