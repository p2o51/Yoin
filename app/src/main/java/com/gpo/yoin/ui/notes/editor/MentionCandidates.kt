package com.gpo.yoin.ui.notes.editor

import androidx.compose.runtime.Immutable
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMention

/*
 * The @ rows of the notes revamp's caret popup. The editor's @ now opens the Library search as a picker
 * (MentionPicker, YOI-94); these rows remain for the Tips demo, which draws them in its phone, and for the @
 * ranking ([MentionRanking]) whose golden vectors the other ports are tested against.
 */

/** One row of the @ popup: what it inserts, and how it's shown. */
@Immutable
data class MentionCandidate(
    val mention: NoteMention,
    val coverUrl: String?,
    /** The second line's artist (a song's, an album's); null for an artist. */
    val artist: String? = null,
    /** The second line's album (a song's), muted after the artist. */
    val album: String? = null,
    /** Where the row came from: what is playing and recent plays are listed before search results. */
    val source: Source = Source.Search,
) {
    /**
     * In listing order: the song playing, recent plays, the service's search for the words typed, then rows an
     * earlier search offered (kept only while they still match).
     */
    enum class Source { Current, Recent, Search, Seen }
}

/** The @ popup's rows, by kind (songs, albums, artists), in the order shown. */
@Immutable
data class MentionCandidates(
    val tracks: List<MentionCandidate> = emptyList(),
    val albums: List<MentionCandidate> = emptyList(),
    val artists: List<MentionCandidate> = emptyList(),
    /** The kinds in the order they're listed (the best match's kind first once something is typed). */
    val order: List<MentionKind> = DefaultOrder,
) {
    fun of(kind: MentionKind): List<MentionCandidate> = when (kind) {
        MentionKind.Track -> tracks
        MentionKind.Album -> albums
        MentionKind.Artist -> artists
    }

    /** Every row in listing order: what ↑ ↓ walk, and the first is what Enter picks. */
    val all: List<MentionCandidate> get() = order.flatMap(::of)

    val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()

    /** These rows and [other]'s, each item once (the first seen wins, so earlier sources keep their place). */
    fun merge(other: MentionCandidates): MentionCandidates = MentionCandidates(
        tracks = (tracks + other.tracks).distinctBy { it.mention.ref },
        albums = (albums + other.albums).distinctBy { it.mention.ref },
        artists = (artists + other.artists).distinctBy { it.mention.ref },
    )

    companion object {
        // Before [Empty], which reads it as its default.
        val DefaultOrder = listOf(MentionKind.Track, MentionKind.Album, MentionKind.Artist)
        val Empty = MentionCandidates()
    }
}

/** The pool filtered for [query] at once (rows the account already knew drop out when they don't match). */
internal fun mentionRowsWhileSearching(query: String, pool: MentionCandidates, romanizer: MentionRomanizer): MentionCandidates =
    MentionRanking.rank(query, pool.withoutSearchRows(), romanizer).capped()

/** The search's rows for [query], with any row from [pool] that matches better ranked in among them. */
internal fun mentionRowsAfterSearch(
    query: String,
    found: MentionCandidates,
    pool: MentionCandidates,
    romanizer: MentionRomanizer,
): MentionCandidates {
    if (query.isEmpty()) return found
    return MentionRanking.rank(query, found.merge(pool.withoutSearchRows()), romanizer).capped()
}

/** An earlier search's rows: listed after the current search's, and only while they still match. */
private fun MentionCandidates.withoutSearchRows(): MentionCandidates {
    fun List<MentionCandidate>.known() = map {
        if (it.source == MentionCandidate.Source.Search) it.copy(source = MentionCandidate.Source.Seen) else it
    }
    return copy(tracks = tracks.known(), albums = albums.known(), artists = artists.known())
}

private fun MentionCandidates.capped(): MentionCandidates =
    copy(tracks = tracks.take(RowsPerKind), albums = albums.take(RowsPerKind), artists = artists.take(RowsPerKind))

private const val RowsPerKind = 5
