package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.shared.inbox.image.OcrText

/*
 * What is done to an entry's list ([InboxPictures.songs]), as it is written to its pictures: each of these answers the
 * songs of the pictures that change, by picture. A song on several pictures changes on all of them.
 */

internal typealias SongEdits = Map<String, List<ImageSong>>

private fun InboxImageRow.songs(): List<ImageSong> = ImageSong.decode(songsJson)

private fun InboxPictures.edited(on: Collection<String>, change: (InboxImageRow, List<ImageSong>) -> List<ImageSong>): SongEdits =
    rows.filter { it.id in on }.associate { it.id to change(it, it.songs()) }

/** [row] as [now]: every copy of it, its own words and places kept. */
internal fun InboxPictures.changed(row: ItemSong, now: ImageSong): SongEdits {
    val keys = row.copies.associate { it.picture to it.song.key }
    return edited(keys.keys) { picture, songs -> songs.map { if (it.key == keys[picture.id]) it.like(now) else it } }
}

/**
 * [song] on top of the list, from the words on each picture of [on] (typed ones stand on none: any picture will do). The
 * same words thrown out before are wanted after all.
 */
internal fun InboxPictures.put(song: ImageSong, on: Map<String, List<ImageSpan>>): SongEdits =
    edited(on.keys) { picture, songs ->
        val spans = on.getValue(picture.id)
        listOf(song.copy(spans = spans, lines = spans.map { it.line }.distinct())) + songs.filterNot { it.key == song.key }
    }

/** A song torn off, as it was: what brings it back. */
class TornOff internal constructor(internal val copies: List<SongCopy>)

/**
 * [torn] brought back. A picture may have been read again since, or its reading cleared, and what was torn off isn't kept
 * then: a song the listener had a hand in comes back all the same, in the lines as they are now.
 */
internal fun InboxPictures.putBack(torn: TornOff): SongEdits {
    val was = torn.copies.associate { it.picture to it.song }
    return edited(was.keys) { picture, songs ->
        val song = was.getValue(picture.id)
        when {
            songs.any { it.key == song.key } -> songs.map { if (it.key == song.key) it.copy(dismissed = false) else it }
            song.added -> listOf(song.readAgain(OcrText.decode(picture.linesJson))) + songs
            song.byHand || song.touched -> songs + song.copy(also = emptyList())
            else -> songs
        }.takenIn()
    }
}

/**
 * [row], put on the list just now, is [there], which is on it: that one is left alone, named also where [row]'s words stand.
 */
internal fun InboxPictures.joined(row: ItemSong, there: ItemSong): SongEdits = edited(row.copies.map { it.picture }) { picture, songs ->
    val own = row.copies.first { it.picture == picture.id }.song
    val twin = there.copies.firstOrNull { it.picture == picture.id }?.song?.key
    val rest = songs.filterNot { it.key == own.key }
    when {
        twin != null -> rest.map { if (it.key == twin) it.alsoAt(own) else it }
        own.lines.isEmpty() -> rest
        else -> rest + there.copies.first().song.copy(lines = own.lines, spans = own.spans, also = emptyList())
    }
}

/**
 * The listener's own songs of [gone], a picture that goes for good, on one that stays: they stand on no words any more. One
 * torn off there before is wanted after all.
 */
internal fun InboxPictures.handedOn(gone: InboxImageRow): SongEdits {
    val heir = shown.firstOrNull { it.id != gone.id } ?: return emptyMap()
    val staying = rows.filter { it.id != gone.id }.flatMap { it.songs() }.filterNot { it.dismissed }.mapTo(HashSet()) { it.key }
    val own = gone.songs().filter { it.byHand && !it.dismissed && it.key !in staying }
        .map { it.copy(lines = emptyList(), spans = emptyList(), also = emptyList()) }
    if (own.isEmpty()) return emptyMap()
    val keys = own.mapTo(HashSet()) { it.key }
    return edited(listOf(heir.id)) { _, songs -> own.filter { it.added } + songs.filterNot { it.key in keys } + own.filterNot { it.added } }
}

/** What a text's songs did to the list: the [edits], the songs [there] already, and the ones read that they [took] in. */
internal class ArrivedSongs(val edits: SongEdits, val new: List<String>, val there: List<String>, val took: List<SongCopy>)

/**
 * The [songs] of the text [from] on the list, together and in their order: the ones of it that are there stay as they are,
 * the ones it doesn't name any more go. One the listener put there or had a hand in before isn't doubled; one Yoin read
 * off a picture by itself is taken in, so the text's songs stand together. [on]: the picture they go with.
 */
internal fun InboxPictures.arrived(from: String, songs: List<ImageSong>, at: Long, on: String?): ArrivedSongs {
    val home = rows.firstOrNull { row -> row.songs().any { it.from == from } }
        ?: shown.firstOrNull { it.id == on } ?: shown.firstOrNull() ?: return ArrivedSongs(emptyMap(), emptyList(), emptyList(), emptyList())
    val own = home.songs().filter { it.from == from }.associateBy { it.key }
    val others = this.songs.filter { it.song.from != from }
    val new = ArrayList<String>()
    val there = ArrayList<String>()
    val now = songs.distinctBy { it.key }.mapNotNull { song ->
        own[song.key]?.let { return@mapNotNull it.copy(dismissed = false) }
        val before = others.firstOrNull { it.isKnownAs(song.key) || it.song.reads(song.query) }
        if (before != null && (before.song.byHand || before.song.touched)) {
            there += before.key
            null
        } else {
            new += song.key
            song.copy(from = from, addedAt = at)
        }
    }
    val keys = now.mapTo(HashSet()) { it.key }
    val rest = home.songs().filter { it.from != from && it.key !in keys }
    val list = (now + rest).takenIn().map { if (it.key in new) it.foundOnly() else it }
    val left = list.mapTo(HashSet()) { it.key }
    val took = rest.filter { it.key !in left }.map { SongCopy(home.id, it) }
    val elsewhere = edited(rows.filter { row -> row.id != home.id && row.songs().any { it.from == from } }.map { it.id }) { _, all ->
        all.filter { it.from != from || it.key in keys }
    }
    return ArrivedSongs(elsewhere + (home.id to list), new, there, took)
}

/** The songs of the text [from] gone again, and the ones they [took] in back. */
internal fun InboxPictures.withoutText(from: String, took: List<SongCopy>): SongEdits =
    edited(rows.map { it.id }) { picture, songs ->
        val stay = songs.filter { it.from != from }
        val keys = stay.mapTo(HashSet()) { it.key }
        stay + took.filter { it.picture == picture.id && keys.add(it.song.key) }.map { it.song }
    }

/** [row], of a text that came just now, turned out to be [read], a song Yoin read by itself: it is [now], and takes that in. */
internal fun InboxPictures.tookIn(row: ItemSong, read: ItemSong, now: ImageSong): SongEdits {
    val twins = read.copies.associate { it.picture to it.song }
    return edited(row.copies.map { it.picture }) { picture, songs ->
        val own = row.copies.first { it.picture == picture.id }.song.key
        val twin = twins[picture.id]
        songs.filterNot { it.key == twin?.key }.map { if (it.key == own) it.like(now).let { mine -> twin?.let(mine::alsoAt) ?: mine } else it }
    }
}
