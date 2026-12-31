package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.transfer.TrackMatcher
import kotlin.math.abs

/** The song a card is about. [artist] may credit several; [explicit] null: the service doesn't say. */
data class TideSong(
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Int?,
    val isrc: String?,
    val explicit: Boolean? = null,
)

/** A song Apple Music's catalogue answered with. [released]: "2018-02-01" or "2018". */
data class TideCandidate(
    val number: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationSec: Int?,
    val isrc: String?,
    val released: String?,
    val explicit: Boolean,
)

/**
 * Which catalogue number a card prints for a song that isn't played from Apple Music (YOI-246). A card that opens another
 * song is worse than a card without a code, so in doubt there is none: the same ISRC, or the same title, artist and
 * version with the lengths at most [LENGTH_SEC] apart. Pure.
 */
object TideSongMatcher {
    const val LENGTH_SEC = TrackMatcher.DURATION_TOLERANCE_SEC

    /** The same ISRC with lengths further apart than this: the code is on the wrong file. */
    const val ISRC_LENGTH_SEC = TrackMatcher.DURATION_REJECT_SEC

    /** Whether [song] says enough to be looked for: its title, a real artist, and its length or ISRC. */
    fun askable(song: TideSong): Boolean =
        song.title.isNotBlank() && !unnamed(song.artist) && (known(song.durationSec) || !song.isrc.isNullOrBlank())

    /**
     * [song] among [candidates]. The same recording has a number on each release it is on: the album that plays comes
     * first, else the earliest release, else the lowest number, so one song gets one code.
     */
    fun choose(song: TideSong, candidates: List<TideCandidate>): TideCandidate? {
        if (!askable(song)) return null
        val sameIsrc = candidates.filter { sameIsrc(song, it) }
        val album = song.album?.let(::albumKey)?.takeIf(String::isNotEmpty)
        return sameIsrc.ifEmpty { candidates.filter { sameNames(song, it) } }.minWithOrNull(
            compareBy<TideCandidate> { it.explicit != (song.explicit ?: true) }
                .thenBy { album == null || albumKey(it.album.orEmpty()) != album }
                .thenBy { it.released?.takeIf(String::isNotBlank) ?: "9999" }
                .thenBy { it.number.length }
                .thenBy { it.number },
        )
    }

    /**
     * The storefronts to look in, one after another: the listener's [own], then those that write the names as [song] has
     * them (Japan's says ビートルズ, China's 周杰伦 where the US says Jay Chou).
     */
    fun stores(song: TideSong, own: String): List<String> {
        val names = song.title + song.artist
        val written = when {
            names.any { it in '\uAC00'..'\uD7A3' } -> listOf("kr")
            names.any { it in '\u3041'..'\u30FF' } -> listOf("jp")
            song.artist.any(::isHan) -> listOf("cn", "tw", "jp")
            song.title.any(::isHan) -> listOf("jp", "us")
            else -> listOf("us")
        }
        return (listOf(own) + written).distinct()
    }

    private fun sameIsrc(song: TideSong, other: TideCandidate): Boolean {
        val isrc = song.isrc?.trim()?.takeIf(String::isNotEmpty) ?: return false
        return isrc.equals(other.isrc?.trim(), ignoreCase = true) && (gap(song, other) ?: 0) <= ISRC_LENGTH_SEC
    }

    private fun sameNames(song: TideSong, other: TideCandidate): Boolean {
        val gap = gap(song, other) ?: return false
        return gap <= LENGTH_SEC &&
            sameTitle(song, other) &&
            sameArtist(song.artist, other.artist.orEmpty()) &&
            versions(song.title, song.album) == versions(other.title, other.album)
    }

    private fun gap(song: TideSong, other: TideCandidate): Int? {
        val a = song.durationSec?.takeIf { it > 0 } ?: return null
        val b = other.durationSec?.takeIf { it > 0 } ?: return null
        return abs(a - b)
    }

    private fun known(seconds: Int?): Boolean = seconds != null && seconds > 0

    /** One's lead artist is among the other's. */
    private fun sameArtist(a: String, b: String): Boolean {
        val left = TrackMatcher.splitArtists(a).map(::names).filter(Set<String>::isNotEmpty)
        val right = TrackMatcher.splitArtists(b).map(::names).filter(Set<String>::isNotEmpty)
        if (left.isEmpty() || right.isEmpty()) return false
        return right.any { it.any(left.first()::contains) } || left.any { it.any(right.first()::contains) }
    }

    /** An artist's name, and its halves when it is written in two scripts ("G.E.M.邓紫棋" is "G.E.M." elsewhere). */
    private fun names(artist: String): Set<String> {
        val whole = TrackMatcher.normalizeArtist(artist)
        if (whole.isEmpty()) return emptySet()
        val (latin, own) = whole.filter { it != ' ' }.partition { it in 'a'..'z' || it in '0'..'9' }
        if (latin.length < MIN_LATIN_NAME || own.length < MIN_OWN_NAME) return setOf(whole.replace(" ", ""))
        return setOf(latin + own, latin, own, whole.replace(" ", ""))
    }

    private fun unnamed(artist: String): Boolean {
        val name = TrackMatcher.normalizeArtist(artist)
        return name.isEmpty() || name in NO_ARTIST
    }

    /** The same words, and the same said beside them; "(Live)" may be left to the album when that is the same one. */
    private fun sameTitle(song: TideSong, other: TideCandidate): Boolean {
        val left = Title(song.title)
        val right = Title(other.title)
        if (left.name.isEmpty() || left.name != right.name) return false
        if (left.asides == right.asides) return true
        val album = albumKey(song.album.orEmpty())
        return album.isNotEmpty() && album == albumKey(other.album.orEmpty()) && left.others == right.others
    }

    /** A title's own words ([name]), and what its brackets and its " - …" say beyond credits and editions ([asides]). */
    private class Title(title: String) {
        val name: String
        val asides: Set<String>

        /** [asides] but those that only name a version ([versions] compares these). */
        val others: Set<String> get() = asides.filterNotTo(HashSet()) { it.startsWith(VERSION_MARK) }

        init {
            val apart = BRACKETED.findAll(title).mapTo(ArrayList()) { it.value.drop(1).dropLast(1) }
            var rest = BRACKETED.replace(title, " ")
            DASH_TAIL.find(rest)?.let {
                apart += it.groupValues[1]
                rest = rest.substring(0, it.range.first)
            }
            rest = FEAT_TAIL.replace(rest, "")
            val own = fold(rest)
            // All of it in brackets: the title is what it is.
            name = own.ifEmpty { fold(title) }
            asides = if (own.isEmpty()) emptySet() else apart.mapNotNullTo(HashSet(), ::aside)
        }

        private fun aside(text: String): String? {
            val words = CREDITS.replace(text, "").trim()
            if (words.isEmpty() || EDITION.matches(words) || THEME.containsMatchIn(words)) return null
            val versions = versions(words, null)
            // "伴奏" and "Instrumental Version" are one aside.
            val left = VERSIONS.values.fold(words) { s, word -> word.replace(s, " ") }.let { FILLER.replace(it, " ") }
            return if (versions.isNotEmpty() && fold(left).isEmpty()) versions.sorted().joinToString("+", VERSION_MARK) else fold(words)
        }
    }

    /** What the title and the album say about which recording it is; the album's word counts as the title's. */
    private fun versions(title: String, album: String?): Set<String> {
        val text = "$title\n${album.orEmpty()}"
        return VERSIONS.filterValues { it.containsMatchIn(text) }.keys
    }

    private fun albumKey(album: String): String = Title(album).name

    private fun fold(text: String): String = TrackMatcher.normalizeArtist(text).replace(" ", "")

    private fun isHan(c: Char): Boolean = c in '\u3400'..'\u4DBF' || c in '\u4E00'..'\u9FFF'

    private const val VERSION_MARK = "="
    private const val MIN_LATIN_NAME = 3
    private const val MIN_OWN_NAME = 2

    private val NO_ARTIST = setOf(
        "unknown", "unknown artist", "various", "various artists", "va", "未知", "未知艺术家", "未知歌手", "群星", "华语群星",
        "ヴァリアス アーティスト", "不明なアーティスト",
    )

    private val BRACKETED = Regex("[(\\[（【「『][^)\\]）】」』]*[)\\]）】」』]")
    private val DASH_TAIL = Regex("\\s[-–—]\\s(.+)$")
    private val FEAT_TAIL = Regex("(?i)\\s(feat\\.?|ft\\.?|featuring)\\s.*$")

    /** "Radio Edit - feat. X": the credits after a version. */
    private val CREDITS = Regex("(?i)\\s([-–—]\\s)?(feat\\.?|ft\\.?|featuring)\\s.*$")

    /** An aside that credits someone or names an edition of the same recording. */
    private val EDITION = Regex(
        "(?i)((feat|ft|featuring|with|prod|from)\\b.*|" +
            "((19|20)\\d{2}\\s+)?(digital(ly)?\\s+)?remaster(ed)?(\\s+(in\\s+)?(19|20)\\d{2})?(\\s+(version|edition))?|" +
            "(deluxe|bonus track|explicit|clean|single|album|original)(\\s+(version|edition|mix))?)",
    )

    /** "…主题曲": what the song was used for. */
    private val THEME = Regex("(主题曲|主題曲|主題歌|片尾曲|片头曲|片頭曲|插曲|推广曲|推廣曲)")

    private val FILLER = Regex("(?i)(\\b(version|ver|recording|track)\\b|版本|版|音源|バージョン)")

    /** The words that name another recording, by what they come to. */
    private val VERSIONS: Map<String, Regex> = mapOf(
        "live" to "\\blive\\b|\\bconcert\\b|\\bao vivo\\b|\\ben vivo\\b|\\ben directo\\b|\\bunplugged\\b|现场|現場|ライブ|ライヴ|演唱会|演唱會|音乐会|音樂會",
        "remix" to "\\bre-?mix(es|ed)?\\b|リミックス|混音",
        "instrumental" to "\\binstrumentals?\\b|\\binst\\b|\\boff vocal\\b|\\bkaraoke\\b|\\bbacking track\\b|伴奏|纯音乐|純音楽|純音樂|カラオケ|インスト",
        "acoustic" to "\\bacoustic\\b|アコースティック|不插电|不插電",
        "cover" to "\\bcover(s|ed)?\\b|\\btributes?\\b|\\bmade famous\\b|\\bin the style of\\b|翻唱|カバー|トリビュート",
        "arranged" to "\\borchestral\\b|\\bpiano ver(sion)?\\b|\\bmusic box\\b|\\blullab(y|ies)\\b|\\bnightcore\\b|オルゴール|钢琴版|鋼琴版|ピアノ",
        "demo" to "\\bdemos?\\b|小样|小樣|デモ",
        "edit" to "\\b(radio|single|short) edit\\b|\\bextended\\b|\\btv (size|ver|version)\\b",
        "speed" to "\\bsped[- ]up\\b|\\bslowed\\b|\\bspeed up\\b|加速版|减速版|減速版",
        "voices" to "\\ba ?cappella\\b|阿卡贝拉|アカペラ",
        "first take" to "\\bthe first take\\b",
    ).mapValues { Regex("(?i)(${it.value})") }
}
