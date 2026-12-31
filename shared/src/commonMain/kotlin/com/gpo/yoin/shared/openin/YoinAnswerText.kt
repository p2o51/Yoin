package com.gpo.yoin.shared.openin

/*
 * What an answer of an AI, Google Lens or a page wraps a song list in (YOI-226): Markdown, tables, labelled fields
 * ("Title: … / Artist: …"), full-width and circled numbers, the sentences before and after the list. Taken off or
 * recognized here, for [YoinTextSongListParser]. No lookbehind and one-character branches last in every alternation:
 * Kotlin/Native reads them the same then.
 */
internal object YoinAnswerText {

    private const val CJK = "\\u3040-\\u30ff\\u3400-\\u9fff"

    // ── one line ────────────────────────────────────────────────────────────────────────────────────────────

    private val imageRe = Regex("""!\[[^\]]*]\([^)\s]*\)""")
    private val linkRe = Regex("""\[([^\]]+)]\((?:https?|spotify):[^)\s]*\)""")
    private val boldRe = Regex("""\*\*(.+?)\*\*""")
    private val underBoldRe = Regex("""(^|\s)__(\S.*?)__(?=\s|$)""")
    private val italicRe = Regex("""(^|[\s(（「『/／|:：–—-])\*([^\s*](?:[^*]*[^\s*])?)\*(?=[\s)）」』,，.。/／|:：–—-]|$)""")
    private val underItalicRe = Regex("""(^|[\s(（「『/／|:：–—-])_([^\s_](?:[^_]*[^\s_])?)_(?=[\s)）」』,，.。/／|:：–—-]|$)""")
    private val codeRe = Regex("""`([^`]+)`""")
    private val strikeRe = Regex("""~~(.+?)~~""")
    private val escapeRe = Regex("""\\([\\`*_{}\[\]()#+.!|~>-])""")
    private val quoteLeadRe = Regex("""^(?:>\s*)+""")
    private val headingRe = Regex("""^#{1,6}\s+(\S.*)$""")
    private val citeRe = Regex("""(?:\s*\[\d{1,2}(?:\s*,\s*\d{1,2})*])+$""")
    private val wideDigitsRe = Regex("""^(\D{0,3})([０-９]{1,3})""")
    private val circledRe = Regex("""^([\u2460-\u2473\u3251-\u325f\u2776-\u277f])\s*""")
    private val wideAfterRe = Regex("""^(\d{1,3})\u3000+""")
    private val lateDotRe = Regex("""^(\d{1,3})\s+[.．、]\s*(?=\S)""")
    private val rankRe = Regex("""^第?\s*(\d{1,3})\s*(?:曲目|位|首)(?:\s*[:：.．、）)–—-]\s*|\s+)(\S.*)$""")
    private val rankQuoteRe = Regex("""^第?\s*(\d{1,3})\s*(?:曲目|位|首)([「『《].*)$""")
    private val ordinalRe = Regex("""(?i)^(?:no\.?|track|song|曲)\s*(\d{1,3})\s*[:：.．)）–—-]\s*(\S.*)$""")

    /** A line as [parser][YoinTextSongListParser] reads it: its [text], and whether it stood as a Markdown heading. */
    class Plain(val text: String, val heading: Boolean, val bold: Pair<String, String>?)

    /** [raw] without its Markdown, its number in plain digits. A line with none of that comes back as it was (trimmed). */
    fun plain(raw: String): Plain {
        var s = raw.trim()
        s = quoteLeadRe.replace(s, "")
        var heading = false
        headingRe.find(s)?.let { m ->
            heading = true
            s = m.groupValues[1].trimEnd('#', ' ')
        }
        s = imageRe.replace(s, " ")
        s = linkRe.replace(s) { it.groupValues[1] }
        val bold = boldLead(s)
        return Plain(number(unmarked(s).trim()), heading, bold)
    }

    private fun unmarked(text: String): String {
        var s = boldRe.replace(text) { it.groupValues[1] }
        s = underBoldRe.replace(s) { it.groupValues[1] + it.groupValues[2] }
        s = italicRe.replace(s) { it.groupValues[1] + it.groupValues[2] }
        s = underItalicRe.replace(s) { it.groupValues[1] + it.groupValues[2] }
        s = codeRe.replace(s) { it.groupValues[1] }
        s = strikeRe.replace(s) { it.groupValues[1] }
        s = escapeRe.replace(s) { it.groupValues[1] }
        return citeRe.replace(s, "")
    }

    private val boldLeadRe = Regex("""^(?:\*\s+)?[^\p{L}*]{0,8}\*\*([^*]+)\*\*\s*(\S.*)$""")

    /** "**Title** Artist", "**Title** (Artist)", "**Title**: Artist": what stands in bold and what follows it. */
    private fun boldLead(s: String): Pair<String, String>? {
        val m = boldLeadRe.find(s) ?: return null
        val title = m.groupValues[1].trim()
        if (title.endsWith(':') || title.endsWith('：')) return null
        var rest = unmarked(m.groupValues[2]).trim()
        if (rest.contains("**")) return null
        val inParens = (rest.startsWith('(') && rest.endsWith(')')) || (rest.startsWith('（') && rest.endsWith('）'))
        if (inParens) rest = rest.substring(1, rest.length - 1).trim()
        return if (title.isEmpty() || rest.isEmpty()) null else title to rest
    }

    /** "１．", "①", "第1位:", "1曲目 " as "1. ". */
    private fun number(text: String): String {
        var s = text
        circledRe.find(s)?.let { m -> return circled(m.groupValues[1][0]).toString() + ". " + s.substring(m.range.last + 1) }
        wideDigitsRe.find(s)?.let { m ->
            val digits = m.groupValues[2].map { '0' + (it - '０') }.joinToString("")
            val rest = s.substring(m.range.last + 1)
            s = m.groupValues[1] + digits + (if (rest.startsWith('．')) "." + rest.drop(1) else rest)
        }
        s = wideAfterRe.replace(s) { it.groupValues[1] + ". " }
        s = lateDotRe.replace(s) { it.groupValues[1] + ". " }
        rankRe.find(s)?.let { m -> return m.groupValues[1] + ". " + m.groupValues[2] }
        rankQuoteRe.find(s)?.let { m -> return m.groupValues[1] + ". " + m.groupValues[2] }
        ordinalRe.find(s)?.let { m -> return m.groupValues[1] + ". " + m.groupValues[2] }
        return s
    }

    private fun circled(c: Char): Int = when (c.code) {
        in 0x2460..0x2473 -> c.code - 0x2460 + 1
        in 0x3251..0x325F -> c.code - 0x3251 + 21
        else -> (c.code - 0x2776) % 10 + 1
    }

    // ── lines about the list ────────────────────────────────────────────────────────────────────────────────

    /** What an AI answer says around a list: whole lines of the page it was copied from. */
    private val residueRe = Regex(
        """(?i)^(?:ai overview|ai mode|ai による概要|aiによる概要|ai モード|aiモード|ai 概览|ai 模式|show more|show all|see more|learn more|""" +
            """もっと見る|さらに表示|すべて表示|詳細|展开|展开全部|显示更多|查看更多|copy|copy code|コピー|コピーする|复制|复制代码|sources?|""" +
            """情報源|出典|来源|google lens|google レンズ|gemini|chatgpt|share|共有|visual matches|search results|検索結果)$""",
    )

    private val strongRe = Regex(
        """(?i)^(?:here (?:is|are)|here['’]s|sure\b|certainly\b|of course\b|okay,|ok,|absolutely\b|i (?:found|can|have|could|was)\b|""" +
            """i['’](?:ve|ll|m)\b|let me know\b|would you\b|do you want\b|the (?:image|picture|photo|screenshot|list|text|handwritten|following)\b|""" +
            """this (?:is a|is the|list|image|picture|photo|screenshot|appears|looks|shows)\b|these (?:are|songs|tracks)\b|below (?:is|are)\b|""" +
            """(?:text|songs?|tracks?|titles?) (?:read|extracted|from|found|recognized|in) |the text\b|transcri(?:bed|ption)\b|based on\b|""" +
            """if you (?:want|need|would|['’]d|like)\b|please\b|feel free\b|hope (?:this|that)\b|note(?: that)?\b[:,]?|you can\b|some (?:of the )?titles\b)""" +
            """|以下の|以下は|以下に|次の通り|次のとおり|通りです|とおりです|読み取|書き起こ|抽出し|抽出さ|画像(?:の|から|に|は)|リストです|曲です。|""" +
            """いかがで|でしょうか|ましょうか|お気軽|必要であれば|ご希望|ご覧|""" +
            """以下是|以下为|如下|识别(?:到|出|结果|为)|提取(?:到|出|的)|图(?:中|片)(?:的|里|中|显示|是)|是否需要|要不要我|""" +
            """请告诉|整理(?:好|出|成|如下|为)|手写的|这(?:张|份)(?:图|歌单|清单)""",
    )

    /** Words a title has as well: a sentence only when the line is long or ends as one. */
    private val weakRe = Regex("""ください|如果你|如果您|需要我|帮你|帮您|为你|为您|我可以|这是一""")
    private val sentenceEndRe = Regex("""(?:[.!?。！？]|です|ます|ました|ません)[)）」』"”]?$""")
    private val politeRe = Regex("""(?:です|ます|ました|ません|でした|ですね|ますね|ください|吗|哦|呢|啦)[。！!？?～~]*$""")
    private val cjkRe = Regex("[$CJK]")
    private val spaceRe = Regex("""\s+""")

    private fun words(s: String) = spaceRe.split(s).count { w -> w.any(Char::isLetterOrDigit) }

    private fun isCjk(s: String) = cjkRe.containsMatchIn(s)

    fun isResidue(s: String): Boolean = residueRe.matches(s)

    /**
     * Whether [s] says something about the list instead of naming a song. [marked] (numbered, bulleted) and [pair]
     * (it has a title and an artist) lines are songs unless they are plainly a sentence.
     */
    fun isTalk(s: String, marked: Boolean, pair: Boolean): Boolean {
        if (isResidue(s)) return !marked
        val said = strongRe.containsMatchIn(s)
        val ends = sentenceEndRe.containsMatchIn(s)
        if (isCjk(s)) {
            val hinted = weakRe.containsMatchIn(s) && (s.length >= 12 || ends)
            val polite = politeRe.containsMatchIn(s)
            if (marked) return said && s.length >= 12 && (polite || ends)
            if (pair) return said && s.length >= 15 && (polite || ends || s.length >= 40)
            return (said && s.length >= 6) || hinted || (polite && s.length >= 12) || (s.endsWith('。') && s.length >= 8) || s.length > 60
        }
        val count = words(s)
        if (marked || pair) return said && ends && count >= 7
        return (said && (count >= 4 || ends)) || (ends && count >= (if (s.endsWith('?')) 9 else 6)) || count >= 14
    }

    // ── labelled fields ─────────────────────────────────────────────────────────────────────────────────────

    enum class Field { Title, Artist, ListName, Other }

    private const val TITLE_WORDS = "曲名|楽曲名|楽曲|タイトル|歌名|歌曲名|歌曲名称|歌曲|标题|曲目|song title|track title|song name|song|title|track|name"
    private const val ARTIST_WORDS =
        "アーティスト名|アーティスト|歌手名|歌手|艺术家|艺人|演唱者|演唱|原唱|歌唱|バンド|artists?|artist name|singers?|bands?|performers?|performed by"
    private const val LIST_WORDS = "歌单名|歌单|歌单名称|プレイリスト名|プレイリスト|セットリスト|playlist name|playlist|setlist"
    private const val OTHER_WORDS =
        "专辑|所属专辑|アルバム名|アルバム|収録アルバム|収録|album|发行时间|发行年份|发行|年份|年代|リリース日|リリース年|リリース|発売日|発売|released?|release date|year|" +
            "作词|作詞|作曲|编曲|編曲|lyrics|composer|composed by|written by|producers?|ジャンル|流派|风格|genres?|时长|再生時間|duration|length|" +
            "备注|備考|说明|説明|理由|特徴|メモ|notes?|description|why|about|链接|リンク|links?|url|语言|言語|language"
    private val fieldRe = Regex("""(?i)^($TITLE_WORDS|$ARTIST_WORDS|$LIST_WORDS|$OTHER_WORDS)\s*[:：]\s*(.*)$""")
    private val titleWordRe = Regex("(?i)^(?:$TITLE_WORDS)$")
    private val artistWordRe = Regex("(?i)^(?:$ARTIST_WORDS)$")
    private val listWordRe = Regex("(?i)^(?:$LIST_WORDS)$")
    private val fieldGapRe = Regex(
        """(?i)\s*(?:[,，、;；|｜/／·]|\s[–—-]\s|\s)\s*(?=(?:$TITLE_WORDS|$ARTIST_WORDS|$OTHER_WORDS)\s*[:：])""",
    )

    fun fieldOf(word: String): Field? = word.trim().let { w ->
        when {
            titleWordRe.matches(w) -> Field.Title
            artistWordRe.matches(w) -> Field.Artist
            listWordRe.matches(w) -> Field.ListName
            else -> null
        }
    }

    /** "Title: X, Artist: Y" as its fields in order; empty when [s] doesn't start with a label. */
    fun fields(s: String): List<Pair<Field, String>> {
        if (!fieldRe.containsMatchIn(s)) return emptyList()
        return fieldGapRe.split(s).mapNotNull { part ->
            val m = fieldRe.find(part.trim()) ?: return@mapNotNull null
            (fieldOf(m.groupValues[1]) ?: Field.Other) to m.groupValues[2].trim()
        }.takeIf { all -> all.any { it.second.isNotEmpty() } }.orEmpty()
    }

    private val orderRe = Regex(
        "(?i)(?:^|[^\\p{L}])(?:($TITLE_WORDS)\\s*(?:[/／|｜・,，、–—-]|\\s)\\s*($ARTIST_WORDS)|($ARTIST_WORDS)\\s*(?:[/／|｜・,，、–—-]|\\s)\\s*($TITLE_WORDS))(?:$|[^\\p{L}])",
    )

    /**
     * "曲名 / アーティスト", "(Artist - Title)": a line that names the order of the two parts. True: the title first;
     * null when the line is something else.
     */
    fun titleFirst(s: String): Boolean? {
        val m = orderRe.find(s) ?: return null
        val rest = s.removeRange(m.range).count(Char::isLetterOrDigit)
        if (rest > 12 && !strongRe.containsMatchIn(s)) return null
        return m.groupValues[1].isNotEmpty()
    }

    // ── tables ──────────────────────────────────────────────────────────────────────────────────────────────

    private val ruleRe = Regex("""^\|?\s*:?-{2,}:?\s*(?:\|\s*:?-{2,}:?\s*)*\|?$""")

    fun isTableRule(s: String): Boolean = s.contains('|') && ruleRe.matches(s)

    /** The cells of a table's row ("| a | b |", or tabs between them); null when [raw] is none. */
    fun cells(raw: String): List<String>? {
        val s = raw.trim()
        if (s.length > 2 && s.startsWith('|') && s.endsWith('|')) return s.substring(1, s.length - 1).split('|').map { plain(it).text }
        if (raw.trim('\n').contains('\t')) return s.split('\t').map { plain(it).text }
        return null
    }

    /** "a | b" inside a table whose outer bars were left out. */
    fun openCells(raw: String): List<String>? =
        raw.trim().takeIf { it.contains('|') }?.trim('|')?.split('|')?.map { plain(it).text }

    private val onlyNumberRe = Regex("""^[#\d\s.:：()-]*$""")

    /** Which of the columns holds the title and which the artist; the table's own [header] says so, or the first two with words. */
    class Columns(val title: Int, val artist: Int?, val named: Boolean)

    fun columns(header: List<String>, rows: List<List<String>>): Columns? {
        val roles = header.map(::fieldOf)
        val title = roles.indexOf(Field.Title)
        val artist = roles.indexOf(Field.Artist)
        if (title >= 0 || artist >= 0) {
            val named = if (title >= 0) title else worded(header, rows).firstOrNull { it != artist } ?: return null
            return Columns(named, artist.takeIf { it >= 0 }, named = true)
        }
        val worded = worded(header, rows)
        return Columns(worded.firstOrNull() ?: return null, worded.getOrNull(1), named = false)
    }

    private fun worded(header: List<String>, rows: List<List<String>>): List<Int> =
        header.indices.filter { i -> rows.any { row -> row.getOrNull(i)?.let { it.isNotEmpty() && !onlyNumberRe.matches(it) } == true } }

    // ── a list on one line ──────────────────────────────────────────────────────────────────────────────────

    private val inlineNumberRe = Regex("""(^|\s)(\d{1,3})(?:[.．、)）]\s*|:\s+)(?=\D)""")

    /** "1. A 2. B 3. C" on one line, cut before every number that counts on; one part when it isn't that. */
    fun numbered(raw: String): List<String> {
        val cuts = ArrayList<Int>()
        var next = -1
        for (m in inlineNumberRe.findAll(raw)) {
            val n = m.groupValues[2].toInt()
            if (cuts.isEmpty()) {
                if (raw.substring(0, m.range.first).count(Char::isLetterOrDigit) > 0 && n != 1) continue
                cuts += m.range.first
                next = n + 1
            } else if (n == next) {
                cuts += m.range.first
                next++
            }
        }
        if (cuts.size < 3 && !(cuts.size == 2 && next == 3)) return listOf(raw)
        val parts = ArrayList<String>()
        if (cuts.first() > 0) parts += raw.substring(0, cuts.first())
        cuts.forEachIndexed { i, from -> parts += raw.substring(from, cuts.getOrElse(i + 1) { raw.length }) }
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }
}
