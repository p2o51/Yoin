package com.gpo.yoin.shared.release

/**
 * One release on an artist's list, for [ExplicitTwins.collapse]: what it shows ([copy]) and what the user has done
 * with it in Yoin: [plays] (this account's plays of its songs) and [rated] (any of its songs rated).
 */
data class TwinCandidate(val copy: AlbumCopy, val plays: Int, val rated: Boolean)

/**
 * Explicit / clean twins (owner 2026-11-27, Apple Music artist pages on the tablet: SZA's "SOS Deluxe: LANA" and
 * "girl, get up." each listed twice). A service lists a release's explicit and clean editions as two albums with
 * their own ids; the artist page shows one row for the pair.
 *
 * [AlbumDuplicates.likelySameRelease] keeps an explicit and a clean copy apart on purpose (two editions, each with
 * its own "E"); this is the narrower rule for a list that should show the release once. Two copies are twins when
 * all of these hold:
 * - one is rated [ContentRating.Explicit] and the other [ContentRating.Clean] (both must say; an unknown rating
 *   is never a twin, so Spotify's simplified album objects never pair);
 * - the same name after [twinName] (as [AlbumDuplicates.normalizedName], without Apple Music's " - Single" /
 *   " - EP" and without a closing "(Clean)", "[Explicit]", "(Clean Version)", "(Edited)" … that only names the
 *   edition). A blank name never matches;
 * - the same release date down to the precision both give, as [AlbumDuplicates] (a date on one copy only doesn't
 *   match);
 * - the same artist, kind and track count, when both know them.
 *
 * The length is not compared: a clean edit can run a few seconds shorter, and artist lists don't carry it.
 *
 * [collapse] keeps one copy of each pair ([prefers]): the one the user rated a song of, else the one they played
 * more, else the one the content preference asks for (explicit unless the user wants clean). The kept copy shows
 * its own "E" (or none), as on every album list.
 */
object ExplicitTwins {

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
        if (!AlbumDuplicates.sameDate(a.releaseDate, b.releaseDate)) return false
        if (a.kind != null && b.kind != null && a.kind != b.kind) return false
        if (a.trackCount != null && b.trackCount != null && a.trackCount != b.trackCount) return false
        return true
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
     * The indices of [releases] to show, in list order, one per twin pair. Each copy pairs with the first later
     * unpaired copy it is a twin of; the kept one ([prefers]) takes the earlier copy's place. A copy without a
     * twin is kept as it is. With no twins the answer is every index.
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
        val kept = ArrayList<Int>(releases.size)
        for (i in releases.indices) {
            val p = partner[i]
            when {
                p == -1 -> kept += i
                p > i -> kept += if (prefers(releases[i], releases[p], preferClean)) i else p
            }
        }
        return kept
    }
}
