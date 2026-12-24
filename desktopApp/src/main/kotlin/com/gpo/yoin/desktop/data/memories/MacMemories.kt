package com.gpo.yoin.desktop.data.memories

import com.gpo.yoin.desktop.data.AlbumScoreKind
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.itemKey
import com.gpo.yoin.desktop.data.macAlbumId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.sourceOfProvider
import com.gpo.yoin.desktop.data.trackKeyOf
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.notes.NoteMarkup
import java.time.ZoneId
import kotlin.random.Random

/*
 * Memories on the Mac (Mac 0.8 WP16): Android's album Memories (`AlbumMemoryCandidateBuilder`, `MemoryEntryResolver`,
 * `AlbumMemoryComposition`, `MemoriesDeckCoordinator`) over the Mac's store. Which albums become Memories, how the deck
 * is dealt, what a card and its diary say — Android's rules; the words are Android's own (MemoryCopy.kt). What differs:
 * the Mac learns a song's album from its own plays (it keeps no song → album table), so a song note or score on a song
 * this Mac never played counts only once the album's tracks are loaded (the account in use), and another account's
 * album is never loaded (Android reads its disk cache): its counts come from what this Mac knows.
 */

/** One album in one account, as the Mac opens it ([albumId] is the Mac's id; Android's through [androidId]). */
data class MemoryAlbumRef(val accountId: String, val source: DesktopSource, val albumId: String) {
    val provider: String get() = source.provider()
    val androidId: String get() = androidAlbumId(source, albumId)

    /** Android's `MemoryEntry.stableId` ("album:<profile>:<provider>:<raw id>"). */
    val key: String get() = "album:$accountId:$provider:$androidId"

    val itemKey: String get() = itemKey(source, ItemKind.ALBUM, albumId)
}

/** A writing on the album (Android `MemoryWriting`): the review, an album note or a song note. */
data class MemoryWriting(
    val kind: Kind,
    val text: String,
    val writtenAt: Long,
    val trackTitle: String? = null,
    val positionMs: Long? = null,
    /** SONG_NOTE: the Mac's track id. */
    val trackId: String? = null,
    val noteId: String? = null,
) {
    enum class Kind { REVIEW, ALBUM_NOTE, SONG_NOTE }
}

/** One song of the album as the diary lists it (Android `MemoryTrack`). */
data class MemoryTrack(
    val trackId: String,
    val title: String,
    val number: Int,
    val rating: Float?,
    val durationMs: Long?,
    /** Index into [MacMemory.songs] (play from here). */
    val playbackIndex: Int,
)

/** A diary row: a rated or noted song with its notes, anchored by position first (Android `MemoryDiaryTrack`). */
data class MemoryDiaryTrack(val track: MemoryTrack, val notes: List<MemoryWriting>)

/** Where a Memory's title came from, and what Yoin would say under a title of yours. */
data class MemoryTitle(
    val text: String,
    val kind: MemoryTitleKind,
    /** The phone's AI title (synced `memory_title`), null when the album name stands in. */
    val generated: String?,
    /** Your own title (synced `album_title`). */
    val user: String?,
) {
    /** "Restore AI title" means something: your title lies over one of Yoin's (Android `canRestoreGenerated`). */
    val canRestoreGenerated: Boolean get() = user != null && generated != null
}

/** One album Memory, everything its card, diary and spread show (Android `MemoryEntry`, the album kind). */
data class MacMemory(
    val ref: MemoryAlbumRef,
    val albumName: String,
    val artist: String?,
    val year: Int?,
    val coverRef: String?,
    val title: MemoryTitle,
    val scoreKind: AlbumScoreKind,
    val score: Float?,
    val review: MemoryWriting?,
    /** Album and song notes, newest first. */
    val writings: List<MemoryWriting>,
    /** Phone width excerpts (best first) and the teaser-capped ones. */
    val excerpts: List<MemoryExcerptCandidate>,
    val excerptsCapped: List<MemoryExcerptCandidate>,
    val proseLanguage: MemoryProseLanguage,
    /** Yoin's narration and question (only while there is no review): the phone's Gemini line when it fits, else the template. */
    val narration: String?,
    val question: String?,
    val diaryAlbumNotes: List<MemoryWriting>,
    val diaryTracks: List<MemoryDiaryTrack>,
    val plays: Int?,
    val firstHeardAt: Long?,
    val lastHeardAt: Long?,
    val ratedTracks: Int,
    val totalTracks: Int,
    /** The album's songs (play from the diary); empty when they weren't loaded. */
    val songs: List<TrackItem>,
    /** The account's name when it isn't the one in use (read only here; opening it switches first). */
    val otherAccount: String?,
) {
    val key: String get() = ref.key

    /** Notes (album + song, not the review): the Diary key's count. */
    val noteCount: Int get() = writings.count { it.kind != MemoryWriting.Kind.REVIEW }

    /** Yoin's paragraph: narration then question (Chinese joins without a space). */
    val paragraph: String? get() = MemoryVoice.paragraph(narration, question, proseLanguage)
}

/** An album considered for a Memory (Android `AlbumMemoryCandidate`), before its card is resolved. */
data class MemoryCandidate(
    val ref: MemoryAlbumRef,
    val albumName: String,
    val artist: String?,
    val year: Int?,
    val coverRef: String?,
    val totalTracks: Int?,
    val ratedTracks: Int,
    val averageSongRating: Float?,
    val albumRating: Float?,
    val hasReview: Boolean,
    val noteCount: Int,
    val plays: Int,
    val firstPlayedAt: Long?,
    val lastPlayedAt: Long?,
    val detail: TrackCollection?,
) {
    val coverage: Float get() = totalTracks?.takeIf { it > 0 }?.let { ratedTracks.toFloat() / it } ?: 0f

    /** Android's gates: written about (60 % of the songs scored, a review, or two notes) and an album of 4+ songs. */
    val eligible: Boolean get() = (coverage >= 0.6f || hasReview || noteCount >= 2) && meetsTrackCount(totalTracks)
}

/** Android `MEMORY_MIN_TRACK_COUNT`: singles and short EPs never become Memories; an unknown count doesn't block. */
const val MEMORY_MIN_TRACKS = 4

fun meetsTrackCount(count: Int?): Boolean = count == null || count >= MEMORY_MIN_TRACKS

/** Android `MEMORY_DECK_SIZE`. */
const val MEMORY_DECK_SIZE = 6

/** Cards in Home's fan. */
const val MEMORY_HAND_SIZE = 5

/** Android `MAX_CANDIDATE_SCAN_SIZE`: albums looked at for the account in use. */
const val MEMORY_SCAN = 48

/** Other accounts' scan (Android builds them with limit 24). */
const val MEMORY_SCAN_OTHER = 24

object MacMemories {
    /** Who owns a note or play written before notes carried an account: its service's account (as the store's migration). */
    private fun owner(d: StoreData, accountId: String?, source: DesktopSource) = accountId ?: d.accountFor(source)?.id

    private fun sourceOfKey(prefix: String) = DesktopSource.entries.firstOrNull { it.name.lowercase() == prefix }

    /** The accounts Memories reads: the one in use first, then every other that still works (Android `usableOtherProfiles`). */
    fun accounts(d: StoreData): List<String> {
        val active = d.activeAccount
        return listOfNotNull(active?.id) + d.accounts.filter { it.id != active?.id && !it.needsReconnect }.map { it.id }
    }

    /**
     * The albums worth looking at for [accountId], in Android's seed order: album score / review rows (reviewed first,
     * then the higher score, then the newest), album notes (most first), then the albums of noted or scored songs and of
     * plays (newest first) — the songs' albums as this Mac's plays know them. At most [limit].
     */
    fun seeds(d: StoreData, accountId: String, limit: Int = MEMORY_SCAN): List<MemoryAlbumRef> {
        val out = LinkedHashMap<String, MemoryAlbumRef>()
        fun add(ref: MemoryAlbumRef) { out.putIfAbsent(ref.itemKey, ref) }
        d.albumRatings.filter { it.accountId == accountId && (it.score != null || it.words != null) }
            .sortedWith(compareByDescending<com.gpo.yoin.desktop.data.AlbumRatingRecord> { it.words != null }.thenByDescending { it.rating }.thenByDescending { it.updatedAt })
            .forEach { r -> sourceOfProvider(r.provider)?.let { add(MemoryAlbumRef(accountId, it, macAlbumId(it, r.albumId))) } }
        d.albumNotes.mapNotNull { (key, list) ->
            val source = sourceOfKey(key.substringBefore(':')) ?: return@mapNotNull null
            val rest = key.substringAfter(':', "")
            if (!rest.startsWith("album:")) return@mapNotNull null
            val n = list.count { it.text.isNotBlank() && owner(d, it.accountId, source) == accountId }
            if (n == 0) null else MemoryAlbumRef(accountId, source, rest.removePrefix("album:")) to n
        }.sortedByDescending { it.second }.forEach { add(it.first) }
        val songAlbums = songAlbums(d)
        d.notes.forEach { (key, list) ->
            val source = sourceOfKey(key.substringBefore(':')) ?: return@forEach
            val songId = key.substringAfter(':', "")
            if (list.none { it.text.isNotBlank() && owner(d, it.accountId, source) == accountId }) return@forEach
            songAlbums[source to songId]?.albumId?.let { add(MemoryAlbumRef(accountId, source, it)) }
        }
        d.localRatings.filter { it.accountId == accountId && it.rating != null }.forEach { r ->
            val source = sourceOfProvider(r.provider) ?: return@forEach
            songAlbums[source to com.gpo.yoin.desktop.data.macTrackId(source, r.songId)]?.albumId?.let { add(MemoryAlbumRef(accountId, source, it)) }
        }
        d.plays.forEach { p ->
            val albumId = p.track.albumId ?: return@forEach
            if (owner(d, p.accountId, p.track.source) == accountId) add(MemoryAlbumRef(accountId, p.track.source, albumId))
        }
        return out.values.take(limit)
    }

    /** What this Mac's plays say about each song (newest play first): its album, names and cover. */
    private fun songAlbums(d: StoreData): Map<Pair<DesktopSource, String>, TrackSnapshot> {
        val m = HashMap<Pair<DesktopSource, String>, TrackSnapshot>()
        d.plays.forEach { p -> m.putIfAbsent(p.track.source to p.track.id, p.track) }
        return m
    }

    /** A song's score in [accountId] (null = unrated; 0.0 is a score), by the Mac's track id. */
    private fun songScore(d: StoreData, accountId: String, source: DesktopSource, trackId: String): Float? =
        d.ratingRow(accountId, source.provider(), androidSongId(source, trackId))?.rating

    private fun songNotes(d: StoreData, accountId: String, source: DesktopSource, trackId: String): List<Note> =
        d.notes[trackKeyOf(source, trackId)].orEmpty().filter { it.text.isNotBlank() && owner(d, it.accountId, source) == accountId }

    private fun albumNotes(d: StoreData, ref: MemoryAlbumRef): List<Note> =
        d.albumNotes[ref.itemKey].orEmpty().filter { it.text.isNotBlank() && owner(d, it.accountId, ref.source) == ref.accountId }

    /** The album's songs as far as known: its loaded tracks, else the songs this Mac played from it. */
    private fun knownSongs(d: StoreData, ref: MemoryAlbumRef, detail: TrackCollection?): List<Pair<String, String>> =
        detail?.tracks?.map { it.track.id to it.track.title }
            ?: d.plays.filter { it.track.source == ref.source && it.track.albumId == ref.albumId }
                .distinctBy { it.track.id }.map { it.track.id to it.track.title }

    /**
     * [ref] as a candidate (Android `AlbumMemoryCandidateBuilder`): the album row, notes, scored songs and plays, named
     * from its loaded [detail], else its library entry, else the plays and notes that remember it.
     */
    fun candidate(d: StoreData, ref: MemoryAlbumRef, detail: TrackCollection?, library: LibraryItem?): MemoryCandidate? {
        val row = d.albumRatingRow(ref.accountId, ref.provider, ref.androidId)
        val plays = d.plays.filter { it.track.source == ref.source && it.track.albumId == ref.albumId && owner(d, it.accountId, ref.source) == ref.accountId }
        val lastPlay = plays.maxByOrNull { it.playedAt }?.track
        val albumNotes = albumNotes(d, ref)
        val songs = knownSongs(d, ref, detail)
        val scores = songs.mapNotNull { (id, _) -> songScore(d, ref.accountId, ref.source, id) }
        val songNoteCount = songs.sumOf { (id, _) -> songNotes(d, ref.accountId, ref.source, id).size }
        val name = detail?.head?.title ?: library?.title ?: lastPlay?.album ?: albumNotes.firstNotNullOfOrNull { it.title } ?: return null
        val total = if (detail != null) maxOf(detail.tracks.size, detail.head.songCount ?: 0, library?.songCount ?: 0).takeIf { it > 0 }
        else library?.songCount
        return MemoryCandidate(
            ref = ref,
            albumName = name,
            artist = detail?.head?.subtitle ?: library?.subtitle ?: lastPlay?.artist ?: albumNotes.firstNotNullOfOrNull { it.artist },
            year = detail?.head?.year ?: library?.year,
            coverRef = detail?.head?.coverRef ?: library?.coverRef ?: lastPlay?.coverRef,
            totalTracks = total,
            ratedTracks = scores.size,
            averageSongRating = scores.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            albumRating = row?.score,
            hasReview = row?.words != null,
            noteCount = albumNotes.size + songNoteCount,
            plays = plays.size,
            firstPlayedAt = plays.minOfOrNull { it.playedAt },
            lastPlayedAt = plays.maxOfOrNull { it.playedAt },
            detail = detail,
        )
    }

    /** The pool, best first (Android's comparator: reviewed, coverage, notes, then the latest play), eligible only. */
    fun pool(candidates: List<MemoryCandidate>, limit: Int = MEMORY_SCAN): List<MemoryCandidate> =
        candidates.sortedWith(
            compareByDescending<MemoryCandidate> { it.hasReview }
                .thenByDescending { it.coverage }
                .thenByDescending { it.noteCount }
                .thenByDescending { it.lastPlayedAt ?: it.firstPlayedAt ?: 0L },
        ).filter { it.eligible }.take(limit)

    /**
     * A deck of [MEMORY_DECK_SIZE] (Android `sampleDeckCandidates`): the pool shuffled with [random], the albums not in
     * [exclude] first, so turning past the deck deals new ones while there are any. [focus] leads when given.
     */
    fun deal(pool: List<String>, exclude: Set<String>, random: Random, focus: String? = null): List<String> {
        val rest = pool.filterNot { it == focus }
        val fresh = rest.filterNot { it in exclude }.shuffled(random)
        val seen = rest.filter { it in exclude }.shuffled(random)
        return (listOfNotNull(focus?.takeIf { it in pool }) + fresh + seen).take(MEMORY_DECK_SIZE)
    }

    /**
     * Home's hand of [size]: the [pool]'s best, laid so that a refresh moves nothing that is on the table — the cards
     * already [held] keep their order, and the one in [front] stays while it is still in the pool.
     */
    fun hand(held: List<String>, front: String?, pool: List<String>, size: Int = MEMORY_HAND_SIZE): List<String> {
        val best = pool.take(size)
        val next = if (front == null || front in best || front !in pool) best else best.dropLast(1) + front
        return held.filter { it in next } + next.filterNot { it in held }
    }

    /**
     * [c] resolved into its card (Android `MemoryEntryResolver.resolveAlbumMemory` + `composeAlbumMemoryCopy`): the
     * score (yours, else the songs' average), the title (yours, else the phone's AI title, else the album's name), the
     * writings, the diary, Yoin's words, the listening facts.
     */
    fun resolve(
        d: StoreData,
        c: MemoryCandidate,
        otherAccount: String?,
        now: Long,
        zone: ZoneId,
        appLanguage: MemoryProseLanguage,
    ): MacMemory {
        val ref = c.ref
        val row = d.albumRatingRow(ref.accountId, ref.provider, ref.androidId)
        val tracks = c.detail?.tracks.orEmpty()
        val memoryTracks = tracks.mapIndexed { i, t ->
            MemoryTrack(t.track.id, t.track.title, t.number ?: (i + 1), songScore(d, ref.accountId, ref.source, t.track.id), t.track.durationMs, i)
        }
        val titlesById = tracks.associate { it.track.id to it.track.title }
        val review = row?.words?.let { MemoryWriting(MemoryWriting.Kind.REVIEW, it, row.reviewUpdatedAt ?: row.updatedAt) }
        val albumNoteWritings = albumNotes(d, ref).map { MemoryWriting(MemoryWriting.Kind.ALBUM_NOTE, it.text, it.changedAt, noteId = it.id) }
        val songNoteWritings = knownSongs(d, ref, c.detail).flatMap { (id, title) ->
            songNotes(d, ref.accountId, ref.source, id).map { n ->
                MemoryWriting(MemoryWriting.Kind.SONG_NOTE, n.text, n.changedAt, titlesById[id] ?: n.title ?: title, n.atMs, id, n.id)
            }
        }
        val writings = (albumNoteWritings + songNoteWritings).sortedByDescending { it.writtenAt }
        val rated = memoryTracks.mapNotNull { it.rating }
        val average = rated.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: c.averageSongRating
        val (scoreKind, score) = when {
            c.albumRating != null -> AlbumScoreKind.USER_RATING to c.albumRating
            average != null -> AlbumScoreKind.AVERAGE to average
            else -> AlbumScoreKind.NONE to null
        }
        val copyRow = d.memoryCopy(ref.accountId, ref.provider, com.gpo.yoin.desktop.data.MemoryCopyRecord.ALBUM, ref.androidId)
        val aiTitle = copyRow?.title?.trim()?.takeIf(String::isNotEmpty)
        val userTitle = d.albumMemoryTitle(ref.accountId, ref.provider, ref.androidId)?.title?.trim()?.takeIf(String::isNotEmpty)
        val history = if (c.plays > 0 && c.lastPlayedAt != null) {
            MemoryListening(c.plays, MemoryDates.localDate(c.firstPlayedAt ?: c.lastPlayedAt, zone), MemoryDates.localDate(c.lastPlayedAt, zone))
        } else null
        val copyTracks = memoryTracks.map { MemoryCopyTrack(it.number, it.title, it.rating) }
        val copyById = memoryTracks.zip(copyTracks).associate { (t, ct) -> t.trackId to ct }
        val input = MemoryCopyInput(
            albumName = c.albumName,
            aiTitle = aiTitle,
            review = review?.text?.let(NoteMarkup::plainText),
            reviewWrittenOn = review?.let { MemoryDates.localDate(it.writtenAt, zone) },
            notes = writings.sortedBy { it.writtenAt }.map { w ->
                val track = if (w.kind == MemoryWriting.Kind.SONG_NOTE) {
                    w.trackId?.let(copyById::get) ?: MemoryCopyTrack(Int.MAX_VALUE, w.trackTitle.orEmpty(), null)
                } else null
                MemoryCopyNote(NoteMarkup.plainText(w.text), MemoryDates.localDate(w.writtenAt, zone), track, w.positionMs)
            },
            tracks = copyTracks,
            ratedTracks = if (tracks.isNotEmpty()) rated.size else c.ratedTracks,
            totalTracks = tracks.size.takeIf { it > 0 } ?: c.totalTracks ?: 0,
            albumScore = c.albumRating,
            listening = history,
        )
        val today = MemoryDates.localDate(now, zone)
        val voice = MemoryVoice.compose(input, today, appLanguage)
        // The phone's Gemini narration, when its key is today's brief (the account in use only, as Android).
        val gemini = if (otherAccount == null) {
            MemoryNarrationCache.read(copyRow?.copyText, copyRow?.promptHash, MemoryVoice.narrationBrief(input, voice, today))
        } else null
        val generated = voice.title.takeIf { voice.titleKind != MemoryTitleKind.ALBUM }
        val title = if (userTitle != null) MemoryTitle(userTitle, MemoryTitleKind.USER, generated, userTitle)
        else MemoryTitle(voice.title, voice.titleKind, generated, null)
        val diaryTracks = run {
            val byTrack = writings.filter { it.kind == MemoryWriting.Kind.SONG_NOTE && it.trackId != null }.groupBy { it.trackId }
            memoryTracks.mapNotNull { t ->
                val notes = byTrack[t.trackId].orEmpty().sortedWith(compareBy<MemoryWriting> { it.positionMs ?: Long.MAX_VALUE }.thenBy { it.writtenAt })
                if (t.rating == null && notes.isEmpty()) null else MemoryDiaryTrack(t, notes)
            }
        }
        return MacMemory(
            ref = ref,
            albumName = c.albumName,
            artist = c.artist?.takeIf(String::isNotBlank),
            year = c.year,
            coverRef = c.coverRef,
            title = title,
            scoreKind = scoreKind,
            score = score,
            review = review,
            writings = writings,
            excerpts = MemoryExcerpt.candidates(input, capped = false, today = today),
            excerptsCapped = MemoryExcerpt.candidates(input, capped = true, today = today),
            proseLanguage = voice.language,
            narration = gemini?.narration ?: voice.narration,
            question = gemini?.question ?: voice.question,
            diaryAlbumNotes = writings.filter { it.kind == MemoryWriting.Kind.ALBUM_NOTE }.sortedBy { it.writtenAt },
            diaryTracks = diaryTracks,
            plays = history?.plays,
            firstHeardAt = c.firstPlayedAt.takeIf { history != null },
            lastHeardAt = c.lastPlayedAt.takeIf { history != null },
            ratedTracks = input.ratedTracks,
            totalTracks = input.totalTracks,
            songs = tracks,
            otherAccount = otherAccount,
        )
    }

    /** [memory] with your title laid over (or taken off: back to Yoin's), as Android patches an open card. */
    fun withUserTitle(memory: MacMemory, title: String?): MacMemory {
        val user = title?.trim()?.takeIf(String::isNotEmpty)
        val t = memory.title
        val next = if (user != null) MemoryTitle(user, MemoryTitleKind.USER, t.generated, user)
        else MemoryTitle(t.generated ?: memory.albumName, if (t.generated != null) MemoryTitleKind.AI else MemoryTitleKind.ALBUM, t.generated, null)
        return memory.copy(title = next)
    }

    /** Android `MEMORY_TITLE_MAX_LENGTH`. */
    const val TITLE_MAX = 80

    /** What a title edit does (Android `MemoryTitleEditor` save outcome). */
    sealed interface TitleEdit {
        data object Unchanged : TitleEdit
        data object Restore : TitleEdit
        data class Save(val title: String) : TitleEdit
    }

    /**
     * The editor's draft against its [seed] (the shown title, or empty when the album name stands in): the same words
     * change nothing; an empty draft restores Yoin's title when yours is in use; anything else is saved, trimmed, one
     * line, at most [TITLE_MAX] characters.
     */
    fun titleEdit(draft: String, seed: String, userTitleInUse: Boolean): TitleEdit {
        val d = oneLine(draft).trim()
        return when {
            d == seed.trim() -> TitleEdit.Unchanged
            d.isEmpty() -> if (userTitleInUse) TitleEdit.Restore else TitleEdit.Unchanged
            else -> TitleEdit.Save(d)
        }
    }

    /** One line, at most [TITLE_MAX] characters (newlines become spaces), as Android's field keeps it. */
    fun oneLine(text: String): String = text.replace('\n', ' ').replace('\r', ' ').take(TITLE_MAX)
}
