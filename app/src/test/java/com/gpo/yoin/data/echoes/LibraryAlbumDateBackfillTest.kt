package com.gpo.yoin.data.echoes

import com.gpo.yoin.data.local.LibraryAlbumDate
import com.gpo.yoin.data.local.LibraryAlbumDateDao
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The background fill: how each service is paged, what is kept, and what is left to Spotify's sync. */
class LibraryAlbumDateBackfillTest {

    private val written = slot<List<LibraryAlbumDate>>()
    private val dao = mockk<LibraryAlbumDateDao>(relaxed = true).also { dao ->
        coEvery { dao.replaceLibrary(any(), any(), capture(written), any()) } returns Unit
    }
    private val pauses = mutableListOf<Long>()
    private val backfill = LibraryAlbumDateBackfill(dao, clock = { 42L }, pause = { pauses += it })

    private fun album(provider: String, id: String, date: ReleaseDate?) = Album(
        id = MediaId(provider, id),
        name = "Album $id",
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = null,
        durationSec = null,
        year = date?.year,
        genre = null,
        releaseDate = date,
    )

    private fun source(provider: String, library: MusicLibrary): MusicSource = mockk {
        every { id } returns provider
        every { library() } returns library
    }

    @Test
    fun should_pageSubsonicBy500_when_filling() = runTest {
        val library = mockk<MusicLibrary>()
        val first = List(500) { album(MediaId.PROVIDER_SUBSONIC, "a$it", ReleaseDate(2000, 1, 1)) }
        val second = listOf(
            album(MediaId.PROVIDER_SUBSONIC, "b", ReleaseDate(2001)),
            album(MediaId.PROVIDER_SUBSONIC, "c", null),
        )
        coEvery { library.getAlbumList("alphabeticalByName", 500, 0) } returns first
        coEvery { library.getAlbumList("alphabeticalByName", 500, 500) } returns second

        val outcome = backfill.fill("p1", source(MediaId.PROVIDER_SUBSONIC, library))

        assertEquals(LibraryAlbumDateBackfill.Outcome.Filled(albums = 501, dayPrecise = 500), outcome)
        assertEquals(listOf(300L), pauses)
        coVerify { dao.replaceLibrary("p1", MediaId.PROVIDER_SUBSONIC, any(), 42L) }
        assertEquals(LibraryAlbumDate("p1", MediaId.PROVIDER_SUBSONIC, "b", "Album b", "Artist", null, 2001, null, null, 42L), written.captured.last())
    }

    @Test
    fun should_askTheCatalogForMissingDays_when_appleMusicListsOnlyAYear() = runTest {
        val library = mockk<MusicLibrary>()
        val albums = listOf(
            album(MediaId.PROVIDER_APPLE_MUSIC, "1440", ReleaseDate(2019)),
            album(MediaId.PROVIDER_APPLE_MUSIC, "1441", ReleaseDate(2019, 4, 5)),
            album(MediaId.PROVIDER_APPLE_MUSIC, "library:l.9", ReleaseDate(2010)),
            album(MediaId.PROVIDER_APPLE_MUSIC, "1442", ReleaseDate(2001)),
        )
        coEvery { library.getAlbumList("alphabeticalByName", 100, 0) } returns albums
        coEvery { library.albumReleaseDates(any()) } returns mapOf(
            MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440") to ReleaseDate(2019, 4, 5),
            // A different year is a different release: ours stays.
            MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1442") to ReleaseDate(2011, 3, 3),
        )

        backfill.fill("p1", source(MediaId.PROVIDER_APPLE_MUSIC, library))

        coVerify {
            library.albumReleaseDates(
                listOf(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440"), MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1442")),
            )
        }
        val byId = written.captured.associateBy { it.albumId }
        assertEquals(5, byId.getValue("1440").day)
        assertEquals(null, byId.getValue("1442").day)
        assertEquals(2010, byId.getValue("library:l.9").year)
    }

    @Test
    fun should_leaveSpotifyToItsSync_when_filling() = runTest {
        val library = mockk<MusicLibrary>()

        val outcome = backfill.fill("p1", source(MediaId.PROVIDER_SPOTIFY, library))

        assertEquals(LibraryAlbumDateBackfill.Outcome.NotHere, outcome)
        coVerify(exactly = 0) { library.getAlbumList(any(), any(), any()) }
    }
}
