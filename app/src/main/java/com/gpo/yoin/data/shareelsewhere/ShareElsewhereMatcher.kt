package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.TrackMatcher
import kotlin.math.abs

/**
 * Rates and orders one service's candidates against the [ShareSubject] (docs/share-elsewhere.md). Pure. It never
 * picks: the best candidate leads its section and the listener taps what they mean.
 *
 * Songs: the same ISRC is [ShareMatch.SameRecording]; otherwise [TrackMatcher]'s title / artist / length score,
 * with a version word that differs ("Live", "Instrumental", "Remix") or a length off by more than
 * [DURATION_NOTE_SEC] making it a [ShareMatch.Variant]. A name written in another script ("YOASOBI" / "ヨアソビ")
 * still counts when the title and length agree. Albums: title and artist. Artists: the name.
 */
object ShareElsewhereMatcher {
    /** A length further than this from the subject's is called out next to the candidate's length. */
    const val DURATION_NOTE_SEC = 5

    fun rank(subject: ShareSubject, candidates: List<ShareCandidate>): List<ShareCandidate> =
        candidates
            .map { rate(subject, it) }
            .withIndex()
            .sortedWith(
                // The same recording first; then anything of the subject's own version that resembles it at all,
                // so another version never leads a service while a same-version candidate is there.
                compareByDescending<IndexedValue<ShareCandidate>> { it.value.match == ShareMatch.SameRecording }
                    .thenByDescending { !it.value.otherVersion && it.value.score > 0.0 }
                    .thenBy { it.value.match.ordinal }
                    .thenByDescending { it.value.score }
                    .thenBy { it.index },
            )
            .map { it.value }
            .distinctBy { it.url }

    fun rate(subject: ShareSubject, candidate: ShareCandidate): ShareCandidate {
        val (match, score) = when (subject.kind) {
            ShareKind.Track -> rateTrack(subject, candidate)
            ShareKind.Album -> rateAlbum(subject, candidate)
            ShareKind.Artist -> rateArtist(subject, candidate)
        }
        val otherVersion = subject.kind != ShareKind.Artist && match != ShareMatch.SameRecording &&
            versionTags(subject.title) != versionTags(candidate.title)
        return candidate.copy(match = match, score = score, otherVersion = otherVersion)
    }

    /** The candidate's length is further from the subject's than [DURATION_NOTE_SEC] (both known). */
    fun durationOff(subject: ShareSubject, candidate: ShareCandidate): Boolean {
        if (subject.kind != ShareKind.Track) return false
        val a = subject.durationSec?.takeIf { it > 0 } ?: return false
        val b = candidate.durationSec?.takeIf { it > 0 } ?: return false
        return abs(a - b) > DURATION_NOTE_SEC
    }

    private fun rateTrack(subject: ShareSubject, candidate: ShareCandidate): Pair<ShareMatch, Double> {
        val isrc = subject.isrc?.trim()?.takeIf(String::isNotEmpty)
        val theirs = candidate.isrc?.trim()?.takeIf(String::isNotEmpty)
        if (isrc != null && theirs != null && isrc.equals(theirs, ignoreCase = true)) {
            return ShareMatch.SameRecording to ISRC_SCORE
        }
        val source = subject.asTrack().copy(title = coreTitle(subject.title))
        val other = candidate.asTrack().copy(title = coreTitle(candidate.title))
        val sameVersion = versionTags(subject.title) == versionTags(candidate.title)
        val direct = TrackMatcher.score(source, other)
        val score = if (direct > 0.0) direct else crossScriptScore(subject, candidate)
        val gap = gap(subject.durationSec, candidate.durationSec)
        if (candidate.viaAggregate) {
            // song.link paired it with the subject's own link: the same release, even without an ISRC to show.
            return ShareMatch.Likely to AGGREGATE_SCORE
        }
        return when {
            score <= 0.0 -> ShareMatch.Other to 0.0
            sameVersion && score >= TrackMatcher.MATCH_SCORE && (gap == null || gap <= DURATION_NOTE_SEC) ->
                ShareMatch.Likely to score
            score >= TrackMatcher.AMBIGUOUS_SCORE || !sameVersion -> ShareMatch.Variant to score
            else -> ShareMatch.Other to score
        }
    }

    private fun rateAlbum(subject: ShareSubject, candidate: ShareCandidate): Pair<ShareMatch, Double> {
        if (candidate.viaAggregate) return ShareMatch.Likely to AGGREGATE_SCORE
        val title = TrackMatcher.titleSimilarity(coreTitle(subject.title), coreTitle(candidate.title))
        val artist = if (subject.artist.isNullOrBlank()) 0.6 else TrackMatcher.artistSimilarity(subject.artist, candidate.artist)
        val sameVersion = versionTags(subject.title) == versionTags(candidate.title)
        val crossScript = artist < ARTIST_FLOOR && crossScript(subject.artist, candidate.artist)
        val artistScore = if (crossScript) CROSS_SCRIPT_ARTIST else artist
        val score = title * 0.65 + artistScore * 0.35
        return when {
            title >= ALBUM_TITLE_FLOOR && artistScore >= ARTIST_FLOOR && sameVersion -> ShareMatch.Likely to score
            title >= ALBUM_TITLE_FLOOR - 0.15 && artistScore >= ARTIST_FLOOR -> ShareMatch.Variant to score
            else -> ShareMatch.Other to score * 0.5
        }
    }

    private fun rateArtist(subject: ShareSubject, candidate: ShareCandidate): Pair<ShareMatch, Double> {
        val score = TrackMatcher.artistSimilarity(subject.title, candidate.title)
        return if (score >= ARTIST_NAME_FLOOR) ShareMatch.Likely to score else ShareMatch.Other to score
    }

    /** A title that agrees with a lead artist named in another script, with the length to back it. */
    private fun crossScriptScore(subject: ShareSubject, candidate: ShareCandidate): Double {
        if (!crossScript(subject.artist, candidate.artist)) return 0.0
        if (TrackMatcher.titleSimilarity(coreTitle(subject.title), coreTitle(candidate.title)) < CROSS_SCRIPT_TITLE_FLOOR) {
            return 0.0
        }
        val gap = gap(subject.durationSec, candidate.durationSec) ?: return CROSS_SCRIPT_UNCONFIRMED
        return if (gap <= DURATION_NOTE_SEC) CROSS_SCRIPT_CONFIRMED else 0.0
    }

    /**
     * The words that name another recording: [TrackMatcher.versionTags] plus the ones Chinese and Japanese
     * catalogues use (伴奏, 现场, ライブ, カバー, THE FIRST TAKE…), lower case.
     */
    internal fun versionTags(title: String?): Set<String> =
        TrackMatcher.versionTags(title) +
            EXTRA_VERSION.findAll(title.orEmpty()).map { canonicalVersion(it.value) }.toSet()

    /**
     * [title] without its bracketed asides and " - …" tail, what the title / artist / length score compares: a catalogue's
     * translated title ("夜に駆ける (向夜晚奔去)") or a version word ("(伴奏)") is read apart, through [versionTags].
     */
    internal fun coreTitle(title: String): String =
        BRACKETED.replace(title, " ").replace(DASH_SUFFIX, "").replace(SPACES, " ").trim().ifEmpty { title }

    private fun canonicalVersion(word: String): String = when (word.lowercase().trim()) {
        "伴奏", "纯音乐", "純音楽", "off vocal", "inst", "inst." -> "instrumental"
        "现场", "現場", "ライブ" -> "live"
        "english ver", "english ver.", "english version" -> "english version"
        "翻唱", "カバー" -> "cover"
        else -> YEAR_EDITION.matchEntire(word.lowercase().trim())?.let { m ->
            // "2014 Remastered" / "Remastered 2014" → "remaster 2014"; "2022 Mix" → "mix 2022".
            val year = m.groupValues.first { it.matches(YEAR) }
            val kind = if (m.value.contains("remaster")) "remaster" else "mix"
            "$kind $year"
        } ?: word.lowercase().replace(SPACES, " ").trim().replace("remastered", "remaster")
    }

    private fun crossScript(left: String?, right: String?): Boolean {
        val a = left?.trim().orEmpty()
        val b = right?.trim().orEmpty()
        if (a.isEmpty() || b.isEmpty()) return false
        val aNonLatin = a.any { it.isLetter() && it.code > MAX_LATIN }
        val bNonLatin = b.any { it.isLetter() && it.code > MAX_LATIN }
        return aNonLatin != bNonLatin
    }

    private fun gap(a: Int?, b: Int?): Int? {
        val left = a?.takeIf { it > 0 } ?: return null
        val right = b?.takeIf { it > 0 } ?: return null
        return abs(left - right)
    }

    private fun ShareCandidate.asTrack(): Track = Track(
        id = MediaId("share", url),
        title = title,
        artist = artist,
        artistId = null,
        album = album,
        albumId = null,
        coverArt = null,
        durationSec = durationSec,
        trackNumber = null,
        year = year,
        genre = null,
        userRating = null,
    )

    private const val ISRC_SCORE = 2.0
    private const val AGGREGATE_SCORE = 1.5
    private const val ALBUM_TITLE_FLOOR = 0.75
    private const val ARTIST_FLOOR = 0.5
    private const val ARTIST_NAME_FLOOR = 0.8
    private const val CROSS_SCRIPT_ARTIST = 0.7
    private const val CROSS_SCRIPT_TITLE_FLOOR = 0.9
    private const val CROSS_SCRIPT_CONFIRMED = 0.86
    private const val CROSS_SCRIPT_UNCONFIRMED = 0.7
    private const val MAX_LATIN = 0x024F
    private val BRACKETED = Regex("[(\\[（【「『][^)\\]）】」』]*[)\\]）】」』]")
    private val SPACES = Regex("\\s+")
    private val YEAR = Regex("(19|20)\\d{2}")
    private val YEAR_EDITION = Regex("((19|20)\\d{2})\\s+(remaster(ed)?|mix)|(remaster(ed)?|mix)\\s+((19|20)\\d{2})")
    private val DASH_SUFFIX = Regex("\\s[-–—]\\s.+$")
    private val EXTRA_VERSION = Regex(
        "(?i)(伴奏|纯音乐|純音楽|现场|現場|ライブ|翻唱|カバー|\\boff vocal\\b|\\binst\\.?(?=$|[\\s)）\\]])|\\bcover\\b|" +
            "\\b(19|20)\\d{2}\\s+(remaster(ed)?|mix)\\b|\\b(remaster(ed)?|mix)\\s+(19|20)\\d{2}\\b|\\bremaster(ed)?\\b|" +
            "\\btv (size|ver\\.?|version)\\b|\\bthe first take\\b|\\benglish ver(sion|\\.)?|(?<!original )\\bmix\\b)",
    )
}
