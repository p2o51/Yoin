package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.InboxImageWordsRow
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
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
    private val unlimitedFlow = MutableStateFlow(false)
    private var unlimited: Boolean
        get() = unlimitedFlow.value
        set(value) {
            unlimitedFlow.value = value
        }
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
            entitlement = object : InboxEntitlement {
                override fun isUnlimited() = unlimitedFlow.value
                override fun unlimitedChanges() = unlimitedFlow
            },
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

    private suspend fun picture(id: String, text: String) = database.inboxDao().upsertImage(
        InboxImageRow(
            entryId = id,
            filePath = "/$id",
            mimeType = "image/png",
            width = 1,
            height = 1,
            sizeBytes = 1,
            contentHash = id,
            screenshot = true,
            appName = null,
            textState = InboxImageRow.TEXT_READ,
            text = text,
            linesJson = null,
            readAt = 1,
            songsState = InboxImageRow.SONGS_PENDING,
            songsJson = null,
            checkedAt = null,
            namesBy = null,
        ),
    )

    /** What an older Yoin left in the index has traditional characters as they were read and "don't" as two words. */
    @Test
    fun should_findAPictureIndexedByAnOlderYoin_byWhatTheIndexNowPairs() = runTest {
        val dao = database.inboxDao()
        picture("jay", "周杰倫《葉惠美》 Don't")
        picture("other", "米津玄師 Lemon")
        picture("mended", "再見")
        dao.deleteImageWords("jay")
        dao.insertImageWords(InboxImageWordsRow("jay", "周 杰 倫 葉 惠 美 don t"))
        dao.deleteImageWords("mended")

        assertEquals(setOf("jay"), repository.searchImageWords("叶惠美").keys)
        assertEquals(setOf("jay"), repository.searchImageWords("葉惠美 dont").keys)
        assertEquals(setOf("mended"), repository.searchImageWords("再见").keys)
        assertEquals(setOf("other"), repository.searchImageWords("米津").keys)
        assertTrue(repository.searchImageWords("叶倩文").isEmpty())
        assertEquals("once each", 3, dao.imageWords().size)
        // Later ones go in as they should.
        picture("late", "後來")
        assertEquals(setOf("late"), repository.searchImageWords("后来").keys)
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

    // ── Archive ─────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_dropTheEntryForGood_when_archivedOnTheFreeInbox() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)
        repository.saveMatch("id-1", "sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.NotFound))

        val result = repository.archive("id-1")!!

        assertFalse(result.kept)
        assertEquals(listOf("Song 2"), listedTitles())
        assertTrue(repository.archived.first().isEmpty())
        assertTrue(repository.searchArchived("song 1").isEmpty())
        assertEquals(InboxEntryRow.STATE_DISCARDED, database.inboxDao().byId("id-1")?.state)
        assertTrue(database.inboxDao().matches("id-1").isEmpty())
        // Turning unlimited on later doesn't bring a free archive back.
        unlimited = true
        assertTrue(repository.archived.first().isEmpty())
    }

    @Test
    fun should_keepTheEntryUnderArchived_when_archivedOnTheUnlimitedInbox() = runTest {
        unlimited = true
        addAt(song(1), 10)
        addAt(InboxDraft(InboxKind.Album, "Blue Rev", "Alvvays", origin = InboxOrigin.Scanned), 20)
        now = 30

        val result = repository.archive("id-2")!!

        assertTrue(result.kept)
        assertEquals(listOf("Song 1"), listedTitles())
        assertEquals(listOf("Blue Rev"), repository.archived.first().map { it.title })
        // Found by search, on any of title / artist / album, folded.
        assertEquals(listOf("Blue Rev"), repository.searchArchived("alvvays blue").map { it.title })
        assertTrue(repository.searchArchived("song").isEmpty())
        // Not on the free Inbox.
        unlimited = false
        assertTrue(repository.archived.first().isEmpty())
        assertTrue(repository.searchArchived("blue").isEmpty())
    }

    @Test
    fun should_putItBackWhereItWas_when_anArchiveIsUndone() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)
        addAt(song(3), 30)

        val result = repository.archive("id-2")!!
        repository.undoArchive(result)

        assertEquals(listOf("Song 3", "Song 2", "Song 1"), listedTitles())
        assertEquals(InboxEntryRow.STATE_INBOX, database.inboxDao().byId("id-2")?.state)
    }

    @Test
    fun should_leaveItAsItIs_when_theArchiveIsUndoneAfterItCameBackByItself() = runTest {
        unlimited = true
        addAt(song(1), 10)
        val result = repository.archive("id-1")!!
        now = 20
        repository.unarchive("id-1")
        repository.undoArchive(result)
        assertEquals(20L, database.inboxDao().byId("id-1")?.listedAt)
    }

    @Test
    fun should_undoAnArchive_onTheUnlimitedInbox_too() = runTest {
        unlimited = true
        addAt(song(1), 10)
        val result = repository.archive("id-1")!!
        repository.undoArchive(result)
        assertEquals(listOf("Song 1"), listedTitles())
        assertTrue(repository.archived.first().isEmpty())
    }

    @Test
    fun should_comeBackOnTop_when_unarchived() = runTest {
        unlimited = true
        addAt(song(1), 10)
        addAt(song(2), 20)
        repository.archive("id-1")
        now = 40
        repository.unarchive("id-1")
        assertEquals(listOf("Song 1", "Song 2"), listedTitles())
        assertTrue(repository.archived.first().isEmpty())
    }

    @Test
    fun should_freeAPlace_when_archivingFromAFullInbox() = runTest {
        (1..10).forEach { addAt(song(it), it * 10L) }
        repository.archive("id-5")
        val result = addAt(song(11), 110)
        assertTrue(result.evictedIds.isEmpty())
        assertEquals(10, listedTitles().size)
    }

    @Test
    fun should_relist_when_anArchivedItemIsAddedAgain() = runTest {
        addAt(song(1), 10)
        repository.archive("id-1")
        val again = addAt(song(1), 20)
        assertFalse(again.created)
        assertEquals(listOf("Song 1"), listedTitles())
    }

    @Test
    fun should_stillCountArchivedFinds_forEchoes() = runTest {
        fun at(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 3_600_000
        addAt(song(1), at(LocalDate.of(2025, 12, 4)))
        repository.archive("id-1")
        assertEquals(listOf("Song 1"), repository.findsOn(LocalDate.of(2026, 12, 4), ZoneOffset.UTC).map { it.entry.title })
    }

    @Test
    fun should_notArchive_whatIsNotListed() = runTest {
        addAt(song(1), 10)
        repository.markInLibrary("id-1")
        assertNull(repository.archive("id-1"))
    }

    // ── Delete ──────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_beBackAsItWas_when_aDeleteIsUndone() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)
        repository.saveMatch("id-1", "sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.NotFound))
        val before = database.inboxDao().byId("id-1")

        val result = repository.delete("id-1")!!
        assertEquals(listOf("Song 2"), listedTitles())
        assertNull("only what is listed", repository.delete("id-1"))

        repository.undoDelete(result)
        assertEquals(before, database.inboxDao().byId("id-1"))
        assertEquals(1, repository.matches("id-1").size)
        assertFalse("nothing to purge", repository.purge("id-1"))
        assertEquals(listOf("Song 2", "Song 1"), listedTitles())
    }

    @Test
    fun should_leaveNoRowBehind_when_aDeleteIsPurged() = runTest {
        addAt(song(1), 10)
        addAt(song(2), 20)
        repository.saveMatch("id-1", "sp", InboxMatch(MediaId.PROVIDER_SPOTIFY, InboxMatch.State.NotFound))

        repository.delete("id-1")
        assertEquals(listOf("id-1"), repository.deletedIds())
        assertTrue(repository.purge("id-1"))

        assertNull(database.inboxDao().byId("id-1"))
        assertTrue(database.inboxDao().matches("id-1").isEmpty())
        assertEquals(listOf("Song 2"), listedTitles())
        assertTrue(repository.deletedIds().isEmpty())
    }

    @Test
    fun should_stay_when_theSameThingIsAddedAgainBeforeThePurge() = runTest {
        addAt(song(1), 10)
        repository.delete("id-1")
        addAt(song(1), 20)
        assertFalse(repository.purge("id-1"))
        assertEquals(listOf("Song 1"), listedTitles())
    }
}
