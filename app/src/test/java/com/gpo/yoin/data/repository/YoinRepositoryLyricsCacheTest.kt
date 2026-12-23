package com.gpo.yoin.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.testutil.geminiConfigWithKey
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.LyricsCache
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.lyrics.LrcParser
import com.gpo.yoin.data.lyrics.LyricPayload
import com.gpo.yoin.data.lyrics.LyricProvider
import com.gpo.yoin.data.lyrics.LyricsCachePolicy
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.lyrics.NativeTranslation
import com.gpo.yoin.data.lyrics.SongMatch
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository.LyricsTranslationProviderSwitchOffer
import com.gpo.yoin.data.repository.YoinRepository.LyricsTranslationResult
import com.gpo.yoin.data.source.MusicMetadata
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.testutil.testYoinRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Lyrics cache lifetime through the repository (owner ruling: user-chosen lyrics are bounded by
 * size, not days). Automatic rows keep the 30-day TTL; user-chosen rows (typed, applied from the
 * search sheet, accepted switches) never expire and win over Subsonic server lyrics on reload.
 */
@RunWith(RobolectricTestRunner::class)
class YoinRepositoryLyricsCacheTest {
    private val aiStore = AiProviderStore.InMemory()

    private lateinit var database: YoinDatabase
    private var now = 1_000L * DAY

    private val qq = StubProvider("qq")
    private val netease = StubProvider("netease")
    private val registry = LyricsProviderRegistry(providers = listOf(qq, netease), clock = { now })
    private val serverMetadata = mockk<MusicMetadata>()
    private val geminiConfigDao = mockk<GeminiConfigDao>(relaxed = true)

    private val spotifyTrack = MediaId.spotify("track-1")
    private val subsonicTrack = MediaId.subsonic("song-1")
    private val appleTrack = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440857781")

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            YoinDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
        qq.searchHit = SongMatch("q1", "Track", "Artist")
        qq.payloads["q1"] = LyricPayload("[00:01.00]auto one\n[00:02.00]auto two")
        netease.payloads["n1"] = LyricPayload("[00:01.00]picked one\n[00:02.00]picked two")
        coEvery { serverMetadata.getLyrics(any()) } returns Lyrics.Unsynced("server placeholder")
        coEvery { geminiConfigDao.getConfig() } returns
            flowOf(geminiConfigWithKey(aiStore, "", targetLanguage = "Simplified Chinese"))
    }

    @After
    fun tearDown() {
        database.close()
    }

    // ── Shared loader (YOI-48) ───────────────────────────────────────────────

    private fun TestScope.loader(repository: YoinRepository) = LyricsLoadCoordinator(
        scope = backgroundScope,
        fetch = { request, askAi ->
            repository.getLoadedLyrics(request.trackId, request.title, request.artist, request.durationMs, askAi = askAi)
        },
        log = {},
    ).also { repository.addLyricsReplacedListener(it::forget) }

    @Test
    fun should_prefetchWithoutAskingProviders_when_roomAlreadyHoldsTheLyrics() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        assertEquals(1, qq.searches)
        val loader = loader(repository)

        loader.prefetch(listOf(LyricsRequest(spotifyTrack, "Track", "Artist", null)), current = null)
        // Room answers on its own thread: wait for the prefetch to land.
        loader.memory.first { it.isNotEmpty() }
        val shown = loader.load(LyricsRequest(spotifyTrack, "Track", "Artist", null), askAi = true)

        assertEquals("a Room hit is no network call", 1, qq.searches)
        assertEquals(LyricsLoadCoordinator.Source.Memory, shown.source)
        assertEquals("qq", shown.loaded?.providerName)
    }

    @Test
    fun should_dropTheSharedCopy_when_lyricsAreAppliedByHand() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        val loader = loader(repository)
        loader.prefetch(listOf(LyricsRequest(spotifyTrack, "Track", "Artist", null)), current = null)
        loader.memory.first { it.isNotEmpty() }
        assertEquals("qq", loader.peek(spotifyTrack)?.providerName)

        repository.applyLyrics(spotifyTrack, "[00:01.00]typed placeholder").getOrThrow()

        assertEquals(null, loader.peek(spotifyTrack))
        val reloaded = loader.load(LyricsRequest(spotifyTrack, "Track", "Artist", null), askAi = true)
        assertEquals("manual", reloaded.loaded?.providerName)
    }

    // ── TTL ──────────────────────────────────────────────────────────────────

    @Test
    fun should_serveAutomaticRow_when_withinTtl() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        now += 29L * DAY

        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals("qq", loaded?.providerName)
        assertEquals(1, qq.searches)
    }

    @Test
    fun should_refetchAutomaticRow_when_olderThanTtl() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        qq.payloads["q1"] = LyricPayload("[00:01.00]auto refreshed")
        now += 31L * DAY

        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals(LrcParser.parse("[00:01.00]auto refreshed"), loaded?.lyrics)
        assertEquals(2, qq.searches)
        assertEquals(now, stored(spotifyTrack).cachedAt)
    }

    @Test
    fun should_keepSearchSheetPick_when_olderThanTtl() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "netease", songId = "n1").getOrThrow()
        now += 400L * DAY

        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals("netease", loaded?.providerName)
        assertEquals("n1", loaded?.providerSongId)
        assertEquals(LrcParser.parse(netease.payloads.getValue("n1").lyric), loaded?.lyrics)
        assertEquals(0, qq.searches)
    }

    @Test
    fun should_keepTypedLyrics_when_olderThanTtl() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.applyLyrics(spotifyTrack, "[00:01.00]typed placeholder").getOrThrow()
        now += 400L * DAY

        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals("manual", loaded?.providerName)
        assertEquals(LrcParser.parse("[00:01.00]typed placeholder"), loaded?.lyrics)
        assertEquals(0, qq.searches)
    }

    @Test
    fun should_serveUserPick_when_titleOrArtistIsMissing() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "netease", songId = "n1").getOrThrow()

        val loaded = repository.getLoadedLyrics(spotifyTrack, title = null, artist = null)

        assertEquals("netease", loaded?.providerName)
    }

    // ── recency ──────────────────────────────────────────────────────────────

    @Test
    fun should_refreshUserRowRecency_when_readAfterADay() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "netease", songId = "n1").getOrThrow()
        val pickedAt = now

        now += 2L * DAY
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        val firstRead = now
        now += 60L * 60L * 1000L
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertTrue(firstRead > pickedAt)
        // Bumped once by the first read; the second read inside the day leaves it alone.
        assertEquals(firstRead, stored(spotifyTrack).cachedAt)
    }

    @Test
    fun should_neverTouchAutomaticRowTimestamp_when_read() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        val fetchedAt = now

        now += 10L * DAY
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals(fetchedAt, stored(spotifyTrack).cachedAt)
    }

    // ── Subsonic precedence ──────────────────────────────────────────────────

    @Test
    fun should_preferUserPickOverSubsonicServerLyrics_when_reloading() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SUBSONIC)
        repository.applyLyricsSearchResult(subsonicTrack, providerName = "netease", songId = "n1").getOrThrow()

        val loaded = repository.getLoadedLyrics(subsonicTrack, "Track", "Artist")

        assertEquals("netease", loaded?.providerName)
        assertEquals("n1", loaded?.providerSongId)
        coVerify(exactly = 0) { serverMetadata.getLyrics(any()) }
    }

    @Test
    fun should_preferTypedLyricsOverSubsonicServerLyrics_when_reloading() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SUBSONIC)
        repository.applyLyrics(subsonicTrack, "[00:01.00]typed placeholder").getOrThrow()

        val loaded = repository.getLoadedLyrics(subsonicTrack, "Track", "Artist")

        assertEquals("manual", loaded?.providerName)
    }

    @Test
    fun should_useSubsonicServerLyrics_when_onlyAnAutomaticRowExists() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SUBSONIC)
        database.lyricsCacheDao().upsert(
            LyricsCache("subsonic", "song-1", "qq", "q1", "[00:01.00]auto one", now),
        )

        val loaded = repository.getLoadedLyrics(subsonicTrack, "Track", "Artist")

        assertEquals(MediaId.PROVIDER_SUBSONIC, loaded?.providerName)
        assertEquals(Lyrics.Unsynced("server placeholder"), loaded?.lyrics)
        assertEquals(0, qq.searches)
    }

    // ── replacing / keeping the user choice ──────────────────────────────────

    @Test
    fun should_replaceUserChoice_when_applyingAnotherResult() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "netease", songId = "n1").getOrThrow()
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "qq", songId = "q1").getOrThrow()
        now += 400L * DAY

        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals("qq", loaded?.providerName)
        assertEquals("q1", loaded?.providerSongId)
        assertTrue(LyricsCachePolicy.isUserChosen(stored(spotifyTrack)))
        assertEquals(0, qq.searches)
    }

    @Test
    fun should_keepUserChoice_when_translationRefetchesTheCurrentProvider() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        qq.payloads["q1"] = LyricPayload("[00:01.00]Hello\n[00:02.00]World", "[00:01.00]你好\n[00:02.00]世界")
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "qq", songId = "q1").getOrThrow()
        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")!!

        val result = repository.translateLyrics(
            trackId = spotifyTrack,
            title = "Track",
            artist = "Artist",
            lines = listOf("Hello", "World"),
            currentLyricsProviderName = loaded.providerName,
            currentLyricsProviderSongId = loaded.providerSongId,
        )

        assertTrue(result is LyricsTranslationResult.Success)
        // The provider sees its own id, never the cache marker.
        assertEquals(listOf("q1"), qq.fetchedIds)
        assertTrue(LyricsCachePolicy.isUserChosen(stored(spotifyTrack)))
        now += 400L * DAY
        assertEquals("qq", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)
        assertEquals(0, qq.searches)
    }

    @Test
    fun should_keepAutomaticRowAutomatic_when_translationRefetchesIt() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        qq.payloads["q1"] = LyricPayload("[00:01.00]Hello\n[00:02.00]World", "[00:01.00]你好\n[00:02.00]世界")
        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")!!

        repository.translateLyrics(
            trackId = spotifyTrack,
            title = "Track",
            artist = "Artist",
            lines = listOf("Hello", "World"),
            currentLyricsProviderName = loaded.providerName,
            currentLyricsProviderSongId = loaded.providerSongId,
        )

        assertFalse(LyricsCachePolicy.isUserChosen(stored(spotifyTrack)))
        // The free translation row belongs to the same track, so it follows that row in the budget.
        assertEquals(1, providerTranslationRows("track-1"))
    }

    @Test
    fun should_keepAcceptedSwitch_when_olderThanTtl() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        val switched = "[00:01.00]switched one"
        repository.applyLyricsTranslationProviderSwitch(
            spotifyTrack,
            LyricsTranslationProviderSwitchOffer(
                providerName = "netease",
                providerSongId = "n1",
                lyrics = LrcParser.parse(switched),
                rawLrc = switched,
                translations = mapOf(0 to "切换"),
            ),
        )
        now += 400L * DAY

        val loaded = repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals("netease", loaded?.providerName)
        assertEquals("n1", loaded?.providerSongId)
        assertEquals(1, qq.searches)
    }

    // ── the way back to the original (YOI-159) ───────────────────────────────

    @Test
    fun should_restoreTheAutomaticMatch_when_anAppleMusicPickIsDropped() =
        assertRestoresAutomaticMatch(MediaId.PROVIDER_APPLE_MUSIC, appleTrack)

    @Test
    fun should_restoreTheAutomaticMatch_when_aSpotifyPickIsDropped() =
        assertRestoresAutomaticMatch(MediaId.PROVIDER_SPOTIFY, spotifyTrack)

    /** Picked twice, then the app restarts: the original still comes back, and stays automatic. */
    private fun assertRestoresAutomaticMatch(sourceId: String, track: MediaId) = runTest {
        val firstRun = repository(sourceId)
        val original = firstRun.getLoadedLyrics(track, "Track", "Artist")!!
        assertFalse(original.userChosen)
        firstRun.applyLyricsSearchResult(track, providerName = "netease", songId = "n1").getOrThrow()
        firstRun.applyLyricsSearchResult(track, providerName = "qq", songId = "q1").getOrThrow()
        firstRun.applyLyricsSearchResult(track, providerName = "netease", songId = "n1").getOrThrow()

        val repository = repository(sourceId)
        assertTrue(repository.getLoadedLyrics(track, "Track", "Artist")!!.userChosen)
        val restored = repository.restoreOriginalLyrics(track, "Track", "Artist").getOrThrow()

        assertEquals(original, restored)
        assertFalse(LyricsCachePolicy.isUserChosen(stored(track)))
        assertEquals(original, repository(sourceId).getLoadedLyrics(track, "Track", "Artist"))
    }

    @Test
    fun should_restoreTheServersLyrics_when_aSubsonicPickIsDropped() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SUBSONIC)
        val original = repository.getLoadedLyrics(subsonicTrack, "Track", "Artist")!!
        repository.applyLyricsSearchResult(subsonicTrack, providerName = "netease", songId = "n1").getOrThrow()

        val restored = repository.restoreOriginalLyrics(subsonicTrack, "Track", "Artist").getOrThrow()

        assertEquals(Lyrics.Unsynced("server placeholder"), restored.lyrics)
        assertEquals(original, restored)
        assertEquals(original, repository.getLoadedLyrics(subsonicTrack, "Track", "Artist"))
        assertEquals(0, qq.searches)
    }

    @Test
    fun should_restoreTheOriginal_when_theLyricsWereTyped() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_APPLE_MUSIC)
        repository.applyLyrics(appleTrack, "[00:01.00]typed placeholder").getOrThrow()

        repository.restoreOriginalLyrics(appleTrack, "Track", "Artist").getOrThrow()

        assertEquals("qq", repository.getLoadedLyrics(appleTrack, "Track", "Artist")?.providerName)
    }

    @Test
    fun should_restoreTheOriginal_when_thePickCameFromAnotherDevice() = runTest {
        // What a sync seeds: only the row, never picked on this device.
        database.lyricsCacheDao().upsert(
            LyricsCache(appleTrack.provider, appleTrack.rawId, "netease", "user|n1", "[00:01.00]picked one", now),
        )
        val repository = repository(sourceId = MediaId.PROVIDER_APPLE_MUSIC)
        assertTrue(repository.getLoadedLyrics(appleTrack, "Track", "Artist")!!.userChosen)

        repository.restoreOriginalLyrics(appleTrack, "Track", "Artist").getOrThrow()

        assertEquals("qq", repository.getLoadedLyrics(appleTrack, "Track", "Artist")?.providerName)
    }

    @Test
    fun should_restoreTheOriginal_when_itIsOnlyFoundUnderTheNativeNames() = runTest {
        // The search list looks under the shown names only, so this original is never in it.
        qq.searchHit = null
        qq.hitsByTitle["原名"] = SongMatch("q1", "原名", "歌手")
        coEvery { serverMetadata.nativeNames(appleTrack) } returns listOf(TrackNames("原名", "歌手"))
        val repository = repository(sourceId = MediaId.PROVIDER_APPLE_MUSIC)
        val original = repository.getLoadedLyrics(appleTrack, "Track", "Artist")!!
        repository.applyLyricsSearchResult(appleTrack, providerName = "netease", songId = "n1").getOrThrow()

        val restored = repository.restoreOriginalLyrics(appleTrack, "Track", "Artist").getOrThrow()

        assertEquals("q1", restored.providerSongId)
        assertEquals(original, restored)
    }

    @Test
    fun should_keepThePick_when_theOriginalIsNotFound() = runTest {
        qq.searchHit = null
        coEvery { serverMetadata.nativeNames(any()) } returns emptyList()
        val repository = repository(sourceId = MediaId.PROVIDER_APPLE_MUSIC)
        repository.applyLyricsSearchResult(appleTrack, providerName = "netease", songId = "n1").getOrThrow()

        val restored = repository.restoreOriginalLyrics(appleTrack, "Track", "Artist")

        assertTrue(restored.exceptionOrNull() is NoSuchElementException)
        assertEquals("netease", repository.getLoadedLyrics(appleTrack, "Track", "Artist")?.providerName)
    }

    @Test
    fun should_keepThePick_when_theServerFailsOrHasNoLyrics() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SUBSONIC)
        repository.applyLyrics(subsonicTrack, "[00:01.00]typed placeholder").getOrThrow()

        coEvery { serverMetadata.getLyrics(any()) } throws IOException("offline")
        assertTrue(repository.restoreOriginalLyrics(subsonicTrack, "Track", "Artist").isFailure)
        coEvery { serverMetadata.getLyrics(any()) } returns null
        assertTrue(repository.restoreOriginalLyrics(subsonicTrack, "Track", "Artist").isFailure)

        assertEquals("manual", repository.getLoadedLyrics(subsonicTrack, "Track", "Artist")?.providerName)
    }

    @Test
    fun should_dropTheSharedCopyOfThePick_when_theOriginalIsRestored() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_APPLE_MUSIC)
        repository.applyLyricsSearchResult(appleTrack, providerName = "netease", songId = "n1").getOrThrow()
        val loader = loader(repository)
        val request = LyricsRequest(appleTrack, "Track", "Artist", null)
        loader.load(request, askAi = true)
        assertEquals("netease", loader.peek(appleTrack)?.providerName)

        repository.restoreOriginalLyrics(appleTrack, "Track", "Artist").getOrThrow()

        assertEquals("qq", loader.load(request, askAi = true).loaded?.providerName)
    }

    // ── Source order ─────────────────────────────────────────────────────────

    @Test
    fun should_lookUpAgainInTheNewOrder_when_automaticLyricsWereCachedBefore() = runTest {
        netease.searchHit = SongMatch("n1", "Track", "Artist")
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        assertEquals("qq", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)

        reorder("netease", "qq")

        assertEquals("what is shown meanwhile", "qq", repository.lyricsFromOlderOrder(spotifyTrack)?.providerName)
        assertEquals("netease", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)
        assertEquals("netease", stored(spotifyTrack).lyricsProvider)
        // Once: the row is this order's now.
        assertEquals(null, repository.lyricsFromOlderOrder(spotifyTrack))
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        assertEquals(1, netease.searches)
    }

    @Test
    fun should_keepTheCachedLyricsAndTryAgain_when_theNewLookupFindsNothing() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        reorder("netease", "qq")
        qq.searchHit = null
        val before = stored(spotifyTrack)

        assertEquals("qq", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)
        assertEquals("the row is left as it was", before, stored(spotifyTrack))

        netease.searchHit = SongMatch("n1", "Track", "Artist")
        assertEquals("netease", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)
    }

    @Test
    fun should_notLookUpAgain_when_theLyricsAreFromTheSourceNowFirst() = runTest {
        qq.searchHit = null
        netease.searchHit = SongMatch("n1", "Track", "Artist")
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        reorder("netease", "qq")
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals(1, netease.searches)
    }

    @Test
    fun should_keepPickedAndTypedLyrics_when_theOrderChanges() = runTest {
        netease.searchHit = SongMatch("n1", "Track", "Artist")
        qq.payloads["q2"] = LyricPayload("[00:01.00]picked from qq")
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        val typedTrack = MediaId.spotify("track-2")
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "qq", songId = "q2").getOrThrow()
        repository.applyLyrics(typedTrack, "[00:01.00]typed placeholder").getOrThrow()

        reorder("netease", "qq")

        assertEquals("q2", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerSongId)
        assertEquals("manual", repository.getLoadedLyrics(typedTrack, "Track", "Artist")?.providerName)
        assertEquals(null, repository.lyricsFromOlderOrder(spotifyTrack))
        assertEquals(0, qq.searches + netease.searches)
    }

    @Test
    fun should_keepServerLyricsFirst_when_theOrderChanges() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SUBSONIC)
        repository.getLoadedLyrics(subsonicTrack, "Track", "Artist")

        reorder("netease", "qq")

        assertEquals(Lyrics.Unsynced("server placeholder"), repository.getLoadedLyrics(subsonicTrack, "Track", "Artist")?.lyrics)
        assertEquals(null, repository.lyricsFromOlderOrder(subsonicTrack))
        assertEquals(0, qq.searches + netease.searches)
    }

    @Test
    fun should_keepTheCachedLyrics_when_aBackgroundReaderTakesAnyOrder() = runTest {
        netease.searchHit = SongMatch("n1", "Track", "Artist")
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        reorder("netease", "qq")

        assertEquals("qq", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist", anyOrder = true)?.providerName)
        assertEquals(0, netease.searches)
    }

    @Test
    fun should_restoreTheOriginalInTheNewOrder_when_theOrderChangedAfterThePick() = runTest {
        netease.searchHit = SongMatch("n1", "Track", "Artist")
        val repository = repository(sourceId = MediaId.PROVIDER_APPLE_MUSIC)
        repository.applyLyrics(appleTrack, "[00:01.00]typed placeholder").getOrThrow()
        reorder("netease", "qq")

        val restored = repository.restoreOriginalLyrics(appleTrack, "Track", "Artist").getOrThrow()

        assertEquals("netease", restored.providerName)
        assertFalse(restored.userChosen)
    }

    @Test
    fun should_countAsTheOlderOrders_when_theOrderChangesDuringTheLookup() = runTest {
        netease.searchHit = SongMatch("n1", "Track", "Artist")
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        qq.onSearch = {
            qq.onSearch = {}
            reorder("netease", "qq")
        }
        assertEquals("qq", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)

        assertEquals("netease", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)
    }

    @Test
    fun should_keepThePick_when_itIsMadeWhileAnAutomaticLookupRuns() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        qq.onSearch = { repository.applyLyrics(spotifyTrack, "[00:01.00]typed placeholder").getOrThrow() }

        assertEquals("manual", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)
        assertEquals("manual", stored(spotifyTrack).lyricsProvider)
    }

    @Test
    fun should_offerASourceNowAhead_when_translatingLyricsOfAnOlderOrder() = runTest {
        // Offline for the lookup in the new order, so QQ's old lyrics stay: NetEase never answered ahead of them.
        netease.payloads["n1"] = LyricPayload("[00:01.00]One\n[00:02.00]Two", "[00:01.00]一\n[00:02.00]二")
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        reorder("netease", "qq")
        qq.searchHit = null
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")
        netease.searchHit = SongMatch("n1", "Track", "Artist")

        assertEquals("netease", offeredFor(repository, "qq", "q1"))
    }

    @Test
    fun should_notOfferASourceAhead_when_itWasTriedInThisOrder() = runTest {
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        reorder("netease", "qq")
        assertEquals("qq", repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")?.providerName)
        val searches = netease.searches

        assertEquals(null, offeredFor(repository, "qq", "q1"))
        assertEquals("NetEase already missed", searches, netease.searches)
    }

    @Test
    fun should_offerASourceNowAhead_when_translatingAPickFromBeforeTheChange() = runTest {
        netease.payloads["n1"] = LyricPayload("[00:01.00]One\n[00:02.00]Two", "[00:01.00]一\n[00:02.00]二")
        netease.searchHit = SongMatch("n1", "Track", "Artist")
        val repository = repository(sourceId = MediaId.PROVIDER_SPOTIFY)
        repository.applyLyricsSearchResult(spotifyTrack, providerName = "qq", songId = "q1").getOrThrow()
        reorder("netease", "qq")
        // Read days later: the row's time moves on, and must not pass for a pick made in this order.
        now += 3L * DAY
        repository.getLoadedLyrics(spotifyTrack, "Track", "Artist")

        assertEquals("netease", offeredFor(repository, "qq", "q1"))
    }

    private suspend fun offeredFor(repository: YoinRepository, provider: String, songId: String): String? {
        val result = repository.translateLyrics(
            trackId = spotifyTrack,
            title = "Track",
            artist = "Artist",
            lines = listOf("auto one", "auto two"),
            currentLyricsProviderName = provider,
            currentLyricsProviderSongId = songId,
        )
        return (result as? LyricsTranslationResult.ProviderSwitchAvailable)?.offer?.providerName
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private fun TestScope.repository(sourceId: String): YoinRepository {
        val source = mockk<MusicSource>(relaxed = true)
        every { source.id } returns sourceId
        every { source.metadata() } returns serverMetadata
        return testYoinRepository(
            aiProviderStore = aiStore,
            activeSource = MutableStateFlow(source),
            activeProfileId = MutableStateFlow("profile"),
            database = database,
            geminiConfigDao = geminiConfigDao,
            lyricsCacheDao = database.lyricsCacheDao(),
            lyricsTranslationCacheDao = database.lyricsTranslationCacheDao(),
            lyricsProviderRegistry = registry,
            clock = { now },
        )
    }

    /** The user drags [names] into order an hour from now; the next read comes a minute later. */
    private fun reorder(vararg names: String) {
        now += 60L * 60L * 1000L
        registry.reorder(names.toList())
        now += 60L * 1000L
    }

    private suspend fun stored(trackId: MediaId): LyricsCache =
        database.lyricsCacheDao().get(trackId.provider, trackId.rawId)!!

    private fun providerTranslationRows(trackRawId: String): Int = database.query(
        "SELECT COUNT(*) FROM lyrics_translation_cache WHERE trackRawId = ? AND model LIKE 'provider:%'",
        arrayOf(trackRawId),
    ).use { cursor ->
        cursor.moveToFirst()
        cursor.getInt(0)
    }

    private class StubProvider(
        override val name: String,
        override val nativeTranslation: NativeTranslation? = NativeTranslation.SimplifiedChinese,
    ) : LyricProvider() {
        val payloads = mutableMapOf<String, LyricPayload>()
        var searchHit: SongMatch? = null
        val hitsByTitle = mutableMapOf<String, SongMatch>()
        val fetchedIds = mutableListOf<String>()
        var onSearch: suspend () -> Unit = {}
        var searches = 0
            private set

        override suspend fun search(title: String, artist: String, durationMs: Long?): SongMatch? {
            searches += 1
            onSearch()
            return hitsByTitle[title] ?: searchHit
        }

        override suspend fun fetchLyric(songId: String): String? = payloads[songId]?.lyric

        override suspend fun fetchLyricWithTranslation(songId: String): LyricPayload? {
            fetchedIds += songId
            return payloads[songId]
        }
    }

    private companion object {
        const val DAY = 24L * 60L * 60L * 1000L
    }
}
