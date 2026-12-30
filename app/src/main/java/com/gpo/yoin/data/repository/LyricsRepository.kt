package com.gpo.yoin.data.repository

import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.LyricsCache
import com.gpo.yoin.data.local.LyricsCacheDao
import com.gpo.yoin.data.local.LyricsTranslationCache
import com.gpo.yoin.data.local.LyricsTranslationCacheDao
import com.gpo.yoin.data.lyrics.LrcParser
import com.gpo.yoin.data.lyrics.LyricPayload
import com.gpo.yoin.data.lyrics.LyricsCacheBudget
import com.gpo.yoin.data.lyrics.LyricsCachePolicy
import com.gpo.yoin.data.lyrics.LyricsProviderRegistry
import com.gpo.yoin.data.lyrics.LyricsSearchSong
import com.gpo.yoin.data.lyrics.appearToAlreadyBeTargetLanguage
import com.gpo.yoin.data.model.LyricLine
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.util.runSuspendCatching
import java.security.MessageDigest
import java.util.LinkedHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Owns lyrics resolution, provider search/manual apply, local caching with byte-budget eviction,
 * alternate/native/ISRC/AI release-name fallback, and provider or AI lyrics translation.
 */
internal class LyricsRepository(
    private val requireSource: () -> MusicSource,
    private val lyricsCacheDao: LyricsCacheDao,
    private val lyricsTranslationCacheDao: LyricsTranslationCacheDao,
    private val lyricsProviderRegistry: LyricsProviderRegistry,
    private val geminiService: GeminiService,
    private val aiSettings: AiSettingsResolver,
    isrcReleaseNames: suspend (isrc: String, durationMs: Long?) -> TrackNames?,
    private val clock: () -> Long = System::currentTimeMillis,
    /** A track's cached lyrics were replaced outside an automatic load (a manual pick, a translation source switch). */
    private val onLyricsReplaced: (MediaId) -> Unit = {},
) {
    private val lyricsCacheBudget = LyricsCacheBudget(lyricsCacheDao)
    private val otherNames = OtherTrackNames(isrcReleaseNames)

    /** Per-run LRU cache of AI-resolved release names so each track is queried at most once. */
    private val releaseNamesByTrack = object : LinkedHashMap<MediaId, TrackNames?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MediaId, TrackNames?>?): Boolean =
            size > RELEASE_NAMES_KEPT
    }

    suspend fun getLyrics(
        trackId: MediaId,
        title: String? = null,
        artist: String? = null,
        durationMs: Long? = null,
    ): Lyrics? = getLoadedLyrics(trackId, title, artist, durationMs)?.lyrics

    /**
     * Resolves lyrics in priority order: user-chosen local cache -> Subsonic server lyrics (when
     * Subsonic or Plex is active; Subsonic ends there) -> fresh automatic cache -> [LyricsProviderRegistry] lookup (with
     * alternate/native/ISRC and optional [askAi] release-name fallback).
     *
     * An automatic row found under an older source order is looked up again, and still served when
     * that finds nothing (offline). [anyOrder] takes it as it is: background readers don't refetch.
     */
    suspend fun getLoadedLyrics(
        trackId: MediaId,
        title: String? = null,
        artist: String? = null,
        durationMs: Long? = null,
        album: String? = null,
        askAi: Boolean = false,
        anyOrder: Boolean = false,
    ): YoinRepository.LoadedLyrics? {
        val source = requireSource()
        val now = clock()
        val cached = lyricsCacheDao.get(trackId.provider, trackId.rawId)
        if (cached != null && LyricsCachePolicy.isUserChosen(cached)) {
            if (LyricsCachePolicy.needsRecencyRefresh(cached, now)) {
                lyricsCacheDao.markUsed(trackId.provider, trackId.rawId, usedAt = now)
            }
            return cached.toLoadedLyrics()
        }
        if (usesServerLyrics(source, trackId)) return serverLyrics(source, trackId)
        plexLyrics(source, trackId)?.let { return it }
        val usable = cached?.takeIf { LyricsCachePolicy.isUsable(it, now) }
        if (usable != null && (anyOrder || !usable.isFromOlderOrder(now))) return usable.toLoadedLyrics()

        // This load is what fills memory; it replaces nothing anyone holds.
        return matchLyrics(source, trackId, title, artist, durationMs, album, askAi, replaced = false)
            ?: usable?.toLoadedLyrics()
    }

    /**
     * The track's cached automatic lyrics when they were found under an older source order: what to
     * show while [getLoadedLyrics] looks them up again. Null when it won't.
     */
    suspend fun lyricsFromOlderOrder(trackId: MediaId): YoinRepository.LoadedLyrics? {
        if (lyricsProviderRegistry.sourceOrder.value.changedAt == null) return null
        if (usesServerLyrics(requireSource(), trackId)) return null
        val now = clock()
        return lyricsCacheDao.get(trackId.provider, trackId.rawId)
            ?.takeIf { LyricsCachePolicy.isUsable(it, now) && it.isFromOlderOrder(now) }
            ?.toLoadedLyrics()
    }

    private fun LyricsCache.isFromOlderOrder(now: Long): Boolean = !LyricsCachePolicy.isUserChosen(this) &&
        lyricsProviderRegistry.isFromOlderOrder(lyricsProvider, cachedAt, now)

    /**
     * Drops the user's pick for [trackId] and goes back to the lyrics it gets on its own: the
     * server's for Subsonic, and for Plex when it has any, a fresh automatic match elsewhere. The original is looked up first,
     * so the pick stays when there is none to go back to or the lookup fails.
     */
    suspend fun restoreOriginalLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        durationMs: Long? = null,
        album: String? = null,
    ): Result<YoinRepository.LoadedLyrics> = runSuspendCatching {
        val source = requireSource()
        val ofServer = if (usesServerLyrics(source, trackId)) {
            serverLyrics(source, trackId) ?: throw NoSuchElementException("No lyrics found")
        } else {
            plexLyrics(source, trackId)
        }
        if (ofServer != null) {
            lyricsCacheDao.get(trackId.provider, trackId.rawId)
                ?.let { lyricsCacheDao.deleteIfUnchanged(it.trackProvider, it.trackRawId, it.cachedAt) }
            onLyricsReplaced(trackId)
            ofServer
        } else {
            matchLyrics(source, trackId, title, artist, durationMs, album, askAi = true, replaced = true)
                ?: throw NoSuchElementException("No lyrics found")
        }
    }

    /** A temporary track (an Inbox entry's own audio) isn't the server's: its lyrics are looked up publicly. */
    private fun usesServerLyrics(source: MusicSource, trackId: MediaId): Boolean =
        source.id == MediaId.PROVIDER_SUBSONIC && trackId.provider != MediaId.PROVIDER_INBOX

    private suspend fun serverLyrics(source: MusicSource, trackId: MediaId): YoinRepository.LoadedLyrics? =
        source.metadata().getLyrics(trackId)?.let { YoinRepository.LoadedLyrics(it, source.id, trackId.rawId) }

    /** The Plex server's own lyrics: null when it has none or can't be reached, and the public sources are asked. */
    private suspend fun plexLyrics(source: MusicSource, trackId: MediaId): YoinRepository.LoadedLyrics? =
        if (source.id != MediaId.PROVIDER_PLEX || trackId.provider != MediaId.PROVIDER_PLEX) {
            null
        } else {
            runSuspendCatching { serverLyrics(source, trackId) }.getOrNull()
        }

    /** The automatic match, stored as the track's automatic row. */
    private suspend fun matchLyrics(
        source: MusicSource,
        trackId: MediaId,
        title: String?,
        artist: String?,
        durationMs: Long?,
        album: String?,
        askAi: Boolean,
        replaced: Boolean,
    ): YoinRepository.LoadedLyrics? {
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        if (t.isEmpty() || a.isEmpty()) return null

        // The row is dated from here: a source order changed while this runs makes it an older order's.
        val startedAt = clock()
        val hit = lyricsProviderRegistry.fetchLyric(t, a, durationMs)
            ?: fetchLyricUnderOtherNames(source, trackId, t, a, durationMs, album, askAi)
            ?: return null
        if (!replaced) {
            // Picked by hand while this ran: the pick stands.
            lyricsCacheDao.get(trackId.provider, trackId.rawId)
                ?.takeIf(LyricsCachePolicy::isUserChosen)
                ?.let { return it.toLoadedLyrics() }
        }
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = hit.providerName,
            lyricsProviderSongId = hit.providerSongId,
            lrc = hit.lrc,
            userChosen = false,
            replaced = replaced,
            cachedAt = startedAt,
        )
        return YoinRepository.LoadedLyrics(
            lyrics = LrcParser.parse(hit.lrc),
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
        )
    }

    /**
     * Fallback lookup when the displayed (often localized) names find no lyrics: the song's [otherNames] one by
     * one, then, with [askAi], online AI release-name resolution.
     */
    private suspend fun fetchLyricUnderOtherNames(
        source: MusicSource,
        trackId: MediaId,
        title: String,
        artist: String,
        durationMs: Long?,
        album: String?,
        askAi: Boolean,
    ): LyricsProviderRegistry.Hit? {
        if (trackId.provider != source.id) return null
        val shown = TrackNames(title, artist)
        val tried = mutableSetOf(shown)
        val native = mutableListOf<TrackNames>()
        suspend fun tryNames(names: TrackNames): LyricsProviderRegistry.Hit? =
            if (tried.add(names)) lyricsProviderRegistry.fetchLyric(names.title, names.artist, durationMs) else null
        otherNames.of(source, trackId, shown, durationMs)
            .onEach { if (it.native) native += it.names }
            .mapNotNull { tryNames(it.names) }
            .firstOrNull()
            ?.let { return it }
        if (!askAi || (native.isEmpty() && !OtherTrackNames.hasNonLatinLetter(shown))) return null
        val named = resolveReleaseNamesWithAi(trackId, shown, album, durationMs, native) ?: return null
        return named.takeIf { it.title.isNotBlank() && it.artist.isNotBlank() }?.let { tryNames(it) }
    }

    private suspend fun resolveReleaseNamesWithAi(
        trackId: MediaId,
        shown: TrackNames,
        album: String?,
        durationMs: Long?,
        otherNames: List<TrackNames>,
    ): TrackNames? {
        synchronized(releaseNamesByTrack) {
            if (trackId in releaseNamesByTrack) return releaseNamesByTrack[trackId]
        }
        val ai = aiSettings.readyAi(byItself = true) ?: return null
        val answer = runSuspendCatching {
            geminiService.resolveReleaseNames(
                ai = ai,
                title = shown.title,
                artist = shown.artist,
                album = album?.trim()?.takeIf(String::isNotEmpty),
                durationMs = durationMs,
                otherNames = otherNames.map { it.title to it.artist },
            )
        }.getOrElse { return null }
        val names = answer?.let { (t, a) -> TrackNames(t, a) }
        synchronized(releaseNamesByTrack) { releaseNamesByTrack[trackId] = names }
        return names
    }

    suspend fun searchAndApplyLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        durationMs: Long? = null,
        album: String? = null,
    ): Result<YoinRepository.LyricsApplyResult> = runSuspendCatching {
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        require(t.isNotEmpty() && a.isNotEmpty()) {
            "Need title and artist to search lyrics"
        }

        val hit = lyricsProviderRegistry.fetchLyric(t, a, durationMs)
            ?: fetchLyricUnderOtherNames(requireSource(), trackId, t, a, durationMs, album, askAi = true)
            ?: throw NoSuchElementException("No lyrics found")
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = hit.providerName,
            lyricsProviderSongId = hit.providerSongId,
            lrc = hit.lrc,
            userChosen = true,
        )
        YoinRepository.LyricsApplyResult(
            lyrics = LrcParser.parse(hit.lrc),
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
        )
    }

    fun lyricsProviderNames(): List<String> = lyricsProviderRegistry.providerNames

    /**
     * Manual search, growing as answers arrive; done when the flow completes. [song] is the playing song while
     * [query] is still its own: it is then searched under its other names too, without asking AI for any.
     */
    fun searchLyrics(
        query: String,
        song: LyricsRequest?,
    ): Flow<List<YoinRepository.LyricsSearchProviderSection>> = flow {
        val q = query.trim()
        require(q.isNotEmpty()) { "Search query is empty" }
        emitAll(lyricsProviderRegistry.searchManually(q, song?.let(::searchSongOf)))
    }.map { results ->
        results.map { result ->
            YoinRepository.LyricsSearchProviderSection(
                providerName = result.providerName,
                candidates = result.matches.map { match ->
                    YoinRepository.LyricsSearchCandidate(result.providerName, match.songId, match.title, match.artist)
                },
                errorMessage = result.errorMessage,
            )
        }
    }.flowOn(Dispatchers.Default)

    private fun searchSongOf(request: LyricsRequest): LyricsSearchSong? {
        val title = request.title?.trim().orEmpty()
        val artist = request.artist?.trim().orEmpty()
        if (title.isEmpty() || artist.isEmpty()) return null
        val shown = TrackNames(title, artist)
        val others = otherNames.of(requireSource(), request.trackId, shown, request.durationMs)
        return LyricsSearchSong(shown, request.durationMs, others.map { it.names })
    }

    suspend fun applyLyricsSearchResult(
        trackId: MediaId,
        providerName: String,
        songId: String,
    ): Result<YoinRepository.LyricsApplyResult> = runSuspendCatching {
        val hit = lyricsProviderRegistry.fetchSelectedLyric(providerName, songId)
            ?: throw NoSuchElementException("No lyrics found")
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = hit.providerName,
            lyricsProviderSongId = hit.providerSongId,
            lrc = hit.lrc,
            userChosen = true,
        )
        YoinRepository.LyricsApplyResult(
            lyrics = LrcParser.parse(hit.lrc),
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
        )
    }

    suspend fun applyLyrics(
        trackId: MediaId,
        rawLrc: String,
    ): Result<YoinRepository.LyricsApplyResult> = runSuspendCatching {
        val trimmed = rawLrc.trim()
        require(trimmed.isNotEmpty()) { "Lyrics are empty" }
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = LyricsCachePolicy.MANUAL_PROVIDER,
            lyricsProviderSongId = null,
            lrc = trimmed,
            userChosen = true,
        )
        YoinRepository.LyricsApplyResult(
            lyrics = LrcParser.parse(trimmed),
            providerName = LyricsCachePolicy.MANUAL_PROVIDER,
            providerSongId = null,
        )
    }

    private suspend fun writeLyricsCache(
        trackId: MediaId,
        lyricsProvider: String,
        lyricsProviderSongId: String?,
        lrc: String,
        userChosen: Boolean,
        replaced: Boolean = true,
        cachedAt: Long = clock(),
    ) {
        lyricsCacheDao.upsert(
            LyricsCachePolicy.entry(
                trackProvider = trackId.provider,
                trackRawId = trackId.rawId,
                lyricsProvider = lyricsProvider,
                lyricsProviderSongId = lyricsProviderSongId,
                lrc = lrc,
                cachedAt = cachedAt,
                userChosen = userChosen,
            ),
        )
        lyricsCacheBudget.onWrite(trackId.provider, trackId.rawId, LyricsCachePolicy.utf8Bytes(lrc))
        if (replaced) onLyricsReplaced(trackId)
    }

    private fun LyricsCache.toLoadedLyrics(): YoinRepository.LoadedLyrics = YoinRepository.LoadedLyrics(
        lyrics = LrcParser.parse(lrc),
        providerName = lyricsProvider,
        providerSongId = LyricsCachePolicy.providerSongId(this),
        userChosen = LyricsCachePolicy.isUserChosen(this),
    )

    suspend fun translateLyrics(
        trackId: MediaId,
        title: String?,
        artist: String?,
        lines: List<String>,
        currentLyricsProviderName: String?,
        currentLyricsProviderSongId: String?,
    ): YoinRepository.LyricsTranslationResult {
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        val sourceLines = lines.map(String::trim).filter(String::isNotEmpty)
        if (sourceLines.isEmpty()) {
            return YoinRepository.LyricsTranslationResult.NothingToTranslate
        }
        val config = aiSettings.currentConfig()
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        if (sourceLines.appearToAlreadyBeTargetLanguage(targetLanguage)) {
            return YoinRepository.LyricsTranslationResult.AlreadyTargetLanguage(targetLanguage)
        }

        translateLyricsWithProvider(
            trackId = trackId,
            title = t,
            artist = a,
            sourceLines = sourceLines,
            targetLanguage = targetLanguage,
            currentLyricsProviderName = currentLyricsProviderName,
            currentLyricsProviderSongId = currentLyricsProviderSongId,
        )?.let { return it }

        val sourceHash = buildLyricsTranslationSourceHash(t, a, sourceLines)
        val resolvedAi = aiSettings.settings()
        val translationModel = resolvedAi.modelId
        val cached = lyricsTranslationCacheDao.get(
            trackProvider = trackId.provider,
            trackRawId = trackId.rawId,
            sourceHash = sourceHash,
            targetLanguage = targetLanguage,
            model = translationModel,
        )
        cached
            ?.toTranslations(expectedLineCount = sourceLines.size)
            ?.let { return YoinRepository.LyricsTranslationResult.Success(it) }

        val ai = resolvedAi.takeIf { it.isReady }
            ?: return aiSettings.notReady(YoinRepository.LyricsTranslationResult.ApiKeyMissing) {
                YoinRepository.LyricsTranslationResult.Error("ChatGPT: $it", it)
            }
        return runSuspendCatching {
            val translations = geminiService.translateLyricLines(
                ai = ai,
                title = t.ifEmpty { "Unknown song" },
                artist = a.ifEmpty { "Unknown artist" },
                lines = sourceLines,
                targetLanguage = targetLanguage,
            )
            val cleanedTranslations = translations.mapValues { (_, translation) ->
                GeminiService.cleanLineTranslation(translation)
            }
            lyricsTranslationCacheDao.upsert(
                LyricsTranslationCache(
                    trackProvider = trackId.provider,
                    trackRawId = trackId.rawId,
                    sourceHash = sourceHash,
                    targetLanguage = targetLanguage,
                    model = translationModel,
                    translationsJson = lyricTranslationCacheJson.encodeToString(
                        sourceLines.indices.map { index ->
                            cleanedTranslations[index].orEmpty()
                        },
                    ),
                    cachedAt = clock(),
                ),
            )
            YoinRepository.LyricsTranslationResult.Success(cleanedTranslations)
        }.getOrElse { error ->
            YoinRepository.LyricsTranslationResult.Error(error.message ?: "Failed to translate lyrics", error.chatGptProblem())
        }
    }

    suspend fun applyLyricsTranslationProviderSwitch(
        trackId: MediaId,
        offer: YoinRepository.LyricsTranslationProviderSwitchOffer,
    ) {
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = offer.providerName,
            lyricsProviderSongId = offer.providerSongId,
            lrc = offer.rawLrc,
            userChosen = true,
        )
    }

    /**
     * Attempts native provider translation: prefers the active lyrics provider when it serves
     * [targetLanguage]; otherwise proposes switching both lyrics and translation together to the
     * next eligible provider. Returns null to fall through to AI translation.
     */
    private suspend fun translateLyricsWithProvider(
        trackId: MediaId,
        title: String,
        artist: String,
        sourceLines: List<String>,
        targetLanguage: String,
        currentLyricsProviderName: String?,
        currentLyricsProviderSongId: String?,
    ): YoinRepository.LyricsTranslationResult? {
        val currentProvider = currentLyricsProviderName
            ?.takeIf { lyricsProviderRegistry.servesNativeTranslation(it, targetLanguage) }
            ?: return null
        val foundUnderThisOrder = foundUnderThisOrder(trackId)
        val current = fetchProviderTranslation(
            providerName = currentProvider,
            providerSongId = currentLyricsProviderSongId,
            title = title,
            artist = artist,
            trackId = trackId,
            targetLanguage = targetLanguage,
            sourceLinesForFallbackCache = sourceLines,
            persistLyrics = true,
        )
        if (current != null) {
            return YoinRepository.LyricsTranslationResult.Success(
                translations = current.translations,
                lyrics = current.lyrics,
                providerName = current.providerName,
                providerSongId = current.providerSongId,
            )
        }

        val candidates =
            lyricsProviderRegistry.translationSwitchCandidates(currentProvider, targetLanguage, foundUnderThisOrder)
        for (candidate in candidates) {
            val offered = fetchProviderTranslation(
                providerName = candidate,
                providerSongId = null,
                title = title,
                artist = artist,
                trackId = trackId,
                targetLanguage = targetLanguage,
                sourceLinesForFallbackCache = sourceLines,
                persistLyrics = false,
            ) ?: continue
            return YoinRepository.LyricsTranslationResult.ProviderSwitchAvailable(
                YoinRepository.LyricsTranslationProviderSwitchOffer(
                    providerName = offered.providerName,
                    providerSongId = offered.providerSongId,
                    lyrics = offered.lyrics,
                    rawLrc = offered.rawLrc,
                    translations = offered.translations,
                ),
            )
        }
        return null
    }

    /**
     * Whether the sources ahead of the track's lyrics were tried (or passed over by the user) in today's
     * order. A pick's `cachedAt` moves on reads, so after any change of order a pick can't tell.
     */
    private suspend fun foundUnderThisOrder(trackId: MediaId): Boolean {
        if (lyricsProviderRegistry.sourceOrder.value.changedAt == null) return true
        val row = lyricsCacheDao.get(trackId.provider, trackId.rawId) ?: return false
        return !LyricsCachePolicy.isUserChosen(row) && !row.isFromOlderOrder(clock())
    }

    private suspend fun fetchProviderTranslation(
        providerName: String,
        providerSongId: String?,
        title: String,
        artist: String,
        trackId: MediaId,
        targetLanguage: String,
        sourceLinesForFallbackCache: List<String>,
        persistLyrics: Boolean,
    ): ProviderTranslation? {
        val hit = if (
            providerSongId != null &&
            lyricsProviderRegistry.canFetch(providerName, providerSongId)
        ) {
            lyricsProviderRegistry.fetchSelectedLyricWithTranslation(providerName, providerSongId)
        } else {
            lyricsProviderRegistry.searchAndFetchLyricWithTranslation(providerName, title, artist)
        } ?: return null
        val translatedLrc = hit.translatedLrc?.takeIf { it.isNotBlank() } ?: return null
        val lyrics = LrcParser.parse(hit.lrc)
        if (persistLyrics) {
            val existing = lyricsCacheDao.get(trackId.provider, trackId.rawId)
            val now = clock()
            writeLyricsCache(
                trackId = trackId,
                lyricsProvider = hit.providerName,
                lyricsProviderSongId = hit.providerSongId,
                lrc = hit.lrc,
                userChosen = existing != null &&
                    existing.lyricsProvider == hit.providerName &&
                    LyricsCachePolicy.isUserChosen(existing),
                // Still an older order's lyrics: a translation doesn't stop them being looked up again.
                cachedAt = existing?.takeIf { it.isFromOlderOrder(now) }?.cachedAt ?: now,
            )
        }
        val providerSourceLines = lyrics.lineTexts().ifEmpty { sourceLinesForFallbackCache }
        val sourceHash = buildLyricsTranslationSourceHash(title, artist, providerSourceLines)
        val model = "provider:${hit.providerName}"
        lyricsTranslationCacheDao.get(
            trackProvider = trackId.provider,
            trackRawId = trackId.rawId,
            sourceHash = sourceHash,
            targetLanguage = targetLanguage,
            model = model,
        )?.toTranslations(expectedLineCount = providerSourceLines.size)?.let { translations ->
            return ProviderTranslation(
                providerName = hit.providerName,
                providerSongId = hit.providerSongId,
                lyrics = lyrics,
                rawLrc = hit.lrc,
                translations = translations,
            )
        }

        val translations = buildProviderTranslations(lyrics, translatedLrc)
        if (translations.isEmpty()) return null
        val translationsJson = lyricTranslationCacheJson.encodeToString(
            providerSourceLines.indices.map { index -> translations[index].orEmpty() },
        )
        lyricsTranslationCacheDao.upsert(
            LyricsTranslationCache(
                trackProvider = trackId.provider,
                trackRawId = trackId.rawId,
                sourceHash = sourceHash,
                targetLanguage = targetLanguage,
                model = model,
                translationsJson = translationsJson,
                cachedAt = clock(),
            ),
        )
        lyricsCacheBudget.onWrite(trackId.provider, trackId.rawId, LyricsCachePolicy.utf8Bytes(translationsJson))
        return ProviderTranslation(
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
            lyrics = lyrics,
            rawLrc = hit.lrc,
            translations = translations,
        )
    }
}

private const val RELEASE_NAMES_KEPT = 128

private val lyricTranslationCacheJson = Json

private data class ProviderTranslation(
    val providerName: String,
    val providerSongId: String,
    val lyrics: Lyrics,
    val rawLrc: String,
    val translations: Map<Int, String>,
)

private fun LyricsTranslationCache.toTranslations(expectedLineCount: Int): Map<Int, String>? =
    runSuspendCatching {
        lyricTranslationCacheJson.decodeFromString<List<String>>(translationsJson)
    }.getOrNull()
        ?.takeIf { it.size == expectedLineCount }
        ?.mapIndexedNotNull { index, translation ->
            GeminiService.cleanLineTranslation(translation)
                .takeIf(String::isNotBlank)
                ?.let { index to it }
        }
        ?.toMap()

/**
 * Aligns a provider's translated LRC lines onto [lyrics] indices by timestamp.
 *
 * When multiple lines share a timestamp, equal group counts pair positionally; unequal counts share
 * the last non-blank translated line for that timestamp. Placeholder lines
 * ([LyricPayload.UNTRANSLATED_LINE]) are omitted. Falls back to index pairing when no timestamps
 * match.
 */
internal fun buildProviderTranslations(
    lyrics: Lyrics,
    translatedLrc: String,
): Map<Int, String> {
    val translated = LrcParser.parse(translatedLrc)
    if (lyrics is Lyrics.Synced && translated is Lyrics.Synced) {
        val offeredByStart = translated.lines.groupBy(LyricLine::startMs)
        val exact = mutableMapOf<Int, String>()
        lyrics.lines.withIndex().groupBy { it.value.startMs }.forEach { (startMs, originals) ->
            val offered = offeredByStart[startMs] ?: return@forEach
            if (offered.size == originals.size) {
                originals.zip(offered).forEach { (original, line) ->
                    line.text.toProviderLineTranslation()?.let { exact[original.index] = it }
                }
            } else {
                val shared = offered.lastOrNull { it.text.isNotBlank() }?.text?.toProviderLineTranslation()
                    ?: return@forEach
                originals.forEach { original -> exact[original.index] = shared }
            }
        }
        if (exact.isNotEmpty()) return exact
    }
    return lyrics.lineTexts()
        .zip(translated.lineTexts())
        .mapIndexedNotNull { index, pair ->
            pair.second.toProviderLineTranslation()?.let { index to it }
        }
        .toMap()
}

private fun String.toProviderLineTranslation(): String? =
    takeUnless { it.trim() == LyricPayload.UNTRANSLATED_LINE }
        ?.let(GeminiService::cleanLineTranslation)
        ?.takeIf(String::isNotBlank)

private fun Lyrics.lineTexts(): List<String> = when (this) {
    is Lyrics.Synced -> lines.map(LyricLine::text)
    is Lyrics.Unsynced -> text.lineSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .toList()
}

private fun buildLyricsTranslationSourceHash(
    title: String,
    artist: String,
    lines: List<String>,
): String = sha256Hex(
    buildString {
        append(title).append('\u001F')
        append(artist).append('\u001F')
        lines.forEach { line ->
            append(line.length).append(':').append(line).append('\u001E')
        }
    },
)

private fun sha256Hex(text: String): String {
    val bytes = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
    return bytes.joinToString(separator = "") { byte ->
        ((byte.toInt() and 0xff) + 0x100).toString(16).substring(1)
    }
}
