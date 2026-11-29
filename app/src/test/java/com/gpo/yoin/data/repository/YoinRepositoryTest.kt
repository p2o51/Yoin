package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.data.remote.ai.AiProviderPrefs
import com.gpo.yoin.data.remote.ai.AiSettings
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumNoteDao
import com.gpo.yoin.data.local.AlbumRatingDao
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.local.LocalRatingDao
import com.gpo.yoin.data.local.LyricsCacheDao
import com.gpo.yoin.data.local.MemoryCopyCacheDao
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.local.SongNoteDao
import com.gpo.yoin.data.local.LyricsTranslationCache
import com.gpo.yoin.data.local.LyricsTranslationCacheDao
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistItemRef
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.MusicWriteActions
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.coEvery
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoinRepositoryTest {
    private val library = mockk<MusicLibrary>()
    private val writeActions = FakeWriteActions()
    private val source = mockk<MusicSource>()
    private val database = mockk<YoinDatabase>(relaxed = true)
    private val localRatingDao = mockk<LocalRatingDao>(relaxed = true)
    private val geminiService = mockk<GeminiService>(relaxed = true)
    private val songAboutEntryDao = mockk<SongAboutEntryDao>(relaxed = true)
    private val geminiConfigDao = mockk<GeminiConfigDao>(relaxed = true)
    private val lyricsCacheDao = mockk<LyricsCacheDao>(relaxed = true)
    private val lyricsTranslationCacheDao = mockk<LyricsTranslationCacheDao>(relaxed = true)
    private val songNoteDao = mockk<SongNoteDao>(relaxed = true)
    private val albumNoteDao = mockk<AlbumNoteDao>(relaxed = true)
    private val albumRatingDao = mockk<AlbumRatingDao>(relaxed = true)
    private val memoryCopyCacheDao = mockk<MemoryCopyCacheDao>(relaxed = true)
    private val neoDbSyncService = mockk<NeoDBSyncService>(relaxed = true)

    private var currentTime: Long = 1_000L

    private val repository = YoinRepository(
        activeSource = MutableStateFlow(source),
        activeProfileId = MutableStateFlow("spotify-profile"),
        database = database,
        geminiService = geminiService,
        songAboutEntryDao = songAboutEntryDao,
        geminiConfigDao = geminiConfigDao,
        lyricsCacheDao = lyricsCacheDao,
        lyricsTranslationCacheDao = lyricsTranslationCacheDao,
        songNoteDao = songNoteDao,
        albumNoteDao = albumNoteDao,
        albumRatingDao = albumRatingDao,
        memoryCopyCacheDao = memoryCopyCacheDao,
        neoDbSyncService = neoDbSyncService,
        clock = { currentTime },
    )

    init {
        every { source.library() } returns library
        every { source.metadata() } returns mockk<MusicMetadata>()
        every { source.writeActions() } returns writeActions
        every { source.playback() } returns mockk<MusicPlayback>()
        every { database.localRatingDao() } returns localRatingDao
    }

    @Test
    fun should_returnTrue_when_pingSucceeds() = runTest {
        io.mockk.coEvery { library.ping() } returns true

        assertTrue(repository.testConnection())
    }

    @Test
    fun should_throwSubsonicException_when_pingReturnsAuthError() = runTest {
        io.mockk.coEvery { library.ping() } throws SubsonicException(
            code = 40,
            message = "Wrong username or password",
        )

        val error = try {
            repository.testConnection()
            null
        } catch (e: SubsonicException) {
            e
        }

        val subsonicError = requireNotNull(error)
        assertEquals(40, subsonicError.code)
        assertEquals("Wrong username or password", subsonicError.message)
    }

    @Test
    fun should_delegate_createPlaylist_to_writeActions_returning_new_playlist() = runTest {
        val created = Playlist(
            id = MediaId.spotify("pl1"),
            name = "Road Trip",
            owner = "alice",
            coverArt = null,
            songCount = 0,
            durationSec = null,
            canWrite = true,
        )
        writeActions.createPlaylistResult = Result.success(created)

        val result = repository.createPlaylist(name = "Road Trip")
        assertTrue(result.isSuccess)
        assertEquals(created, result.getOrNull())
        assertTrue(created.canWrite)
    }

    @Test
    fun should_delegate_addTracks_and_propagate_snapshotId() = runTest {
        val playlistId = MediaId.spotify("pl1")
        val trackIds = listOf(MediaId.spotify("t1"), MediaId.spotify("t2"))
        writeActions.addTracksResult = Result.success("snap-after")

        val result = repository.addTracksToPlaylist(playlistId, trackIds)
        assertTrue(result.isSuccess)
        assertEquals("snap-after", result.getOrNull())
        assertEquals(playlistId, writeActions.lastAddPlaylistId)
        assertEquals(trackIds, writeActions.lastAddedTracks)
    }

    @Test
    fun should_thread_snapshotId_into_removeTracks() = runTest {
        val playlistId = MediaId.spotify("pl1")
        val items = listOf(PlaylistItemRef(trackId = MediaId.spotify("t1"), position = 0))
        writeActions.removeTracksResult = Result.success("snap-after")

        val result = repository.removeTracksFromPlaylist(
            playlistId = playlistId,
            items = items,
            snapshotId = "snap-before",
        )
        assertTrue(result.isSuccess)
        assertEquals("snap-after", result.getOrNull())
        assertEquals(playlistId, writeActions.lastRemovePlaylistId)
        assertEquals(items, writeActions.lastRemovedItems)
        assertEquals("snap-before", writeActions.lastSnapshotId)
    }

    @Test
    fun subsonic_paths_return_null_snapshotId() = runTest {
        val subsonicPlaylist = MediaId.subsonic("42")
        val subsonicTracks = listOf(MediaId.subsonic("s1"))
        writeActions.addTracksResult = Result.success(null)

        val result = repository.addTracksToPlaylist(subsonicPlaylist, subsonicTracks)
        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
        assertEquals(subsonicPlaylist, writeActions.lastAddPlaylistId)
        assertEquals(subsonicTracks, writeActions.lastAddedTracks)
    }

    @Test
    fun should_map_ten_point_track_rating_back_to_subsonic_five_point_api() = runTest {
        val trackId = MediaId.subsonic("song-1")
        writeActions.setRatingResult = Result.success(Unit)
        every { source.id } returns MediaId.PROVIDER_SUBSONIC

        repository.setRating(trackId, 7.4f).join()

        assertEquals(trackId, writeActions.lastRatedTrackId)
        assertEquals(4, writeActions.lastServerRating)
        // Stored first, still to sync; the provider's answer only clears the flag of that same rating.
        coVerify(exactly = 1) {
            localRatingDao.upsert(
                match { it.songId == "song-1" && it.rating == 7.4f && it.serverRating == 4 && it.needsSync }
            )
        }
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-1", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 7.4f)
        }
    }

    @Test
    fun should_storeNotRatedNotZero_when_aRatingIsCleared() = runTest {
        // Now Playing's clear button (2026-11-28): "not rated" is a row with no score, never 0.0.
        val trackId = MediaId.subsonic("song-1")
        writeActions.setRatingResult = Result.success(Unit)
        every { source.id } returns MediaId.PROVIDER_SUBSONIC

        repository.clearRating(trackId).join()

        coVerify(exactly = 1) {
            localRatingDao.upsert(match { it.songId == "song-1" && it.rating == null && it.serverRating == 0 && it.needsSync })
        }
        // Subsonic: 0 removes the server's rating.
        assertEquals(0, writeActions.lastServerRating)
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-1", MediaId.PROVIDER_SUBSONIC, "spotify-profile", null)
        }
    }

    @Test
    fun should_storeAZeroScore_when_theBarIsDraggedToTheBottom() = runTest {
        val trackId = MediaId.subsonic("song-1")
        writeActions.setRatingResult = Result.success(Unit)
        every { source.id } returns MediaId.PROVIDER_SUBSONIC

        repository.setRating(trackId, 0f).join()

        coVerify(exactly = 1) { localRatingDao.upsert(match { it.rating == 0f && it.needsSync }) }
        coVerify(exactly = 0) { localRatingDao.upsert(match { it.rating == null }) }
    }

    @Test
    fun should_leaveTheRatingToSync_when_theProviderRefusesTheWrite() = runTest {
        val trackId = MediaId.subsonic("song-1")
        writeActions.setRatingResult = Result.failure(IllegalStateException("offline"))
        every { source.id } returns MediaId.PROVIDER_SUBSONIC

        repository.setRating(trackId, 7.4f).join()

        coVerify(exactly = 1) { localRatingDao.upsert(match { it.rating == 7.4f && it.needsSync }) }
        coVerify(exactly = 0) { localRatingDao.markSynced(any(), any(), any(), any()) }
    }

    @Test
    fun should_storeTheNewerRatingAtOnce_when_theFirstPushIsStillOut() = runTest {
        val trackId = MediaId.subsonic("song-1")
        val firstAnswer = CompletableDeferred<Unit>()
        writeActions.setRatingResult = Result.success(Unit)
        writeActions.holdNextRating = firstAnswer
        every { source.id } returns MediaId.PROVIDER_SUBSONIC

        val first = repository.setRating(trackId, 3.0f)
        val second = repository.setRating(trackId, 7.7f)

        // The first push is still out, the newer rating is already stored, and its push waits.
        coVerifyOrder {
            localRatingDao.upsert(match { it.rating == 3.0f && it.needsSync })
            localRatingDao.upsert(match { it.rating == 7.7f && it.needsSync })
        }
        assertEquals(listOf(2), writeActions.serverRatings)
        assertTrue(second.isActive)

        firstAnswer.complete(Unit)
        first.join()
        second.join()

        assertEquals(listOf(2, 4), writeActions.serverRatings)
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-1", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 7.7f)
        }
    }

    @Test
    fun should_pushOnlyTheNewestRating_when_twoMoreLandWhileTheFirstIsOut() = runTest {
        val trackId = MediaId.subsonic("song-1")
        val firstAnswer = CompletableDeferred<Unit>()
        writeActions.setRatingResult = Result.success(Unit)
        writeActions.holdNextRating = firstAnswer
        every { source.id } returns MediaId.PROVIDER_SUBSONIC

        val writes = listOf(
            repository.setRating(trackId, 3.0f),
            repository.setRating(trackId, 7.7f),
            repository.setRating(trackId, 6.0f)
        )
        firstAnswer.complete(Unit)
        writes.forEach { it.join() }

        // 7.7 was overtaken before its turn: the provider gets 3.0, then 6.0.
        assertEquals(listOf(2, 3), writeActions.serverRatings)
        coVerify(exactly = 3) { localRatingDao.upsert(any()) }
        coVerify(exactly = 0) { localRatingDao.markSynced(any(), any(), any(), 7.7f) }
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-1", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 6.0f)
        }
    }

    @Test
    fun should_stillPushTheRating_when_theScopeThatAskedIsGone() = runTest {
        val trackId = MediaId.subsonic("song-1")
        val answer = CompletableDeferred<Unit>()
        writeActions.setRatingResult = Result.success(Unit)
        writeActions.holdNextRating = answer
        every { source.id } returns MediaId.PROVIDER_SUBSONIC
        // The window that asked: it closes while the provider call is still out.
        val window = CoroutineScope(Job())
        lateinit var write: Job
        window.launch(start = CoroutineStart.UNDISPATCHED) { write = repository.setRating(trackId, 7.7f) }
        window.cancel()

        answer.complete(Unit)
        write.join()

        assertEquals(listOf(4), writeActions.serverRatings)
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-1", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 7.7f)
        }
    }

    // ── syncPendingRatings: a rating whose push failed (offline) goes out again later ──

    private fun waitingRating(songId: String, rating: Float, serverRating: Int, needsSync: Boolean = true) =
        LocalRating(
            profileId = "spotify-profile",
            songId = songId,
            provider = MediaId.PROVIDER_SUBSONIC,
            rating = rating,
            serverRating = serverRating,
            needsSync = needsSync,
            updatedAt = 1L,
        )

    /** [listed] is what the pass finds waiting; each row reads back as [now] (default: unchanged) right before it is sent. */
    private fun ratingsWaiting(listed: List<LocalRating>, now: Map<String, LocalRating?> = emptyMap()) {
        every { source.id } returns MediaId.PROVIDER_SUBSONIC
        every { localRatingDao.getRatingsNeedingSync(MediaId.PROVIDER_SUBSONIC, "spotify-profile") } returns
            flowOf(listed)
        listed.forEach { row ->
            val current = if (row.songId in now) now[row.songId] else row
            coEvery {
                localRatingDao.getRatings(listOf(row.songId), MediaId.PROVIDER_SUBSONIC, "spotify-profile")
            } returns listOfNotNull(current)
        }
    }

    @Test
    fun should_sendTheWaitingRatingsAgain_when_theServerTakesThemNow() = runTest {
        ratingsWaiting(listOf(waitingRating("song-1", 7.4f, 4), waitingRating("song-2", 3.0f, 2)))
        writeActions.setRatingResult = Result.success(Unit)

        repository.syncPendingRatings()

        assertEquals(listOf(4, 2), writeActions.serverRatings)
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-1", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 7.4f)
        }
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-2", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 3.0f)
        }
        // Never a whole-row write: that could roll back a rating given meanwhile.
        coVerify(exactly = 0) { localRatingDao.upsert(any()) }
    }

    @Test
    fun should_sendTheRatingAsItStandsNow_when_itChangedAfterThePassListedIt() = runTest {
        ratingsWaiting(
            listed = listOf(waitingRating("song-1", 3.0f, 2), waitingRating("song-2", 6.0f, 3)),
            now = mapOf(
                "song-1" to waitingRating("song-1", 7.7f, 4),
                // Its own push got through meanwhile: nothing left to send.
                "song-2" to waitingRating("song-2", 6.0f, 3, needsSync = false),
            ),
        )
        writeActions.setRatingResult = Result.success(Unit)

        repository.syncPendingRatings()

        assertEquals(listOf(4), writeActions.serverRatings)
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-1", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 7.7f)
        }
        coVerify(exactly = 0) { localRatingDao.markSynced("song-2", any(), any(), any()) }
    }

    @Test
    fun should_passOverARatingTheServerRefuses_andSendTheNext() = runTest {
        ratingsWaiting(listOf(waitingRating("gone", 5.0f, 3), waitingRating("song-2", 9.0f, 5)))
        writeActions.setRatingResult = Result.success(Unit)
        writeActions.ratingResultsByTrack[MediaId.subsonic("gone")] =
            Result.failure(SubsonicException(code = 70, message = "Song not found"))

        repository.syncPendingRatings()

        assertEquals(listOf(3, 5), writeActions.serverRatings)
        coVerify(exactly = 0) { localRatingDao.markSynced("gone", any(), any(), any()) }
        coVerify(exactly = 1) {
            localRatingDao.markSynced("song-2", MediaId.PROVIDER_SUBSONIC, "spotify-profile", 9.0f)
        }
    }

    @Test
    fun should_giveUpThePass_when_threeSendsInARowFail() = runTest {
        ratingsWaiting((1..6).map { waitingRating("song-$it", 8.0f, 4) })
        writeActions.setRatingResult = Result.failure(java.io.IOException("offline"))

        repository.syncPendingRatings()

        assertEquals(3, writeActions.serverRatings.size)
        coVerify(exactly = 0) { localRatingDao.markSynced(any(), any(), any(), any()) }
    }

    @Test
    fun should_stopAtOnce_when_theServiceKeepsNoRatings() = runTest {
        ratingsWaiting(listOf(waitingRating("song-1", 7.4f, 4), waitingRating("song-2", 3.0f, 2)))
        writeActions.setRatingResult = Result.failure(UnsupportedOperationException("no ratings here"))

        repository.syncPendingRatings()

        assertEquals(1, writeActions.serverRatings.size)
        coVerify(exactly = 0) { localRatingDao.markSynced(any(), any(), any(), any()) }
    }

    @Test
    fun ensureCanonicalAbout_skips_gemini_when_canonical_rows_already_cached() = runTest {
        val existing = SongAboutEntry.CANONICAL_ORDER.map { entryKey ->
            canonicalRow(entryKey, "Cached")
        }
        coEvery {
            songAboutEntryDao.getCanonical("fake love", "drake", "certified lover boy")
        } returns existing

        val result = repository.ensureCanonicalAbout(
            title = "Fake Love",
            artist = "Drake",
            album = "Certified Lover Boy",
        )

        assertTrue(result is YoinRepository.AboutLoadResult.Success)
        coVerify(exactly = 0) {
            geminiService.generateCanonicalAbout(any(), any(), any(), any(), any())
        }
    }

    @Test
    fun ensureCanonicalAbout_refetches_when_canonical_cache_is_partial() = runTest {
        coEvery {
            songAboutEntryDao.getCanonical("fake love", "drake", "certified lover boy")
        } returns listOf(canonicalRow(SongAboutEntry.CANON_CREATION_TIME, "2024"))
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        coEvery {
            geminiService.generateCanonicalAbout(AiSettings.geminiOnly("key"), "Fake Love", "Drake", "Certified Lover Boy", "English")
        } returns listOf(
            GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_CREATION_TIME, "2024"),
            GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_LYRICIST, "Aubrey Graham"),
        )

        val result = repository.ensureCanonicalAbout(
            title = "Fake Love",
            artist = "Drake",
            album = "Certified Lover Boy",
        )

        assertTrue(result is YoinRepository.AboutLoadResult.Success)
        coVerify(exactly = 1) {
            geminiService.generateCanonicalAbout(AiSettings.geminiOnly("key"), "Fake Love", "Drake", "Certified Lover Boy", "English")
        }
    }

    @Test
    fun ensureCanonicalAbout_fetches_and_persists_when_no_cache() = runTest {
        coEvery {
            songAboutEntryDao.getCanonical(any(), any(), any())
        } returns emptyList()
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        coEvery {
            geminiService.generateCanonicalAbout(AiSettings.geminiOnly("key"), "Fake Love", "Drake", "Certified Lover Boy", "English")
        } returns listOf(
            GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_CREATION_TIME, "2024"),
            GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_LYRICIST, "Aubrey Graham"),
        )
        val captured = slot<List<SongAboutEntry>>()
        coEvery { songAboutEntryDao.upsertAll(capture(captured)) } returns Unit

        currentTime = 5_000L
        val result = repository.ensureCanonicalAbout(
            title = "Fake Love",
            artist = "Drake",
            album = "Certified Lover Boy",
        )

        assertTrue(result is YoinRepository.AboutLoadResult.Success)
        assertEquals(SongAboutEntry.CANONICAL_ORDER.size, captured.captured.size)
        val first = captured.captured.first()
        assertEquals("fake love", first.titleKey)
        assertEquals("drake", first.artistKey)
        assertEquals("certified lover boy", first.albumKey)
        assertEquals("Fake Love", first.titleDisplay)
        assertEquals(SongAboutEntry.KIND_CANONICAL, first.kind)
        assertEquals(SongAboutEntry.CANON_CREATION_TIME, first.entryKey)
        assertEquals("2024", first.answerText)
        assertEquals(5_000L, first.createdAt)
        assertEquals(5_000L, first.updatedAt)
        val composer = captured.captured.first { it.entryKey == SongAboutEntry.CANON_COMPOSER }
        assertEquals("", composer.answerText)
    }

    @Test
    fun ensureCanonicalAbout_returns_ApiKeyMissing_when_key_blank() = runTest {
        coEvery { songAboutEntryDao.getCanonical(any(), any(), any()) } returns emptyList()
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "  "))

        val result = repository.ensureCanonicalAbout(
            title = "Fake Love",
            artist = "Drake",
            album = "Certified Lover Boy",
        )

        assertEquals(YoinRepository.AboutLoadResult.ApiKeyMissing, result)
    }

    @Test
    fun ensureCanonicalAbout_keeps_partial_cache_when_key_blank() = runTest {
        coEvery {
            songAboutEntryDao.getCanonical("fake love", "drake", "certified lover boy")
        } returns listOf(canonicalRow(SongAboutEntry.CANON_CREATION_TIME, "2024"))
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "  "))

        val result = repository.ensureCanonicalAbout(
            title = "Fake Love",
            artist = "Drake",
            album = "Certified Lover Boy",
        )

        assertEquals(YoinRepository.AboutLoadResult.Success, result)
        coVerify(exactly = 0) {
            geminiService.generateCanonicalAbout(any(), any(), any(), any(), any())
        }
    }

    @Test
    fun askAboutSong_normalizes_keys_and_persists_new_ask_row() = runTest {
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        coEvery {
            geminiService.askAboutSong(AiSettings.geminiOnly("key"), "Fake Love", "Drake", "CLB", "What does the chorus mean?", "English")
        } returns GeminiService.AskAnswer(
            title = "Chorus meaning",
            answer = "It's about betrayal.",
        )
        coEvery {
            songAboutEntryDao.getAsk("fake love", "drake", "clb", "what does the chorus mean?")
        } returns null
        val captured = slot<SongAboutEntry>()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit

        currentTime = 9_000L
        val result = repository.askAboutSong(
            title = "Fake Love",
            artist = "Drake",
            album = "CLB",
            question = "  What does the chorus mean?  ",
        )

        assertTrue(result is YoinRepository.AskAboutResult.Success)
        assertEquals("It's about betrayal.", (result as YoinRepository.AskAboutResult.Success).answer)
        val saved = captured.captured
        assertEquals("fake love", saved.titleKey)
        assertEquals("what does the chorus mean?", saved.entryKey)
        assertEquals("What does the chorus mean?", saved.promptText)
        assertEquals("Chorus meaning", saved.titleText)
        assertEquals(SongAboutEntry.KIND_ASK, saved.kind)
        assertEquals(9_000L, saved.createdAt)
        assertEquals(9_000L, saved.updatedAt)
    }

    @Test
    fun editAboutEntry_keeps_the_row_with_a_blank_answer_when_removed() = runTest {
        val row = SongAboutEntry(
            titleKey = "fake love",
            artistKey = "drake",
            albumKey = "clb",
            titleDisplay = "Fake Love",
            artistDisplay = "Drake",
            albumDisplay = "CLB",
            kind = SongAboutEntry.KIND_ASK,
            entryKey = "what does the chorus mean?",
            promptText = "What does the chorus mean?",
            titleText = "Chorus meaning",
            answerText = "It's about betrayal.",
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )
        coEvery {
            songAboutEntryDao.get("fake love", "drake", "clb", SongAboutEntry.KIND_ASK, "what does the chorus mean?")
        } returns row
        val captured = mutableListOf<SongAboutEntry>()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit
        val ref = AlbumScrapbookAboutRef(
            titleKey = "fake love",
            artistKey = "drake",
            albumKey = "clb",
            kind = SongAboutEntry.KIND_ASK,
            entryKey = "what does the chorus mean?",
        )

        currentTime = 9_000L
        repository.editAboutEntry(ref, title = " Betrayal ", answer = " Someone lied. ")
        repository.editAboutEntry(ref, title = null, answer = "")

        assertEquals("Betrayal", captured[0].titleText)
        assertEquals("Someone lied.", captured[0].answerText)
        assertEquals(9_000L, captured[0].updatedAt)
        assertEquals(1_000L, captured[0].createdAt)
        // removed: still there (so the blank syncs), the old title kept, the answer empty
        assertEquals("", captured[1].answerText)
        assertEquals("Chorus meaning", captured[1].titleText)
    }

    @Test
    fun regenerateAboutEntry_asks_the_question_again_and_keeps_its_place() = runTest {
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        val row = askRow(
            question = "What does the chorus mean?",
            answer = "It's about betrayal.",
            createdAt = 1_000L,
            updatedAt = 2_000L,
        ).copy(titleText = "Chorus meaning")
        coEvery { songAboutEntryDao.get(any(), any(), any(), SongAboutEntry.KIND_ASK, any()) } returns row
        coEvery {
            geminiService.askAboutSong(AiSettings.geminiOnly("key"), "Fake Love", "Drake", "CLB", "What does the chorus mean?", "English")
        } returns GeminiService.AskAnswer(title = "Who lied", answer = "A friend who faked it.")
        val captured = slot<SongAboutEntry>()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit

        currentTime = 9_000L
        val result = repository.regenerateAboutEntry(row.ref())

        assertEquals(YoinRepository.AboutRegenerateResult.Success("Chorus meaning", "It's about betrayal."), result)
        assertEquals("Who lied", captured.captured.titleText)
        assertEquals("A friend who faked it.", captured.captured.answerText)
        assertEquals(1_000L, captured.captured.createdAt)
        assertEquals(9_000L, captured.captured.updatedAt)
    }

    @Test
    fun regenerateAboutEntry_writes_only_the_one_canonical_field() = runTest {
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        val row = SongAboutEntry(
            titleKey = "fake love",
            artistKey = "drake",
            albumKey = "clb",
            titleDisplay = "Fake Love",
            artistDisplay = "Drake",
            albumDisplay = "CLB",
            kind = SongAboutEntry.KIND_CANONICAL,
            entryKey = SongAboutEntry.CANON_PRODUCER,
            promptText = null,
            titleText = null,
            answerText = "Noah Shebib",
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )
        coEvery { songAboutEntryDao.get(any(), any(), any(), SongAboutEntry.KIND_CANONICAL, any()) } returns row
        coEvery { geminiService.generateCanonicalAbout(AiSettings.geminiOnly("key"), "Fake Love", "Drake", "CLB", "English") } returns listOf(
            GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_LYRICIST, "Aubrey Graham"),
            GeminiService.CanonicalAboutValue(SongAboutEntry.CANON_PRODUCER, "Vinylz, Frank Dukes"),
        )
        val captured = mutableListOf<SongAboutEntry>()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit

        val result = repository.regenerateAboutEntry(row.ref())

        assertEquals(YoinRepository.AboutRegenerateResult.Success(null, "Noah Shebib"), result)
        assertEquals(1, captured.size)
        assertEquals(SongAboutEntry.CANON_PRODUCER, captured.single().entryKey)
        assertEquals("Vinylz, Frank Dukes", captured.single().answerText)
    }

    @Test
    fun regenerateAboutEntry_leaves_the_row_when_gemini_has_nothing() = runTest {
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        val row = askRow(question = "Who sampled it?", answer = "Nobody yet.", createdAt = 1_000L, updatedAt = 1_000L)
        coEvery { songAboutEntryDao.get(any(), any(), any(), any(), any()) } returns row
        coEvery { geminiService.askAboutSong(any(), any(), any(), any(), any(), any()) } returns
            GeminiService.AskAnswer(title = "", answer = "  ")

        val result = repository.regenerateAboutEntry(row.ref())

        assertEquals(YoinRepository.AboutRegenerateResult.NothingNew, result)
        coVerify(exactly = 0) { songAboutEntryDao.upsert(any()) }
    }

    @Test
    fun writeOwnAboutEntry_files_the_listeners_entry_under_the_song() = runTest {
        val captured = slot<SongAboutEntry>()
        coEvery { songAboutEntryDao.getOwn(any(), any(), any()) } returns emptyList()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit

        currentTime = 5_000L
        repository.writeOwnAboutEntry("Fake Love", "Drake", "CLB", heading = " The video ", text = " Shot in Miami. ")

        with(captured.captured) {
            assertEquals(SongAboutEntry.KIND_OWN, kind)
            assertEquals("fake love", titleKey)
            assertEquals("the video", entryKey)
            assertEquals("The video", titleText)
            assertEquals("Shot in Miami.", answerText)
            assertNull(promptText)
            assertEquals(5_000L, createdAt)
        }
    }

    @Test
    fun writeOwnAboutEntry_leaves_a_renamed_entry_when_its_old_heading_is_written_again() = runTest {
        // "The video" was renamed to "Shot list" in the scrapbook; its key stays "the video".
        val renamed = ownRow(key = "the video", heading = "Shot list", answer = "Miami, 2018.", createdAt = 1_000L)
        coEvery { songAboutEntryDao.getOwn("fake love", "drake", "clb") } returns listOf(renamed)
        val captured = mutableListOf<SongAboutEntry>()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit

        currentTime = 5_000L
        repository.writeOwnAboutEntry("Fake Love", "Drake", "CLB", heading = "The video", text = "Shot in one take.")
        currentTime = 6_000L
        repository.writeOwnAboutEntry("Fake Love", "Drake", "CLB", heading = "shot list", text = "Miami, then LA.")

        val (fresh, edited) = captured
        assertEquals("the video #2", fresh.entryKey)
        assertEquals("The video", fresh.titleText)
        assertEquals(5_000L, fresh.createdAt)
        assertEquals("the video", edited.entryKey)
        assertEquals("shot list", edited.titleText)
        assertEquals("Miami, then LA.", edited.answerText)
        assertEquals(1_000L, edited.createdAt)
    }

    @Test
    fun writeOwnAboutEntry_reuses_the_key_of_a_removed_entry() = runTest {
        val removed = ownRow(key = "the video", heading = "The video", answer = "", createdAt = 1_000L)
        coEvery { songAboutEntryDao.getOwn(any(), any(), any()) } returns listOf(removed)
        val captured = slot<SongAboutEntry>()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit

        currentTime = 5_000L
        repository.writeOwnAboutEntry("Fake Love", "Drake", "CLB", heading = "The video", text = "Shot in Miami.")

        assertEquals("the video", captured.captured.entryKey)
        assertEquals("Shot in Miami.", captured.captured.answerText)
        assertEquals(5_000L, captured.captured.createdAt)
    }

    @Test
    fun deleteNoteById_finishes_even_when_its_caller_is_gone() = runTest {
        // Now Playing's undo window commits as the screen goes away; the
        // caller's scope may be cancelled by then. The delete is not its job.
        val gate = CompletableDeferred<Unit>()
        coEvery { songNoteDao.deleteById("n1") } coAnswers { gate.await() }
        lateinit var delete: Job
        val caller = launch {
            delete = repository.deleteNoteById("n1")
            kotlinx.coroutines.awaitCancellation()
        }
        runCurrent()
        caller.cancel()
        gate.complete(Unit)
        delete.join()

        assertFalse(delete.isCancelled)
        coVerify(exactly = 1) { songNoteDao.deleteById("n1") }
    }

    @Test
    fun editNoteById_blank_deletes_the_note_and_restoreNote_brings_it_back() = runTest {
        val note = SongNote(
            id = "n1",
            profileId = "spotify-profile",
            trackId = "t1",
            content = "the drums drop out",
            createdAt = 1_000L,
            updatedAt = 1_000L,
            title = "Fake Love",
            artist = "Drake",
            positionMs = 23_000L,
        )
        coEvery { songNoteDao.getById("n1") } returns note
        val restored = slot<SongNote>()
        coEvery { songNoteDao.insert(capture(restored)) } returns Unit

        val before = repository.editNoteById("n1", "   ")
        currentTime = 7_000L
        repository.restoreNote(requireNotNull(before))

        coVerify { songNoteDao.deleteById("n1") }
        assertEquals(note.copy(updatedAt = 7_000L), restored.captured)
    }

    @Test
    fun albumNotes_append_edit_delete_and_restore_keeping_the_markup() = runTest {
        val album = Album(
            id = MediaId.spotify("al-1"),
            name = "Charm",
            artist = "Clairo",
            artistId = null,
            coverArt = null,
            songCount = 11,
            durationSec = 0,
            year = 2024,
            genre = null,
        )
        val inserted = mutableListOf<AlbumNote>()
        coEvery { albumNoteDao.insert(capture(inserted)) } returns Unit
        val markup = "  像 [@Titanic Rising](yoin:album/applemusic:1?a=Weyes%20Blood) 的白天\n- [ ] 周日下午  "

        currentTime = 1_000L
        val first = requireNotNull(repository.addAlbumNote(album, markup))
        val second = requireNotNull(repository.addAlbumNote(album, "second"))

        // any number per album; the text is stored as written (ends trimmed), mentions and all
        assertTrue(first.id != second.id)
        assertEquals(markup.trim(), first.content)
        assertEquals(listOf("al-1", "al-1"), inserted.map(AlbumNote::albumId))
        assertEquals("Charm", first.albumName)

        coEvery { albumNoteDao.getById(first.id) } returns first
        val updated = slot<AlbumNote>()
        coEvery { albumNoteDao.update(capture(updated)) } returns Unit
        currentTime = 2_000L
        repository.editAlbumNoteById(first.id, "edited **words**")
        assertEquals(first.copy(content = "edited **words**", updatedAt = 2_000L), updated.captured)

        val before = repository.editAlbumNoteById(first.id, "  ")
        coVerify { albumNoteDao.deleteById(first.id) }
        currentTime = 3_000L
        repository.restoreAlbumNote(requireNotNull(before))
        assertEquals(first.copy(updatedAt = 3_000L), inserted.last())
        coEvery { albumNoteDao.getById("missing") } returns null
        assertEquals(null, repository.editAlbumNoteById("missing", "x"))
    }

    @Test
    fun generateAskTitle_returns_short_heading_for_loading_state() = runTest {
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        coEvery {
            geminiService.generateAskTitle(AiSettings.geminiOnly("key"), "Fake Love", "Drake", "CLB", "What does the chorus mean?", "English")
        } returns "Chorus meaning"

        val result = repository.generateAskTitle(
            title = "Fake Love",
            artist = "Drake",
            album = "CLB",
            question = "  What does the chorus mean?  ",
        )

        assertEquals(
            YoinRepository.AskTitleResult.Success("Chorus meaning"),
            result,
        )
    }

    @Test
    fun askAboutSong_reask_preserves_createdAt_but_refreshes_updatedAt() = runTest {
        coEvery { geminiConfigDao.getConfig() } returns flowOf(GeminiConfig(apiKey = "key"))
        coEvery {
            geminiService.askAboutSong(any(), any(), any(), any(), any(), any())
        } returns GeminiService.AskAnswer(
            title = "Refined title",
            answer = "Refined answer.",
        )
        coEvery {
            songAboutEntryDao.getAsk("fake love", "drake", "clb", "what is this song aiming for?")
        } returns askRow(
            question = "What is this song aiming for?",
            answer = "Old answer.",
            createdAt = 1_000L,
            updatedAt = 1_500L,
        )
        val captured = slot<SongAboutEntry>()
        coEvery { songAboutEntryDao.upsert(capture(captured)) } returns Unit

        currentTime = 9_000L
        repository.askAboutSong(
            title = "Fake Love",
            artist = "Drake",
            album = "CLB",
            question = "What is this song aiming for?",
        )

        val saved = captured.captured
        assertEquals(1_000L, saved.createdAt)
        assertEquals(9_000L, saved.updatedAt)
        assertEquals("Refined answer.", saved.answerText)
    }

    @Test
    fun askAboutSong_rejects_blank_question_without_calling_gemini() = runTest {
        val result = repository.askAboutSong(
            title = "Fake Love",
            artist = "Drake",
            album = "CLB",
            question = "   ",
        )

        assertTrue(result is YoinRepository.AskAboutResult.Error)
        coVerify(exactly = 0) { geminiService.askAboutSong(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun translateLyrics_returns_cached_translation_without_calling_gemini() = runTest {
        coEvery {
            geminiConfigDao.getConfig()
        } returns flowOf(GeminiConfig(apiKey = "", targetLanguage = "Simplified Chinese"))
        coEvery {
            lyricsTranslationCacheDao.get(
                trackProvider = "spotify",
                trackRawId = "track-1",
                sourceHash = any(),
                targetLanguage = "Simplified Chinese",
                model = GeminiService.MODEL,
            )
        } returns LyricsTranslationCache(
            trackProvider = "spotify",
            trackRawId = "track-1",
            sourceHash = "hash",
            targetLanguage = "Simplified Chinese",
            model = GeminiService.MODEL,
            translationsJson = """["[1] 第一句","【2】第二句"]""",
            cachedAt = 1_000L,
        )

        val result = repository.translateLyrics(
            trackId = MediaId.spotify("track-1"),
            title = "Fake Love",
            artist = "Drake",
            lines = listOf("Line one", "Line two"),
            currentLyricsProviderName = null,
            currentLyricsProviderSongId = null,
        )

        val translations = (result as YoinRepository.LyricsTranslationResult.Success).translations
        assertEquals("第一句", translations[0])
        assertEquals("第二句", translations[1])
        coVerify(exactly = 0) {
            geminiService.translateLyricLines(any(), any(), any(), any(), any())
        }
    }

    @Test
    fun translateLyrics_persists_translation_after_gemini_success() = runTest {
        coEvery {
            lyricsTranslationCacheDao.get(any(), any(), any(), any(), any())
        } returns null
        coEvery {
            geminiConfigDao.getConfig()
        } returns flowOf(GeminiConfig(apiKey = "key", targetLanguage = "Simplified Chinese"))
        coEvery {
            geminiService.translateLyricLines(
                ai = AiSettings.geminiOnly("key"),
                title = "Fake Love",
                artist = "Drake",
                lines = listOf("Line one", "Line two"),
                targetLanguage = "Simplified Chinese",
            )
        } returns mapOf(0 to "[1] 第一句", 1 to "【2】第二句")
        val captured = slot<LyricsTranslationCache>()
        coEvery { lyricsTranslationCacheDao.upsert(capture(captured)) } returns Unit

        currentTime = 6_000L
        val result = repository.translateLyrics(
            trackId = MediaId.spotify("track-1"),
            title = "Fake Love",
            artist = "Drake",
            lines = listOf("Line one", "Line two"),
            currentLyricsProviderName = null,
            currentLyricsProviderSongId = null,
        )

        val translations = (result as YoinRepository.LyricsTranslationResult.Success).translations
        assertEquals("第一句", translations[0])
        assertEquals("第二句", translations[1])
        val saved = captured.captured
        assertEquals("spotify", saved.trackProvider)
        assertEquals("track-1", saved.trackRawId)
        assertEquals("Simplified Chinese", saved.targetLanguage)
        assertEquals(GeminiService.MODEL, saved.model)
        assertEquals(6_000L, saved.cachedAt)
        assertTrue(saved.translationsJson.contains("第一句"))
        assertTrue(saved.translationsJson.contains("第二句"))
        assertTrue(!saved.translationsJson.contains("[1]"))
        assertTrue(!saved.translationsJson.contains("【2】"))
    }

    @Test
    fun should_cacheTranslationUnderTheChosenModel_when_anotherServiceTranslates() = runTest {
        val deepSeek = AiProviderPrefs(provider = AiProvider.DeepSeek, deepSeekKey = "sk")
        val repository = YoinRepository(
            activeSource = MutableStateFlow(source),
            activeProfileId = MutableStateFlow("spotify-profile"),
            database = database,
            geminiService = geminiService,
            songAboutEntryDao = songAboutEntryDao,
            geminiConfigDao = geminiConfigDao,
            lyricsCacheDao = lyricsCacheDao,
            lyricsTranslationCacheDao = lyricsTranslationCacheDao,
            songNoteDao = songNoteDao,
            albumNoteDao = albumNoteDao,
            albumRatingDao = albumRatingDao,
            memoryCopyCacheDao = memoryCopyCacheDao,
            neoDbSyncService = neoDbSyncService,
            clock = { currentTime },
            aiProviderStore = AiProviderStore.InMemory(deepSeek),
        )
        coEvery { lyricsTranslationCacheDao.get(any(), any(), any(), any(), any()) } returns null
        // No Gemini key: the chosen service's own key is the one that counts.
        coEvery {
            geminiConfigDao.getConfig()
        } returns flowOf(GeminiConfig(apiKey = "", targetLanguage = "Simplified Chinese"))
        coEvery {
            geminiService.translateLyricLines(
                ai = AiSettings(deepSeek, geminiKey = ""),
                title = "Fake Love",
                artist = "Drake",
                lines = listOf("Line one", "Line two"),
                targetLanguage = "Simplified Chinese",
            )
        } returns mapOf(0 to "第一句", 1 to "第二句")
        val captured = slot<LyricsTranslationCache>()
        coEvery { lyricsTranslationCacheDao.upsert(capture(captured)) } returns Unit

        val result = repository.translateLyrics(
            trackId = MediaId.spotify("track-1"),
            title = "Fake Love",
            artist = "Drake",
            lines = listOf("Line one", "Line two"),
            currentLyricsProviderName = null,
            currentLyricsProviderSongId = null,
        )

        assertTrue(result is YoinRepository.LyricsTranslationResult.Success)
        coVerify(exactly = 1) {
            lyricsTranslationCacheDao.get(
                trackProvider = "spotify",
                trackRawId = "track-1",
                sourceHash = any(),
                targetLanguage = "Simplified Chinese",
                model = AiSettings.DEEPSEEK_MODEL,
            )
        }
        assertEquals(AiSettings.DEEPSEEK_MODEL, captured.captured.model)
    }

    @Test
    fun translateLyrics_skips_gemini_when_chinese_target_and_lyrics_already_chinese() = runTest {
        coEvery {
            geminiConfigDao.getConfig()
        } returns flowOf(GeminiConfig(apiKey = "key", targetLanguage = "Simplified Chinese"))

        val result = repository.translateLyrics(
            trackId = MediaId.spotify("track-1"),
            title = "晴天",
            artist = "周杰伦",
            lines = listOf(
                "故事的小黄花",
                "从出生那年就飘着",
                "童年的荡秋千",
                "随记忆一直晃到现在",
            ),
            currentLyricsProviderName = null,
            currentLyricsProviderSongId = null,
        )

        assertTrue(result is YoinRepository.LyricsTranslationResult.AlreadyTargetLanguage)
        coVerify(exactly = 0) {
            geminiService.translateLyricLines(any(), any(), any(), any(), any())
        }
    }

    @Test
    fun translateLyrics_doesNotSkip_when_chinese_target_but_lyrics_contain_kana() = runTest {
        coEvery {
            geminiConfigDao.getConfig()
        } returns flowOf(GeminiConfig(apiKey = "", targetLanguage = "Simplified Chinese"))
        coEvery {
            lyricsTranslationCacheDao.get(any(), any(), any(), any(), any())
        } returns null

        val result = repository.translateLyrics(
            trackId = MediaId.spotify("track-1"),
            title = "夜に駆ける",
            artist = "YOASOBI",
            lines = listOf(
                "沈むように溶けてゆくように",
                "二人だけの空が広がる夜に",
            ),
            currentLyricsProviderName = null,
            currentLyricsProviderSongId = null,
        )

        assertTrue(result is YoinRepository.LyricsTranslationResult.ApiKeyMissing)
    }

    private fun canonicalRow(entryKey: String, answer: String) = SongAboutEntry(
        titleKey = "fake love",
        artistKey = "drake",
        albumKey = "certified lover boy",
        titleDisplay = "Fake Love",
        artistDisplay = "Drake",
        albumDisplay = "Certified Lover Boy",
        kind = SongAboutEntry.KIND_CANONICAL,
        entryKey = entryKey,
        promptText = null,
        titleText = null,
        answerText = answer,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun ownRow(key: String, heading: String, answer: String, createdAt: Long) = SongAboutEntry(
        titleKey = "fake love",
        artistKey = "drake",
        albumKey = "clb",
        titleDisplay = "Fake Love",
        artistDisplay = "Drake",
        albumDisplay = "CLB",
        kind = SongAboutEntry.KIND_OWN,
        entryKey = key,
        promptText = null,
        titleText = heading,
        answerText = answer,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private fun askRow(
        question: String,
        answer: String,
        createdAt: Long,
        updatedAt: Long,
    ) = SongAboutEntry(
        titleKey = "fake love",
        artistKey = "drake",
        albumKey = "clb",
        titleDisplay = "Fake Love",
        artistDisplay = "Drake",
        albumDisplay = "CLB",
        kind = SongAboutEntry.KIND_ASK,
        entryKey = SongAboutEntry.normalize(question),
        promptText = question,
        titleText = null,
        answerText = answer,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private class FakeWriteActions : MusicWriteActions {
        var setRatingResult: Result<Unit> =
            Result.failure(UnsupportedOperationException("setRating not configured"))
        var createPlaylistResult: Result<Playlist> =
            Result.failure(UnsupportedOperationException("createPlaylist not configured"))
        var addTracksResult: Result<String?> =
            Result.failure(UnsupportedOperationException("addTracksToPlaylist not configured"))
        var removeTracksResult: Result<String?> =
            Result.failure(UnsupportedOperationException("removeTracksFromPlaylist not configured"))

        var lastAddPlaylistId: MediaId? = null
        var lastAddedTracks: List<MediaId>? = null
        var lastRemovePlaylistId: MediaId? = null
        var lastRemovedItems: List<PlaylistItemRef>? = null
        var lastSnapshotId: String? = null
        var lastRatedTrackId: MediaId? = null
        var lastServerRating: Int? = null

        /** Every server rating sent, in order; [holdNextRating] holds the next call until it completes. */
        val serverRatings = mutableListOf<Int>()
        var holdNextRating: CompletableDeferred<Unit>? = null

        /** A track's own answer, where it differs from [setRatingResult]. */
        val ratingResultsByTrack = mutableMapOf<MediaId, Result<Unit>>()

        override suspend fun setFavorite(id: MediaId, favorite: Boolean): Result<Unit> =
            Result.failure(UnsupportedOperationException())

        override suspend fun setRating(trackId: MediaId, rating: Int): Result<Unit> {
            lastRatedTrackId = trackId
            lastServerRating = rating
            serverRatings += rating
            holdNextRating?.let { hold ->
                holdNextRating = null
                hold.await()
            }
            return ratingResultsByTrack[trackId] ?: setRatingResult
        }

        override suspend fun createPlaylist(name: String, description: String?): Result<Playlist> =
            createPlaylistResult

        override suspend fun renamePlaylist(
            id: MediaId,
            name: String,
            description: String?,
        ): Result<Unit> = Result.failure(UnsupportedOperationException())

        override suspend fun deletePlaylist(id: MediaId): Result<Unit> =
            Result.failure(UnsupportedOperationException())

        override suspend fun addTracksToPlaylist(
            playlistId: MediaId,
            tracks: List<MediaId>,
        ): Result<String?> {
            lastAddPlaylistId = playlistId
            lastAddedTracks = tracks
            return addTracksResult
        }

        override suspend fun removeTracksFromPlaylist(
            playlistId: MediaId,
            items: List<PlaylistItemRef>,
            snapshotId: String?,
        ): Result<String?> {
            lastRemovePlaylistId = playlistId
            lastRemovedItems = items
            lastSnapshotId = snapshotId
            return removeTracksResult
        }
    }
}

private fun SongAboutEntry.ref() = AlbumScrapbookAboutRef(
    titleKey = titleKey,
    artistKey = artistKey,
    albumKey = albumKey,
    kind = kind,
    entryKey = entryKey,
)
