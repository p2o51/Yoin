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

/** What a block of text reads as: an optional heading (the playlist's name) and its songs, in order. */
data class YoinTextSongList(
    val title: String?,
    val songs: List<YoinTextSong>,
    /** How many of the lines were numbered or bulleted ("1.", "•", "-"). */
    val markedLines: Int = 0,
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
    fun parse(text: String): YoinTextSongList {
        val raw = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val lines = if (raw.size == 1) splitInline(raw[0]) else raw
        var title: String? = null
        var marked = 0
        val songs = ArrayList<YoinTextSong>()
        for ((i, line) in lines.withIndex()) {
            // The first line, when it reads as a heading and songs follow it: the list's name ("Setlist:" too).
            if (i == 0 && lines.size > 2) {
                val head = clean(line.trim().trimEnd(':', '：'), keepListWords = true)
                if (head != null && isHeading(line, head, lines.drop(1))) {
                    title = head
                    continue
                }
            }
            val cleaned = clean(line) ?: continue
            if (markerRe.find(line.trim())?.range?.first == 0) marked++
            songs += split(line.trim(), cleaned) ?: continue
            if (songs.size >= YoinTextSongList.MAX_SONGS) break
        }
        return YoinTextSongList(title, orient(songs), marked)
    }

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

    /** Text without URLs, hashtags, emoji, markers or times; null when nothing a song could be is left. */
    internal fun clean(line: String, keepListWords: Boolean = false): String? {
        var s = urlRe.replace(line, " ")
        s = hashtagRe.replace(s, " ")
        s = stripEmoji(s)
        s = markerRe.replace(s.trim(), "")
        s = timeRe.replace(s.trim(), "")
        s = s.replace(Regex("""\s+"""), " ").trim().trim('"', '\'')
        if (s.isEmpty() || s.length > MAX_LINE) return null
        if (!keepListWords && noiseRe.matches(s)) return null
        if (s.none { it.isLetterOrDigit() }) return null
        return s
    }

    /**
     * A heading: ends with a colon; or is unnumbered, has none of a song line's separators, and most of the lines
     * after it do have one (a list of bare titles keeps its first title).
     */
    private fun isHeading(raw: String, cleaned: String, rest: List<String>): Boolean {
        val t = raw.trim()
        if (t.endsWith(":") || t.endsWith("：")) return true
        if (markerRe.find(t)?.range?.first == 0) return false
        if (hasPair(cleaned)) return false
        val after = rest.mapNotNull(::clean)
        return after.isNotEmpty() && after.count(::hasPair) * 2 > after.size
    }

    private fun hasPair(s: String) = quoted(s) != null || separated(s) != null || byRe.find(s) != null || colonRe.find(s) != null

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

    private fun quoted(s: String): Pair<String, String>? {
        quoteRe.find(s)?.let { m -> return m.groupValues[1].trim() to m.groupValues[2].trimArtist() }
        // "周杰伦《晴天》": the artist before the quoted title
        quoteAfterRe.find(s)?.let { m -> return m.groupValues[2].trim() to m.groupValues[1].trimArtist() }
        return null
    }

    private fun separated(s: String): Pair<String, String>? {
        val m = sepRe.find(s) ?: tightDashRe.find(s)?.takeIf { !it.groupValues[1].endsWith(' ') } ?: return null
        val a = m.groupValues[1].trim()
        val b = m.groupValues[2].trim()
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
