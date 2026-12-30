package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.local.InboxImageRow

/*
 * The pictures of one Inbox entry and the one list their songs make (YOI-226: several screenshots of one thing are one
 * entry). Each picture is read by itself and keeps what was found on it ([InboxImageRow.songsJson]); the list is made out
 * of those, never kept, so a picture that comes or goes takes nothing apart. What the listener does to a song of the list
 * is done to every copy of it ([ItemSong.copies]).
 */

/** An entry's pictures in their order: the [shown] ones, and in [rows] also those just taken out, till their Undo is over. */
data class InboxPictures(val rows: List<InboxImageRow>) {
    val shown: List<InboxImageRow> = rows.filter { it.takenOutAt == null }

    /** The songs of all of them, each once. */
    val songs: List<ItemSong> by lazy { itemSongs(rows) }

    /** What the pictures [song] is named on say. */
    fun textOf(song: ItemSong): String {
        val on = song.copies.mapTo(HashSet()) { it.picture }
        return shown.filter { it.id in on }.mapNotNull { it.text }.joinToString("\n")
    }
}

/** [song] as the picture [picture] keeps it. [shown]: that picture is there; one just taken out names nothing any more. */
data class SongCopy(val picture: String, val song: ImageSong, val shown: Boolean = true)

/** One song of an entry's list, and its [copies]: a picture that names it, or that it was put on the list from, has one. */
class ItemSong(val song: ImageSong, val copies: List<SongCopy>) {
    val key: String get() = song.key

    fun isKnownAs(key: String): Boolean = this.key == key || copies.any { it.song.key == key }

    /** Where the picture [id] names it. */
    fun placesOn(id: String): List<ImagePlace> = copies.filter { it.shown && it.picture == id }.flatMap { (_, own) ->
        listOf(ImagePlace(own.candidateTitle, own.candidateArtist, own.lines, own.spans)) + own.also
    }
}

/**
 * The songs of the pictures [rows]: first the ones the listener put there, the newest on top; then the ones read, in the
 * order of the pictures and of the lines in them. The same song on two pictures is one row, where it is named first. A
 * picture just taken out has none left but the listener's own.
 */
internal fun itemSongs(rows: List<InboxImageRow>): List<ItemSong> {
    val copies = rows.flatMap { row ->
        val shown = row.takenOutAt == null
        ImageSong.decode(row.songsJson).filter { !it.dismissed && (shown || it.byHand) }.map { SongCopy(row.id, it, shown) }
    }
    val groups = ArrayList<MutableList<SongCopy>>()
    // The listener's own first, then the found ones, so that a likely one finds its row wherever it stands.
    copies.sortedBy { (_, song) -> if (song.added) 0 else if (song.found) 1 else 2 }.forEach { copy ->
        val row = groups.firstOrNull { own -> own.none { it.picture == copy.picture } && own.any { it.song.isOneWith(copy.song) } }
        if (row != null) row += copy else groups += mutableListOf(copy)
    }
    val order = copies.withIndex().associate { (i, copy) -> (copy.picture to copy.song.key) to i }
    fun placeOf(copy: SongCopy) = order.getValue(copy.picture to copy.song.key)
    val taken = HashSet<String>()
    return groups
        .map { own -> own.sortedWith(compareBy({ !it.song.added }, { !it.shown }, ::placeOf)) }
        .sortedWith(compareBy({ !it.first().song.added }, { own -> own.first().song.takeIf { it.added }?.let { -(it.addedAt ?: 0L) } ?: 0L }, { own -> own.minOf(::placeOf) }))
        .map { own ->
            val song = own.map { it.song }.asOne()
            // Two songs read by the same words: each has a name of its own in the list.
            val key = if (taken.add(song.key)) song.key else "${song.key}@${own.first().picture}".also(taken::add)
            ItemSong(song.copy(key = key), own)
        }
}

/** Whether [other], on another picture, is this song: by the same words, unless they turned out to be two; or by what was found. */
private fun ImageSong.isOneWith(other: ImageSong): Boolean = when {
    key == other.key -> answers.none { (id, it) -> it.found && other.answers[id]?.let { o -> o.found && o.mediaId != it.mediaId } == true }
    added -> alsoNamed(other.candidateTitle, other.candidateArtist) || reads(other.query) || oneSongAs(other) && other.found
    other.added -> false
    else -> found && isReadAs(other)
}

/** The first of these copies, with the best there is from every one of them. */
private fun List<ImageSong>.asOne(): ImageSong {
    val first = first()
    if (size == 1) return first
    val lead = firstOrNull { own -> own.answers.values.any { it.fixed } } ?: first
    val told = HashMap<String, ImageMatch>()
    filter { it !== lead && lead.isStill(it) }.forEach { own ->
        own.answers.forEach { (id, answer) -> if (rank(answer) < (told[id] ?: lead.answers[id])?.let(::rank) ?: Int.MAX_VALUE) told[id] = answer }
    }
    return first.like(lead.withAnswers(told))
}

private fun rank(answer: ImageMatch): Int = when {
    answer.fixed -> 0
    answer.saved -> 1
    answer.found -> 2
    answer.mediaId != null -> 3
    else -> 4
}

/** This copy with what [other] is in every account; its words and where they stand are its own. */
internal fun ImageSong.like(other: ImageSong): ImageSong = copy(
    state = other.state,
    profileId = other.profileId,
    provider = other.provider,
    mediaId = other.mediaId,
    title = other.title,
    artist = other.artist,
    album = other.album,
    coverKey = other.coverKey,
    durationSec = other.durationSec,
    saved = other.saved,
    fixed = other.fixed,
    matches = other.matches,
    dismissed = other.dismissed,
)

/**
 * A song just read off a picture, as the entry has it on its other pictures ([others]): put right or kept there, it is that
 * here too, and torn off there it stays away.
 */
internal fun ImageSong.asOn(others: List<ImageSong>): ImageSong {
    if (touched || dismissed) return this
    val same = others.filter { it.key == key || it.found && it.isReadAs(this) }.ifEmpty { return this }
    if (same.all { it.dismissed }) return copy(dismissed = true)
    return same.firstOrNull { !it.dismissed && it.key == key && it.touched }?.let(::like) ?: this
}

/** A new row of a picture that was read before, in another entry ([read]): what it says, and the songs found there. */
internal fun InboxImageRow.readAs(read: InboxImageRow?): InboxImageRow {
    if (read == null || readAt != null) return this
    val songs = ImageSong.decode(read.songsJson).filterNot { it.byHand || it.dismissed }
    return copy(
        textState = read.textState,
        text = read.text,
        linesJson = read.linesJson,
        readAt = read.readAt,
        songsState = read.songsState,
        songsJson = read.songsJson?.let { ImageSong.encode(songs) },
        checkedAt = read.checkedAt,
        namesBy = read.namesBy,
        namesJson = read.namesJson,
    )
}
