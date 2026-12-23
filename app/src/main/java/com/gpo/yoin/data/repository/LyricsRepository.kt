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
import com.gpo.yoin.data.lyrics.isChineseTargetLanguage
import com.gpo.yoin.data.model.LyricLine
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.util.runSuspendCatching
import java.security.MessageDigest
import java.util.LinkedHashMap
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
    private val isrcReleaseNames: suspend (isrc: String, durationMs: Long?) -> TrackNames?,
    private val clock: () -> Long = System::currentTimeMillis,
    /** A track's cached lyrics were replaced outside an automatic load (a manual pick, a translation source switch). */
    private val onLyricsReplaced: (MediaId) -> Unit = {},
) {
    private val lyricsCacheBudget = LyricsCacheBudget(lyricsCacheDao)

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
     * Subsonic is active) -> fresh automatic cache -> [LyricsProviderRegistry] lookup (with
     * alternate/native/ISRC and optional [askAi] release-name fallback).
     */
    suspend fun getLoadedLyrics(
        trackId: MediaId,
        title: String? = null,
        artist: String? = null,
        durationMs: Long? = null,
        album: String? = null,
        askAi: Boolean = false,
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
        if (cached != null && LyricsCachePolicy.isUsable(cached, now)) {
            return cached.toLoadedLyrics()
        }

        // This load is what fills memory; it replaces nothing anyone holds.
        return matchLyrics(source, trackId, title, artist, durationMs, album, askAi, replaced = false)
    }

    /**
     * Drops the user's pick for [trackId] and goes back to the lyrics it gets on its own: the
     * server's for Subsonic, a fresh automatic match elsewhere. The original is looked up first,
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
        if (usesServerLyrics(source, trackId)) {
            val original = serverLyrics(source, trackId) ?: throw NoSuchElementException("No lyrics found")
            lyricsCacheDao.get(trackId.provider, trackId.rawId)
                ?.let { lyricsCacheDao.deleteIfUnchanged(it.trackProvider, it.trackRawId, it.cachedAt) }
            onLyricsReplaced(trackId)
            original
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

        val hit = lyricsProviderRegistry.fetchLyric(t, a, durationMs)
            ?: fetchLyricUnderOtherNames(source, trackId, t, a, durationMs, album, askAi)
            ?: return null
        writeLyricsCache(
            trackId = trackId,
            lyricsProvider = hit.providerName,
            lyricsProviderSongId = hit.providerSongId,
            lrc = hit.lrc,
            userChosen = false,
            replaced = replaced,
        )
        return YoinRepository.LoadedLyrics(
            lyrics = LrcParser.parse(hit.lrc),
            providerName = hit.providerName,
            providerSongId = hit.providerSongId,
        )
    }

    /**
     * Fallback lookup when displayed (often localized) track names find no lyrics:
     * 1. Source English/alternate names when non-Latin letters are shown.
     * 2. Source native-language names.
     * 3. ISRC release names via [isrcReleaseNames] when localization is suspected.
     * 4. Online AI release-name resolution when [askAi] is true.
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
        suspend fun tryNames(names: TrackNames): LyricsProviderRegistry.Hit? {
            if (names.title.isBlank() || names.artist.isBlank() || !tried.add(names)) return null
            return lyricsProviderRegistry.fetchLyric(names.title, names.artist, durationMs)
        }
        val metadata = source.metadata()
        val nonLatinShown = hasNonLatinLetter(title) || hasNonLatinLetter(artist)
        if (nonLatinShown) {
            runSuspendCatching { metadata.alternateNames(trackId) }.getOrNull()
                ?.let { names -> tryNames(names)?.let { return it } }
        }
        val native = runSuspendCatching { metadata.nativeNames(trackId) }.getOrNull()
            .orEmpty()
            .filter { it != shown }
        for (names in native) tryNames(names)?.let { return it }
        if (!nonLatinShown && native.isEmpty()) return null
        val isrc = runSuspendCatching { metadata.isrc(trackId) }.getOrNull()
        val released = isrc?.let { code -> runSuspendCatching { isrcReleaseNames(code, durationMs) }.getOrNull() }
        if (released != null) tryNames(released)?.let { return it }
        if (!askAi) return null
        val named = resolveReleaseNamesWithAi(trackId, shown, album, durationMs, native) ?: return null
        return tryNames(named)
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
        val ai = aiSettings.readyAi() ?: return null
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

    private fun hasNonLatinLetter(text: String): Boolean = text.codePoints().anyMatch { cp ->
        Character.isLetter(cp) && Character.UnicodeScript.of(cp) != Character.UnicodeScript.LATIN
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

    suspend fun searchLyricsProviderSections(
        query: String,
    ): Result<List<YoinRepository.LyricsSearchProviderSection>> = runSuspendCatching {
        val q = query.trim()
        require(q.isNotEmpty()) { "Search query is empty" }

        lyricsProviderRegistry.searchByProvider(
            title = q,
            artist = "",
            limitPerProvider = 3,
        ).map { providerResult ->
            YoinRepository.LyricsSearchProviderSection(
                providerName = providerResult.providerName,
                candidates = providerResult.matches.map { match ->
                    YoinRepository.LyricsSearchCandidate(
                        providerName = providerResult.providerName,
                        songId = match.songId,
                        title = match.title,
                        artist = match.artist,
                    )
                },
                errorMessage = providerResult.errorMessage,
            )
        }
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
    ) {
        lyricsCacheDao.upsert(
            LyricsCachePolicy.entry(
                trackProvider = trackId.provider,
                trackRawId = trackId.rawId,
                lyricsProvider = lyricsProvider,
                lyricsProviderSongId = lyricsProviderSongId,
                lrc = lrc,
                cachedAt = clock(),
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
            return YoinRepository.LyricsTranslationResult.Error("No lyrics to translate")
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
            ?: return YoinRepository.LyricsTranslationResult.ApiKeyMissing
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
            YoinRepository.LyricsTranslationResult.Error(error.message ?: "Failed to translate lyrics")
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

        for (candidate in lyricsProviderRegistry.translationSwitchCandidates(currentProvider, targetLanguage)) {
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
            writeLyricsCache(
                trackId = trackId,
                lyricsProvider = hit.providerName,
                lyricsProviderSongId = hit.providerSongId,
                lrc = hit.lrc,
                userChosen = existing != null &&
                    existing.lyricsProvider == hit.providerName &&
                    LyricsCachePolicy.isUserChosen(existing),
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

private fun List<String>.appearToAlreadyBeTargetLanguage(targetLanguage: String): Boolean =
    targetLanguage.isChineseTargetLanguage() && appearsMostlyChinese()

private fun List<String>.appearsMostlyChinese(): Boolean {
    var han = 0
    var kana = 0
    var hangul = 0
    var latin = 0
    for (line in this) {
        for (char in line) {
            when {
                char.isHanIdeograph() -> han += 1
                char.isJapaneseKana() -> kana += 1
                char.isHangul() -> hangul += 1
                char.isLatinLetter() -> latin += 1
            }
        }
    }
    val meaningful = han + kana + hangul + latin
    if (han < 8 || meaningful < 12) return false
    if (kana > 0 || hangul > 0) return false
    val hanRatio = han.toFloat() / meaningful.toFloat()
    return hanRatio >= 0.72f || (han >= 20 && hanRatio >= 0.60f)
}

/**
 * Classifies Han ideographs by fixed Unicode code-point ranges rather than `Character.UnicodeBlock`
 * Extension E-H constants (which require API 34/36 and throw `NoSuchFieldError` below those APIs).
 */
private fun Char.isHanIdeograph(): Boolean = when (code) {
    in 0x4E00..0x9FFF,
    in 0x3400..0x4DBF,
    in 0x20000..0x2A6DF,
    in 0x2A700..0x2B73F,
    in 0x2B740..0x2B81F,
    in 0x2B820..0x2CEAF,
    in 0x2CEB0..0x2EBEF,
    in 0x30000..0x3134F,
    in 0x31350..0x323AF,
    in 0xF900..0xFAFF,
    in 0x2F800..0x2FA1F,
    -> true

    else -> false
}

private fun Char.isJapaneseKana(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS
}

private fun Char.isHangul(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
        block == Character.UnicodeBlock.HANGUL_JAMO ||
        block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO ||
        block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_A ||
        block == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_B
}

private fun Char.isLatinLetter(): Boolean =
    (this in 'A'..'Z') || (this in 'a'..'z')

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
