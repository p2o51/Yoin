package com.gpo.yoin.shared.transfer

import com.gpo.yoin.shared.data.lyrics.normalizeNfd
import com.gpo.yoin.shared.data.lyrics.normalizeNfkc
import com.gpo.yoin.shared.data.lyrics.traditionalToSimplified
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * Port of Android's data/transfer/TrackMatcher (docs/playlist-transfer.md §4). Android scores its
 * `Track`; the iOS app hands the matcher [MatchTrack]s, the few fields it reads. Same weights, floors,
 * tolerances and patterns.
 */

/** A track as the matcher sees it. [id] is `provider:rawId`; [artist] may credit several ("A, B", "A & B"). */
data class MatchTrack(
    val id: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationSec: Int?,
    val isrc: String?,
)

/**
 * Decides which of another service's tracks is a playlist's track. Pure: no service calls, so the rules
 * are unit-tested on their own.
 *
 * A candidate is scored on title, artist and duration. Title and artist are compared after
 * [normalizeTitle] / [normalizeArtist] (case, width, accents, "feat." credits and "Remastered" tags fall
 * away; CJK stays). Duration within [DURATION_TOLERANCE_SEC] counts in full; beyond [DURATION_REJECT_SEC]
 * the candidate is a different recording.
 */
object TrackMatcher {
    const val DURATION_TOLERANCE_SEC = 3
    const val DURATION_REJECT_SEC = 10

    /** A score at or above this, inside the duration tolerance, is a match. */
    const val MATCH_SCORE = 0.85

    /** Below [MATCH_SCORE] but at or above this: shown as unsure, not added. */
    const val AMBIGUOUS_SCORE = 0.65

    private const val TITLE_WEIGHT = 0.5
    private const val ARTIST_WEIGHT = 0.35
    private const val DURATION_WEIGHT = 0.15
    private const val TITLE_FLOOR = 0.6
    private const val ARTIST_FLOOR = 0.5

    /** [source]'s best counterpart among [candidates] from a title search. */
    fun choose(source: MatchTrack, candidates: List<MatchTrack>): MatchDecision {
        val scored = candidates
            .map { it to score(source, it) }
            .filter { (_, score) -> score > 0.0 }
            .sortedWith(
                compareByDescending<Pair<MatchTrack, Double>> { it.second }
                    .thenBy { durationGap(source, it.first) ?: Int.MAX_VALUE },
            )
        val best = scored.firstOrNull() ?: return spelledApart(source, candidates)
        val withinDuration = durationGap(source, best.first)?.let { it <= DURATION_TOLERANCE_SEC } ?: true
        // A live take, a remix or an acoustic cut of the song is another
        // recording: never added unasked, only offered for the user to check.
        val sameVersion = versionTags(source.title) == versionTags(best.first.title)
        return when {
            best.second >= MATCH_SCORE && withinDuration && sameVersion ->
                MatchDecision.Matched(best.first, MatchMethod.Search)
            best.second >= AMBIGUOUS_SCORE ->
                MatchDecision.Ambiguous(scored.takeWhile { it.second >= AMBIGUOUS_SCORE }.map { it.first }.take(3))
            else -> spelledApart(source, candidates)
        }
    }

    /**
     * The songs with [source]'s very title whose artist is written in another script: 「晴天 周杰伦」 is Jay Chou's on
     * an account whose service spells names in Latin letters (YOI-179). The names can't be compared, so a cover may
     * be among them: offered for the user to check, never a match. Only for a title in Chinese characters, kana or
     * hangul: 「Hello」 under a Chinese name would bring every other Hello.
     */
    private fun spelledApart(source: MatchTrack, candidates: List<MatchTrack>): MatchDecision {
        val title = normalizeTitle(source.title.orEmpty())
        if (!title.any(::isEastAsian) || source.artist.isNullOrBlank()) return MatchDecision.NotFound
        val eastAsianArtist = source.artist.orEmpty().any(::isEastAsian)
        val offered = candidates
            .filter { candidate ->
                normalizeTitle(candidate.title.orEmpty()) == title &&
                    versionTags(source.title) == versionTags(candidate.title) &&
                    !candidate.artist.isNullOrBlank() &&
                    candidate.artist.orEmpty().any(::isEastAsian) != eastAsianArtist &&
                    (durationGap(source, candidate) ?: 0) <= DURATION_REJECT_SEC
            }
            .sortedBy { durationGap(source, it) ?: 0 }
            .take(3)
        return if (offered.isEmpty()) MatchDecision.NotFound else MatchDecision.Ambiguous(offered)
    }

    private fun isEastAsian(c: Char): Boolean =
        c in '\u3400'..'\u4DBF' || c in '\u4E00'..'\u9FFF' || c in '\u3041'..'\u30FF' || c in '\uAC00'..'\uD7A3'

    /**
     * [source]'s counterpart among tracks that share its ISRC: the same recording, so only a duration far
     * off (a different edit filed under one code) rules one out. Ties go to the closest title and album.
     */
    fun chooseByIsrc(source: MatchTrack, candidates: List<MatchTrack>): MatchDecision {
        val usable = candidates.filter { candidate ->
            durationGap(source, candidate)?.let { it <= DURATION_REJECT_SEC } ?: true
        }
        val best = usable.maxWithOrNull(
            compareBy<MatchTrack> { titleSimilarity(source.title, it.title) }
                .thenBy { if (sameAlbum(source, it)) 1 else 0 }
                .thenBy { -(durationGap(source, it) ?: 0) },
        ) ?: return MatchDecision.NotFound
        return MatchDecision.Matched(best, MatchMethod.Isrc)
    }

    /** 0 when a floor rules [candidate] out, else the weighted similarity in (0, 1]. */
    fun score(source: MatchTrack, candidate: MatchTrack): Double {
        val title = titleSimilarity(source.title, candidate.title)
        if (title < TITLE_FLOOR) return 0.0
        val artist = artistSimilarity(source.artist, candidate.artist)
        if (artist < ARTIST_FLOOR) return 0.0
        val gap = durationGap(source, candidate)
        val duration = when {
            gap == null -> 0.8
            gap <= DURATION_TOLERANCE_SEC -> 1.0
            gap <= DURATION_REJECT_SEC -> 0.4
            else -> return 0.0
        }
        return TITLE_WEIGHT * title + ARTIST_WEIGHT * artist + DURATION_WEIGHT * duration
    }

    /** What a title search on the target asks for: the bare title and the first artist. */
    fun searchQuery(track: MatchTrack): String? {
        val title = stripDecorations(track.title.orEmpty()).trim()
        if (title.isEmpty()) return null
        val artist = splitArtists(track.artist.orEmpty()).firstOrNull().orEmpty()
        return if (artist.isEmpty()) title else "$title $artist"
    }

    /** The bare title alone, the search after [searchQuery] found nothing. */
    fun titleQuery(track: MatchTrack): String? =
        stripDecorations(track.title.orEmpty()).trim().takeIf(String::isNotEmpty)

    fun titleSimilarity(a: String?, b: String?): Double {
        val left = normalizeTitle(a.orEmpty())
        val right = normalizeTitle(b.orEmpty())
        if (left.isEmpty() || right.isEmpty()) return 0.0
        if (left == right) return 1.0
        return max(similarity(left, right), tokenOverlap(left, right) * 0.95)
    }

    /**
     * The best pairing of the two credits' artists: "A, B" against "A & B" is 1, and so is "A feat. C"
     * against "A" — the lead artist decides.
     */
    fun artistSimilarity(a: String?, b: String?): Double {
        val left = splitArtists(a.orEmpty()).map(::normalizeArtist).filter(String::isNotEmpty)
        val right = splitArtists(b.orEmpty()).map(::normalizeArtist).filter(String::isNotEmpty)
        if (left.isEmpty() || right.isEmpty()) return if (left.isEmpty() && right.isEmpty()) 0.6 else 0.5
        if (left.any { it in right }) return 1.0
        val whole = similarity(left.joinToString(" "), right.joinToString(" "))
        val pairs = left.maxOf { l -> right.maxOf { r -> similarity(l, r) } }
        return max(whole, pairs)
    }

    fun normalizeTitle(title: String): String = normalize(stripDecorations(title))

    fun normalizeArtist(artist: String): String = normalize(artist).removePrefix("the ").trim()

    /** "Song (feat. X) - Remastered 2011" → "Song": credits and edition tags, not words that change the recording. */
    fun stripDecorations(title: String): String {
        var result = title
        result = BRACKETED.replace(result) { match ->
            if (DECORATION.containsMatchIn(match.value)) "" else match.value
        }
        val dash = DASH_SUFFIX.find(result)
        if (dash != null && DECORATION.containsMatchIn(dash.groupValues[1])) {
            result = result.substring(0, dash.range.first)
        }
        result = FEAT_TAIL.replace(result, "")
        return result.trim()
    }

    /**
     * What an album search on the target asks for (a Memories transfer's album without matched songs,
     * Android MemoryTransfer.matchAlbum): the bare album name (the name as it is when nothing is left) and
     * its first artist.
     */
    fun albumQuery(name: String, artist: String?): String =
        listOfNotNull(stripDecorations(name).ifBlank { name }, artist?.let { splitArtists(it).firstOrNull() })
            .joinToString(" ")

    /** Whether two titles name the same version (neither is a live take, remix… the other isn't). */
    fun sameVersion(a: String?, b: String?): Boolean = versionTags(a) == versionTags(b)

    /** The words in a title that name another recording of the song ("Live", "Remix"…). */
    fun versionTags(title: String?): Set<String> =
        VERSION_TAG.findAll(title.orEmpty()).map { it.value.lowercase().replace(WHITESPACE, " ") }.toSet()

    fun splitArtists(artist: String): List<String> =
        artist.split(ARTIST_SEPARATOR).map(String::trim).filter(String::isNotEmpty)

    @Volatile
    internal var traditionalFold: (String) -> String = ::traditionalToSimplified

    internal fun foldTraditionalToSimplified(text: String): String = traditionalFold(text)

    /**
     * Android: `Normalizer.normalize(text, NFKD)` then drop `\p{Mn}`, plus Traditional → Simplified Han
     * folding via [foldTraditionalToSimplified]. NFKD = NFD of NFKC; the marks are dropped by category,
     * which every platform's Kotlin knows the same way.
     */
    private fun normalize(text: String): String {
        val simplified = foldTraditionalToSimplified(normalizeNfkc(text))
        val decomposed = normalizeNfd(simplified)
        val folded = buildString(decomposed.length) {
            for (char in decomposed) if (char.category != CharCategory.NON_SPACING_MARK) append(char)
        }.lowercase().replace('&', ' ')
        val builder = StringBuilder(folded.length)
        for (char in folded) {
            builder.append(if (char.isLetterOrDigit()) char else ' ')
        }
        return builder.toString().split(' ').filter(String::isNotEmpty).joinToString(" ")
    }

    private fun tokenOverlap(a: String, b: String): Double {
        val left = a.split(' ').toSet()
        val right = b.split(' ').toSet()
        val shared = left.intersect(right).size
        return shared.toDouble() / max(left.size, right.size)
    }

    /** 1 − Levenshtein distance / longer length. */
    internal fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val longer = max(a.length, b.length)
        if (longer == 0) return 1.0
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = min(min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return 1.0 - previous[b.length].toDouble() / longer
    }

    private fun durationGap(a: MatchTrack, b: MatchTrack): Int? {
        val left = a.durationSec?.takeIf { it > 0 } ?: return null
        val right = b.durationSec?.takeIf { it > 0 } ?: return null
        return abs(left - right)
    }

    private fun sameAlbum(a: MatchTrack, b: MatchTrack): Boolean {
        val left = normalizeTitle(a.album.orEmpty())
        return left.isNotEmpty() && left == normalizeTitle(b.album.orEmpty())
    }

    private val WHITESPACE = Regex("\\s+")
    private val BRACKETED = Regex("[(\\[（【][^)\\]）】]*[)\\]）】]")
    private val DASH_SUFFIX = Regex("\\s[-–—]\\s(.+)$")
    private val DECORATION = Regex(
        "(?i)\\b(feat\\.?|ft\\.?|featuring|with|remaster(ed)?|\\d{4}\\s+remaster|deluxe|bonus track|explicit|clean|" +
            "single version|album version|original mix|from\\s.+)",
    )
    private val VERSION_TAG = Regex(
        "(?i)\\b(live|remix|acoustic|instrumental|demo|karaoke|unplugged|orchestral|piano version|" +
            "radio edit|extended|sped up|slowed|a cappella|acapella)\\b",
    )
    private val FEAT_TAIL = Regex("(?i)\\s(feat\\.?|ft\\.?|featuring)\\s.*$")
    private val ARTIST_SEPARATOR =
        Regex("(?i)\\s*(,|&|、|/|;|\\sx\\s|\\sand\\s|\\sfeat\\.?\\s|\\sft\\.?\\s|\\sfeaturing\\s|\\swith\\s)\\s*")
}

/** How a track found its counterpart. */
enum class MatchMethod {
    Isrc,
    Search,

    /** The same service's own id (Android: a Spotify backup restored into a Spotify account). */
    SourceId,
}

sealed interface MatchDecision {
    data class Matched(val track: MatchTrack, val method: MatchMethod) : MatchDecision

    /** Close, but not close enough to add without asking: the best few, best first. */
    data class Ambiguous(val candidates: List<MatchTrack>) : MatchDecision

    data object NotFound : MatchDecision
}

/** One backed-up track at [position] and what became of it on the target. */
data class TrackResolution(
    val position: Int,
    val source: MatchTrack,
    val decision: MatchDecision,
)
