package com.gpo.yoin.ui.echoes

import android.content.res.Resources
import com.gpo.yoin.R
import com.gpo.yoin.data.echoes.EchoAlbumRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoPick
import com.gpo.yoin.shared.echoes.EchoPickKind
import com.gpo.yoin.shared.echoes.EchoWritingKind
import com.gpo.yoin.shared.echoes.EchoesDay
import com.gpo.yoin.shared.echoes.EchoesHomeMode
import com.gpo.yoin.shared.echoes.YoinEchoes
import java.util.Locale

/**
 * One of 回响 / Echoes' things as worded on Home (and, later, the widget): on the row, the label on the shape and
 * the two lines under it; on a big card, its eyebrow, title, byline, words and footer. Built from the day's
 * [EchoPick]s; the rules that chose, ordered and split them are :shared's.
 */
data class EchoCard(
    /** Stable across reloads. */
    val key: String,
    val kind: EchoPickKind,
    /** One line for TalkBack and the widget: "1 year ago · Review · 8.6", "Released today · Turns 2". */
    val label: String,
    /** On the shape above the cover, like a release kind: "Turns 2", "3 years ago". */
    val band: String,
    /** [label] without its "N years ago": "Review · 8.6", "Played that day". */
    val detail: String,
    /** A note's or review's words; null for the rest. */
    val words: String?,
    /** The song or the album. */
    val title: String,
    /** The row's line under the title: "Review · Weyes Blood", "Halsey · 2024", "12 plays that day". */
    val subtitle: String,
    /** A big card's line over the title: "A year ago today · you wrote". */
    val eyebrow: String,
    /** A big card's line under the title: the artist, then the album for a song ("Clairo · Charm"). */
    val byline: String,
    /** A big card's footer: "Note · 2025". */
    val footer: String,
    /** A writing's score (merged into a note or review the same day, or a score on its own), 0–10. */
    val score: Float?,
    /** About a song (its note or score): the song's Circle, not the album's Bun. */
    val song: Boolean,
    /** `profileId|provider|songId` of a song's note or score: the album page brings that song into view. */
    val songKey: String?,
    /** `profileId|provider|albumId`, for the cover and the tap. */
    val albumKey: String?,
    val coverKey: String?,
    /** The artist and the album on their own, for the card's menu. */
    val artist: String? = null,
    val albumName: String? = null,
) {
    val album: EchoAlbumRef? get() = EchoAlbumRef.parse(albumKey)

    /** The album to open when it is in the account in use ([activeProfileId]); null otherwise. */
    fun openable(activeProfileId: String?): MediaId? = album?.takeIf { it.profileId == activeProfileId }?.mediaId

    /** The song a writing is about, as the album page's song id (its scrapbook brings it into view). */
    val songId: MediaId? get() = EchoAlbumRef.parse(songKey)?.mediaId

    /** A writing (a note, a review, a score): it opens on the album's scrapbook page. */
    val written: Boolean get() = kind == EchoPickKind.Writing
}

/**
 * The whole day as worded for Home's 回响: the big cards (the day's notes and reviews with words, in showing
 * order) and the row of the rest, as :shared's [YoinEchoes.home] split them.
 */
data class EchoesCopy(
    val today: EchoDate,
    /** The day, for [mode] (Rediscover's fallback is the platform's). */
    val day: EchoesDay,
    /** The big cards, in showing order: a pager when there are several. */
    val cards: List<EchoCard>,
    /** The rest of the day, in showing order. */
    val row: List<EchoCard>,
) {
    val isEmpty: Boolean get() = cards.isEmpty() && row.isEmpty()

    /** Every card, big ones first. */
    val all: List<EchoCard> get() = cards + row

    /** The layout Home takes with [fallbackCount] Rediscover picks to fall back on. */
    fun mode(fallbackCount: Int): EchoesHomeMode = YoinEchoes.home(day, YoinEchoes.HOME_MAX_CARDS, fallbackCount).mode

    companion object {
        fun of(day: EchoesDay, resources: Resources): EchoesCopy {
            val words = EchoesWords(resources)
            val home = YoinEchoes.home(day, YoinEchoes.HOME_MAX_CARDS, 0)
            return EchoesCopy(
                today = day.today,
                day = day,
                cards = home.cards.map(words::card),
                row = home.row.map(words::card),
            )
        }
    }
}

private class EchoesWords(private val res: Resources) {
    private val sep = " · "

    private fun ago(years: Int) = res.getQuantityString(R.plurals.echoes_years_ago, years, years)

    private fun turns(years: Int) = res.getQuantityString(R.plurals.echoes_anniversary, years, years)

    fun card(pick: EchoPick): EchoCard = when (pick.kind) {
        EchoPickKind.Writing -> {
            val w = requireNotNull(pick.writing)
            val kind = when (w.kind) {
                EchoWritingKind.Review -> res.getString(R.string.echoes_kind_review)
                EchoWritingKind.AlbumNote, EchoWritingKind.SongNote -> res.getString(R.string.echoes_kind_note)
                EchoWritingKind.AlbumRating, EchoWritingKind.TrackRating -> res.getString(R.string.echoes_kind_rating)
            }
            val song = w.kind == EchoWritingKind.SongNote || w.kind == EchoWritingKind.TrackRating
            val title = (if (song) w.trackTitle else null)?.takeIf { it.isNotBlank() } ?: w.albumName.orEmpty()
            val artist = w.artist?.takeIf { it.isNotBlank() }
            val album = w.albumName?.takeIf { song && it.isNotBlank() && it != title }
            EchoCard(
                key = "w:${w.id}",
                kind = pick.kind,
                label = listOfNotNull(ago(pick.years), kind, w.score?.let(::score)).joinToString(sep),
                band = ago(pick.years),
                detail = listOfNotNull(kind, w.score?.let(::score)).joinToString(sep),
                words = w.text?.trim()?.takeIf { it.isNotEmpty() },
                title = title,
                subtitle = listOfNotNull(kind, artist).joinToString(sep),
                eyebrow = res.getQuantityString(R.plurals.echoes_card_eyebrow, pick.years, pick.years),
                byline = listOfNotNull(artist, album).joinToString(sep),
                footer = res.getString(R.string.echoes_card_footer, kind, w.date.year),
                score = w.score,
                song = song,
                songKey = w.songKey,
                albumKey = w.albumKey,
                coverKey = w.coverKey,
                artist = artist,
                albumName = w.albumName?.takeIf { it.isNotBlank() },
            )
        }
        EchoPickKind.Anniversary -> {
            val a = requireNotNull(pick.anniversary)
            val byline = listOf(a.release.artist, a.release.released.year.toString()).filter { it.isNotBlank() }
                .joinToString(sep)
            EchoCard(
                key = "a:${a.release.albumKey}",
                kind = pick.kind,
                label = res.getString(R.string.echoes_released_today) + sep + turns(a.years),
                band = turns(a.years),
                detail = turns(a.years),
                words = null,
                title = a.release.albumName,
                subtitle = byline,
                eyebrow = res.getString(R.string.echoes_released_today),
                byline = byline,
                footer = turns(a.years),
                score = null,
                song = false,
                songKey = null,
                albumKey = a.release.albumKey,
                coverKey = a.release.coverKey,
                artist = a.release.artist,
                albumName = a.release.albumName,
            )
        }
        EchoPickKind.Listen -> {
            val l = requireNotNull(pick.listen)
            val plays = res.getQuantityString(R.plurals.echoes_plays, l.plays, l.plays)
            EchoCard(
                key = "l:${l.date.year}:${l.albumKey}",
                kind = pick.kind,
                label = ago(pick.years) + sep + res.getString(R.string.echoes_listened),
                band = ago(pick.years),
                detail = res.getString(R.string.echoes_listened),
                words = null,
                title = l.albumName,
                subtitle = plays,
                eyebrow = res.getString(R.string.echoes_listened),
                byline = l.artist,
                footer = plays,
                score = null,
                song = false,
                songKey = null,
                albumKey = l.albumKey,
                coverKey = l.coverKey,
                artist = l.artist,
                albumName = l.albumName,
            )
        }
    }

    private fun score(value: Float): String = String.format(Locale.US, "%.1f", Math.round(value * 10.0) / 10.0)
}
