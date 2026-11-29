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
import java.util.Locale

/**
 * One of 回响 / Echoes' things as worded on Home's row (and, later, the widget): the label on the shape, the
 * lines under it. Built from the day's [EchoPick]s; the rules that chose and ordered them
 * are :shared's.
 */
data class EchoCard(
    /** Stable across reloads. */
    val key: String,
    val kind: EchoPickKind,
    /** The line above the words: "1 year ago · Review · 8.6", "Released today · Turns 2". */
    val label: String,
    /** On the shape above the cover, like a release kind: "Turns 2", "3 years ago". */
    val band: String,
    /** [label] without its "N years ago" (where a year already heads it): "Review · 8.6", "Played that day". */
    val detail: String,
    /** A note's or review's words; null for the rest. */
    val words: String?,
    /** The song or the album. */
    val title: String,
    /** The artist, then the year / where in the song. */
    val subtitle: String,
    /** `profileId|provider|albumId`, for the cover and the tap. */
    val albumKey: String?,
    val coverKey: String?,
) {
    val album: EchoAlbumRef? get() = EchoAlbumRef.parse(albumKey)

    /** The album to open when it is in the account in use ([activeProfileId]); null otherwise. */
    fun openable(activeProfileId: String?): MediaId? = album?.takeIf { it.profileId == activeProfileId }?.mediaId
}

/** The whole day as worded, for one surface (Home's 回响 row). */
data class EchoesCopy(
    val today: EchoDate,
    /** The day's things in showing order. */
    val cards: List<EchoCard>,
) {
    val isEmpty: Boolean get() = cards.isEmpty()

    companion object {
        fun of(day: EchoesDay, resources: Resources): EchoesCopy {
            val words = EchoesWords(resources)
            return EchoesCopy(today = day.today, cards = day.picks.map(words::card))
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
            val where = w.positionMs?.takeIf { song && it > 0 }?.let(::clock)
            EchoCard(
                key = "w:${w.id}",
                kind = pick.kind,
                label = listOfNotNull(ago(pick.years), kind, w.score?.let(::score)).joinToString(sep),
                band = ago(pick.years),
                detail = listOfNotNull(kind, w.score?.let(::score)).joinToString(sep),
                words = w.text?.trim()?.takeIf { it.isNotEmpty() },
                title = title,
                subtitle = listOfNotNull(w.artist?.takeIf { it.isNotBlank() }, where).joinToString(sep),
                albumKey = w.albumKey,
                coverKey = w.coverKey,
            )
        }
        EchoPickKind.Anniversary -> {
            val a = requireNotNull(pick.anniversary)
            EchoCard(
                key = "a:${a.release.albumKey}",
                kind = pick.kind,
                label = res.getString(R.string.echoes_released_today) + sep + turns(a.years),
                band = turns(a.years),
                detail = turns(a.years),
                words = null,
                title = a.release.albumName,
                subtitle = listOf(a.release.artist, a.release.released.year.toString()).filter { it.isNotBlank() }.joinToString(sep),
                albumKey = a.release.albumKey,
                coverKey = a.release.coverKey,
            )
        }
        EchoPickKind.Listen -> {
            val l = requireNotNull(pick.listen)
            EchoCard(
                key = "l:${l.date.year}:${l.albumKey}",
                kind = pick.kind,
                label = ago(pick.years) + sep + res.getString(R.string.echoes_listened),
                band = ago(pick.years),
                detail = res.getString(R.string.echoes_listened),
                words = null,
                title = l.albumName,
                subtitle = listOf(l.artist, res.getQuantityString(R.plurals.echoes_plays, l.plays, l.plays))
                    .filter { it.isNotBlank() }.joinToString(sep),
                albumKey = l.albumKey,
                coverKey = l.coverKey,
            )
        }
    }

    private fun score(value: Float): String = String.format(Locale.US, "%.1f", Math.round(value * 10.0) / 10.0)

    private fun clock(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }
}
