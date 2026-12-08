package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.math.roundToInt

/*
 * Rediscover's picks (Android data/memory/RediscoverSelection.kt, rules ported unchanged): albums and songs you
 * rated or wrote about that haven't played (here: on this Mac) for 90 days, plus "note cards" — albums written
 * about but never played here (the phone's synced notes, above all). Since 2026-11-30 (owner) they are no section of
 * their own: they fill 回响 / Echoes' row on a day with nothing from years past.
 *
 * The Mac's inputs ([MacRediscover]): an album's score is your album score (Mac 0.8 WP14, the phone's synced ones too),
 * else its track average (its rated songs over its track count, from the library's album list, with Android's 60 %
 * gate); a review counts as writing; a song belongs to an album when this Mac played it; plays are this Mac's, the
 * newest [StoreData.MAX_PLAYS].
 */

/** How long an album must go unplayed before it comes back: 90 days. */
const val REDISCOVER_AWAY_MS = 90L * 24 * 60 * 60 * 1000

/** Track-average coverage gate; same value as Android's Memory gate. */
const val REDISCOVER_COVERAGE_GATE = 0.6f

/** Compact shelf maximum. */
const val REDISCOVER_LIMIT = 6

/** About a third of the shelf goes to albums written about but never played here: 2 of 6, at least 1. */
const val REDISCOVER_NOTE_SHARE = 1f / 3f

/** Singles and short EPs come back as songs, never as albums (Android MEMORY_MIN_TRACK_COUNT). */
const val MEMORY_MIN_TRACK_COUNT = 4

/** One album and what was kept on it (Android `AlbumMemoryCandidate`, the fields Rediscover reads). */
data class RediscoverCandidate(
    val accountId: String,
    val source: DesktopSource,
    val albumId: String,
    val albumName: String,
    val artistName: String?,
    val coverRef: String?,
    /** 0 = not known (the rule stays open, as on Android when the album page never loaded). */
    val totalTracks: Int,
    val ratedTrackCount: Int,
    val ratingCoverage: Float,
    val averageSongRating: Float?,
    val albumRating: Float? = null,
    val hasAlbumReview: Boolean = false,
    val noteCount: Int,
    /** The newest time something was written on it (a note, a score); null when only played. */
    val lastWrittenAt: Long? = null,
    /** This Mac's last play of it; null when it never played here. */
    val lastPlayedFromHistoryAt: Long? = null,
    val isMemoryEligible: Boolean = false,
)

/** One song and what was kept on it (Android `SongMemoryAggregate`). */
data class RediscoverSong(
    val accountId: String,
    val track: TrackSnapshot,
    val rating: Float?,
    val noteCount: Int,
    val latestNote: String?,
    val lastPlayedAt: Long,
    val playCount: Int,
)

fun rediscoverScore(c: RediscoverCandidate): Float? =
    c.albumRating?.takeIf { it > 0f } ?: c.averageSongRating?.takeIf { c.ratingCoverage >= REDISCOVER_COVERAGE_GATE }

fun hasRediscoverMemory(c: RediscoverCandidate): Boolean =
    (c.albumRating ?: 0f) > 0f || c.hasAlbumReview || c.noteCount > 0 || c.ratedTrackCount > 0

fun meetsMemoryTrackCount(trackCount: Int?): Boolean = trackCount == null || trackCount >= MEMORY_MIN_TRACK_COUNT

fun meetsRediscoverTrackCount(c: RediscoverCandidate): Boolean =
    c.isMemoryEligible || meetsMemoryTrackCount(c.totalTracks.takeIf { it > 0 })

sealed interface RediscoverEntry {
    val score: Float?
    val lastPlayedAt: Long
}

data class RediscoverPick(
    val candidate: RediscoverCandidate,
    override val score: Float?,
    override val lastPlayedAt: Long,
    val fromNotes: Boolean = false,
) : RediscoverEntry

data class RediscoverSongPick(
    val song: RediscoverSong,
    override val score: Float?,
    override val lastPlayedAt: Long,
) : RediscoverEntry

fun hasRediscoverMemory(song: RediscoverSong): Boolean =
    song.rating != null || (song.noteCount > 0 && !song.latestNote.isNullOrBlank())

private val rediscoverOrder: Comparator<RediscoverEntry> =
    compareBy<RediscoverEntry> { it.score == null }
        .thenByDescending { it.score ?: 0f }
        .thenBy { it.lastPlayedAt }

private fun RediscoverPick.albumKey() = candidate.albumId

private fun RediscoverSongPick.songKey() = song.track.id

private fun RediscoverSongPick.albumKey() = song.track.albumId.orEmpty()

fun selectRediscover(
    candidates: List<RediscoverCandidate>,
    nowMillis: Long,
    excludeAlbumIds: Set<String>,
    limit: Int = REDISCOVER_LIMIT,
): List<RediscoverPick> =
    candidates.mapNotNull { c ->
        val last = c.lastPlayedFromHistoryAt ?: return@mapNotNull null
        if (!hasRediscoverMemory(c) || !meetsRediscoverTrackCount(c) || nowMillis - last < REDISCOVER_AWAY_MS) null
        else RediscoverPick(c, rediscoverScore(c), last)
    }
        .sortedWith(rediscoverOrder)
        .distinctBy { it.albumKey() }
        .filterNot { it.albumKey() in excludeAlbumIds }
        .take(limit)

fun selectRediscoverSongs(
    songs: List<RediscoverSong>,
    nowMillis: Long,
    excludeSongIds: Set<String> = emptySet(),
    excludeAlbumIds: Set<String> = emptySet(),
): List<RediscoverSongPick> =
    songs.mapNotNull { s ->
        if (!hasRediscoverMemory(s) || nowMillis - s.lastPlayedAt < REDISCOVER_AWAY_MS) null
        else RediscoverSongPick(s, s.rating, s.lastPlayedAt)
    }
        .sortedWith(rediscoverOrder)
        .distinctBy { it.songKey() }
        .filterNot { it.songKey() in excludeSongIds || it.albumKey() in excludeAlbumIds }

fun selectRediscoverShelf(
    albums: List<RediscoverPick>,
    songs: List<RediscoverSongPick>,
    limit: Int = REDISCOVER_LIMIT,
): List<RediscoverEntry> {
    val merged: List<RediscoverEntry> = (albums + songs).sortedWith(rediscoverOrder)
    var shownAlbums = emptySet<String>()
    while (true) {
        val shelf = merged.filterNot { it is RediscoverSongPick && it.albumKey() in shownAlbums }.take(limit)
        val onShelf = shelf.mapNotNullTo(HashSet()) { (it as? RediscoverPick)?.albumKey() }
        if (onShelf.all { it in shownAlbums }) return shelf
        shownAlbums = shownAlbums + onShelf
    }
}

fun selectRediscoverNotes(
    candidates: List<RediscoverCandidate>,
    nowMillis: Long,
    excludeAlbumIds: Set<String>,
): List<RediscoverPick> =
    candidates.filter { c ->
        c.lastPlayedFromHistoryAt == null && hasRediscoverMemory(c) && meetsRediscoverTrackCount(c) &&
            nowMillis - (c.lastWrittenAt ?: 0L) >= REDISCOVER_AWAY_MS
    }
        .map { RediscoverPick(it, rediscoverScore(it), lastPlayedAt = 0L, fromNotes = true) }
        .sortedWith(
            compareBy<RediscoverPick> { it.score == null }
                .thenByDescending { it.score ?: 0f }
                .thenByDescending { it.candidate.noteCount },
        )
        .distinctBy { it.albumKey() }
        .filterNot { it.albumKey() in excludeAlbumIds }

fun mixRediscoverShelf(
    listening: List<RediscoverEntry>,
    notes: List<RediscoverPick>,
    limit: Int = REDISCOVER_LIMIT,
): List<RediscoverEntry> {
    if (notes.isEmpty() || limit <= 0) return listening.take(limit)
    val noteShare = maxOf(1, (limit * REDISCOVER_NOTE_SHARE).roundToInt())
    val listeningCount = minOf(listening.size, limit - minOf(noteShare, notes.size))
    val noteCount = minOf(notes.size, limit - listeningCount)
    val shelf = ArrayList<RediscoverEntry>(listeningCount + noteCount)
    var l = 0
    var n = 0
    while (l < listeningCount || n < noteCount) {
        val noteTurn = n < noteCount && (l >= listeningCount || shelf.size % NOTE_EVERY == NOTE_EVERY - 1)
        if (noteTurn) shelf += notes[n++] else shelf += listening[l++]
    }
    return shelf
}

private const val NOTE_EVERY = 3

/** One of Rediscover's picks as Home's fallback row shows it (Android `HomeRediscoverItem`, the fields it reads). */
data class RediscoverItem(
    val key: String,
    val accountId: String,
    val source: DesktopSource,
    val albumId: String,
    val albumName: String,
    val artistName: String?,
    val coverRef: String?,
    val score: Float?,
    val lastPlayedAt: Long,
    val hasReview: Boolean = false,
    val noteCount: Int = 0,
    val ratedTrackCount: Int = 0,
    /** A song card: the song a click plays. Null = an album card. */
    val song: TrackSnapshot? = null,
    val fromNotes: Boolean = false,
) {
    val title: String get() = song?.title?.takeIf(String::isNotBlank) ?: albumName
}

/** The words a fallback tile wears on its band (Android RediscoverCopy). */
interface RediscoverWords {
    suspend fun monthsAway(months: Int): String
    suspend fun yearsAway(years: Int): String
    suspend fun reviewed(): String
    suspend fun notes(count: Int): String
    suspend fun tracksRated(count: Int): String

    object English : RediscoverWords {
        override suspend fun monthsAway(months: Int) = if (months == 1) "1 month away" else "$months months away"
        override suspend fun yearsAway(years: Int) = if (years == 1) "1 year away" else "$years years away"
        override suspend fun reviewed() = "Reviewed"
        override suspend fun notes(count: Int) = if (count == 1) "1 note" else "$count notes"
        override suspend fun tracksRated(count: Int) = if (count == 1) "1 track rated" else "$count tracks rated"
    }
}

private const val DAY_MS = 24L * 60 * 60 * 1000

/** "7 months away" / "1 year away" (Android `rediscoverEyebrow`): whole months under a year, whole years from 365 days. */
suspend fun rediscoverEyebrow(item: RediscoverItem, nowMillis: Long, w: RediscoverWords): String {
    val days = ((nowMillis - item.lastPlayedAt) / DAY_MS).coerceAtLeast(0L)
    return if (days >= 365) w.yearsAway((days / 365).toInt()) else w.monthsAway((days / 30).coerceAtLeast(1L).toInt())
}

/** What was kept, for an album with no score to badge (Android `rediscoverReason`). */
suspend fun rediscoverReason(item: RediscoverItem, w: RediscoverWords): String? = when {
    item.score != null && !item.fromNotes -> null
    item.song != null -> null
    item.hasReview -> w.reviewed()
    item.noteCount > 0 -> w.notes(item.noteCount)
    item.ratedTrackCount > 0 -> w.tracksRated(item.ratedTrackCount)
    else -> null
}

/** The band on a fallback tile (Android `echoTile`): a note card says what was kept, the rest how long it's been away. */
suspend fun rediscoverBand(item: RediscoverItem, nowMillis: Long, w: RediscoverWords): String =
    if (item.fromNotes) rediscoverReason(item, w) ?: rediscoverEyebrow(item, nowMillis, w) else rediscoverEyebrow(item, nowMillis, w)

/**
 * The Mac's rows as Rediscover's inputs, for the account in use (Android reads the active profile's candidates):
 * every album this Mac played or has an album note on, with its notes, rated songs and score; every song played here.
 */
object MacRediscover {
    fun shelf(
        d: StoreData,
        account: Account,
        source: DesktopSource,
        libraryAlbums: List<LibraryItem>,
        nowMillis: Long,
        excludeAlbumIds: Set<String> = emptySet(),
        excludeSongIds: Set<String> = emptySet(),
    ): List<RediscoverItem> {
        val (candidates, songs) = inputs(d, account, source, libraryAlbums)
        val albums = selectRediscover(candidates, nowMillis, excludeAlbumIds, limit = Int.MAX_VALUE)
        val songPicks = selectRediscoverSongs(songs, nowMillis, excludeSongIds, excludeAlbumIds)
        val notes = selectRediscoverNotes(candidates, nowMillis, excludeAlbumIds)
        return mixRediscoverShelf(selectRediscoverShelf(albums, songPicks), notes).map { entry ->
            when (entry) {
                is RediscoverPick -> entry.candidate.let { c ->
                    RediscoverItem(
                        key = "album:${c.albumId}", accountId = c.accountId, source = c.source, albumId = c.albumId,
                        albumName = c.albumName, artistName = c.artistName, coverRef = c.coverRef, score = entry.score,
                        lastPlayedAt = entry.lastPlayedAt, hasReview = c.hasAlbumReview, noteCount = c.noteCount,
                        ratedTrackCount = c.ratedTrackCount, fromNotes = entry.fromNotes,
                    )
                }
                is RediscoverSongPick -> entry.song.let { s ->
                    RediscoverItem(
                        key = "song:${s.track.id}", accountId = s.accountId, source = s.track.source,
                        albumId = s.track.albumId ?: s.track.id, albumName = s.track.album.orEmpty(),
                        artistName = s.track.artist.takeIf(String::isNotBlank), coverRef = s.track.coverRef,
                        score = entry.score, lastPlayedAt = entry.lastPlayedAt, noteCount = s.noteCount, song = s.track,
                    )
                }
            }
        }
    }

    fun inputs(d: StoreData, account: Account, source: DesktopSource, libraryAlbums: List<LibraryItem>): Pair<List<RediscoverCandidate>, List<RediscoverSong>> {
        val mine = d.accountFor(source)?.id == account.id
        val plays = d.plays.filter { it.track.source == source && (it.accountId ?: d.accountFor(source)?.id) == account.id }
        val ratings = if (mine) d.ratings else emptyMap()
        val ratedAt = d.localRatings.filter { it.accountId == account.id && it.provider == source.provider() && it.rating != null }
            .associate { trackKeyOf(source, macTrackId(source, it.songId)) to it.updatedAt }
        fun songNotes(trackId: String) = d.notes[trackKeyOf(source, trackId)].orEmpty()
            .filter { (it.accountId ?: d.accountFor(source)?.id) == account.id && it.text.isNotBlank() }

        val songs = plays.groupBy { it.track.id }.map { (id, list) ->
            val notes = songNotes(id)
            RediscoverSong(
                accountId = account.id, track = list.first().track, rating = ratings[trackKeyOf(source, id)],
                noteCount = notes.size, latestNote = notes.maxByOrNull { it.createdAt }?.text,
                lastPlayedAt = list.maxOf { it.playedAt }, playCount = list.size,
            )
        }

        val library = libraryAlbums.associateBy { it.id }
        val albumSongs = plays.filter { it.track.albumId != null }.groupBy { it.track.albumId!! }
        val prefix = source.name.lowercase() + ":album:"
        val notedAlbums = d.albumNotes.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
            .mapValues { (_, list) -> list.filter { (it.accountId ?: d.accountFor(source)?.id) == account.id && it.text.isNotBlank() } }
            .filterValues { it.isNotEmpty() }
        // Your album scores and reviews on this account (Android's candidates read `album_ratings` too).
        val albumRows = d.albumRatings.filter { it.accountId == account.id && it.provider == source.provider() && (it.score != null || it.words != null) }
            .associateBy { macAlbumId(source, it.albumId) }
        val candidates = (albumSongs.keys + notedAlbums.keys + albumRows.keys).map { albumId ->
            val played = albumSongs[albumId].orEmpty()
            val trackIds = played.map { it.track.id }.toSet()
            val item = library[albumId]
            val albumNotes = notedAlbums[albumId].orEmpty()
            val noteRows = albumNotes + trackIds.flatMap(::songNotes)
            val rated = trackIds.mapNotNull { ratings[trackKeyOf(source, it)] }
            val total = item?.songCount ?: 0
            val average = rated.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            val own = albumRows[albumId]
            val ownAt = listOfNotNull(own?.updatedAt?.takeIf { own.score != null }, own?.reviewUpdatedAt?.takeIf { own.words != null })
            val written = (noteRows.map { it.createdAt } + trackIds.mapNotNull { ratedAt[trackKeyOf(source, it)] } + ownAt).maxOrNull()
            val snap = played.firstOrNull()?.track
            RediscoverCandidate(
                accountId = account.id, source = source, albumId = albumId,
                albumName = item?.title ?: snap?.album ?: albumNotes.firstNotNullOfOrNull { it.title }.orEmpty(),
                artistName = item?.subtitle ?: snap?.artist ?: albumNotes.firstNotNullOfOrNull { it.artist },
                coverRef = item?.coverRef ?: snap?.coverRef,
                totalTracks = total,
                ratedTrackCount = rated.size,
                ratingCoverage = if (total > 0) rated.size.toFloat() / total else 0f,
                averageSongRating = average,
                albumRating = own?.score,
                hasAlbumReview = own?.words != null,
                noteCount = noteRows.size,
                lastWrittenAt = written,
                lastPlayedFromHistoryAt = played.maxOfOrNull { it.playedAt },
            )
        }.filter { it.albumName.isNotBlank() }
        return candidates to songs
    }
}
