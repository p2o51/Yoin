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

/** The listener's own songs of [gone], a picture that goes for good, on one that stays: they stand on no words any more. */
internal fun InboxPictures.handedOn(gone: InboxImageRow): SongEdits {
    val heir = shown.firstOrNull { it.id != gone.id } ?: return emptyMap()
    val staying = rows.filter { it.id != gone.id }.flatMap { it.songs() }.mapTo(HashSet()) { it.key }
    val own = gone.songs().filter { it.byHand && !it.dismissed && it.key !in staying }
        .map { it.copy(lines = emptyList(), spans = emptyList(), also = emptyList()) }
    return if (own.isEmpty()) emptyMap() else edited(listOf(heir.id)) { _, songs -> own.filter { it.added } + songs + own.filterNot { it.added } }
}
