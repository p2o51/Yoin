package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InboxRepositoryTest {

    private lateinit var database: YoinDatabase
    private var now = 1_000L
    private var ids = 0
    private var unlimited = false
    private lateinit var repository: InboxRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = InboxRepository(
            database = database,
            entitlement = { unlimited },
            clock = { now },
            newId = { "id-${++ids}" },
        )
    }

    @After
    fun tearDown() = database.close()

    private fun song(i: Int) = InboxDraft(InboxKind.Song, "Song $i", "Artist $i", origin = InboxOrigin.Searched)

    private fun album(i: Int) = InboxDraft(InboxKind.Album, "Album $i", "Artist $i", origin = InboxOrigin.Scanned)

    private suspend fun listedTitles() = repository.items.first().map { it.entry.title }

    private suspend fun addAt(draft: InboxDraft, at: Long): InboxAddResult {
        now = at
        return repository.add(draft)
    }

    @Test
    fun should_listNewestFirst_when_entriesAreAdded() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)
        addAt(song(3), 30)
        assertEquals(listOf("Song 3", "Song 2", "Song 1"), listedTitles())
    }

    @Test
    fun should_evictTheOldestSilently_when_theEleventhIsAdded() = runTest {
        (1..10).forEach { addAt(song(it), it * 10L) }
        assertEquals(10, listedTitles().size)

        val result = addAt(song(11), 110)

        val titles = listedTitles()
        assertEquals(InboxCapacity.FREE_LIMIT, titles.size)
        assertEquals("Song 11", titles.first())
        assertFalse("Song 1" in titles)
        assertEquals(listOf("id-1"), result.evictedIds)
        assertEquals(InboxEntryRow.STATE_EVICTED, database.inboxDao().byId("id-1")?.state)
    }

    @Test
    fun should_keepRolling_when_manyMoreAreAdded() = runTest {
        (1..25).forEach { addAt(song(it), it * 10L) }
        assertEquals((25 downTo 16).map { "Song $it" }, listedTitles())
    }

    @Test
    fun should_countAnAlbumAsOneEntry_when_full() = runTest {
        (1..5).forEach { addAt(album(it), it * 10L) }
        (6..10).forEach { addAt(song(it), it * 10L) }
        assertEquals(10, listedTitles().size)

        addAt(album(11), 110)

        val titles = listedTitles()
        assertEquals(10, titles.size)
        // Only the oldest (an album) went: the new album took exactly one place.
        assertFalse("Album 1" in titles)
        assertTrue("Album 2" in titles)
    }

    @Test
    fun should_bringToTopInsteadOfDuplicating_when_theSameItemIsAddedTwice() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)
        val again = addAt(InboxDraft(InboxKind.Song, "  song 1 ", "ARTIST 1", origin = InboxOrigin.Link), 30)

        assertFalse(again.created)
        assertEquals("id-1", again.entryId)
        val items = repository.items.first()
        assertEquals(2, items.size)
        assertEquals("id-1", items.first().entry.id)
        // Found first at 10 (回响's date); listed now.
        assertEquals(10L, items.first().entry.addedAt)
        assertEquals(30L, items.first().entry.listedAt)
        assertEquals(InboxOrigin.Link, items.first().entry.origin)
    }

    @Test
    fun should_notEvict_when_aFullInboxReAddsOneOfItsOwn() = runTest {
        (1..10).forEach { addAt(song(it), it * 10L) }
        val again = addAt(song(1), 200)
        assertTrue(again.evictedIds.isEmpty())
        assertEquals("Song 1", listedTitles().first())
        assertEquals(10, listedTitles().size)
    }

    @Test
    fun should_treatSongAndAlbumOfTheSameNameApart() = runTest {
        addAt(InboxDraft(InboxKind.Song, "Blue Rev", "Alvvays", origin = InboxOrigin.Searched), 10)
        addAt(InboxDraft(InboxKind.Album, "Blue Rev", "Alvvays", origin = InboxOrigin.Searched), 20)
        assertEquals(2, listedTitles().size)
    }

    @Test
    fun should_leaveTheList_when_markedInLibrary_and_comeBack_when_restored() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)

        repository.markInLibrary("id-1")
        assertEquals(listOf("Song 2"), listedTitles())
        assertEquals(InboxEntryRow.STATE_LIBRARY, database.inboxDao().byId("id-1")?.state)

        repository.restore("id-1")
        assertEquals(listOf("Song 2", "Song 1"), listedTitles())
    }

    @Test
    fun should_relistAnEntryThatWentToTheLibrary_when_addedAgain() = runTest {
        addAt(song(1), 10)
        repository.markInLibrary("id-1")
        val again = addAt(song(1), 20)
        assertFalse(again.created)
        assertEquals(listOf("Song 1"), listedTitles())
    }

    @Test
    fun should_undoAnAdd_andBringBackWhatItPushedOff() = runTest {
        (1..10).forEach { addAt(song(it), it * 10L) }
        val result = addAt(song(11), 110)

        repository.undo(result)

        assertEquals((10 downTo 1).map { "Song $it" }, listedTitles())
        assertNull(database.inboxDao().byId(result.entryId))
    }

    @Test
    fun should_undoAReAdd_byPuttingItBackWhereItWas() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)
        val result = addAt(song(1), 30)
        repository.undo(result)
        assertEquals(listOf("Song 2", "Song 1"), listedTitles())
    }

    @Test
    fun should_neverEvict_when_unlimited() = runTest {
        unlimited = true
        (1..15).forEach { addAt(song(it), it * 10L) }
        assertEquals(15, listedTitles().size)
        assertNull(repository.limit())
    }

    @Test
    fun should_keepMatchesPerAccount_withTheEntry() = runTest {
        val known = InboxKnownMatch(
            "sp",
            InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.Found("t1", "Song 1", "Album", inLibrary = false)),
        )
        val result = addAt(song(1).copy(known = known), 10)
        repository.saveMatch(result.entryId, "nav", InboxMatch(MediaId.PROVIDER_SUBSONIC, InboxMatch.State.NotFound))

        val matches = repository.items.first().single().matches
        assertEquals(setOf("sp", "nav"), matches.keys)
        assertTrue(matches.getValue("sp").state is InboxMatch.State.Found)
        assertEquals(InboxMatch.State.NotFound, matches.getValue("nav").state)
    }

    @Test
    fun should_findEarlierYearsFinds_onTheSameMonthDay() = runTest {
        fun at(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 3_600_000
        addAt(song(1), at(LocalDate.of(2024, 12, 4)))
        addAt(song(2), at(LocalDate.of(2025, 12, 4)))
        addAt(song(3), at(LocalDate.of(2025, 12, 5)))
        addAt(song(4), at(LocalDate.of(2026, 12, 4)))
        // Gone from the list, still found on its day.
        repository.markInLibrary("id-1")

        val finds = repository.findsOn(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)

        assertEquals(listOf("Song 2" to 1, "Song 1" to 2), finds.map { it.entry.title to it.yearsAgo })
    }

    @Test
    fun should_foldTitlesForDedupe() {
        assertEquals(
            InboxDedupe.key(InboxKind.Song, "Café  del Mar", "ADÉLA"),
            InboxDedupe.key(InboxKind.Song, "cafe del mar", "adela"),
        )
    }
}
