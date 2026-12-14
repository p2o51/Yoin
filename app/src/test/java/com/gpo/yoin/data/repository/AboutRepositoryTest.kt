package com.gpo.yoin.data.repository

import app.cash.turbine.test
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.local.AlbumAboutEntry
import com.gpo.yoin.data.local.AlbumAboutEntryDao
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.testutil.geminiConfigWithKey
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import com.gpo.yoin.testutil.testAlbum
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutRepositoryTest {
    private val aiStore = AiProviderStore.InMemory()

    private val database = mockk<YoinDatabase>(relaxed = true)
    private val songAboutDao = mockk<SongAboutEntryDao>(relaxed = true)
    private val albumAboutDao = mockk<AlbumAboutEntryDao>(relaxed = true)
    private val geminiConfigDao = mockk<GeminiConfigDao>(relaxed = true)
    private val geminiService = mockk<GeminiService>(relaxed = true)
    private var now = 5_000L

    private fun repository(): AboutRepository {
        every { database.albumAboutEntryDao() } returns albumAboutDao
        return AboutRepository(
            database = database,
            songAboutEntryDao = songAboutDao,
            geminiService = geminiService,
            aiSettings = AiSettingsResolver(geminiConfigDao = geminiConfigDao, aiProviderStore = aiStore),
            clock = { now },
        )
    }

    @Test
    fun should_emitCanonicalFirstAndHideSoftDeletedAskRows_when_observeAbout() = runTest {
        val flow = MutableStateFlow<List<SongAboutEntry>>(emptyList())
        every { songAboutDao.observe("song", "artist", "album") } returns flow
        val repo = repository()

        repo.observeAbout("Song", "Artist", "Album").test {
            assertEquals(emptyList<SongAboutEntry>(), awaitItem())

            val canonical = songRow(kind = SongAboutEntry.KIND_CANONICAL, key = "review", answer = "Canon", createdAt = 10L)
            val askOld = songRow(kind = SongAboutEntry.KIND_ASK, key = "q1", answer = "Older", createdAt = 20L)
            val askNew = songRow(kind = SongAboutEntry.KIND_ASK, key = "q2", answer = "Newer", createdAt = 30L)
            val softDeleted = songRow(kind = SongAboutEntry.KIND_ASK, key = "q3", answer = "   ", createdAt = 40L)
            flow.value = listOf(askOld, softDeleted, askNew, canonical)

            val emitted = awaitItem()
            assertEquals(listOf("review", "q2", "q1"), emitted.map { it.entryKey })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_softDeleteWithoutRemovingRow_when_editAboutEntryCleared() = runTest {
        val repo = repository()
        val existing = songRow(
            kind = SongAboutEntry.KIND_ASK,
            key = "why",
            titleText = "Why",
            answer = "Because",
            createdAt = 100L,
        )
        coEvery { songAboutDao.get("song", "artist", "album", SongAboutEntry.KIND_ASK, "why") } returns existing
        val upserted = slot<SongAboutEntry>()
        coEvery { songAboutDao.upsert(capture(upserted)) } returns Unit

        repo.editAboutEntry(
            ref = AlbumScrapbookAboutRef("song", "artist", "album", SongAboutEntry.KIND_ASK, "why"),
            title = "Ignored",
            answer = "   ",
        )

        assertEquals("", upserted.captured.answerText)
        assertEquals("Why", upserted.captured.titleText)
        assertEquals(now, upserted.captured.updatedAt)
    }

    @Test
    fun should_allocateSuffixedKeyWithoutOverwritingRenamedOwnEntry_when_writeOwnAboutEntry() = runTest {
        val repo = repository()
        val renamedLive = songRow(
            kind = SongAboutEntry.KIND_OWN,
            key = "notes",
            titleText = "Memories",
            answer = "Existing body",
            createdAt = 10L,
        )
        coEvery { songAboutDao.getOwn("song", "artist", "album") } returns listOf(renamedLive)
        val upserted = slot<SongAboutEntry>()
        coEvery { songAboutDao.upsert(capture(upserted)) } returns Unit

        repo.writeOwnAboutEntry("Song", "Artist", "Album", heading = "Notes", text = "Fresh body")

        assertEquals("notes #2", upserted.captured.entryKey)
        assertEquals("Notes", upserted.captured.titleText)
        assertEquals("Fresh body", upserted.captured.answerText)
    }

    @Test
    fun should_returnNothingNewWithoutCallingAi_when_regenerateAboutEntryTargetsOwnEntry() = runTest {
        val repo = repository()
        coEvery {
            songAboutDao.get("song", "artist", "album", SongAboutEntry.KIND_OWN, "notes")
        } returns songRow(kind = SongAboutEntry.KIND_OWN, key = "notes", answer = "Mine", createdAt = 1L)

        val result = repo.regenerateAboutEntry(
            AlbumScrapbookAboutRef("song", "artist", "album", SongAboutEntry.KIND_OWN, "notes"),
        )

        assertEquals(YoinRepository.AboutRegenerateResult.NothingNew, result)
        coVerify(exactly = 0) { geminiService.generateCanonicalAbout(any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_rethrowCancellationException_when_ensureCanonicalAboutCancelled() = runTest {
        every { geminiConfigDao.getConfig() } returns flowOf(geminiConfigWithKey(aiStore, "key-1"))
        coEvery { songAboutDao.getCanonical(any(), any(), any()) } returns emptyList()
        coEvery {
            geminiService.generateCanonicalAbout(any(), any(), any(), any(), any())
        } throws CancellationException("cancelled")
        val repo = repository()

        var caughtCancellation = false
        try {
            repo.ensureCanonicalAbout("Song", "Artist", "Album")
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
    }

    @Test
    fun should_observeAlbumAboutUpdatesAndRestorePreviousRows_when_regeneratedAndRestored() = runTest {
        val albumId = MediaId.spotify("al1")
        val album = testAlbum(id = albumId, name = "Album", artist = "Artist")
        val rowsFlow = MutableStateFlow<List<AlbumAboutEntry>>(emptyList())
        every { albumAboutDao.observe(MediaId.PROVIDER_SPOTIFY, "al1") } returns rowsFlow
        every { geminiConfigDao.getConfig() } returns flowOf(geminiConfigWithKey(aiStore, "key-1"))
        val oldRow = AlbumAboutEntry(
            provider = MediaId.PROVIDER_SPOTIFY,
            albumId = "al1",
            albumDisplay = "Album",
            artistDisplay = "Artist",
            kind = AlbumAboutEntry.KIND_CANONICAL,
            entryKey = AlbumAboutEntry.CANON_BLURB,
            promptText = null,
            titleText = null,
            answerText = "Original blurb",
            createdAt = 100L,
            updatedAt = 100L,
        )
        coEvery { albumAboutDao.getCanonical(MediaId.PROVIDER_SPOTIFY, "al1") } returns listOf(oldRow)
        coEvery {
            geminiService.runAlbumAbout(any(), any(), any())
        } returns GeminiService.AlbumAboutRun(
            credits = AlbumAiCredits(),
            blurb = "Updated blurb",
            rawText = "Updated blurb",
            searchQueries = emptyList(),
        )
        coEvery { albumAboutDao.upsertAll(any()) } answers {
            rowsFlow.value = firstArg()
        }

        val repo = repository()
        repo.observeAlbumAbout(albumId).test {
            assertEquals(emptyList<AlbumAboutEntry>(), awaitItem())

            val result = repo.regenerateAlbumAbout(album)
            assertTrue(result is YoinRepository.AlbumAboutRegenerateResult.Success)
            val afterRegen = awaitItem()
            assertEquals(
                "Updated blurb",
                afterRegen.first { it.entryKey == AlbumAboutEntry.CANON_BLURB }.answerText,
            )

            now = 9_000L
            repo.restoreAlbumAbout((result as YoinRepository.AlbumAboutRegenerateResult.Success).before)
            val restored = awaitItem()
            assertEquals("Original blurb", restored.single().answerText)
            assertEquals(9_000L, restored.single().updatedAt)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_rejectBlankQuestion_when_askAboutAlbumCalled() = runTest {
        val repo = repository()
        val result = repo.askAboutAlbum(testAlbum(), "   ")
        assertEquals(YoinRepository.AskAboutResult.Error("Question is empty"), result)
    }

    private fun songRow(
        kind: String,
        key: String,
        answer: String,
        createdAt: Long,
        titleText: String? = null,
    ): SongAboutEntry = SongAboutEntry(
        titleKey = "song",
        artistKey = "artist",
        albumKey = "album",
        titleDisplay = "Song",
        artistDisplay = "Artist",
        albumDisplay = "Album",
        kind = kind,
        entryKey = key,
        promptText = null,
        titleText = titleText,
        answerText = answer,
        createdAt = createdAt,
        updatedAt = createdAt,
    )
}
