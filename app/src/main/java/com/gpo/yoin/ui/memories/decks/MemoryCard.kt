package com.gpo.yoin.ui.memories.decks

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import com.gpo.yoin.data.memory.REDISCOVER_COVERAGE_GATE
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import com.gpo.yoin.ui.memories.showcase.MemoryPalette
import java.time.LocalDate
import java.time.ZoneId

/*
 * YOI-96: All Memories as cards (owner, 2026-12-17). Each album the listener kept something on is ONE card: its
 * title, its score, the words worth quoting and when it was last touched. A song scored on an album that has no
 * memory of its own is a card of its own (a single).
 */

/** Where a card's title comes from: the listener's own, Yoin's, or none (the album's name stands in). */
enum class CardTitleSource { Listener, Yoin, None }

/** What a card quotes: the listener's review of the album, else their newest song note. */
@Immutable
data class CardExcerpt(val text: String, val track: String?, val positionMs: Long?, val review: Boolean)

@Immutable
data class CardSong(val title: String, val score: Float)

/** One memory, everything its card shows. */
@Immutable
data class MemoryCard(
    val album: MemoryLedgerAlbum,
    /** A single: a song scored on an album that has no memory of its own. Its card is the song's. */
    val song: String? = null,
    val title: String?,
    val titleSource: CardTitleSource,
    /** The listener's album score, else the songs' average once enough of the album is scored ([cardScore]). */
    val score: Float?,
    val scoreKind: GrooveKind,
    /** One per track, album order: the groove emblem's rings (empty when the album's tracks aren't known). */
    val trackRated: List<Boolean>,
    val excerpt: CardExcerpt?,
    /** Best first. */
    val songs: List<CardSong>,
    val writings: Int,
    /** Newest mark. */
    val at: Long,
) {
    val key: String get() = song?.let { "${album.key}|$it" } ?: album.key
    val isSingle: Boolean get() = song != null

    /**
     * The card's title: the song (a single), else the listener's title, else Yoin's, else the album name. A
     * candidate that is blank or only dashes and dots is skipped, so a card never shows a placeholder.
     */
    val headline: String get() = listOfNotNull(song, title, album.name).firstOrNull(::isRealTitle) ?: album.name
}

/**
 * What an album card scores: the listener's own album score ([GrooveKind.Album]); else, once at least
 * [REDISCOVER_COVERAGE_GATE] (60%) of its tracks are scored, their average ([GrooveKind.Average], marked 平均 / Avg on
 * the card); else nothing ([GrooveKind.Unrated]: the card lists the songs scored instead). The same gate as the
 * Memory pool and Rediscover use.
 */
fun cardScore(albumScore: Float?, songScores: List<Float>, trackCount: Int): Pair<Float?, GrooveKind> = when {
    albumScore != null -> albumScore to GrooveKind.Album
    songScores.isNotEmpty() && trackCount > 0 && coverage(songScores.size, trackCount) >= REDISCOVER_COVERAGE_GATE ->
        songScores.average().toFloat() to GrooveKind.Average
    else -> null to GrooveKind.Unrated
}

/** Has at least one letter or digit (any script): not blank, not a dash or dot placeholder. */
fun isRealTitle(text: String): Boolean = text.any(Char::isLetterOrDigit)

fun coverage(rated: Int, trackCount: Int): Float = if (trackCount <= 0) 0f else rated.toFloat() / trackCount

/** One song in one album: its id, else (an old row) its name. */
private fun MemoryLedgerEntry.songKey(): String = songId ?: "title:${trackTitle ?: id}"

/**
 * The cards in [entries] (the ledger, any order), newest first.
 *
 * An album with nothing on it but song scores, under the coverage gate, has no memory: each song scored is a
 * single of its own. Past the gate, or with anything written or an album score, the album is one memory card.
 * Entries whose album Yoin never learned can't be placed on a card and are left out.
 *
 * [tracksOf] is an album's song ids in album order, when its detail is cached (null: unknown, so its coverage is
 * too: no average); [yoinTitleOf] is Yoin's own title for an album, when it has one.
 */
fun buildMemoryCards(
    entries: List<MemoryLedgerEntry>,
    tracksOf: (MemoryLedgerAlbum) -> List<String>? = { null },
    yoinTitleOf: (MemoryLedgerAlbum) -> String? = { null },
): List<MemoryCard> {
    val grouped = entries.filter { it.album != null }.groupBy { it.album!!.key }
    val out = ArrayList<MemoryCard>()
    grouped.values.forEach { group ->
        val album = group.first().album!!
        val sorted = group.sortedWith(compareByDescending<MemoryLedgerEntry> { it.at }.thenBy { it.id })
        val tracks = tracksOf(album)
        val scored = sorted.filter { it.kind == MemoryLedgerKind.TrackRating && it.score != null }
            .distinctBy { it.songKey() }
        val scoresOnly = sorted.all { it.kind == MemoryLedgerKind.TrackRating } &&
            coverage(scored.size, tracks?.size ?: 0) < REDISCOVER_COVERAGE_GATE
        if (scoresOnly) {
            scored.mapTo(out) { song ->
                MemoryCard(
                    album = album,
                    song = song.trackTitle.orEmpty(),
                    title = null,
                    titleSource = CardTitleSource.None,
                    score = song.score,
                    scoreKind = GrooveKind.Album,
                    trackRated = listOf(true),
                    excerpt = null,
                    songs = emptyList(),
                    writings = 0,
                    at = song.at,
                )
            }
            return@forEach
        }
        fun newest(kind: MemoryLedgerKind) = sorted.firstOrNull { it.kind == kind }
        val listener = newest(MemoryLedgerKind.Title)?.text?.takeIf(::isRealTitle)
        val yoin = if (listener == null) yoinTitleOf(album)?.takeIf(::isRealTitle) else null
        val songs = scored.map { CardSong(it.trackTitle.orEmpty(), it.score!!) }
            .sortedByDescending { it.score }
        val (score, kind) = cardScore(newest(MemoryLedgerKind.AlbumRating)?.score, songs.map { it.score }, tracks?.size ?: 0)
        val ratedIds = scored.mapNotNullTo(HashSet()) { it.songId }
        // an album note is from before album notes went away: it reads as the review when there's none
        val review = (newest(MemoryLedgerKind.Review) ?: newest(MemoryLedgerKind.AlbumNote))
            ?.takeIf { !it.text.isNullOrBlank() }
        val note = newest(MemoryLedgerKind.SongNote)?.takeIf { !it.text.isNullOrBlank() }
        out += MemoryCard(
            album = album,
            title = listener ?: yoin,
            titleSource = when {
                listener != null -> CardTitleSource.Listener
                yoin != null -> CardTitleSource.Yoin
                else -> CardTitleSource.None
            },
            score = score,
            scoreKind = kind,
            trackRated = tracks?.map { it in ratedIds }.orEmpty(),
            excerpt = when {
                review != null -> CardExcerpt(review.text.orEmpty(), null, null, review = true)
                note != null -> CardExcerpt(note.text.orEmpty(), note.trackTitle, note.positionMs, review = false)
                else -> null
            },
            songs = songs,
            writings = sorted.count { it.kind.wrote && it.kind != MemoryLedgerKind.Title },
            at = sorted.first().at,
        )
    }
    return out.sortedWith(compareByDescending<MemoryCard> { it.at }.thenBy { it.key })
}

/** A cover as it is drawn and the palette every colour of its card is lerped from. */
@Immutable
class CardArt(
    /** A decoded cover (the debug samples, the review renders); else [url] is loaded. */
    val cover: ImageBitmap?,
    val url: String?,
    val palette: MemoryPalette,
)

/** Everything the page draws: the cards newest first, their art, the day and the serif (for the listener's words and the decks' names; titles are in the sans). */
@Immutable
class MemoryCardSet(
    val memories: List<MemoryCard>,
    val art: Map<String, CardArt>,
    val today: LocalDate,
    val zone: ZoneId,
    val serif: FontFamily,
) {
    fun art(memory: MemoryCard): CardArt = art[memory.album.key] ?: CardArt(null, null, FallbackPalette)

    private companion object {
        val FallbackPalette = MemoryPalette.fromBackdrop(
            androidx.compose.ui.graphics.Color(0xFF5B4E9A),
            androidx.compose.ui.graphics.Color(0xFFC9BEF2),
        )
    }
}
