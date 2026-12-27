package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.testutil.geminiConfigWithKey
import com.gpo.yoin.data.local.GeminiConfigDao
import com.gpo.yoin.data.local.LyricsCache
import com.gpo.yoin.data.local.LyricsCacheDao
import com.gpo.yoin.data.local.LyricsTranslationCacheDao
import com.gpo.yoin.data.lyrics.LyricProvider
import com.gpo.yoin.data.lyrics.LyricsCachePolicy
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.lyrics.SongMatch
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.source.MusicSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRepositoryTest {
    private val aiStore = AiProviderStore.InMemory()

    private val source = mockk<MusicSource>(relaxed = true).also {
        every { it.id } returns MediaId.PROVIDER_SPOTIFY
    }
    private val lyricsCacheDao = mockk<LyricsCacheDao>(relaxed = true)
    private val translationCacheDao = mockk<LyricsTranslationCacheDao>(relaxed = true)
    private val geminiConfigDao = mockk<GeminiConfigDao>(relaxed = true)
    private val geminiService = mockk<GeminiService>(relaxed = true)

    private fun repository(
        registry: LyricsProviderRegistry = LyricsProviderRegistry(emptyList()),
        clock: () -> Long = { 10_000L },
    ): LyricsRepository = LyricsRepository(
        requireSource = { source },
        lyricsCacheDao = lyricsCacheDao,
        lyricsTranslationCacheDao = translationCacheDao,
        lyricsProviderRegistry = registry,
        geminiService = geminiService,
        aiSettings = AiSettingsResolver(geminiConfigDao = geminiConfigDao, aiProviderStore = aiStore),
        isrcReleaseNames = { _, _ -> null },
        clock = clock,
    )

    @Test
    fun should_persistUserChosenManualLyrics_when_applyLyricsSucceeds() = runTest {
        val repo = repository()
        val trackId = MediaId.spotify("t1")
        val saved = slot<LyricsCache>()
        coEvery { lyricsCacheDao.upsert(capture(saved)) } returns Unit

        val result = repo.applyLyrics(trackId, "  [00:01.00]Hello world  ")

        assertTrue(result.isSuccess)
        val applied = result.getOrThrow()
        assertEquals(LyricsCachePolicy.MANUAL_PROVIDER, applied.providerName)
        assertNull(applied.providerSongId)
        assertTrue(applied.lyrics is Lyrics.Synced)
        assertEquals(1, (applied.lyrics as Lyrics.Synced).lines.size)
        assertEquals("Hello world", applied.lyrics.lines.first().text)
        assertTrue(LyricsCachePolicy.isUserChosen(saved.captured))
    }

    @Test
    fun should_returnFailure_when_applyLyricsCalledWithBlankText() = runTest {
        val repo = repository()
        val result = repo.applyLyrics(MediaId.spotify("t1"), "   \n  ")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        coVerify(exactly = 0) { lyricsCacheDao.upsert(any()) }
    }

    @Test
    fun should_returnGroupedProviderSections_when_searchingLyrics() = runTest {
        val provider = FakeLyricProvider(
            name = "fake",
            matches = listOf(SongMatch(songId = "s1", title = "Song A", artist = "Artist A")),
            lrcById = mapOf("s1" to "[00:02.00]Line one"),
        )
        val repo = repository(LyricsProviderRegistry(listOf(provider)))

        val sections = repo.searchLyrics("  Song A  ", song = null).last()

        assertEquals(1, sections.size)
        assertEquals("fake", sections.first().providerName)
        assertEquals(1, sections.first().candidates.size)
        assertEquals("s1", sections.first().candidates.first().songId)
    }

    @Test
    fun should_fail_when_searchingLyricsWithABlankQuery() = runTest {
        val repo = repository()
        val result = runCatching { repo.searchLyrics("   ", song = null).last() }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun should_persistUserChosenLyrics_when_applyLyricsSearchResultSucceeds() = runTest {
        val provider = FakeLyricProvider(
            name = "fake",
            matches = emptyList(),
            lrcById = mapOf("song-42" to "[00:05.00]Picked line"),
        )
        val repo = repository(LyricsProviderRegistry(listOf(provider)))
        val saved = slot<LyricsCache>()
        coEvery { lyricsCacheDao.upsert(capture(saved)) } returns Unit

        val result = repo.applyLyricsSearchResult(MediaId.spotify("t1"), "fake", "song-42")

        assertTrue(result.isSuccess)
        val applied = result.getOrThrow()
        assertEquals("fake", applied.providerName)
        assertEquals("song-42", applied.providerSongId)
        assertTrue(LyricsCachePolicy.isUserChosen(saved.captured))
    }

    @Test
    fun should_rethrowCancellationException_when_translateLyricsCancelledDuringAiCall() = runTest {
        every { geminiConfigDao.getConfig() } returns flowOf(
            geminiConfigWithKey(aiStore, "key-1", targetLanguage = "English"),
        )
        coEvery {
            translationCacheDao.get(any(), any(), any(), any(), any())
        } returns null
        coEvery {
            geminiService.translateLyricLines(any(), any(), any(), any(), any())
        } throws CancellationException("cancelled")

        val repo = repository()
        var caughtCancellation = false
        try {
            repo.translateLyrics(
                trackId = MediaId.spotify("t1"),
                title = "Hello",
                artist = "World",
                lines = listOf("Bonjour le monde"),
                currentLyricsProviderName = null,
                currentLyricsProviderSongId = null,
            )
        } catch (_: CancellationException) {
            caughtCancellation = true
        }
        assertTrue(caughtCancellation)
    }

    @Test
    fun should_returnAlreadyTargetLanguage_when_chineseLyricsTranslatedToChinese() = runTest {
        every { geminiConfigDao.getConfig() } returns flowOf(
            geminiConfigWithKey(aiStore, "key-1", targetLanguage = "Simplified Chinese"),
        )
        val repo = repository()

        val result = repo.translateLyrics(
            trackId = MediaId.spotify("t1"),
            title = "晴天",
            artist = "周杰伦",
            lines = listOf("故事的小黄花从出生那年就飘着", "童年的荡秋千随记忆一直晃到现在"),
            currentLyricsProviderName = null,
            currentLyricsProviderSongId = null,
        )

        assertEquals(
            YoinRepository.LyricsTranslationResult.AlreadyTargetLanguage("Simplified Chinese"),
            result,
        )
        coVerify(exactly = 0) { geminiService.translateLyricLines(any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_returnApiKeyMissing_when_translateLyricsHasNoConfiguredAiKey() = runTest {
        every { geminiConfigDao.getConfig() } returns flowOf(
            geminiConfigWithKey(aiStore, "", targetLanguage = "English"),
        )
        coEvery { translationCacheDao.get(any(), any(), any(), any(), any()) } returns null
        val repo = repository()

        val result = repo.translateLyrics(
            trackId = MediaId.spotify("t1"),
            title = "Song",
            artist = "Artist",
            lines = listOf("Bonjour tout le monde"),
            currentLyricsProviderName = null,
            currentLyricsProviderSongId = null,
        )

        assertEquals(YoinRepository.LyricsTranslationResult.ApiKeyMissing, result)
    }

    @Test
    fun should_askThePlexServerFirst_when_aPlexSongPlays() = runTest {
        val song = MediaId.plex("server_1")
        val own = Lyrics.Unsynced("the server's words", language = null)
        every { source.id } returns MediaId.PROVIDER_PLEX
        coEvery { lyricsCacheDao.get(any(), any()) } returns null
        coEvery { source.metadata().getLyrics(song) } returns own
        val repo = repository(publicLyrics)

        val loaded = repo.getLoadedLyrics(song, "Low Tide", "The Lanterns")

        assertEquals(own, loaded?.lyrics)
        assertEquals(MediaId.PROVIDER_PLEX, loaded?.providerName)
        assertEquals(own, repo.restoreOriginalLyrics(song, "Low Tide", "The Lanterns").getOrThrow().lyrics)
    }

    @Test
    fun should_findPublicLyrics_when_thePlexServerHasNoneOrIsAway() = runTest {
        val song = MediaId.plex("server_1")
        every { source.id } returns MediaId.PROVIDER_PLEX
        coEvery { lyricsCacheDao.get(any(), any()) } returns null
        val repo = repository(publicLyrics)

        coEvery { source.metadata().getLyrics(song) } returns null
        assertEquals("Public", repo.getLoadedLyrics(song, "Low Tide", "The Lanterns")?.providerName)
        coEvery { source.metadata().getLyrics(song) } throws IOException("away")
        assertEquals("Public", repo.getLoadedLyrics(song, "Low Tide", "The Lanterns")?.providerName)
    }

    private val publicLyrics = LyricsProviderRegistry(
        listOf(
            FakeLyricProvider(
                name = "Public",
                matches = listOf(SongMatch("s1", "Low Tide", "The Lanterns")),
                lrcById = mapOf("s1" to "[00:01.00]public words"),
            ),
        ),
    )

    private class FakeLyricProvider(
        override val name: String,
        private val matches: List<SongMatch>,
        private val lrcById: Map<String, String>,
    ) : LyricProvider() {
        override suspend fun search(title: String, artist: String, durationMs: Long?): SongMatch? =
            matches.firstOrNull()

        override suspend fun searchMultiple(title: String, artist: String, limit: Int): List<SongMatch> =
            matches.take(limit)

        override suspend fun fetchLyric(songId: String): String? = lrcById[songId]
    }
}
