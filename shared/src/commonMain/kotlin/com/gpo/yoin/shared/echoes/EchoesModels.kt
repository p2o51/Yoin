package com.gpo.yoin.shared.echoes

import kotlinx.serialization.Serializable

/*
 * 回响 / Echoes (owner 2026-11-29, proposal 1128 ①): on this month-day, what the listener wrote in every past
 * year (notes, reviews, scores), the albums in their library released on this day (an anniversary every year,
 * not only round ones), and — for a past year with nothing written — what they listened to that day. Every
 * input is local: the platforms turn their own rows (Android Room, iOS's disk caches, HarmonyOS's stores) into
 * these plain values, with each timestamp already turned into a date in the device's time zone. The rules
 * ([YoinEchoes]) are the same on every platform: golden echoes.json.
 */

/** A calendar date in the device's own time zone. [month] 1–12, [day] 1–31. */
@Serializable
data class EchoDate(val year: Int, val month: Int, val day: Int)

/** What kind of writing an [EchoWriting] is; the declaration order is the rank within one year (first wins). */
@Serializable
enum class EchoWritingKind {
    /** An album review: the longest and most considered thing the listener writes. */
    Review,
    AlbumNote,
    SongNote,
    AlbumRating,
    TrackRating,
}

/** One thing the listener wrote or scored, on [date]. */
@Serializable
data class EchoWriting(
    /** Stable across reloads (the ledger's entry id). */
    val id: String,
    val kind: EchoWritingKind,
    val date: EchoDate,
    /** When, in epoch ms: orders two writings of one kind on one day (the later first). */
    val at: Long,
    /** The album it is about (the ledger's `profileId|provider|albumId`); null when Yoin never learned it. */
    val albumKey: String?,
    val albumName: String?,
    val artist: String?,
    /** The cover's storage key, when known. */
    val coverKey: String?,
    /** A song note's or song score's song (`profileId|provider|songId`): what merges a song's score into its note. */
    val songKey: String?,
    val trackTitle: String?,
    /** A note's or review's words. */
    val text: String?,
    /** A score, 0–10: a rating's own, or — merged — the same day's score of what a note or review is about. */
    val score: Float?,
    /** Where in the song a note was written (ms). */
    val positionMs: Long?,
)

/** An album in the listener's library and the day it was released (only day-precise dates take part). */
@Serializable
data class EchoRelease(
    /** `profileId|provider|albumId`. */
    val albumKey: String,
    val albumName: String,
    val artist: String,
    val coverKey: String?,
    val released: EchoDate,
)

/** What the listener played on [date]: one album's plays that day (the platform sums its play history). */
@Serializable
data class EchoListen(
    val date: EchoDate,
    val albumKey: String,
    val albumName: String,
    val artist: String,
    val coverKey: String?,
    /** Plays of the album's songs that day. */
    val plays: Int,
    /** The day's last play of it (epoch ms). */
    val lastAt: Long,
)

/** One past year on this month-day: its writings (best first), or — with none — what was played that day. */
@Serializable
data class EchoYear(
    val year: Int,
    val yearsAgo: Int,
    val writings: List<EchoWriting>,
    /** Only when [writings] is empty: the day's most played album. */
    val listen: EchoListen?,
)

/** An album released on this month-day, [years] years ago (1 and up). */
@Serializable
data class EchoAnniversary(val release: EchoRelease, val years: Int)

/** The next anniversary after a day with nothing (the empty state's "next up"). */
@Serializable
data class EchoUpcoming(
    val release: EchoRelease,
    /** The day it falls on (Feb 29 releases fall on Feb 28 in a common year). */
    val on: EchoDate,
    val years: Int,
    /** Days from today, 1 and up. */
    val daysAway: Int,
)

/** Which of a day's things an [EchoPick] is. */
@Serializable
enum class EchoPickKind { Writing, Anniversary, Listen }

/**
 * One of the day's things, in the order every surface shows them ([EchoesDay.picks]): Home's row shows them all;
 * a small widget would show the first. Exactly one of [writing], [anniversary], [listen] is
 * set, as [kind] says.
 */
@Serializable
data class EchoPick(
    val kind: EchoPickKind,
    /** Years back (writings and listens) or the anniversary (releases): the number every label shows. */
    val years: Int,
    val writing: EchoWriting? = null,
    val anniversary: EchoAnniversary? = null,
    val listen: EchoListen? = null,
) {
    /** The album it opens; null for a writing whose album is unknown. */
    val albumKey: String?
        get() = writing?.albumKey ?: anniversary?.release?.albumKey ?: listen?.albumKey
}

/** Everything 回响 shows for [today]. */
@Serializable
data class EchoesDay(
    val today: EchoDate,
    /** Past years with something on this day, the most recent first. */
    val years: List<EchoYear>,
    /** Albums released on this day, ranked (round anniversaries first). */
    val anniversaries: List<EchoAnniversary>,
    /** The day's things in showing order. */
    val picks: List<EchoPick>,
    /** Only when [picks] is empty: the next anniversary to look forward to, if the library has any. */
    val upcoming: EchoUpcoming?,
) {
    val isEmpty: Boolean get() = picks.isEmpty()
}

/**
 * Which of its layouts Home's 回响 takes on a day (owner 2026-11-30, direction A; [EchoesHome]):
 * [Cards] a big card for each written echo (a pager when there are several) over a row of the rest;
 * [Row] only the row (nothing written on this day in past years: anniversaries, listened days, scores);
 * [Fallback] nothing on this day at all, so the row shows the platform's Rediscover picks under 回响's title;
 * [Hidden] not even those: the section stays out of the feed.
 */
@Serializable
enum class EchoesHomeMode { Cards, Row, Fallback, Hidden }

/** Home's 回响 for one day: its [mode], the big cards' picks and the row's, each in showing order. */
@Serializable
data class EchoesHome(
    val mode: EchoesHomeMode,
    /** The big cards (the pager's pages): the day's notes and reviews with words, at most the cap given. */
    val cards: List<EchoPick>,
    /** Everything else of the day: anniversaries, listened days, scores, writings past the cap. */
    val row: List<EchoPick>,
)
