package com.gpo.yoin.data.echoes

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.LibraryAlbumDate
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoPickKind
import com.gpo.yoin.shared.echoes.EchoWritingKind
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 回响 read from real Room rows: every account's writings, the library's dates, Yoin's plays, in a fixed zone. */
@RunWith(RobolectricTestRunner::class)
class EchoesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: YoinDatabase
    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var repository: EchoesRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = EchoesRepository(database, profileIds = { listOf("p1", "p2") }, zone = { zone })
    }

    @After
    fun tearDown() = database.close()

    private fun at(y: Int, m: Int, d: Int, h: Int = 21) =
        LocalDateTime.of(y, m, d, h, 30).atZone(zone).toInstant().toEpochMilli()

    private suspend fun albumNote(id: String, profile: String, album: String, at: Long, text: String) =
        database.albumNoteDao().insert(
            AlbumNote(id, profile, album, MediaId.PROVIDER_SUBSONIC, text, at, at, "Album $album", "Artist"),
        )

    private fun date(profile: String, album: String, y: Int, m: Int?, d: Int?, provider: String = MediaId.PROVIDER_SUBSONIC) =
        LibraryAlbumDate(profile, provider, album, "Album $album", "Artist", null, y, m, d, 1L)

    @Test
    fun should_readEveryPastYearsWritingsAnniversariesAndListens_when_todayHasThem() = runTest {
        albumNote("n1", "p1", "a1", at(2025, 10, 25), "去年今天写的")
        albumNote("n2", "p2", "a2", at(2023, 10, 25, h = 0), "另一个账号，零点半")
        albumNote("n3", "p1", "a1", at(2025, 10, 24, h = 23), "前一天夜里")
        albumNote("n4", "p1", "a1", at(2026, 10, 25), "今天写的不算")
        database.albumRatingDao().upsert(
            AlbumRating("p1", "a1", MediaId.PROVIDER_SUBSONIC, 8.6f, null, null, updatedAt = at(2025, 10, 25, h = 22)),
        )
        database.songNoteDao().insert(
            SongNote("s1", "p1", "t1", MediaId.PROVIDER_SUBSONIC, "副歌", at(2024, 10, 25), at(2024, 10, 25), "Song", "Artist"),
        )
        database.playHistoryDao().insert(
            PlayHistory(songId = "x", profileId = "p1", title = "T", artist = "Old", album = "Played", albumId = "pa", coverArtId = null, playedAt = at(2022, 10, 25), durationMs = 1, completedPercent = 1f),
        )
        database.playHistoryDao().insert(
            PlayHistory(songId = "y", profileId = "p1", title = "T", artist = "Old", album = "Other day", albumId = "pb", coverArtId = null, playedAt = at(2022, 10, 26), durationMs = 1, completedPercent = 1f),
        )
        database.libraryAlbumDateDao().replaceLibrary(
            "p1",
            MediaId.PROVIDER_SUBSONIC,
            listOf(date("p1", "r1", 2016, 10, 25), date("p1", "r2", 2016, null, null), date("p1", "r3", 2016, 10, 26)),
            now = 1L,
        )

        val day = repository.day(LocalDate.of(2026, 10, 25))

        assertEquals(EchoDate(2026, 10, 25), day.today)
        assertEquals(listOf(2025, 2024, 2023, 2022), day.years.map { it.year })
        val first = day.picks.first().writing!!
        // The album's score of that day sits with the note on it.
        assertEquals(EchoWritingKind.AlbumNote, first.kind)
        assertEquals(8.6f, first.score!!, 0.001f)
        assertEquals("去年今天写的", first.text)
        assertTrue(day.years.single { it.year == 2023 }.writings.any { it.text == "另一个账号，零点半" })
        assertEquals("Played", day.years.single { it.year == 2022 }.listen?.albumName)
        assertEquals(listOf(10), day.anniversaries.map { it.years })
        assertEquals(EchoPickKind.Anniversary, day.picks[2].kind)
        assertNull(day.upcoming)
    }

    @Test
    fun should_echoFeb29OnFeb28_when_theYearIsCommon() = runTest {
        database.libraryAlbumDateDao().replaceLibrary("p1", MediaId.PROVIDER_SUBSONIC, listOf(date("p1", "leap", 2000, 2, 29)), now = 1L)

        assertEquals(listOf(27), repository.day(LocalDate.of(2027, 2, 28)).anniversaries.map { it.years })
        assertTrue(repository.day(LocalDate.of(2028, 2, 28)).anniversaries.isEmpty())
        assertEquals(listOf(28), repository.day(LocalDate.of(2028, 2, 29)).anniversaries.map { it.years })
    }

    @Test
    fun should_lookAheadToTheNextAnniversary_when_theDayIsEmpty() = runTest {
        database.libraryAlbumDateDao().replaceLibrary(
            "p1",
            MediaId.PROVIDER_SUBSONIC,
            listOf(date("p1", "soon", 2016, 12, 3), date("p1", "later", 2019, 12, 24)),
            now = 1L,
        )

        val day = repository.day(LocalDate.of(2026, 11, 29))

        assertTrue(day.isEmpty)
        assertEquals("Album soon", day.upcoming?.release?.albumName)
        assertEquals(4, day.upcoming?.daysAway)
        assertEquals(10, day.upcoming?.years)
    }

    @Test
    fun should_leaveOutRemovedAccounts_when_theirRowsRemain() = runTest {
        albumNote("gone", "p9", "a1", at(2025, 10, 25), "删掉的账号")
        database.libraryAlbumDateDao().replaceLibrary("p9", MediaId.PROVIDER_SUBSONIC, listOf(date("p9", "r", 2016, 10, 25)), now = 1L)

        val day = repository.day(LocalDate.of(2026, 10, 25))

        assertTrue(day.picks.isEmpty())
    }

    @Test
    fun should_keepTodaysDay_when_precomputed() = runTest {
        albumNote("n1", "p1", "a1", at(2025, 10, 25), "去年今天写的")
        val today = LocalDate.of(2026, 10, 25)
        val dated = EchoesRepository(database, profileIds = { listOf("p1") }, zone = { zone }, clock = { today })
        val file = File(tempFolder.newFolder("echoes"), "echoes.json")
        val store = EchoesSnapshotStore(file, dated)

        assertNull(store.kept())
        val day = store.refresh()

        assertEquals(day, store.kept())
        assertEquals(1, day.picks.size)
        // Tomorrow the kept day is no longer today's.
        val tomorrow = EchoesSnapshotStore(file, EchoesRepository(database, { listOf("p1") }, zone = { zone }, clock = { today.plusDays(1) }))
        assertNull(tomorrow.kept())
    }
}
