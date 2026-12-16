package com.gpo.yoin.data.inbox.image

/*
 * Names of songs in the text read off a screenshot (YOI-97): what to look for in the listener's accounts. Only
 * candidates: nothing here is shown until a search finds it ([ImageSongFinder]).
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
) {
    /** The same candidate however it was written: folded title (and artist). */
    val key: String get() = ImageNoise.fold(title)
}

/**
 * Picks the candidates out of what was read. The rules ([RuleSongExtractor]) run everywhere today.
 *
 * Extension point: a smarter extractor plugs in here — e.g. Gemini Nano through the ML Kit GenAI Prompt API
 * (`com.google.mlkit:genai-prompt`, already a dependency) on devices with AICore, asked for `{title, artist}` as
 * structured output from [OcrText.text]. It would run before the rules ([CombinedExtractor] keeps the first of each
 * title), on the device only, and its answers still go through [ImageSongFinder] like any other. Not added now: it
 * runs on Pixel 9 and newer only, and the test tablet can't run it.
 */
fun interface SongCandidateExtractor {
    fun extract(text: OcrText): List<SongCandidate>
}

/** Several extractors in turn, each title once (the first extractor's reading of it), at most [limit]. */
class CombinedExtractor(private val extractors: List<SongCandidateExtractor>, private val limit: Int = MAX_CANDIDATES) :
    SongCandidateExtractor {
    override fun extract(text: OcrText): List<SongCandidate> =
        extractors.flatMap { it.extract(text) }.distinctBy { it.key }.take(limit)

    companion object {
        /** No more than this many names from one picture go to search (Rebecca: 3–5). */
        const val MAX_CANDIDATES = 5
    }
}

/** The rules, in [CandidateRule]'s order: labelled lines, possessives, the layout, brackets, dashes, "by". */
object RuleSongExtractor : SongCandidateExtractor {

    override fun extract(text: OcrText): List<SongCandidate> {
        val lines = text.lines
        val found = ArrayList<SongCandidate>()
        found += labeled(lines)
        lines.forEachIndexed { i, line -> found += possessive(line.text, i) }
        found += layout(lines)
        lines.forEachIndexed { i, line -> found += bracketed(line.text, i) }
        lines.forEachIndexed { i, line -> dash(line.text, i)?.let(found::add) }
        lines.forEachIndexed { i, line -> by(line.text, i)?.let(found::add) }
        // A title split over two lines inside one bracket ("《さよーならまた\nいつか！》"): read across the break.
        found += bracketedAcross(lines)
        return found
            .mapNotNull { it.cleaned() }
            .distinctBy { it.key }
            .take(CombinedExtractor.MAX_CANDIDATES)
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
        "听到", "听了", "听", "到", "是", "了", "在", "放", "播", "唱", "推荐", "安利", "还有", "和", "跟", "与", "及",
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
        if (katakana != null && katakana.length >= 2) return katakana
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

    // ── The layout: a big title, a smaller artist just below ───────────────────────────────────────

    private fun layout(lines: List<OcrLine>): List<SongCandidate> {
        val usable = lines.withIndex().filter { (_, l) -> !ImageNoise.isNoise(l.text) && l.text.length <= MAX_TITLE }
        if (usable.size < 2) return emptyList()
        val heights = lines.map { it.height }.sorted()
        val median = heights[heights.size / 2]
        return usable
            .filter { (_, l) -> l.height >= median * BIG_LINE }
            .sortedByDescending { it.value.height }
            .take(2)
            .map { (i, big) ->
                val below = lines.withIndex().firstOrNull { (j, l) ->
                    j != i && l.top >= big.bottom - big.height * 0.2f && l.top - big.bottom <= big.height * 1.2f &&
                        l.height in (big.height * 0.4f).toInt()..(big.height * 0.95f).toInt() &&
                        (kotlin.math.abs(l.left - big.left) <= big.width / 2 || kotlin.math.abs(l.centerX - big.centerX) <= big.width / 3) &&
                        !ImageNoise.isNoise(l.text)
                }
                SongCandidate(big.text, below?.value?.text, CandidateRule.Layout, listOfNotNull(i, below?.index))
            }
    }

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
        val open = a.indexOfLast { it in OPEN }
        if (open < 0 || a.indexOfFirst { it in CLOSE } > open) return@mapNotNull null
        val close = b.indexOfFirst { it in CLOSE }
        if (close < 0) return@mapNotNull null
        val title = a.substring(open + 1) + b.substring(0, close)
        val particle = a.substring(0, open).trimEnd()
        val artist = when {
            particle.endsWith("的") || particle.endsWith("の") || particle.endsWith("의") -> artistBefore(particle.dropLast(1), withParticle = true)
            else -> artistBefore(particle, withParticle = false)
        }
        SongCandidate(title, artist, if (artist != null) CandidateRule.Possessive else CandidateRule.Bracketed, listOf(i, i + 1))
    }

    // ── "A - B", "title by artist" ─────────────────────────────────────────────────────────────────

    private val DASH = Regex("""^(.{1,40}?)\s*(?:\s[-－]\s|[–—―]|\s/\s)\s*(.{1,40})$""")
    private val BY = Regex("""^(.{1,40}?)\s+by\s+(.{1,40})$""", RegexOption.IGNORE_CASE)

    private fun dash(text: String, line: Int): SongCandidate? {
        val m = DASH.find(text.trim()) ?: return null
        val (a, b) = m.destructured
        if (ImageNoise.isNoise(a) || ImageNoise.isNoise(b)) return null
        // Mostly "title - artist" in players and share cards: the finder tries the other way round too.
        return SongCandidate(a, b, CandidateRule.Dash, listOf(line), swappable = true)
    }

    private fun by(text: String, line: Int): SongCandidate? {
        val m = BY.find(text.trim()) ?: return null
        val (title, artist) = m.destructured
        if (ImageNoise.isNoise(title) || ImageNoise.isNoise(artist)) return null
        return SongCandidate(title, artist, CandidateRule.By, listOf(line))
    }

    private const val MAX_TITLE = 40

    /** Trimmed of the marks around it; null when what is left is noise. */
    private fun SongCandidate.cleaned(): SongCandidate? {
        val t = title.trim().trim(*TRIM_MARKS)
        val a = artist?.trim()?.trim(*TRIM_MARKS)?.takeIf { it.isNotEmpty() && !ImageNoise.isNoise(it) }
        // A single character is a title only when it was put in brackets (《糸》).
        val bracketed = rule == CandidateRule.Bracketed || rule == CandidateRule.Possessive
        if (t.isEmpty() || t.length > MAX_TITLE || (ImageNoise.isNoise(t) && !(bracketed && ImageNoise.isSingleSyllable(t)))) return null
        return copy(title = t, artist = a)
    }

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

    fun isSingleHan(text: String): Boolean = text.length == 1 && Character.UnicodeScript.of(text[0].code) == Character.UnicodeScript.HAN

    /** One Chinese character or one Hangul syllable: a whole title when it is bracketed (《糸》, ‘봄’). */
    fun isSingleSyllable(text: String): Boolean =
        isSingleHan(text) || (text.length == 1 && Character.UnicodeScript.of(text[0].code) == Character.UnicodeScript.HANGUL)

    /** Case, width and spaces folded: the same name however it was typed or read. */
    fun fold(text: String): String = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
        .lowercase(java.util.Locale.ROOT)
        .replace(Regex("\\s+"), " ")
        .trim()
}
