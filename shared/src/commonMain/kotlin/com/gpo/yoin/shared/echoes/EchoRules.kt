package com.gpo.yoin.shared.echoes

/*
 * The rules behind 回响 / Echoes ([YoinEchoes] is the facade; golden echoes.json pins every one):
 *
 * - Month-day matching: a date echoes on today when it has today's month and day in an earlier year. February 29
 *   echoes on February 29 in a leap year and on February 28 in a common year (it has no day of its own there);
 *   February 28 echoes only on February 28.
 * - Anniversaries: today's year minus the release's, every year from 1 (not only round numbers).
 * - Writings: a song's score merges into a note on that song written the same day, an album's score into the
 *   same day's review or album note (the score shows beside the words); within a year the kinds rank review,
 *   album note, song note, album score, song score, and the later writing of one kind comes first.
 * - A past year with nothing written shows what was played that day instead: the album played most (then the
 *   one played last).
 * - Releases are one per album name and artist (the same album saved in two accounts shows once: the first
 *   given wins, so the platform lists the account in use first). Round anniversaries rank first: tens, then
 *   fives, then the rest; then the older, then by name.
 * - Showing order ([EchoesDay.picks]): the newest two years' best writings, then the top anniversary, then the
 *   other years' best writings and the other anniversaries in turn, then the listened days, then each year's
 *   other writings.
 * - A day with nothing at all looks ahead: the next anniversary in the library (soonest, then by rank).
 * - Home ([home], owner 2026-11-30): every note and review with words is a big card (up to a cap, in showing
 *   order; several make a pager); the rest of the day is the row under them. Nothing written: the row alone.
 *   Nothing at all: the platform's Rediscover picks fill the row, and without those the section hides.
 */
internal object EchoRules {

    fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    fun daysInMonth(year: Int, month: Int): Int = when (month) {
        2 -> if (isLeapYear(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** The day [month]-[day] falls on in [year]: February 29 is February 28 in a common year. */
    fun observedOn(month: Int, day: Int, year: Int): EchoDate =
        if (month == 2 && day == 29 && !isLeapYear(year)) EchoDate(year, 2, 28) else EchoDate(year, month, day)

    /** [date] is on today's month-day ([observedOn]) in an earlier year. */
    fun onThisDay(date: EchoDate, today: EchoDate): Boolean {
        if (date.year >= today.year) return false
        val observed = observedOn(date.month, date.day, today.year)
        return observed.month == today.month && observed.day == today.day
    }

    /** The month-days whose dates echo on [today] (year = today's): today's own, and Feb 29 on a common Feb 28. */
    fun queryDays(today: EchoDate): List<EchoDate> = buildList {
        add(EchoDate(today.year, today.month, today.day))
        if (today.month == 2 && today.day == 28 && !isLeapYear(today.year)) add(EchoDate(today.year, 2, 29))
    }

    fun anniversaryYears(released: EchoDate, today: EchoDate): Int = today.year - released.year

    /** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's days_from_civil). */
    fun epochDay(date: EchoDate): Long {
        val y = (if (date.month <= 2) date.year - 1 else date.year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val m = date.month.toLong()
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + date.day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    fun daysBetween(from: EchoDate, to: EchoDate): Int = (epochDay(to) - epochDay(from)).toInt()

    /** Round anniversaries first: 0 for tens, 1 for fives, 2 for the rest. */
    fun tier(years: Int): Int = when {
        years % 10 == 0 -> 0
        years % 5 == 0 -> 1
        else -> 2
    }

    private val anniversaryOrder: Comparator<EchoAnniversary> =
        compareBy<EchoAnniversary> { tier(it.years) }
            .thenByDescending { it.years }
            .thenBy { it.release.albumName.lowercase() }
            .thenBy { it.release.albumKey }

    private val writingOrder: Comparator<EchoWriting> =
        compareBy<EchoWriting> { it.kind.ordinal }
            .thenByDescending { it.at }
            .thenBy { it.id }

    private fun albumIdentity(release: EchoRelease): String =
        release.albumName.trim().lowercase() + "\u0000" + release.artist.trim().lowercase()

    /** Today's anniversaries from [releases] (any days: only today's take part), one per album, ranked. */
    fun anniversaries(today: EchoDate, releases: List<EchoRelease>): List<EchoAnniversary> {
        val seen = HashSet<String>()
        return releases
            .filter { onThisDay(it.released, today) && seen.add(albumIdentity(it)) }
            .map { EchoAnniversary(it, anniversaryYears(it.released, today)) }
            .sortedWith(anniversaryOrder)
    }

    /** One year's writings with scores merged into the words they go with, ranked. */
    fun mergeYear(writings: List<EchoWriting>): List<EchoWriting> {
        val out = writings.toMutableList()
        fun absorb(rating: EchoWritingKind, into: Set<EchoWritingKind>, key: (EchoWriting) -> String?) {
            for (score in writings.filter { it.kind == rating }) {
                val k = key(score) ?: continue
                val target = out.filter { it.kind in into && key(it) == k && it.score == null }
                    .minWithOrNull(writingOrder) ?: continue
                out[out.indexOf(target)] = target.copy(score = score.score)
                out.remove(score)
            }
        }
        absorb(EchoWritingKind.TrackRating, setOf(EchoWritingKind.SongNote)) { it.songKey }
        absorb(EchoWritingKind.AlbumRating, setOf(EchoWritingKind.Review, EchoWritingKind.AlbumNote)) { it.albumKey }
        return out.sortedWith(writingOrder)
    }

    private val listenOrder: Comparator<EchoListen> =
        compareByDescending<EchoListen> { it.plays }
            .thenByDescending { it.lastAt }
            .thenBy { it.albumKey }

    fun day(
        today: EchoDate,
        writings: List<EchoWriting>,
        releases: List<EchoRelease>,
        listens: List<EchoListen>,
    ): EchoesDay {
        val written = writings.filter { onThisDay(it.date, today) }.groupBy { it.date.year }
        val played = listens.filter { onThisDay(it.date, today) && it.plays > 0 }.groupBy { it.date.year }
        val years = (written.keys + played.keys).sortedDescending().map { year ->
            val mine = written[year]?.let(::mergeYear).orEmpty()
            EchoYear(
                year = year,
                yearsAgo = today.year - year,
                writings = mine,
                listen = if (mine.isEmpty()) played[year]?.minWithOrNull(listenOrder) else null,
            )
        }
        val anniversaries = anniversaries(today, releases)
        val picks = picks(years, anniversaries)
        return EchoesDay(
            today = today,
            years = years,
            anniversaries = anniversaries,
            picks = picks,
            upcoming = if (picks.isEmpty()) upcoming(today, releases) else null,
        )
    }

    fun picks(years: List<EchoYear>, anniversaries: List<EchoAnniversary>): List<EchoPick> {
        val writingYears = years.filter { it.writings.isNotEmpty() }
        val tops = writingYears.map { EchoPick(EchoPickKind.Writing, it.yearsAgo, writing = it.writings.first()) }
        val dates = anniversaries.map { EchoPick(EchoPickKind.Anniversary, it.years, anniversary = it) }
        val out = ArrayList<EchoPick>()
        out += tops.take(2)
        val restTops = tops.drop(2).iterator()
        val restDates = dates.iterator()
        while (restTops.hasNext() || restDates.hasNext()) {
            if (restDates.hasNext()) out += restDates.next()
            if (restTops.hasNext()) out += restTops.next()
        }
        years.forEach { year ->
            year.listen?.let { out += EchoPick(EchoPickKind.Listen, year.yearsAgo, listen = it) }
        }
        writingYears.forEach { year ->
            year.writings.drop(1).forEach { out += EchoPick(EchoPickKind.Writing, year.yearsAgo, writing = it) }
        }
        return out
    }

    /** The soonest anniversary after [today] among [releases] (each at least a year old by then). */
    fun upcoming(today: EchoDate, releases: List<EchoRelease>): EchoUpcoming? {
        val seen = HashSet<String>()
        return releases.mapNotNull { release ->
            if (release.released.year > today.year || !seen.add(albumIdentity(release))) return@mapNotNull null
            var year = today.year
            var on = observedOn(release.released.month, release.released.day, year)
            while (daysBetween(today, on) <= 0 || year - release.released.year < 1) {
                year += 1
                on = observedOn(release.released.month, release.released.day, year)
            }
            EchoUpcoming(release, on, year - release.released.year, daysBetween(today, on))
        }.minWithOrNull(
            compareBy<EchoUpcoming> { it.daysAway }
                .thenBy { tier(it.years) }
                .thenByDescending { it.years }
                .thenBy { it.release.albumName.lowercase() }
                .thenBy { it.release.albumKey },
        )
    }

    /** A writing that gets a big card: a review or a note, with words. Scores alone stay in the row. */
    fun isWritten(pick: EchoPick): Boolean {
        val w = pick.writing ?: return false
        if (pick.kind != EchoPickKind.Writing) return false
        val worded = w.kind == EchoWritingKind.Review || w.kind == EchoWritingKind.AlbumNote || w.kind == EchoWritingKind.SongNote
        return worded && !w.text.isNullOrBlank()
    }

    /** Cap on big cards when a day has no written notes/reviews (1–3 carousel; 4+ splits 3 cards + row). */
    internal const val UNWRITTEN_MAX_CARDS: Int = 3

    fun home(day: EchoesDay, maxCards: Int, fallbackCount: Int): EchoesHome {
        val cap = maxCards.coerceAtLeast(0)
        val writtenIndices = day.picks.indices.filter { isWritten(day.picks[it]) }
        val carded = if (writtenIndices.isNotEmpty()) {
            writtenIndices.take(cap).toSet()
        } else {
            val unwrittenCap = minOf(cap, UNWRITTEN_MAX_CARDS)
            day.picks.indices.take(unwrittenCap).toSet()
        }
        val cards = carded.map { day.picks[it] }
        val row = day.picks.filterIndexed { i, _ -> i !in carded }
        val mode = when {
            cards.isNotEmpty() -> EchoesHomeMode.Cards
            row.isNotEmpty() -> EchoesHomeMode.Row
            fallbackCount > 0 -> EchoesHomeMode.Fallback
            else -> EchoesHomeMode.Hidden
        }
        return EchoesHome(mode, cards, row)
    }
}
