package com.gpo.yoin.shared.openin

/*
 * Inbox phase 1 (#yoin:#120, Rebecca's plan「纯文本拆歌单」): a song list typed or pasted as plain text — a friend's
 * recommendations in a chat, a concert setlist, a post's track list — split into songs on the phone, by local rules
 * only (no model, no network). The Inbox shows the result on a confirm page (tick, swap title and artist) before it
 * keeps it as a playlist entry and matches it in the listener's accounts like a shared NetEase / QQ Music playlist.
 * Android and iOS read the same rules from here.
 */

/** One song read from a line: [artist] null when the line had no separator. */
data class YoinTextSong(
    val title: String,
    val artist: String?,
    /** The line as it was typed (trimmed), for the confirm page's undo and for tests. */
    val line: String,
    /** The line had two parts with nothing saying which is the title: the confirm page offers a swap. */
    val ambiguous: Boolean,
)

/** A line of the text, and the song it was taken for; null: a line about the list, or nothing Yoin reads as a song. */
data class YoinTextLine(val text: String, val song: YoinTextSong?)

/** How a text is split into songs (YOI-226: "split again"). */
enum class YoinTextSongRule {
    /** Yoin decides which part of a line is the title. */
    Auto,
    TitleFirst,
    ArtistFirst,

    /** Every line is a title, whatever separators it has. */
    WholeLine,
}

/** What a block of text reads as: an optional heading (the playlist's name) and its songs, in order. */
data class YoinTextSongList(
    val title: String?,
    val songs: List<YoinTextSong>,
    /** How many of the lines were numbered or bulleted ("1.", "•", "-"). */
    val markedLines: Int = 0,
    /** Every line of the text in its order, with what it was taken for. */
    val lines: List<YoinTextLine> = emptyList(),
) {
    /**
     * Enough to offer "make a playlist" for: two songs or more, and the text looks like a list — at least two lines
     * name an artist, or at least two are numbered / bulleted (a two-line chat message is not a list of two titles).
     */
    val isList: Boolean
        get() = songs.size >= MIN_SONGS && (songs.count { it.artist != null } >= MIN_SONGS || markedLines >= MIN_SONGS)

    companion object {
        const val MIN_SONGS = 2

        /** At most this many songs are read (a long post's tail is dropped, as a shared playlist's is). */
        const val MAX_SONGS = 500
    }
}

object YoinTextSongListParser {

    private const val MAX_LINE = 120

    /** Reads [text]; never throws. A single line with list separators (、；; |) is split on them. */
    fun parse(text: String): YoinTextSongList = parse(text, YoinTextSongRule.Auto)

    /**
     * [text] split by [rule]. What an AI's answer or a page puts around a list — Markdown, a table, labelled fields,
     * the sentences before and after it ([YoinAnswerText]) — is taken off or left out (YOI-226).
     */
    fun parse(text: String, rule: YoinTextSongRule): YoinTextSongList {
        val rows = rows(text)
        readTables(rows)
        readFields(rows)
        val order = readOrder(rows)
        val layout = Layout.of(rows.filter { !it.read }, ordered = order != null)
        joinArtists(rows, layout)
        val title = readTitle(rows)
        var count = 0
        for (row in rows) {
            if (!row.read) row.song = songOf(row, layout, rule)
            if (row.song != null && ++count > YoinTextSongList.MAX_SONGS) row.song = null
        }
        val marked = rows.count { it.marked && it.song != null }
        val songs = ordered(rows.mapNotNull { it.song }, rule, order)
        var at = 0
        val lines = rows.filter { !it.joined }.map { row -> YoinTextLine(row.raw, if (row.song != null) songs[at++] else null) }
        return YoinTextSongList(title ?: rows.firstNotNullOfOrNull { it.name }, songs, marked, lines)
    }

    /** One line read on its own ("split again" after a line was cut or two were joined); null when it holds no song. */
    fun parseLine(line: String, rule: YoinTextSongRule): YoinTextSong? {
        val text = line.trim()
        val plain = YoinAnswerText.plain(text)
        val fields = YoinAnswerText.fields(clean(plain.text, keepListWords = true).orEmpty())
        val row = Row(text, 0, plain)
        val song = songOfFields(row, fields) ?: songOf(row, Layout.of(listOf(row), ordered = false), rule) ?: return null
        return ordered(listOf(song), rule, null).single()
    }

    // ── the lines of the text ───────────────────────────────────────────────────────────────────────────────

    private class Row(var raw: String, val indent: Int, plain: YoinAnswerText.Plain) {
        var text: String = plain.text
        val heading = plain.heading
        val bold = plain.bold

        /** Cleaned: null when the line holds nothing a song could be. */
        var clean: String? = clean(text)
        val marked: Boolean = markerRe.find(text)?.range?.first == 0
        val number: Int? = numberRe.find(text)?.groupValues?.get(1)?.toInt()
        val pair: Boolean get() = clean?.let(::hasPair) == true
        var song: YoinTextSong? = null

        /** Already known for what it is: a song, or a line about the list. */
        var read = false

        /** Part of the line before it. */
        var joined = false

        /** The list's name, when this line gives it. */
        var name: String? = null

        fun aside() {
            read = true
            song = null
        }
    }

    private fun rows(text: String): List<Row> {
        val raw = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').filter { it.isNotBlank() }
        val lines = when (raw.size) {
            1 -> YoinAnswerText.numbered(raw[0].trim()).takeIf { it.size > 1 } ?: splitInline(raw[0].trim())
            else -> raw.flatMap { line -> YoinAnswerText.numbered(line).takeIf { it.size > 2 } ?: listOf(line) }
        }
        val rows = ArrayList<Row>(lines.size)
        for (line in lines) {
            val row = Row(line.trim(), line.length - line.trimStart().length, YoinAnswerText.plain(line))
            val before = rows.lastOrNull()
            // "Title /" and its artist on the next line, or the other way round.
            if (before != null && !row.marked && !line.contains('\t') &&
                (openEndRe.containsMatchIn(before.text) || openStartRe.containsMatchIn(row.text)) &&
                before.text.length + row.text.length < MAX_LINE && '|' !in before.text + row.text
            ) {
                rows[rows.lastIndex] = Row(before.raw + " " + row.raw, before.indent, YoinAnswerText.plain(before.raw + " " + row.raw))
            } else {
                rows += row
            }
        }
        return rows
    }

    private val numberRe = Regex("""^[(（\[【]?(\d{1,3})(?:[.)、:：）\]】．]|\s)""")
    private val openEndRe = Regex("""\S\s*(?:\s[–—-]|/|／|——)$""")
    private val openStartRe = Regex("""^(?:/|／|——)\s*\S""")

    /** Tables: the cells under "title" and "artist", or the first two columns with words. */
    private fun readTables(rows: List<Row>) {
        var i = 0
        while (i < rows.size) {
            val ruled = rows.getOrNull(i + 1)?.let { YoinAnswerText.isTableRule(it.raw) } == true
            val header = if (ruled) YoinAnswerText.openCells(rows[i].raw) else YoinAnswerText.cells(rows[i].raw)
            if (header == null || header.size < 2) {
                i++
                continue
            }
            val from = if (ruled) i + 2 else i + 1
            var to = from
            val body = ArrayList<List<String>>()
            while (to < rows.size) {
                val cells = (if (ruled) YoinAnswerText.openCells(rows[to].raw) else YoinAnswerText.cells(rows[to].raw)) ?: break
                body += cells
                to++
            }
            val columns = YoinAnswerText.columns(header, body.ifEmpty { listOf(header) })
            if (columns == null || (!ruled && !columns.named && body.isEmpty())) {
                i++
                continue
            }
            (i until to).forEach { rows[it].aside() }
            if (!ruled && !columns.named) rows[i].song = songOfCells(rows[i], header, columns)
            body.forEachIndexed { n, cells -> rows[from + n].song = songOfCells(rows[from + n], cells, columns) }
            i = to
        }
    }

    private fun songOfCells(row: Row, cells: List<String>, columns: YoinAnswerText.Columns): YoinTextSong? {
        val title = clean(cells.getOrNull(columns.title).orEmpty()) ?: return null
        val artist = columns.artist?.let { cells.getOrNull(it) }?.let { clean(it) }
        if (artist == null && columns.artist == null) return split(row.raw, title)
        return YoinTextSong(quoted(title)?.first ?: title, artist, row.raw, ambiguous = !columns.named && artist != null)
    }

    /** "Title: …" and "Artist: …", on one line or on lines of their own; other labels are about the song. */
    private fun readFields(rows: List<Row>) {
        var song: Row? = null
        for (row in rows) {
            if (row.read) {
                song = null
                continue
            }
            val fields = YoinAnswerText.fields(clean(row.text, keepListWords = true).orEmpty())
            if (fields.isEmpty()) {
                song = row
                continue
            }
            val known = songOfFields(row, fields)
            val artist = fields.firstOrNull { it.first == YoinAnswerText.Field.Artist }?.second?.ifEmpty { null }
            val before = song
            when {
                known != null -> {
                    row.read = true
                    row.song = known
                    song = row
                }
                artist != null && before != null && (if (before.song == null) !before.pair else before.song?.artist == null) -> {
                    val title = before.song?.title ?: before.clean?.let { quoted(it)?.first ?: it }
                    row.aside()
                    if (title != null) {
                        before.raw = before.raw + "\n" + row.raw
                        before.read = true
                        before.song = YoinTextSong(title, artist, before.raw, ambiguous = false)
                        row.joined = true
                    }
                }
                else -> {
                    row.aside()
                    row.name = fields.firstOrNull { it.first == YoinAnswerText.Field.ListName }?.second?.ifEmpty { null }
                }
            }
        }
    }

    private fun songOfFields(row: Row, fields: List<Pair<YoinAnswerText.Field, String>>): YoinTextSong? {
        val title = fields.firstOrNull { it.first == YoinAnswerText.Field.Title }?.second?.ifEmpty { null } ?: return null
        val artist = fields.firstOrNull { it.first == YoinAnswerText.Field.Artist }?.second?.ifEmpty { null }
        val name = clean(title) ?: return null
        return if (artist == null) split(row.raw, name) else YoinTextSong(quoted(name)?.first ?: name, artist, row.raw, ambiguous = false)
    }

    /** The line that names the order ("曲名 / アーティスト"), which is no song; true when the title comes first. */
    private fun readOrder(rows: List<Row>): Boolean? {
        for (row in rows) {
            if (row.read || row.number != null) continue
            val first = YoinAnswerText.titleFirst(row.text) ?: continue
            row.aside()
            return first
        }
        return null
    }

    /** What the lines have in common: whether they are numbered, and what stands between title and artist. */
    private class Layout(val numbered: Boolean, val slashes: Boolean, val gaps: Boolean, val commas: Boolean) {
        companion object {
            fun of(rows: List<Row>, ordered: Boolean): Layout {
                val numbers = rows.mapNotNull { it.number }
                val rising = numbers.zipWithNext().count { (a, b) -> b == a + 1 || b == 1 }
                val songs = rows.filter { it.clean != null && !(it.number == null && YoinAnswerText.isTalk(it.clean!!, it.marked, it.pair)) }
                val slashed = songs.count { row -> slashed(row.clean!!) != null }
                val gapped = songs.count { gapRe.matches(it.text) && !it.pair }
                return Layout(
                    numbered = numbers.size >= 3 && rising * 2 >= numbers.size,
                    slashes = slashed >= 2 && slashed * 10 >= songs.size * 7,
                    gaps = gapped >= 2 && gapped * 10 >= songs.size * 6,
                    // Only under a line that says "Title, Artist": a comma is a title's or a name's else.
                    commas = ordered && songs.count { !it.pair && commaRe.matches(it.clean!!) } * 10 >= songs.size * 7,
                )
            }
        }
    }

    private val commaRe = Regex("""^([^,，、]+)[,，、]\s*([^,，、]+)$""")

    /** Two parts with a wide space between them ("夜の庭　白瀬ナギ"). */
    private val gapRe = Regex("""^(.*?\S)(?:\u3000+|\s{2,})(\S(?:(?!\s{2}|\u3000).)*)$""")

    /** Titles with a line of its own under each, which is the artist: under a number, or further in than its title. */
    private fun joinArtists(rows: List<Row>, layout: Layout) {
        val open = rows.filter { !it.read && it.clean != null }
        val edge = open.minOfOrNull { it.indent } ?: return
        val isTitle: (Row) -> Boolean = if (layout.numbered) ({ it.number != null }) else ({ it.marked && it.indent == edge })
        if (!layout.numbered && open.none { it.indent > edge }) return
        val pairs = ArrayList<Pair<Row, Row>>()
        var titles = 0
        rows.forEachIndexed { i, row ->
            if (row.read || !isTitle(row)) return@forEachIndexed
            titles++
            val under = rows.getOrNull(i + 1)?.takeIf { !isTitle(it) && !it.read && (layout.numbered || it.indent > edge) }
            val name = under?.clean ?: return@forEachIndexed
            if (!row.pair && !under.pair && !under.heading && name.length <= MAX_NAME && name.last() !in ".。!！?？:：") {
                pairs += row to under
            }
        }
        if (pairs.size < 2 || pairs.size * 2 < titles) return
        for ((row, under) in pairs) {
            val title = row.clean ?: continue
            row.raw = row.raw + "\n" + under.raw
            row.read = true
            row.song = YoinTextSong(title, under.clean, row.raw, ambiguous = true)
            under.aside()
            under.joined = true
        }
    }

    /** The list's name: its first line when that reads as a heading; sentences before it are none. */
    private fun readTitle(rows: List<Row>): String? {
        if (rows.size <= 2) return null
        for ((i, row) in rows.withIndex()) {
            if (row.read) {
                if (row.song != null) return null
                continue
            }
            val shown = row.text.trim().trimEnd(':', '：')
            val head = clean(shown, keepListWords = true)
            // "す。" is the end of the sentence before it, on a line of its own.
            val tail = head != null && row.number == null && head.endsWith('。') && head.length <= 6
            if (head != null && (tail || YoinAnswerText.isTalk(head, row.marked, row.pair))) {
                row.aside()
                continue
            }
            val rest = rows.drop(i + 1).filter { !it.read || it.song != null }
            if (head != null && rest.size >= 2 && (row.heading && !row.pair && row.number == null || isHeading(row.text, head, rest))) {
                row.aside()
                return head
            }
            // Noise (hashtags, a lone link) before the list's name is skipped; a song ends the search.
            if (row.clean != null) return null
        }
        return null
    }

    private fun songOf(row: Row, layout: Layout, rule: YoinTextSongRule): YoinTextSong? {
        val cleaned = row.clean ?: return null
        val s = if (row.marked) keepNumberInTitle(row.text, cleaned) else cleaned
        if (YoinAnswerText.isTalk(s, row.marked, hasPair(s))) return null
        if (rule == YoinTextSongRule.WholeLine) return YoinTextSong(s, null, row.raw, ambiguous = false)
        val gap = if (layout.gaps) gapRe.find(markerRe.replace(row.text, "")) else null
        val pair = gap != null || layout.commas || hasPair(s) || (layout.slashes && slashed(s) != null)
        if (row.number == null && !pair) {
            if (row.text.endsWith(':') || row.text.endsWith('：') || row.heading) return null
            // Between or after numbered songs: what is said about them.
            if (layout.numbered && (!row.marked || row.indent > 0)) return null
        }
        gap?.let { m -> return YoinTextSong(m.groupValues[1].trim(), m.groupValues[2].trim(), row.raw, ambiguous = true) }
        if (layout.commas && !hasPair(s)) {
            commaRe.find(s)?.let { m -> return YoinTextSong(m.groupValues[1].trim(), m.groupValues[2].trim(), row.raw, ambiguous = true) }
        }
        row.bold?.let { (title, rest) ->
            val artist = clean(rest.trimArtist())?.let(::name)
            val whole = keepNumberInTitle("- $title", clean(title) ?: return@let)
            if (artist != null && !hasPair(whole) && artist.length <= MAX_NAME) {
                return YoinTextSong(whole, artist, row.raw, ambiguous = !byLeadRe.containsMatchIn(rest))
            }
        }
        if (layout.slashes && quoted(s) == null) {
            slashed(s)?.let { (a, b) -> return YoinTextSong(a, b, row.raw, ambiguous = true) }
        }
        val song = split(row.raw, s) ?: return null
        return song.copy(artist = song.artist?.let(::name))
    }

    private val byLeadRe = Regex("""(?i)^(?:by|[–—-]\s*by)\s""")

    /** The artist without what an answer adds after it: "X – a dreamy tune from 2010", "X (2019)". */
    private fun name(artist: String): String {
        val said = saidRe.find(artist)
        val short = if (said != null && said.range.first > 0) artist.substring(0, said.range.first) else artist
        return yearRe.replace(short, "").trim().ifEmpty { artist }
    }

    private val saidRe = Regex("""(?:\s[–—-]\s|:\s|：|。)(?:\S+\s+){3,}\S.*$|(?:\s[–—-]\s|:\s|：|。)[^\s]*[\u3040-\u30ff\u3400-\u9fff][^\s]{11,}.*$""")
    private val yearRe = Regex("""\s*[(（](?:19|20)\d{2}年?[)）]$""")

    /**
     * "1. 99 Nights": the line's own number is taken off, the title's stays ("(3) 03:45 …" is a number and a time).
     * [cleaned] otherwise.
     */
    private fun keepNumberInTitle(text: String, cleaned: String): String {
        val m = ownNumberRe.find(text) ?: return cleaned
        val rest = text.substring(m.range.last + 1)
        if (!titleNumberRe.containsMatchIn(rest)) return cleaned
        val number = titleNumberRe.find(rest)!!.value
        return if (cleaned.startsWith(number)) cleaned else clean(rest.substring(number.length))?.let { number + it } ?: cleaned
    }

    private val ownNumberRe = Regex("""^(?:[(（\[【]?\d{1,3}[.)、）\]】．]+\s*|[*•●▪-]\s+)""")
    private val titleNumberRe = Regex("""^\d{1,3}\s+(?=[\p{L}])""")

    /** "Title/Artist" where the list's lines have slashes: at the spaced one, else the only one, else the last. */
    private fun slashed(s: String): Pair<String, String>? {
        val spaced = s.indexOf(" / ").takeIf { it > 0 }
        val full = s.indexOf('／').takeIf { it > 0 }
        // "Rain - AB/CD": the slash is a name's.
        if (spaced == null && full == null && separated(s) != null && tightSlashRe.find(s) == null) return null
        val at = spaced?.plus(1) ?: full ?: s.lastIndexOf('/').takeIf { it > 0 && !betweenDigits(s, it) } ?: return null
        val a = s.substring(0, at).trim()
        val b = s.substring(at + 1).trim()
        return if (a.isEmpty() || b.isEmpty()) null else a to b
    }

    private fun betweenDigits(s: String, at: Int) = s.getOrNull(at - 1)?.isDigit() == true && s.getOrNull(at + 1)?.isDigit() == true

    private fun ordered(songs: List<YoinTextSong>, rule: YoinTextSongRule, titleFirst: Boolean?): List<YoinTextSong> = when {
        rule == YoinTextSongRule.TitleFirst -> songs.map { if (it.ambiguous) it.copy(ambiguous = false) else it }
        rule == YoinTextSongRule.ArtistFirst -> songs.map { if (it.ambiguous) it.swapped().copy(ambiguous = false) else it }
        titleFirst != null -> songs.map { s -> if (!s.ambiguous) s else (if (titleFirst) s else s.swapped()).copy(ambiguous = false) }
        else -> orient(songs)
    }

    private const val MAX_NAME = 40

    // ── one line ────────────────────────────────────────────────────────────────────────────────────────────

    private val urlRe = Regex("""(?i)\b(?:https?://|www\.)\S+""")
    private val hashtagRe = Regex("""#[^#\s]+#?""")

    /** Leading list markers: 1. 1) 1、 01 (1) [1] #1 - * • · ● ○ ▶ → ✓ and the like. */
    private val markerRe = Regex(
        """^(?:[\(\[（【]?\d{1,3}[\)\]）】]?[\.\)、:：\s]\s*|#\d{1,3}\s*|[-–—*•·●○◦▪▫■□►▶▷→➤✓✔☑️◆◇★☆♪♫♬]+\s*)+""",
    )

    /** A time at either end: 0:00, 01:23, 1:02:03, (3:45), [03:45]. */
    private val timeRe = Regex("""^[\(\[]?\d{1,2}:\d{2}(?::\d{2})?[\)\]]?\s*|\s*[\(\[]?\d{1,2}:\d{2}(?::\d{2})?[\)\]]?$""")

    /** Lines that are about the list, not in it. */
    private val noiseRe = Regex(
        """(?i)^(?:setlist|tracklist|track list|playlist|歌单|曲目|歌曲列表|推荐|分享|encore|安可)\s*[:：]?\s*$""",
    )

    /** The wide space too, which a Japanese list has between its parts. */
    private val spacesRe = Regex("""[\s\u3000\u00a0]+""")

    /** Text without URLs, hashtags, emoji, markers or times; null when nothing a song could be is left. */
    internal fun clean(line: String, keepListWords: Boolean = false): String? {
        var s = urlRe.replace(line, " ")
        s = hashtagRe.replace(s, " ")
        s = stripEmoji(s)
        s = markerRe.replace(s.trim(), "")
        s = timeRe.replace(s.trim(), "")
        s = spacesRe.replace(s, " ").trim().trim('"', '\'')
        if (s.isEmpty() || s.length > MAX_LINE) return null
        if (!keepListWords && noiseRe.matches(s)) return null
        if (s.none { it.isLetterOrDigit() }) return null
        return s
    }

    /**
     * A heading: ends with a colon; or is unnumbered, has none of a song line's separators, and most of the lines
     * after it do have one (a list of bare titles keeps its first title).
     */
    private fun isHeading(raw: String, cleaned: String, rest: List<Row>): Boolean {
        val t = raw.trim()
        if (t.endsWith(":") || t.endsWith("：")) return true
        if (markerRe.find(t)?.range?.first == 0) return false
        if (hasPair(cleaned)) return false
        val after = rest.filter { it.clean != null }
        if (after.count { it.number != null } * 10 >= after.size * 8 && after.size >= 3) return true
        return after.isNotEmpty() && after.count { it.pair || it.song?.artist != null } * 2 > after.size
    }

    private fun hasPair(s: String) =
        quoted(s) != null || separated(s) != null || byRe.find(s) != null || colonRe.find(s) != null

    private val quoteRe = Regex("""^[《「『“"](.+?)[》」』”"]\s*(.*)$""")
    private val quoteAfterRe = Regex("""^(.+?)\s*[《「『“"](.+?)[》」』”"]\s*$""")
    private val byRe = Regex("""(?i)^(.+?)\s+by\s+(.+)$""")
    /*
     * Kotlin/Native's regex (iOS) splits an alternation's multi-element branch when a one-character branch comes
     * before it (`(?:：|:\s)` matched as `(?:：|:|\s)`), so the one-character branches go last here: the same rules on
     * the JVM, and the same on iOS (iosSimulatorArm64Test runs this module's tests).
     */

    /** "歌手：歌名" — a full-width colon, or ": " with a space ("Re:Zero" is a title). */
    private val colonRe = Regex("""^([^:：]{1,40})(?::\s|：)\s*(.+)$""")
    private val sepRe = Regex("""^(.+?)\s*(?:\s[-–—]\s|\s/\s|\s\|\s|\s·\s|\s-|-\s|——|--|／|｜)\s*(.+)$""")
    /** "晴天-周杰伦": an unspaced dash only between CJK text ("Spider-Man" stays one title). */
    private val tightDashRe = Regex("""^([^-]*[\u3040-\u30ff\u3400-\u9fff][^-]*)-([^-]*[\u3040-\u30ff\u3400-\u9fff][^-]*)$""")

    /** "夜の庭/白瀬ナギ": one unspaced slash with Chinese or Japanese on a side of it ("AC/DC" and "1/2の神話" stay whole). */
    private val tightSlashRe = Regex(
        """^([^/]*[\u3040-\u30ff\u3400-\u9fff][^/]*)/([^/]+)$|^([^/]*[^/\d])/([^/]*[\u3040-\u30ff\u3400-\u9fff][^/]*)$""",
    )

    private fun quoted(s: String): Pair<String, String>? {
        quoteRe.find(s)?.let { m -> return m.groupValues[1].trim() to m.groupValues[2].trimArtist() }
        // "周杰伦《晴天》": the artist before the quoted title
        quoteAfterRe.find(s)?.let { m -> return m.groupValues[2].trim() to m.groupValues[1].trimArtist() }
        return null
    }

    private fun separated(s: String): Pair<String, String>? {
        val m = sepRe.find(s) ?: tightDashRe.find(s)?.takeIf { !it.groupValues[1].endsWith(' ') }
            ?: tightSlashRe.find(s) ?: return null
        val a = m.groupValues[1].ifEmpty { m.groupValues.getOrElse(3) { "" } }.trim()
        val b = m.groupValues[2].ifEmpty { m.groupValues.getOrElse(4) { "" } }.trim()
        return if (a.isEmpty() || b.isEmpty()) null else a to b
    }

    private fun String.trimArtist(): String =
        trim().trimStart('-', '–', '—', '/', '／', '|', '｜', '·', ':', '：', ' ').removePrefixIgnoreCase("by ").trim()

    private fun String.removePrefixIgnoreCase(p: String) = if (startsWith(p, ignoreCase = true)) substring(p.length) else this

    private fun split(line: String, s: String): YoinTextSong? {
        quoted(s)?.let { (t, a) -> return YoinTextSong(t, a.ifEmpty { null }, line, ambiguous = false) }
        byRe.find(s)?.let { m -> return YoinTextSong(m.groupValues[1].trim(), m.groupValues[2].trim(), line, false) }
        // "歌手：歌名" (only when the left side is short and has no separator of its own)
        colonRe.find(s)?.let { m ->
            val left = m.groupValues[1].trim()
            if (separated(left) == null) return YoinTextSong(m.groupValues[2].trim(), left, line, ambiguous = false)
        }
        separated(s)?.let { (a, b) -> return YoinTextSong(a, b, line, ambiguous = true) }
        return YoinTextSong(s, null, line, ambiguous = false)
    }

    // ── the whole list ──────────────────────────────────────────────────────────────────────────────────────

    /**
     * "A - B" lines read title-first ("晴天 - 周杰伦", NetEase's own share text). A list where the left sides repeat
     * and the right sides don't (a setlist: "Radiohead - Creep", "Radiohead - Karma Police") is artist-first: every
     * ambiguous line is swapped.
     */
    internal fun orient(songs: List<YoinTextSong>): List<YoinTextSong> {
        val pairs = songs.filter { it.ambiguous && it.artist != null }
        if (pairs.size < 2) return songs
        val leftRepeats = pairs.size - pairs.map { it.title.lowercase() }.distinct().size
        val rightRepeats = pairs.size - pairs.map { it.artist!!.lowercase() }.distinct().size
        if (leftRepeats <= rightRepeats) return songs
        return songs.map { if (it.ambiguous && it.artist != null) it.swapped() else it }
    }

    private fun stripEmoji(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.isHighSurrogate() && i + 1 < s.length) {
                val cp = (c.code - 0xD800 shl 10) + (s[i + 1].code - 0xDC00) + 0x10000
                // Supplementary symbols and pictographs (emoji): dropped; CJK extensions and other letters kept.
                if (cp !in 0x1F000..0x1FAFF) out.append(c).append(s[i + 1])
                i += 2
                continue
            }
            // Dingbats / misc symbols, variation selectors and the zero-width joiner.
            if (c.code in 0x2600..0x27BF || c.code == 0xFE0F || c.code == 0x200D || c.code == 0x20E3) {
                i++
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    /**
     * One line holding the whole list ("晴天 - 周杰伦、红豆 - 王菲"): split on 、；; and commas when every part then
     * names a song and its artist (a sentence with a comma stays one line).
     */
    private fun splitInline(line: String): List<String> {
        val parts = line.split('、', '；', ';', '，', ',').map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size >= 2 && parts.all { p -> clean(p)?.let(::hasPair) == true }) parts else listOf(line)
    }
}

/** The same song with title and artist the other way round (the confirm page's swap). */
fun YoinTextSong.swapped(): YoinTextSong = if (artist == null) this else copy(title = artist, artist = title)
