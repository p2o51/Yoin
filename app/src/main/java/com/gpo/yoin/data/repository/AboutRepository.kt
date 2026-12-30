package com.gpo.yoin.data.repository

import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.toAboutGrounding
import com.gpo.yoin.data.local.AlbumAboutEntry
import com.gpo.yoin.data.local.GeminiConfig
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongAboutEntryDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.AskContext
import com.gpo.yoin.data.remote.GeminiService
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Owns song-level and album-level AI About entries (canonical metadata, Q&A follow-ups,
 * listener-authored entries, edits, regeneration, and undo restoration).
 */
internal class AboutRepository(
    private val database: YoinDatabase,
    private val songAboutEntryDao: SongAboutEntryDao,
    private val geminiService: GeminiService,
    private val aiSettings: AiSettingsResolver,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val albumAboutDao get() = database.albumAboutEntryDao()

    /**
     * Observes all About entries for a song (canonical first, then questions and listener-written
     * entries newest first by creation time), hiding soft-deleted blank non-canonical rows.
     */
    fun observeAbout(
        title: String,
        artist: String,
        album: String,
    ): Flow<List<SongAboutEntry>> = songAboutEntryDao.observe(
        titleKey = SongAboutEntry.normalize(title),
        artistKey = SongAboutEntry.normalize(artist),
        albumKey = SongAboutEntry.normalize(album),
    ).map { rows ->
        val (canonical, rest) = rows
            .filterNot { it.kind != SongAboutEntry.KIND_CANONICAL && it.answerText.isBlank() }
            .partition { it.kind == SongAboutEntry.KIND_CANONICAL }
        canonical + rest.sortedWith(
            compareByDescending<SongAboutEntry> { it.createdAt }.thenByDescending { it.updatedAt },
        )
    }

    /**
     * Applies a listener edit to one About row. A blank [answer] soft-deletes the row by storing an
     * empty string so cloud sync does not resurrect it from remote state.
     */
    suspend fun editAboutEntry(ref: AlbumScrapbookAboutRef, title: String?, answer: String) {
        val row = songAboutEntryDao.get(ref.titleKey, ref.artistKey, ref.albumKey, ref.kind, ref.entryKey) ?: return
        val text = answer.trim()
        songAboutEntryDao.upsert(
            row.copy(
                titleText = when {
                    row.kind == SongAboutEntry.KIND_CANONICAL || text.isEmpty() -> row.titleText
                    row.kind == SongAboutEntry.KIND_OWN -> title?.trim()?.takeIf(String::isNotEmpty) ?: row.titleText
                    else -> title?.trim()?.takeIf(String::isNotEmpty)
                },
                answerText = text,
                updatedAt = clock(),
            ),
        )
    }

    /**
     * Writes or updates a listener-authored About entry for a song. Matches existing live entries
     * by normalized heading so renamed entries retain their original key and are never overwritten
     * by a new entry reusing an old heading.
     */
    suspend fun writeOwnAboutEntry(title: String, artist: String, album: String, heading: String, text: String) {
        val head = heading.trim()
        val body = text.trim()
        if (head.isEmpty() || body.isEmpty()) return
        val titleKey = SongAboutEntry.normalize(title)
        val artistKey = SongAboutEntry.normalize(artist)
        val albumKey = SongAboutEntry.normalize(album)
        val headKey = SongAboutEntry.normalize(head)
        val now = clock()
        val own = songAboutEntryDao.getOwn(titleKey, artistKey, albumKey)
        val live = own.filter { it.answerText.isNotBlank() }
        val existing = live.firstOrNull { SongAboutEntry.normalize(it.titleText.orEmpty()) == headKey }
        val entryKey = existing?.entryKey
            ?: generateSequence(1) { it + 1 }
                .map { n -> if (n == 1) headKey else "$headKey #$n" }
                .first { key -> live.none { it.entryKey == key } }
        songAboutEntryDao.upsert(
            SongAboutEntry(
                titleKey = titleKey,
                artistKey = artistKey,
                albumKey = albumKey,
                titleDisplay = title,
                artistDisplay = artist,
                albumDisplay = album,
                kind = SongAboutEntry.KIND_OWN,
                entryKey = entryKey,
                promptText = null,
                titleText = head,
                answerText = body,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            ),
        )
    }

    /**
     * Regenerates a single AI-authored About row in place while preserving its original `createdAt`
     * ordering. Listener-authored entries are never regenerated.
     */
    suspend fun regenerateAboutEntry(ref: AlbumScrapbookAboutRef): YoinRepository.AboutRegenerateResult {
        val row = songAboutEntryDao.get(ref.titleKey, ref.artistKey, ref.albumKey, ref.kind, ref.entryKey)
            ?: return YoinRepository.AboutRegenerateResult.NothingNew
        if (row.kind == SongAboutEntry.KIND_OWN) return YoinRepository.AboutRegenerateResult.NothingNew
        val config = aiSettings.currentConfig()
        val ai = aiSettings.readyAi()
            ?: return aiSettings.notReady(YoinRepository.AboutRegenerateResult.ApiKeyMissing) { YoinRepository.AboutRegenerateResult.Error("ChatGPT: $it", it) }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        return runSuspendCatching {
            val (title, answer) = if (row.kind == SongAboutEntry.KIND_ASK) {
                val reply = geminiService.askAboutSong(
                    ai = ai,
                    title = row.titleDisplay,
                    artist = row.artistDisplay,
                    album = row.albumDisplay,
                    question = row.promptText?.takeIf(String::isNotBlank) ?: row.entryKey,
                    targetLanguage = targetLanguage,
                )
                reply.title to reply.answer
            } else {
                val values = geminiService.generateCanonicalAbout(
                    ai = ai,
                    title = row.titleDisplay,
                    artist = row.artistDisplay,
                    album = row.albumDisplay,
                    targetLanguage = targetLanguage,
                )
                row.titleText to values.firstOrNull { it.entryKey == row.entryKey }?.answer.orEmpty()
            }
            if (answer.isBlank()) return@runSuspendCatching YoinRepository.AboutRegenerateResult.NothingNew
            songAboutEntryDao.upsert(row.copy(titleText = title, answerText = answer.trim(), updatedAt = clock()))
            YoinRepository.AboutRegenerateResult.Success(beforeTitle = row.titleText, beforeAnswer = row.answerText)
        }.getOrElse { error ->
            YoinRepository.AboutRegenerateResult.Error(error.message ?: "Failed to ask Gemini", error.chatGptProblem())
        }
    }

    /**
     * Ensures the 6 canonical About rows exist for a song, fetching and storing them when missing
     * or when [retry] is true.
     */
    suspend fun ensureCanonicalAbout(
        title: String,
        artist: String,
        album: String,
        retry: Boolean = false,
    ): YoinRepository.AboutLoadResult {
        val titleKey = SongAboutEntry.normalize(title)
        val artistKey = SongAboutEntry.normalize(artist)
        val albumKey = SongAboutEntry.normalize(album)

        val existing = if (!retry) {
            songAboutEntryDao.getCanonical(titleKey, artistKey, albumKey)
        } else {
            emptyList()
        }
        if (!retry) {
            val existingKeys = existing.mapTo(mutableSetOf()) { it.entryKey }
            if (existingKeys.containsAll(SongAboutEntry.CANONICAL_ORDER)) {
                return YoinRepository.AboutLoadResult.Success
            }
        }

        val config = aiSettings.currentConfig()
        val ai = aiSettings.readyAi(byItself = !retry)
        if (ai == null) {
            return if (existing.isNotEmpty()) {
                YoinRepository.AboutLoadResult.Success
            } else {
                aiSettings.notReady(YoinRepository.AboutLoadResult.ApiKeyMissing) {
                    YoinRepository.AboutLoadResult.Error("ChatGPT: $it", it)
                }
            }
        }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)

        return runSuspendCatching {
            val values = geminiService.generateCanonicalAbout(
                ai = ai,
                title = title,
                artist = artist,
                album = album,
                targetLanguage = targetLanguage,
            )
            val valuesByKey = values.associate { it.entryKey to it.answer }
            val now = clock()
            val rows = SongAboutEntry.CANONICAL_ORDER.map { entryKey ->
                SongAboutEntry(
                    titleKey = titleKey,
                    artistKey = artistKey,
                    albumKey = albumKey,
                    titleDisplay = title,
                    artistDisplay = artist,
                    albumDisplay = album,
                    kind = SongAboutEntry.KIND_CANONICAL,
                    entryKey = entryKey,
                    promptText = null,
                    titleText = null,
                    answerText = valuesByKey[entryKey].orEmpty(),
                    createdAt = now,
                    updatedAt = now,
                )
            }
            songAboutEntryDao.upsertAll(rows)
            YoinRepository.AboutLoadResult.Success
        }.getOrElse { error ->
            YoinRepository.AboutLoadResult.Error(error.message ?: "Failed to load song about info", error.chatGptProblem())
        }
    }

    /** Generates a transient heading for an in-flight song Q&A request. */
    suspend fun generateAskTitle(
        title: String,
        artist: String,
        album: String,
        question: String,
    ): YoinRepository.AskTitleResult {
        val trimmedQuestion = question.trim()
        if (trimmedQuestion.isEmpty()) {
            return YoinRepository.AskTitleResult.Error("Question is empty")
        }

        val config = aiSettings.currentConfig()
        val ai = aiSettings.readyAi()
            ?: return aiSettings.notReady(YoinRepository.AskTitleResult.ApiKeyMissing) { YoinRepository.AskTitleResult.Error("ChatGPT: $it", it) }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)

        return runSuspendCatching {
            val heading = geminiService.generateAskTitle(
                ai = ai,
                title = title,
                artist = artist,
                album = album,
                question = trimmedQuestion,
                targetLanguage = targetLanguage,
            )
            YoinRepository.AskTitleResult.Success(heading)
        }.getOrElse { error ->
            YoinRepository.AskTitleResult.Error(error.message ?: "Failed to load Gemini title", error.chatGptProblem())
        }
    }

    /**
     * Asks the configured AI a free-form question about a song and upserts an ask row keyed by the
     * normalized question, preserving original `createdAt` on repeat questions.
     */
    suspend fun askAboutSong(
        title: String,
        artist: String,
        album: String,
        question: String,
        context: AskContext = AskContext.None,
    ): YoinRepository.AskAboutResult {
        val trimmedQuestion = question.trim()
        if (trimmedQuestion.isEmpty()) {
            return YoinRepository.AskAboutResult.Error("Question is empty")
        }

        val config = aiSettings.currentConfig()
        val ai = aiSettings.readyAi()
            ?: return aiSettings.notReady(YoinRepository.AskAboutResult.ApiKeyMissing) { YoinRepository.AskAboutResult.Error("ChatGPT: $it", it) }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)

        val titleKey = SongAboutEntry.normalize(title)
        val artistKey = SongAboutEntry.normalize(artist)
        val albumKey = SongAboutEntry.normalize(album)
        val questionKey = SongAboutEntry.normalize(trimmedQuestion)

        return runSuspendCatching {
            val reply = geminiService.askAboutSong(
                ai = ai,
                title = title,
                artist = artist,
                album = album,
                question = trimmedQuestion,
                targetLanguage = targetLanguage,
                context = context,
            )
            val now = clock()
            val existing = songAboutEntryDao.getAsk(titleKey, artistKey, albumKey, questionKey)
            val row = SongAboutEntry(
                titleKey = titleKey,
                artistKey = artistKey,
                albumKey = albumKey,
                titleDisplay = title,
                artistDisplay = artist,
                albumDisplay = album,
                kind = SongAboutEntry.KIND_ASK,
                entryKey = questionKey,
                promptText = trimmedQuestion,
                titleText = reply.title,
                answerText = reply.answer,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            )
            songAboutEntryDao.upsert(row)
            YoinRepository.AskAboutResult.Success(reply.answer)
        }.getOrElse { error ->
            YoinRepository.AskAboutResult.Error(error.message ?: "Failed to ask Gemini", error.chatGptProblem())
        }
    }

    /** Observes all About rows for an album (canonical first, then questions newest first). */
    fun observeAlbumAbout(albumId: MediaId): Flow<List<AlbumAboutEntry>> =
        albumAboutDao.observe(albumId.provider, albumId.rawId)

    /** Ensures canonical credits and editorial blurb exist for [album], fetching if absent or [retry]. */
    suspend fun ensureAlbumAbout(album: Album, retry: Boolean = false): YoinRepository.AboutLoadResult {
        val existing = albumAboutDao.getCanonical(album.id.provider, album.id.rawId)
        if (!retry && existing.isNotEmpty()) return YoinRepository.AboutLoadResult.Success
        val config = aiSettings.currentConfig()
        val ai = aiSettings.readyAi(byItself = !retry)
            ?: return if (existing.isNotEmpty()) {
                YoinRepository.AboutLoadResult.Success
            } else {
                aiSettings.notReady(YoinRepository.AboutLoadResult.ApiKeyMissing) {
                    YoinRepository.AboutLoadResult.Error("ChatGPT: $it", it)
                }
            }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        return runSuspendCatching {
            val run = geminiService.runAlbumAbout(ai, album.toAboutGrounding(), targetLanguage)
            writeAlbumAbout(album, run.credits, run.blurb)
            YoinRepository.AboutLoadResult.Success
        }.getOrElse { error ->
            YoinRepository.AboutLoadResult.Error(error.message ?: "Failed to load album about info", error.chatGptProblem())
        }
    }

    /** Regenerates canonical album About rows, leaving existing content untouched if AI returns nothing. */
    suspend fun regenerateAlbumAbout(album: Album): YoinRepository.AlbumAboutRegenerateResult {
        val before = albumAboutDao.getCanonical(album.id.provider, album.id.rawId)
        val config = aiSettings.currentConfig()
        val ai = aiSettings.readyAi()
            ?: return aiSettings.notReady(YoinRepository.AlbumAboutRegenerateResult.ApiKeyMissing) { YoinRepository.AlbumAboutRegenerateResult.Error("ChatGPT: $it", it) }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        return runSuspendCatching {
            val run = geminiService.runAlbumAbout(ai, album.toAboutGrounding(), targetLanguage)
            if (run.blurb == null && run.credits.isEmpty) {
                return@runSuspendCatching YoinRepository.AlbumAboutRegenerateResult.NothingNew
            }
            writeAlbumAbout(album, run.credits, run.blurb, createdAt = before.minOfOrNull { it.createdAt })
            YoinRepository.AlbumAboutRegenerateResult.Success(before)
        }.getOrElse { error ->
            YoinRepository.AlbumAboutRegenerateResult.Error(error.message ?: "Failed to ask Gemini", error.chatGptProblem())
        }
    }

    /** Restores previous album About rows (Undo for [regenerateAlbumAbout]) stamped with current time. */
    suspend fun restoreAlbumAbout(rows: List<AlbumAboutEntry>) {
        if (rows.isEmpty()) return
        val now = clock()
        albumAboutDao.upsertAll(rows.map { it.copy(updatedAt = now) })
    }

    private suspend fun writeAlbumAbout(
        album: Album,
        credits: AlbumAiCredits,
        blurb: String?,
        createdAt: Long? = null,
    ) {
        val now = clock()
        fun row(entryKey: String, answer: String) = AlbumAboutEntry(
            provider = album.id.provider,
            albumId = album.id.rawId,
            albumDisplay = album.name,
            artistDisplay = album.artist.orEmpty(),
            kind = AlbumAboutEntry.KIND_CANONICAL,
            entryKey = entryKey,
            promptText = null,
            titleText = null,
            answerText = answer,
            createdAt = createdAt ?: now,
            updatedAt = now,
        )
        albumAboutDao.upsertAll(
            listOf(
                row(AlbumAboutEntry.CANON_CREDITS, credits.encode()),
                row(AlbumAboutEntry.CANON_BLURB, blurb.orEmpty()),
            ),
        )
    }

    /** Asks the configured AI a question about [album] and persists the reply keyed by normalized question. */
    suspend fun askAboutAlbum(album: Album, question: String): YoinRepository.AskAboutResult {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return YoinRepository.AskAboutResult.Error("Question is empty")
        val config = aiSettings.currentConfig()
        val ai = aiSettings.readyAi()
            ?: return aiSettings.notReady(YoinRepository.AskAboutResult.ApiKeyMissing) { YoinRepository.AskAboutResult.Error("ChatGPT: $it", it) }
        val targetLanguage = GeminiConfig.normalizeTargetLanguage(config?.targetLanguage)
        val key = YoinAlbumAbout.questionKey(trimmed)
        return runSuspendCatching {
            val reply = geminiService.askAboutAlbum(ai, album.toAboutGrounding(), trimmed, targetLanguage)
            val now = clock()
            val existing = albumAboutDao.get(album.id.provider, album.id.rawId, AlbumAboutEntry.KIND_ASK, key)
            albumAboutDao.upsert(
                AlbumAboutEntry(
                    provider = album.id.provider,
                    albumId = album.id.rawId,
                    albumDisplay = album.name,
                    artistDisplay = album.artist.orEmpty(),
                    kind = AlbumAboutEntry.KIND_ASK,
                    entryKey = key,
                    promptText = trimmed,
                    titleText = reply.title,
                    answerText = reply.answer,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                ),
            )
            YoinRepository.AskAboutResult.Success(reply.answer)
        }.getOrElse { error ->
            YoinRepository.AskAboutResult.Error(error.message ?: "Failed to ask Gemini", error.chatGptProblem())
        }
    }
}
