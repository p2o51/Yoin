package com.gpo.yoin.testutil

import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.integration.neodb.NeoDBSyncService
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.AlbumNoteDao
import com.gpo.yoin.data.local.AlbumRatingDao
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.LyricsCacheDao
import com.gpo.yoin.data.local.LyricsTranslationCacheDao
import com.gpo.yoin.data.local.MemoryCopyCacheDao
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.SongNoteDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitGate
import io.mockk.mockk
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope

/**
 * Centralized [YoinRepository] builder for tests. Shields repository test suites from
 * constructor churn and requires an explicit [repositoryScope] so background collectors
 * are cancelled on teardown (prefer [TestScope.testYoinRepository] inside `runTest`).
 */
fun testYoinRepository(
    repositoryScope: CoroutineScope,
    activeSource: StateFlow<MusicSource?> = MutableStateFlow(mockk<MusicSource>(relaxed = true)),
    activeProfileId: StateFlow<String?> = MutableStateFlow("test-profile"),
    activeSourceSettled: Flow<Boolean> = flowOf(false),
    activeNeedsReconnect: StateFlow<Boolean> = MutableStateFlow(false),
    database: YoinDatabase = mockk(relaxed = true),
    geminiService: GeminiService = mockk(relaxed = true),
    songAboutEntryDao: SongAboutEntryDao = mockk(relaxed = true),
    geminiConfigDao: GeminiConfigDao = mockk(relaxed = true),
    lyricsCacheDao: LyricsCacheDao = mockk(relaxed = true),
    lyricsTranslationCacheDao: LyricsTranslationCacheDao = mockk(relaxed = true),
    songNoteDao: SongNoteDao = mockk(relaxed = true),
    albumNoteDao: AlbumNoteDao = mockk(relaxed = true),
    albumRatingDao: AlbumRatingDao = mockk(relaxed = true),
    memoryCopyCacheDao: MemoryCopyCacheDao = mockk(relaxed = true),
    neoDbSyncService: NeoDBSyncService = mockk(relaxed = true),
    lyricsProviderRegistry: LyricsProviderRegistry = LyricsProviderRegistry(),
    spotifyLibrarySyncCoordinator: SpotifyLibrarySyncCoordinator? = null,
    spotifyRateLimitGate: SpotifyRateLimitGate? = null,
    clock: () -> Long = System::currentTimeMillis,
    detailCacheStore: DetailCacheStore? = null,
    aiProviderStore: AiProviderStore? = null,
    isrcReleaseNames: suspend (isrc: String, durationMs: Long?) -> TrackNames? = { _, _ -> null },
): YoinRepository = YoinRepository(
    activeSource = activeSource,
    activeProfileId = activeProfileId,
    activeSourceSettled = activeSourceSettled,
    activeNeedsReconnect = activeNeedsReconnect,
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
    lyricsProviderRegistry = lyricsProviderRegistry,
    spotifyLibrarySyncCoordinator = spotifyLibrarySyncCoordinator,
    spotifyRateLimitGate = spotifyRateLimitGate,
    repositoryScope = repositoryScope,
    clock = clock,
    detailCacheStore = detailCacheStore,
    aiProviderStore = aiProviderStore,
    isrcReleaseNames = isrcReleaseNames,
)

/** [testYoinRepository] bound to [TestScope.backgroundScope] for automatic cleanup. */
fun TestScope.testYoinRepository(
    activeSource: StateFlow<MusicSource?> = MutableStateFlow(mockk<MusicSource>(relaxed = true)),
    activeProfileId: StateFlow<String?> = MutableStateFlow("test-profile"),
    activeSourceSettled: Flow<Boolean> = flowOf(false),
    activeNeedsReconnect: StateFlow<Boolean> = MutableStateFlow(false),
    database: YoinDatabase = mockk(relaxed = true),
    geminiService: GeminiService = mockk(relaxed = true),
    songAboutEntryDao: SongAboutEntryDao = mockk(relaxed = true),
    geminiConfigDao: GeminiConfigDao = mockk(relaxed = true),
    lyricsCacheDao: LyricsCacheDao = mockk(relaxed = true),
    lyricsTranslationCacheDao: LyricsTranslationCacheDao = mockk(relaxed = true),
    songNoteDao: SongNoteDao = mockk(relaxed = true),
    albumNoteDao: AlbumNoteDao = mockk(relaxed = true),
    albumRatingDao: AlbumRatingDao = mockk(relaxed = true),
    memoryCopyCacheDao: MemoryCopyCacheDao = mockk(relaxed = true),
    neoDbSyncService: NeoDBSyncService = mockk(relaxed = true),
    lyricsProviderRegistry: LyricsProviderRegistry = LyricsProviderRegistry(),
    spotifyLibrarySyncCoordinator: SpotifyLibrarySyncCoordinator? = null,
    spotifyRateLimitGate: SpotifyRateLimitGate? = null,
    clock: () -> Long = System::currentTimeMillis,
    detailCacheStore: DetailCacheStore? = null,
    aiProviderStore: AiProviderStore? = null,
    isrcReleaseNames: suspend (isrc: String, durationMs: Long?) -> TrackNames? = { _, _ -> null },
): YoinRepository = testYoinRepository(
    repositoryScope = backgroundScope,
    activeSource = activeSource,
    activeProfileId = activeProfileId,
    activeSourceSettled = activeSourceSettled,
    activeNeedsReconnect = activeNeedsReconnect,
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
    lyricsProviderRegistry = lyricsProviderRegistry,
    spotifyLibrarySyncCoordinator = spotifyLibrarySyncCoordinator,
    spotifyRateLimitGate = spotifyRateLimitGate,
    clock = clock,
    detailCacheStore = detailCacheStore,
    aiProviderStore = aiProviderStore,
    isrcReleaseNames = isrcReleaseNames,
)

/**
 * Cancels this scope and blocks until its root [Job] and all child coroutines (including any
 * executing on real dispatchers such as `Dispatchers.IO`) have completely terminated, preventing
 * teardown races when closing resources such as an in-memory Room database immediately afterward.
 */
fun CoroutineScope.cancelAndAwait(timeoutMs: Long = 5_000L) {
    val job = coroutineContext[Job] ?: return
    val done = CountDownLatch(1)
    job.invokeOnCompletion { done.countDown() }
    job.cancel()
    check(done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
        "Timed out waiting for CoroutineScope to cancel after ${timeoutMs}ms"
    }
}
