package com.gpo.yoin.shared.inbox.image

import com.gpo.yoin.shared.data.lyrics.normalizeNfkc

/*
 * Names of songs in the text read off a screenshot (YOI-97): what to look for in the listener's accounts. Only
 * candidates: nothing here is shown until a search finds it ([ImageSongJudge]). Android's rules, moved here so the
 * desktop picks the same names out of the same text.
 */

/** How a candidate was read: the order they are tried in, most telling first. */
enum class CandidateRule {
    /** "歌名：…" / "歌手：…" lines (a music app's song page, a share card). */
    Labeled,

    /** "米津玄師的《…》", "YOASOBIの「…」", "YOASOBI「…」": the artist just before the bracket. */
    Possessive,

    /** A player's or share card's title: large letters, the artist a little smaller just below. */
    Layout,

    /** Text inside 《》「」『』“” and the like. */
    Bracketed,

    /** "artist - title" on a line of its own (either way round). */
    Dash,

    /** "title by artist". */
    By,

    /** A language model named it (Android's ImageNameReader). */
    Model,
}

/**
 * A song the text may name: [title], and its [artist] when the text says it. [lines] are the indexes of the lines it
 * was read from (the opened image marks them). [swappable]: the text doesn't say which side is the title ("A - B").
 */
data class SongCandidate(
    val title: String,
    val artist: String?,
    val rule: CandidateRule,
    val lines: List<Int> = emptyList(),
    val swappable: Boolean = false,
    /** The album, when the text names one (only a model reads it out). */
    val album: String? = null,
    /**
     * A model's name that doesn't sit in the picture the way its songs do ([ModelRows]): one character not in
     * brackets, a name with no artist beside names with one, a line that isn't a row like the list's other rows. Like a
     * [weak] one, shown only once a search finds it.
     */
    val doubtful: Boolean = false,
    /** Another song of the picture has this title, by someone else ([distinctSongs]): the artist is part of the [key]. */
    val sharesTitle: Boolean = false,
) {
    /** The same candidate however it was written: folded title, with the artist where the title alone names two songs. */
    val key: String
        get() = ImageNoise.fold(title) + if (sharesTitle && artist != null) "|" + ImageNoise.fold(artist) else ""

    /**
     * Read by a rule that guesses ([ImageNoise.isWeak]): big letters with nothing under them, or one Latin word with no
     * artist. Shown only once a search finds it ([ImageSongJudge.keeps]); a keyboard's "qhe" never is.
     */
    val weak: Boolean get() = ImageNoise.isWeak(this)
}

/** Picks the candidates out of what was read, on the device. A language model's go first (Android's ImageNameReader). */
fun interface SongCandidateExtractor {
    fun extract(text: OcrText): List<SongCandidate>
}

/**
 * Each song once, by its title: the first reading of it stays, with the lines of the others. The same title again is another song when it stands
 * somewhere else in the picture and both say who sings it, differently (a list with two songs called 花火). One read
 * without its artist takes it from the other.
 */
internal fun List<SongCandidate>.distinctSongs(): List<SongCandidate> {
    val kept = ArrayList<SongCandidate>()
    for (candidate in this) {
        val same = kept.filter { ImageNoise.fold(it.title) == ImageNoise.fold(candidate.title) }
        val nameless = same.singleOrNull()?.takeIf { it.artist == null && candidate.artist != null }
        when {
            nameless != null -> kept[kept.indexOf(nameless)] = nameless.copy(
                artist = candidate.artist,
                lines = (nameless.lines + candidate.lines).distinct().sorted(),
                swappable = candidate.swappable,
                doubtful = nameless.doubtful && candidate.doubtful,
            )
            same.isEmpty() -> kept += candidate.copy(sharesTitle = false)
            same.all { it.isAnotherThan(candidate) } -> kept += candidate.copy(sharesTitle = true)
            same.size == 1 -> kept[kept.indexOf(same.single())] = same.single().let { it.copy(lines = (it.lines + candidate.lines).distinct().sorted()) }
        }
    }
    return kept
}

private fun SongCandidate.isAnotherThan(other: SongCandidate): Boolean {
    val mine = ImageNoise.fold(artist ?: return false)
    val theirs = ImageNoise.fold(other.artist ?: return false)
    if (mine in theirs || theirs in mine) return false
    return lines.isNotEmpty() && other.lines.isNotEmpty() && lines.none { it in other.lines }
}

/** Several extractors in turn, each song once (the first extractor's reading of it), at most [limit]. */
class CombinedExtractor(private val extractors: List<SongCandidateExtractor>, private val limit: Int = MAX_CANDIDATES) :
    SongCandidateExtractor {
    override fun extract(text: OcrText): List<SongCandidate> =
        extractors.flatMap { it.extract(text) }.distinctSongs().take(limit)

    companion object {
        /**
         * No more than this many names from one picture go to search: a top 30 comes in whole (YOI-226). What a model
         * is asked for is less ([SongNamePrompt.MAX_SONGS]).
         */
        const val MAX_CANDIDATES = 30
    }
}

/** The rules, in [CandidateRule]'s order: labelled lines, possessives, the layout, brackets, dashes, "by". */
object RuleSongExtractor : SongCandidateExtractor {

    /** The names in a picture's text, and those of them that are a chart's rows ([OcrRanks]). */
    internal class Read(val names: List<SongCandidate>, val rows: List<SongCandidate>)

    /** At most [CombinedExtractor.MAX_CANDIDATES]; a chart's rows before what else is named. */
    override fun extract(text: OcrText): List<SongCandidate> {
        val read = read(text)
        val limit = CombinedExtractor.MAX_CANDIDATES
        if (read.names.size <= limit) return read.names
        val rows = read.rows.take(limit)
        val kept = (rows + (read.names - read.rows.toSet()).take(limit - rows.size)).toSet()
        return read.names.filter { it in kept }
    }

    internal fun read(text: OcrText): Read {
        // A dash misread as 一 or ー ("海阔天空 一 Beyond") is a dash again first, and a chart's places are no names.
        val read = text.dashesNormalized().lines
        val chart = OcrRanks.chart(read)
        val lines = chart.lines
        val found = ArrayList<SongCandidate>()
        found += labeled(lines)
        found += ranked(chart)
        // "Also try “Winter” by Iris Kade.": the quotes say which words are the title and "by" says who sang it, so
        // it goes before the looser rules (which would take "try" for the artist).
        val byLines = lines.mapIndexedNotNull { i, line -> by(line.text, i) }
        found += byLines.filter { it.second }.map { it.first }
        lines.forEachIndexed { i, line -> found += possessive(line.text, i) }
        // The chart's first row isn't who sings its heading.
        found += layout(lines, rows = chart.rows.keys)
        lines.forEachIndexed { i, line -> found += bracketed(line.text, i) }
        lines.forEachIndexed { i, line -> dash(line.text, i)?.let(found::add) }
        found += byLines.filterNot { it.second }.map { it.first }
        // A title split over two lines inside one bracket ("《さよーならまた\nいつか！》"): read across the break.
        found += bracketedAcross(lines)
        val names = found.mapNotNull { it.cleaned() }.distinctSongs()
        return Read(names, names.filter { name -> name.lines.any { it in chart.rows } })
    }

    // ── Labelled lines ──────────────────────────────────────────────────────────────────────────

    private val TITLE_LABEL = Regex("""^\s*(?:歌名|歌曲名?|曲名|单曲|單曲|曲目|タイトル|楽曲|곡명|제목|노래|Song|Title|Track)\s*[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val ARTIST_LABEL = Regex("""^\s*(?:歌手|演唱|演唱者|艺人|藝人|艺术家|歌|アーティスト|가수|아티스트|Artist|Singer|By)\s*[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)

    private fun labeled(lines: List<OcrLine>): List<SongCandidate> {
        val titles = lines.withIndex().mapNotNull { (i, l) -> TITLE_LABEL.find(l.text)?.groupValues?.get(1)?.let { it to i } }
        if (titles.isEmpty()) return emptyList()
        val artist = lines.withIndex().firstNotNullOfOrNull { (i, l) -> ARTIST_LABEL.find(l.text)?.groupValues?.get(1)?.let { it to i } }
        return titles.map { (title, i) ->
            SongCandidate(title, artist?.first, CandidateRule.Labeled, listOfNotNull(i, artist?.second))
        }
    }

    // ── Possessives: 米津玄師的《…》, YOASOBIの「…」, 아이유의 ‘밤편지’, YOASOBI「…」 ────────────────────────────────────

    // ‘…’: Korean writes song titles in single quotes ("아이유의 ‘밤편지’").
    private const val OPEN = "《「『“\"〈＂‘"
    private const val CLOSE = "》」』”\"〉＂’"
    private val BRACKETS = listOf(
        "《" to "》", "「" to "」", "『" to "』", "“" to "”", "\"" to "\"", "〈" to "〉", "＂" to "＂", "【" to "】", "‘" to "’",
    )
    private val POSSESSIVE = Regex("""([^\s，。、,.!！?？:：;；《「『“"〈＂‘（）()]{1,24}?)\s*(的|の|의)?\s*[《「『“"〈＂‘]([^《》「」『』“”"〈〉＂‘’]{1,40})[》」』”"〉＂’]""")

    /** Words that end what came before the artist in a sentence ("随机到米津玄師的《…》": the artist after 到). */
    private val LEAD_INS = listOf(
        "听到", "听了", "听", "到", "是", "了", "在", "放", "播", "唱", "循环", "循環", "推荐", "安利", "还有", "和", "跟", "与", "及",
        "說", "说", "给", "把", "首", "被", "起", "で", "は", "が", "も", "と", "を", "に",
    )

    private fun possessive(text: String, line: Int): List<SongCandidate> = POSSESSIVE.findAll(text).mapNotNull { m ->
        val before = m.groupValues[1]
        val particle = m.groupValues[2]
        val title = m.groupValues[3]
        val artist = artistBefore(before, withParticle = particle.isNotEmpty()) ?: return@mapNotNull null
        SongCandidate(title, artist, CandidateRule.Possessive, listOf(line))
    }.toList()

    /**
     * The artist at the end of [before]: a Latin or kana run as it is; a run of Chinese characters from the last
     * lead-in word on ("下班路上随机到米津玄師" → "米津玄師"). Without 的/の only a Latin or katakana run counts
     * ("YOASOBI「アイドル」"): a Chinese word right before a bracket is mostly the sentence ("推荐《…》").
     */
    internal fun artistBefore(before: String, withParticle: Boolean): String? {
        val trimmed = before.trim()
        if (trimmed.isEmpty()) return null
        val latin = Regex("""[A-Za-z0-9][A-Za-z0-9 .&'$!_-]*$""").find(trimmed)?.value?.trim()
        if (latin != null && latin.any(Char::isLetter) && latin.length >= 2) return latin
        val katakana = Regex("""[゠-ヿ]+$""").find(trimmed)?.value
        if (katakana != null && katakana.length >= 2) {
            // "水野ハル", "宇多田ヒカル": the Chinese characters before it are the name's too, from the last lead-in word on.
            val han = Regex("""[\u4E00-\u9FFF々]+$""").find(trimmed.dropLast(katakana.length))?.value.orEmpty()
            val said = LEAD_INS.filter { it in han }.maxOfOrNull { han.lastIndexOf(it) + it.length }
            return if (withParticle && said != null && han.length - said in 1..MAX_HAN_NAME) han.substring(said) + katakana else katakana
        }
        if (!withParticle) return null
        // Korean spaces its words: the last one, Hangul, before 의 ("출근길에 아이유의 ‘…’" → "아이유").
        val hangul = Regex("""[가-힣]+$""").find(trimmed)?.value
        if (hangul != null && hangul.length >= 2) return hangul
        var start = 0
        for (lead in LEAD_INS) {
            val at = trimmed.lastIndexOf(lead)
            if (at >= 0 && at + lead.length > start && at + lead.length < trimmed.length) start = at + lead.length
        }
        val run = trimmed.substring(start).takeLast(MAX_HAN_ARTIST)
        return run.takeIf { it.length >= 2 }
    }

    private const val MAX_HAN_ARTIST = 8

    /** A name's Chinese characters before its katakana ("宇多田ヒカル"). */
    private const val MAX_HAN_NAME = 4

    // ── The layout: a big title, a smaller artist just below ───────────────────────────────────────

    /** A chart's rows with the artist under the title; one that has both on a line is read as any such line is. */
    private fun ranked(chart: OcrRanks.Chart): List<SongCandidate> = chart.rows.mapNotNull { (at, below) ->
        val title = chart.lines[at].text.trim()
        if (title.isEmpty() || ImageNoise.isNoise(title) || dash(title, at) != null || by(title, at) != null) return@mapNotNull null
        val artist = below?.let { chart.lines[it].text.trim(' ', '|', '｜') }?.takeIf { it.isNotEmpty() }
        SongCandidate(title, artist, CandidateRule.Layout, listOfNotNull(at, below))
    }

    private fun layout(lines: List<OcrLine>, rows: Set<Int>): List<SongCandidate> {
        val usable = lines.withIndex().filter { (_, l) -> !ImageNoise.isNoise(l.text) && l.text.length <= MAX_TITLE }
        if (usable.size < 2) return emptyList()
        val heights = lines.map { it.height }.sorted()
        val median = heights[heights.size / 2]
        return usable
            // One with a title's brackets in it is a sentence that names one.
            .filter { (_, l) -> l.height >= median * BIG_LINE && l.text.none { it in TITLE_MARKS } }
            .sortedByDescending { it.value.height }
            .take(2)
            .map { (i, big) ->
                val below = lines.withIndex().firstOrNull { (j, l) ->
                    j != i && j !in rows && l.top >= big.bottom - big.height * 0.2f && l.top - big.bottom <= big.height * 1.2f &&
                        l.height in (big.height * 0.4f).toInt()..(big.height * 0.95f).toInt() &&
                        (kotlin.math.abs(l.left - big.left) <= big.width / 2 || kotlin.math.abs(l.centerX - big.centerX) <= big.width / 3) &&
                        !ImageNoise.isNoise(l.text)
                }
                SongCandidate(big.text, below?.value?.text, CandidateRule.Layout, listOfNotNull(i, below?.index))
            }
    }

    private const val TITLE_MARKS = "《》「」『』〈〉"

    private val OcrLine.centerX: Float get() = (left + right) / 2f

    /** A line this much taller than the middle line's letters is a title. */
    private const val BIG_LINE = 1.3f

    // ── Brackets ───────────────────────────────────────────────────────────────────────────────

    private fun bracketed(text: String, line: Int): List<SongCandidate> = BRACKETS.flatMap { (open, close) ->
        Regex(Regex.escape(open) + "([^" + Regex.escape(open + close) + "]{1,40})" + Regex.escape(close))
            .findAll(text)
            .map { m -> SongCandidate(m.groupValues[1], null, CandidateRule.Bracketed, listOf(line)) }
            // 【4K 现场】 and the like label the post, not a song.
            .filterNot { open == "【" && it.title.length > 0 && looksLikeLabel(it.title) }
            .toList()
    }

    private fun looksLikeLabel(text: String): Boolean =
        text.any { it.isDigit() } || text.length <= 4 || LABEL_WORDS.any { it in text }

    private val LABEL_WORDS = listOf("现场", "直播", "官方", "MV", "转载", "高清", "合集", "推荐", "翻唱", "Live", "LIVE")

    private fun bracketedAcross(lines: List<OcrLine>): List<SongCandidate> = (0 until lines.size - 1).mapNotNull { i ->
        val a = lines[i].text
        val b = lines[i + 1].text
        // A text reader takes 《 for a parenthesis at times: one that only the next line's 》 closes.
        val open = a.indexOfLast { it in OPEN }.takeIf { it >= 0 }
            ?: a.indexOfLast { it in "(（" }.takeIf { at -> at >= 0 && a.indexOfAny(charArrayOf(')', '）'), at) < 0 && b.firstOrNull { it in "《「『(（》」』)）" } in setOf('》', '」', '』') }
            ?: return@mapNotNull null
        if (a.indexOfFirst { it in CLOSE } > open) return@mapNotNull null
        val close = b.indexOfFirst { it in CLOSE }
        if (close < 0) return@mapNotNull null
        val before = a.substring(open + 1).trimEnd()
        val after = b.substring(0, close).trimStart()
        val title = before + (if (SongNamePrompt.spaced(before, after)) " " else "") + after
        val particle = a.substring(0, open).trimEnd()
        val artist = when {
            particle.endsWith("的") || particle.endsWith("の") || particle.endsWith("의") -> artistBefore(particle.dropLast(1), withParticle = true)
            else -> artistBefore(particle, withParticle = false)
        }
        SongCandidate(title, artist, if (artist != null) CandidateRule.Possessive else CandidateRule.Bracketed, listOf(i, i + 1))
    }

    // ── "A - B", "title by artist" ─────────────────────────────────────────────────────────────────

    /** Han, kana and Hangul, as a regex class's insides: the scripts whose lines go without spaces in OCR. */
    private const val CJK = "\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF\u3041-\u309F\u30A1-\u30FA\u30FC-\u30FF\uFF66-\uFF9F" +
        "\u1100-\u11FF\u3130-\u318F\uAC00-\uD7AF"

    /**
     * "A - B": a dash (-, －, –, —) with a space on at least one side ("晴天 -周杰伦", "夜曲黄昏- 周杰伦"); a wide or long
     * dash needs none ("花火とカセット－米津玄師"), nor does a hyphen between Han, kana or Hangul ("夜曲黄昏-周杰伦": ML Kit
     * drops the spaces in Chinese lines); a slash with a space on at least one side; a bar. An ASCII hyphen inside a Latin word never splits it (Jay-Z, K-pop, Wi-Fi).
     */
    private val DASH = Regex(
        """^(.{1,40}?)\s*(?:\s[-－–—―]|[-－–—―]\s|[－–—―]|(?<=[$CJK])-(?=[$CJK])|\s/|/\s|[|｜])\s*(.{1,40})$""",
    )
    private val BY = Regex("""^(.{1,40}?)\s+by\s+(.{1,40})$""", RegexOption.IGNORE_CASE)

    private fun dash(text: String, line: Int): SongCandidate? {
        val m = DASH.find(text.trim()) ?: return null
        val (a, b) = m.destructured
        if (ImageNoise.isNoise(a) || ImageNoise.isNoise(b)) return null
        // Mostly "title - artist" in players and share cards: the finder tries the other way round too.
        return SongCandidate(a, b, CandidateRule.Dash, listOf(line), swappable = true)
    }

    /** The candidate, and whether its title was in quotes ("…“Winter” by Iris Kade"). */
    private fun by(text: String, line: Int): Pair<SongCandidate, Boolean>? {
        val m = BY.find(text.trim()) ?: return null
        val (before, artist) = m.destructured
        val quoted = quotedAtEnd(before)
        val title = quoted ?: before
        if (ImageNoise.isNoise(title) || ImageNoise.isNoise(artist)) return null
        return SongCandidate(title, artist, CandidateRule.By, listOf(line)) to (quoted != null)
    }

    /** What the last quotes or brackets hold when they close the text ("Also try “Winter”" → "Winter"), else null. */
    private fun quotedAtEnd(text: String): String? {
        val t = text.trimEnd()
        return BRACKETS.firstNotNullOfOrNull { (open, close) ->
            if (!t.endsWith(close)) return@firstNotNullOfOrNull null
            val start = t.lastIndexOf(open, startIndex = t.length - close.length - 1)
            if (start < 0) return@firstNotNullOfOrNull null
            t.substring(start + open.length, t.length - close.length).takeIf { it.isNotBlank() && OPEN.none(it::contains) && CLOSE.none(it::contains) }
        }
    }

    private const val MAX_TITLE = 40

    /** Trimmed of the marks around it; null when what is left is noise or junk (a keyboard's keys). */
    private fun SongCandidate.cleaned(): SongCandidate? {
        val t = title.trim().trim(*TRIM_MARKS)
        val a = artist?.trim()?.trim(*TRIM_MARKS)?.let(::withoutSentenceEnd)
            ?.takeIf { it.isNotEmpty() && !ImageNoise.isNoise(it) && !ImageNoise.isJunk(it) }
        // A single character is a title only when it was put in brackets (《糸》).
        val bracketed = rule == CandidateRule.Bracketed || rule == CandidateRule.Possessive
        if (t.isEmpty() || t.length > MAX_TITLE || (ImageNoise.isNoise(t) && !(bracketed && ImageNoise.isSingleSyllable(t)))) return null
        if (rule != CandidateRule.Labeled && ImageNoise.isJunk(t)) return null
        return copy(title = t, artist = a)
    }

    /**
     * An artist at the end of a sentence loses the sentence's last mark ("by Iris Kade." → "Iris Kade"), but initials
     * keep their dot ("M.I.A.").
     */
    private fun withoutSentenceEnd(artist: String): String {
        var a = artist
        while (a.isNotEmpty() && a.last() in SENTENCE_END) {
            val initials = a.last() == '.' && a.length >= 3 && a[a.length - 3] == '.' && a[a.length - 2].isLetter()
            if (initials) break
            a = a.dropLast(1).trimEnd()
        }
        return a
    }

    private const val SENTENCE_END = ".。,，!！?？;；…～~"

    private val TRIM_MARKS = charArrayOf(
        ' ', '　', '《', '》', '「', '」', '『', '』', '“', '”', '"', '〈', '〉', '＂', '，', ',', '。', '、', '：', ':', '·', '・',
    )
}

/** UI words and numbers that are never a song: likes, reposts, times, counts, single characters. */
object ImageNoise {
    private val NUMBERISH = Regex("""^[\d\s.,:：/\-+%·万千百亿wWkKmM]+$""")
    private val TIME = Regex("""^\d{1,2}[:：]\d{2}(?:[:：]\d{2})?$""")
    private val COUNTED = Regex("""^(?:赞|评论|转发|收藏|分享|回复|播放|喜欢|点赞|弹幕|关注|粉丝|좋아요|댓글|공유|조회수|재생|Likes?|Comments?|Shares?|Plays?)?\s*[\d.,]+\s*[万千만천wWkK]?\s*(?:赞|评论|转发|收藏|分享|回复|播放|次播放|人喜欢|条评论|万|千|회|개|likes?|comments?|shares?|plays?|views?)?$""", RegexOption.IGNORE_CASE)

    /** What apps put around a post or a player: never a song's name. */
    val UI_WORDS: Set<String> = setOf(
        "赞", "评论", "转发", "收藏", "关注", "已关注", "分享", "回复", "点赞", "喜欢", "播放", "暂停", "下载", "更多", "歌词",
        "评论区", "私信", "首页", "发现", "我的", "消息", "搜索", "返回", "完成", "取消", "全部", "热门", "最新", "推荐",
        "微博正文", "正文", "动态", "粉丝", "置顶", "展开", "收起", "查看更多", "打开", "链接", "网页链接", "相关推荐",
        "单曲循环", "列表循环", "随机播放", "下一首", "上一首", "播放列表", "立即播放", "加入歌单", "音质", "会员",
        "좋아요", "댓글", "공유", "팔로우", "팔로잉", "구독", "재생", "일시정지", "다음 곡", "이전 곡", "더보기", "가사", "답글", "저장",
        "다운로드", "검색", "홈", "보관함", "재생목록",
        "いいね", "フォロー", "リポスト", "返信", "シェア", "コメント", "再生", "ダウンロード", "歌詞", "もっと見る",
        "like", "likes", "share", "comment", "comments", "follow", "following", "repost", "reply", "play", "more", "lyrics",
        "pause", "next", "previous", "shuffle", "repeat", "queue", "download", "home", "search", "library", "now playing",
    )

    fun isNoise(text: String): Boolean {
        val t = text.trim()
        if (t.length < 2) return true
        if (NUMBERISH.matches(t) || TIME.matches(t) || COUNTED.matches(t)) return true
        if (fold(t) in UI_WORDS) return true
        if (t.startsWith("http", ignoreCase = true) || t.startsWith("www.", ignoreCase = true)) return true
        // Nothing but marks and digits.
        if (t.none { it.isLetter() }) return true
        return false
    }

    // ── Junk: what a photo of a keyboard, a code or a smudge reads as (YOI-97, "qhe") ────────────────────────

    /** A keyboard's rows (QWERTY, AZERTY, QWERTZ): three or more keys in a row are never a song. */
    private val KEY_ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm", "azertyuiop", "qsdfghjklm", "wxcvbn", "qwertzuiop", "yxcvbnm")

    private const val VOWELS = "aeiouyàáâãäåèéêëìíîïòóôõöùúûüý"

    /**
     * Latin letters no song is called: three or more keys of a keyboard's row ("asdf", "q w e r t y"), single letters
     * spaced out ("q w e"), a lowercase word with no vowel ("hjkl", "xkcd"), or a q before a consonant ("qhe"). Words
     * in capitals keep their letters (MGMT, BTS): bands write their names that way. Only Latin text is judged.
     */
    fun isJunk(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.any { it.isLetter() && !isLatin(it) }) return false
        val words = t.split(Regex("""\s+""")).filter(String::isNotEmpty)
        val letters = t.filter(Char::isLetter).lowercase()
        if (letters.isEmpty()) return false
        // Keys spaced out, one letter each: "q w e r t y", "a s d".
        if (words.size >= 3 && words.all { it.length == 1 }) return true
        // A run along a keyboard's row: "qwer", "asdf", "zxcv", "QWERTYUIOP".
        if (letters.length >= 3 && letters.length == t.count { !it.isWhitespace() } && KEY_ROWS.any { letters in it }) return true
        val word = words.singleOrNull() ?: return false
        if (word.any { !it.isLetter() } || word.length < 2) return false
        val lower = word.lowercase()
        val capitals = word.length >= 2 && word.all { it.isUpperCase() }
        if (capitals) return false
        // "qhe", "qwrt": a q with a consonant after it.
        if (Regex("q[bcdfghjklmnpqrstvwxz]").containsMatchIn(lower)) return true
        // "hjkl", "xkcd": a lowercase word of three or more letters and no vowel.
        if (lower.length >= 3 && lower.none { it in VOWELS }) return true
        return false
    }

    private fun isLatin(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c.code in 0x00C0..0x024F

    /**
     * Whether [candidate] was read by a rule that guesses: big letters with nothing named under them, or a single Latin
     * word (a short one most of all) with no artist, from anything but a label or a language model. Such a name shows
     * only once a search finds it ([ImageSongJudge.keeps]).
     */
    fun isWeak(candidate: SongCandidate): Boolean {
        if (candidate.doubtful) return true
        // Hangul a recognizer made up out of other letters ("1커 - 몸☆1" off "在晴天 - 周杰伦"): only a search can vouch for it.
        if (isGarbledHangul(candidate.title) || candidate.artist?.let(::isGarbledHangul) == true) return true
        if (candidate.rule == CandidateRule.Labeled || candidate.rule == CandidateRule.Model) return false
        if (candidate.artist != null) return false
        if (candidate.rule == CandidateRule.Layout) return true
        val t = candidate.title.trim()
        val oneLatinWord = t.isNotEmpty() && t.none(Char::isWhitespace) && t.all { (it.isLetter() && isLatin(it)) || it.isDigit() || it in "'’-" }
        return oneLatinWord
    }

    /** Numbers Korean writes right after its digits ("3월", "2002년", "1위"): a digit before them is no smudge. */
    private const val KOREAN_COUNTERS = "년월일시분초위번개명살집회부장곡화층호차주편"

    /** Marks that sit in real names beside Hangul ("봄날 (Spring Day)", "Love, Me!"). */
    private const val NAME_MARKS = "'’-.,!?&~·:()[]"

    /**
     * Hangul glued to digits or symbols in one word, as a Korean recognizer writes Chinese or Japanese it can't read
     * ("1커", "몸☆1"): a symbol in a word with Hangul, a digit after Hangul, or a digit before Hangul that isn't one of
     * Korean's counters ("3월", "2002년" are words).
     */
    fun isGarbledHangul(text: String): Boolean = text.trim().split(Regex("""\s+""")).any { word ->
        if (!OcrMerge.hasHangul(word)) return@any false
        val symbol = word.any { !it.isLetterOrDigit() && it !in NAME_MARKS }
        val firstHangul = word.indexOfFirst { OcrMerge.hasHangul(it.toString()) }
        val digitAfter = word.withIndex().any { (i, c) -> c.isDigit() && i > firstHangul }
        val digitBefore = firstHangul > 0 && word[firstHangul - 1].isDigit() && word[firstHangul] !in KOREAN_COUNTERS
        symbol || digitAfter || digitBefore
    }

    fun isSingleHan(text: String): Boolean = text.length == 1 && scriptOf(text[0].code) == TextScript.Han

    /** One Chinese character or one Hangul syllable: a whole title when it is bracketed (《糸》, ‘봄’). */
    fun isSingleSyllable(text: String): Boolean =
        isSingleHan(text) || (text.length == 1 && scriptOf(text[0].code) == TextScript.Hangul)

    /** Case, width and spaces folded: the same name however it was typed or read. */
    fun fold(text: String): String = normalizeNfkc(text)
        .lowercase()
        .replace(Regex("\\s+"), " ")
        .trim()
}
