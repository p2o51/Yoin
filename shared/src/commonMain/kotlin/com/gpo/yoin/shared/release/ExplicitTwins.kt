package com.gpo.yoin.shared.release

/**
 * One release on an artist's list, for [ExplicitTwins.collapse]: what it shows ([copy]) and what the user has done
 * with it in Yoin: [plays] (this account's plays of its songs) and [rated] (any of its songs rated).
 */
data class TwinCandidate(val copy: AlbumCopy, val plays: Int, val rated: Boolean)

/**
 * Explicit / clean twins (owner 2026-11-27, Apple Music artist pages on the tablet: SZA's "girl, get up." listed
 * twice, explicit and clean). A service lists a release's explicit and clean editions as two albums with
 * their own ids; the artist page shows one row for the pair.
 *
 * [AlbumDuplicates.likelySameRelease] keeps an explicit and a clean copy apart on purpose (two editions, each with
 * its own "E"); this is the narrower rule for a list that should show the release once. Two copies are twins when
 * all of these hold:
 * - one is rated [ContentRating.Explicit] and the other [ContentRating.Clean] (both must say; an unknown rating
 *   is never a twin, so Spotify's simplified album objects never pair). Apple labels its clean editions: in the
 *   survey under [DATE_SLACK_DAYS], 199 of the 200 same-named editions beside an explicit one were "clean" and one
 *   was unrated, so pairing an unrated copy would win little and could hide a different release;
 * - the same name after [twinName] (as [AlbumDuplicates.normalizedName], without Apple Music's " - Single" /
 *   " - EP" and without a closing "(Clean)", "[Explicit]", "(Clean Version)", "(Edited)" … that only names the
 *   edition). A blank name never matches;
 * - the same artist and kind, when both know them;
 * - the same track count when both know it, and then the dates aren't compared (coordinator 2026-11-30: Apple
 *   delivered the clean 42-track "SOS Deluxe: LANA" on 2025-02-08, seven weeks after the explicit one; a clean
 *   copy is often delivered weeks or years later). Different counts are different tracklists, never twins;
 * - when a track count is missing on either side, release dates within [DATE_SLACK_DAYS] days when both copies
 *   give a full day (Apple dates the clean edition a day or two either side of the explicit one: "girl, get up."
 *   is explicit on 2025-12-30 and clean on 2025-12-29), else the same date down to the precision both give, as
 *   [AlbumDuplicates] (a date on one copy only doesn't match).
 *
 * The length is not compared: a clean edit can run a few seconds shorter, and artist lists don't carry it.
 *
 * [collapse] keeps one copy of each pair ([prefers]): the one the user rated a song of, else the one they played
 * more, else the one the content preference asks for (explicit unless the user wants clean). The kept copy shows
 * its own "E" (or none), as on every album list.
 */
object ExplicitTwins {

    /**
     * How many days apart two full release dates of one release's editions may be, when a track count is missing
     * (with both counts known, equal counts pair whatever the dates). Measured on the public iTunes
     * catalogue (2026-11-30, US storefront, eight artists): of 199 explicit / clean pairs with the same name and
     * track count, 171 share the day, 9 are a day apart and 2 two days apart (Apple's storefront / time-zone day
     * boundary); the next ones are 3-7 days (3), weeks (5) or years (9) apart, which are later deliveries or
     * placeholder dates and stay apart.
     */
    const val DATE_SLACK_DAYS = 2

    /** The edition words a closing bracket may hold ("(Clean)", "[Explicit Version]"); compared lower case. */
    private val editionWords = listOf("clean", "explicit", "edited")

    fun areTwins(a: AlbumCopy, b: AlbumCopy): Boolean = areTwins(a, b, twinName(a.name), twinName(b.name))

    private fun areTwins(a: AlbumCopy, b: AlbumCopy, aName: String, bName: String): Boolean {
        val ratings = setOf(a.rating, b.rating)
        if (ratings != setOf(ContentRating.Explicit, ContentRating.Clean)) return false
        if (aName.isEmpty() || aName != bName) return false
        val aArtist = a.artist?.let(AlbumDuplicates::normalizedName)?.takeIf(String::isNotEmpty)
        val bArtist = b.artist?.let(AlbumDuplicates::normalizedName)?.takeIf(String::isNotEmpty)
        if (aArtist != null && bArtist != null && aArtist != bArtist) return false
        if (a.kind != null && b.kind != null && a.kind != b.kind) return false
        val aTracks = a.trackCount
        val bTracks = b.trackCount
        if (aTracks != null && bTracks != null) return aTracks == bTracks
        return twinDates(a.releaseDate, b.releaseDate)
    }

    /**
     * Whether two editions' release dates match: within [DATE_SLACK_DAYS] days when both give a full, valid day
     * ("yyyy-mm-dd"), else [AlbumDuplicates.sameDate] (the same down to the precision both give).
     */
    fun twinDates(a: String?, b: String?): Boolean {
        val x = epochDay(a)
        val y = epochDay(b)
        if (x != null && y != null) return kotlin.math.abs(x - y) <= DATE_SLACK_DAYS
        return AlbumDuplicates.sameDate(a, b)
    }

    /** Days since 1970-01-01 of a full "yyyy-mm-dd" date (a real day, year 1 or later); null for anything else. */
    private fun epochDay(date: String?): Int? {
        val parts = date?.trim()?.split('-') ?: return null
        if (parts.size != 3) return null
        val (y, m, d) = parts.map { it.toIntOrNull() ?: return null }
        if (y < 1 || m !in 1..12 || d < 1 || d > daysIn(y, m)) return null
        // Howard Hinnant's days_from_civil, for years 1 and later.
        val yy = if (m <= 2) y - 1 else y
        val era = yy / 400
        val yoe = yy - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    private fun daysIn(year: Int, month: Int): Int = when (month) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /**
     * [name] as two editions are compared: [AlbumDuplicates.normalizedName], then without a closing " - single" /
     * " - ep" (Apple Music), then without a closing bracket that only names the edition — "(clean)", "[explicit]",
     * "(edited version)": one of [editionWords], optionally followed by " version", in round or square brackets.
     * Each is removed once, and never when nothing would be left.
     */
    fun twinName(name: String): String {
        var n = AlbumDuplicates.normalizedName(name)
        for (suffix in listOf(" - single", " - ep")) {
            if (n.endsWith(suffix) && n.length > suffix.length) {
                n = n.dropLast(suffix.length)
                break
            }
        }
        loop@ for (word in editionWords) {
            for (version in listOf("", " version")) {
                for ((open, close) in listOf('(' to ')', '[' to ']')) {
                    val suffix = " $open$word$version$close"
                    if (n.endsWith(suffix) && n.length > suffix.length) {
                        n = n.dropLast(suffix.length)
                        break@loop
                    }
                }
            }
        }
        return n
    }

    /**
     * Whether [a] is kept over its twin [b]: the one with a rated song, else the more played, else the one rated
     * as the user prefers ([preferClean]: clean, else explicit).
     */
    fun prefers(a: TwinCandidate, b: TwinCandidate, preferClean: Boolean): Boolean {
        if (a.rated != b.rated) return a.rated
        if (a.plays != b.plays) return a.plays > b.plays
        val wanted = if (preferClean) ContentRating.Clean else ContentRating.Explicit
        return a.copy.rating == wanted
    }

    /**
     * The indices of [releases] to show, in list order (ascending), one per twin pair. Each copy pairs with the
     * first later unpaired copy it is a twin of; the kept one ([prefers]) stays in its own place, so a list sorted
     * by date stays sorted (coordinator 2026-11-30: the explicit 42-track "SOS Deluxe: LANA", 2024-12-20, sat in
     * the clean copy's 2025 slot and put a 2024 row above 2025's). A copy without a twin is kept as it is. With no
     * twins the answer is every index.
     */
    fun collapse(releases: List<TwinCandidate>, preferClean: Boolean): List<Int> {
        val names = releases.map { twinName(it.copy.name) }
        val partner = IntArray(releases.size) { -1 }
        for (i in releases.indices) {
            if (partner[i] != -1 || releases[i].copy.rating == null) continue
            for (j in i + 1 until releases.size) {
                if (partner[j] != -1) continue
                if (areTwins(releases[i].copy, releases[j].copy, names[i], names[j])) {
                    partner[i] = j
                    partner[j] = i
                    break
                }
            }
        }
        return releases.indices.filter { i ->
            val p = partner[i]
            if (p == -1) return@filter true
            val first = minOf(i, p)
            val second = maxOf(i, p)
            i == if (prefers(releases[first], releases[second], preferClean)) first else second
        }
    }
}
