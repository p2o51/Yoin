package com.gpo.yoin.ui.memories

import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryTitleSource
import com.gpo.yoin.data.memory.resolveAlbumMemoryTitle
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.ui.memories.copy.MemoryCopyInput
import com.gpo.yoin.ui.memories.copy.MemoryCopyNote
import com.gpo.yoin.ui.memories.copy.MemoryCopyTrack
import com.gpo.yoin.ui.memories.copy.MemoryDates
import com.gpo.yoin.ui.memories.copy.MemoryListening
import com.gpo.yoin.ui.memories.copy.MemoryScores
import com.gpo.yoin.ui.memories.copy.MemoryTitleKind
import java.time.ZoneId

/**
 * Returns this album memory with [userTitle] layered over Yoin's generated title, or restored to
 * Yoin's title (AI > motif > album name) when [userTitle] is null. Pure and idempotent.
 */
internal fun MemoryEntry.withUserMemoryTitle(userTitle: String?): MemoryEntry {
    if (entityType != MemoryEntityType.ALBUM) return this
    val yoin = yoinOwnTitle()
    val resolved = resolveAlbumMemoryTitle(
        userTitle = userTitle,
        aiTitle = yoin?.text?.takeIf { yoin.kind == MemoryTitleKind.AI },
        motif = yoin?.text?.takeIf { yoin.kind == MemoryTitleKind.MOTIF },
        albumName = title,
    )
    return copy(
        memoryTitle = resolved.text,
        memoryTitleKind = resolved.source.toTitleKind(),
        generatedMemoryTitle = yoin?.text,
        generatedMemoryTitleKind = yoin?.kind,
    )
}

/** Yoin's generated title for a memory (AI or motif) together with its kind. */
internal data class YoinMemoryTitle(val text: String, val kind: MemoryTitleKind)

/**
 * Returns Yoin's underlying generated title ([MemoryEntry.generatedMemoryTitle], or legacy
 * AI/motif [MemoryEntry.memoryTitle]), or null when only the album name exists.
 */
internal fun MemoryEntry.yoinOwnTitle(): YoinMemoryTitle? {
    val generated = generatedMemoryTitle?.takeIf(String::isNotBlank)
    val generatedKind = generatedMemoryTitleKind
    if (generated != null && generatedKind != null) return YoinMemoryTitle(generated, generatedKind)
    val own = memoryTitle?.takeIf(String::isNotBlank) ?: return null
    return when (memoryTitleKind) {
        MemoryTitleKind.AI, MemoryTitleKind.MOTIF -> YoinMemoryTitle(own, memoryTitleKind)
        MemoryTitleKind.USER, MemoryTitleKind.ALBUM -> null
    }
}

/** True when a user title is active and an underlying Yoin generated title can be restored. */
internal fun MemoryEntry.canRestoreGeneratedTitle(): Boolean =
    memoryTitleKind == MemoryTitleKind.USER && yoinOwnTitle() != null

internal fun AlbumMemoryTitleSource.toTitleKind(): MemoryTitleKind = when (this) {
    AlbumMemoryTitleSource.USER -> MemoryTitleKind.USER
    AlbumMemoryTitleSource.AI -> MemoryTitleKind.AI
    AlbumMemoryTitleSource.MOTIF -> MemoryTitleKind.MOTIF
    AlbumMemoryTitleSource.ALBUM -> MemoryTitleKind.ALBUM
}

/** Play count and first/latest play timestamps derived from local play history. */
internal data class MemoryPlayHistory(
    val plays: Int,
    val firstHeardAt: Long,
    val lastHeardAt: Long,
)

/** Returns null when the album has no recorded plays in Yoin. */
internal fun memoryPlayHistory(plays: Int, firstPlayedAt: Long?, lastPlayedAt: Long?): MemoryPlayHistory? {
    if (plays <= 0 || lastPlayedAt == null) return null
    val first = firstPlayedAt?.coerceAtMost(lastPlayedAt) ?: lastPlayedAt
    return MemoryPlayHistory(plays = plays, firstHeardAt = first, lastHeardAt = lastPlayedAt)
}

/** Builds [MemoryCopyInput] with plain-text note projections and local dates in [zone]. */
internal fun memoryCopyInput(
    albumName: String,
    aiTitle: String?,
    review: MemoryWriting?,
    writings: List<MemoryWriting>,
    tracks: List<MemoryTrack>,
    ratedTracks: Int,
    totalTracks: Int,
    albumScore: Float?,
    history: MemoryPlayHistory?,
    zone: ZoneId,
): MemoryCopyInput {
    val copyTracks = tracks.map { track ->
        MemoryCopyTrack(number = track.number ?: 0, title = track.title, rating = track.rating)
    }
    val copyTrackById = HashMap<String, MemoryCopyTrack>()
    tracks.zip(copyTracks).forEach { (track, copy) ->
        track.trackId?.let { id -> copyTrackById.putIfAbsent(id, copy) }
    }
    val notes = writings
        .filter { writing -> writing.kind != MemoryWriting.Kind.REVIEW }
        .sortedBy(MemoryWriting::writtenAt)
        .map { writing ->
            val track = if (writing.kind == MemoryWriting.Kind.SONG_NOTE) {
                writing.trackId?.let(copyTrackById::get)
                    ?: MemoryCopyTrack(number = Int.MAX_VALUE, title = writing.trackTitle.orEmpty(), rating = null)
            } else {
                null
            }
            MemoryCopyNote(
                text = NoteMarkup.plainText(writing.text),
                writtenOn = MemoryDates.localDate(writing.writtenAt, zone),
                track = track,
                positionMs = writing.positionMs,
            )
        }
    return MemoryCopyInput(
        albumName = albumName,
        aiTitle = aiTitle,
        review = review?.text?.let(NoteMarkup::plainText),
        reviewWrittenOn = review?.let { writing -> MemoryDates.localDate(writing.writtenAt, zone) },
        notes = notes,
        tracks = copyTracks,
        ratedTracks = ratedTracks,
        totalTracks = totalTracks,
        albumScore = albumScore,
        listening = history?.let {
            MemoryListening(
                plays = it.plays,
                firstHeard = MemoryDates.localDate(it.firstHeardAt, zone),
                lastHeard = MemoryDates.localDate(it.lastHeardAt, zone),
            )
        },
    )
}

/** Album-level diary notes sorted oldest first. */
internal fun diaryAlbumNotes(writings: List<MemoryWriting>): List<MemoryWriting> =
    writings
        .filter { writing -> writing.kind == MemoryWriting.Kind.ALBUM_NOTE }
        .sortedBy(MemoryWriting::writtenAt)

/**
 * Diary track rows in album order, retaining only tracks that are rated or noted.
 * Song notes attach to the first matching track id, ordered by timestamp position then creation time.
 */
internal fun diaryTracks(tracks: List<MemoryTrack>, writings: List<MemoryWriting>): List<MemoryDiaryTrack> {
    val notesByTrack = writings
        .filter { writing -> writing.kind == MemoryWriting.Kind.SONG_NOTE && writing.trackId != null }
        .groupBy { writing -> writing.trackId }
    val placed = HashSet<String>()
    return tracks.mapNotNull { track ->
        val notes = track.trackId
            ?.takeIf(placed::add)
            ?.let(notesByTrack::get)
            .orEmpty()
            .sortedWith(
                compareBy<MemoryWriting> { writing -> writing.positionMs ?: Long.MAX_VALUE }
                    .thenBy(MemoryWriting::writtenAt),
            )
        if (track.rating == null && notes.isEmpty()) null else MemoryDiaryTrack(track = track, notes = notes)
    }
}

/** Formats a score via [MemoryScores] (half-up rounding), or `"N/A"` when null. */
internal fun Float?.formatScore(): String = if (this != null) {
    MemoryScores.text(this)
} else {
    "N/A"
}

internal fun List<LocalRating>.averageScoreText(): String =
    mapNotNull(LocalRating::rating)
        .takeIf(List<Float>::isNotEmpty)
        ?.average()
        ?.let(MemoryScores::text)
        ?: "N/A"

internal fun ratedSummaryText(
    ratedCount: Int,
    totalCount: Int,
): String? = if (totalCount > 0) {
    val noun = if (totalCount == 1) "song" else "songs"
    "Based on $ratedCount/$totalCount $noun"
} else {
    null
}

internal fun buildCollectionFooter(
    songCount: Int?,
    durationSeconds: Int?,
): String? {
    val parts = mutableListOf<String>()
    songCount?.takeIf { count -> count > 0 }?.let { count -> parts += "$count Songs" }
    durationSeconds?.takeIf { duration -> duration > 0 }?.let { duration ->
        parts += formatDurationSeconds(duration)
    }
    return parts.takeIf(List<String>::isNotEmpty)?.joinToString(", ")
}

internal fun buildAlbumReasonChips(candidate: AlbumMemoryCandidate): List<String> {
    val chips = mutableListOf<String>()
    if (candidate.hasAlbumReview) {
        chips += "Album review" // i18n-allow: MemoriesDeckCoordinatorTest asserts this English
    }
    if (candidate.totalTracks > 0 && candidate.ratedTrackCount > 0) {
        // i18n-allow: MemoriesDeckCoordinatorTest asserts this English
        chips += "${candidate.ratedTrackCount}/${candidate.totalTracks} songs rated"
    }
    if (candidate.noteCount > 0) {
        val noun = if (candidate.noteCount == 1) "note" else "notes"
        chips += "${candidate.noteCount} $noun" // i18n-allow: MemoriesDeckCoordinatorTest asserts this English
    }
    if (candidate.askAiCount > 0) {
        chips += "Ask AI references" // i18n-allow: MemoriesDeckCoordinatorTest asserts this English
    }
    if (candidate.lastPlayedAt != null) {
        chips += "Recently revisited" // i18n-allow: MemoriesDeckCoordinatorTest asserts this English
    }
    if (candidate.neoDbSynced) {
        chips += "Synced to NeoDB" // i18n-allow: MemoriesDeckCoordinatorTest asserts this English
    } else if (candidate.hasAlbumReview && candidate.albumRating != null) {
        chips += "NeoDB ready" // i18n-allow: MemoriesDeckCoordinatorTest asserts this English
    }
    return chips
}

internal fun formatDurationSeconds(seconds: Int): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60
    return when {
        hours > 0 -> "%d H %02d Min %02d Sec".format(hours, minutes, secs)
        minutes > 0 -> "%d Min %02d Sec".format(minutes, secs)
        else -> "%d Sec".format(secs)
    }
}

internal fun MemoryTrack.withIndexFallback(index: Int): MemoryTrack = copy(
    stableId = "$stableId:$index",
)
