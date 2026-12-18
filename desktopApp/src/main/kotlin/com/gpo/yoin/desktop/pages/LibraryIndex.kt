package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Han characters' pinyin (ICU's `Han-Latin/Names`, as Android's Library index reads them), for Alphabetical's order and
 * letters: 周杰伦 sorts as "zhou jie lun" and files under Z. The table covers the CJK Unified Ideographs block
 * (U+4E00–U+9FFF); rarer Han (the extension blocks) stays as it is and files under "#".
 */
object HanPinyin {
    private const val FIRST = 0x4E00
    private const val RESOURCE = "/library/han-pinyin.txt"

    private val table: Array<String> by lazy {
        val text = HanPinyin::class.java.getResourceAsStream(RESOURCE)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        text.lineSequence().filterNot { it.startsWith("#") }.joinToString("").split(',').toTypedArray()
    }

    /** [codePoint]'s pinyin (lowercase, no tones); null outside the table or where it has none. */
    fun of(codePoint: Int): String? = table.getOrNull(codePoint - FIRST)?.takeIf { codePoint >= FIRST && it.isNotEmpty() }

    /** [text] with each Han character read as its pinyin and a space (other text as it is). */
    fun romanize(text: String): String {
        if (text.none { it.code in FIRST..0x9FFF }) return text
        val out = StringBuilder(text.length * 3)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val py = of(cp)
            if (py != null) {
                if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                out.append(py).append(' ')
            } else {
                out.appendCodePoint(cp)
            }
            i += Character.charCount(cp)
        }
        return out.toString().trimEnd()
    }
}

/** One fast-scroller section: its first item, the bubble's words and the tick's (sections sharing a tick share one). */
data class ScrollSection(val start: Int, val label: String, val tick: String = label)

/**
 * The Library fast scroller's sections for each order (Android `LibraryIndex`), in the list's own order: runs of one
 * letter (Alphabetical, Creator), of one month (Recently added), of when last opened or played (Recents). A list in the
 * service's order has none (the handle alone).
 */
object LibraryIndex {
    /** Timelines give none when more than this share of the items is undated (Android's rule). */
    private const val MAX_UNDATED_SHARE = 0.2

    /** … or one segment (a year, or a month when cut by month) holds more than this share of the dated items. */
    private const val MAX_SEGMENT_SHARE = 0.6
    private const val TWO_YEARS_MS = 2L * 365 * 24 * 60 * 60 * 1000

    /** The words the sections are named with: the relative Recents ones and the month formats (the app's language). */
    interface Words {
        val today: String
        val thisWeek: String
        val thisMonth: String
        val notOpened: String
        fun month(ms: Long, zone: ZoneId): String
        fun shortMonth(ms: Long, zone: ZoneId): String
    }

    /** [cells]' sections for [sort] (null: the service's order, no sections). */
    fun of(
        cells: List<LibraryItem>,
        sort: LibrarySort?,
        ignoreArticles: Boolean,
        lastSeen: Map<String, Long>,
        nowMs: Long,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
        words: Words,
    ): List<ScrollSection> = when (sort) {
        null -> emptyList()
        LibrarySort.Alphabetical -> letters(cells.map { LibrarySorting.sortName(it.title, ignoreArticles) })
        LibrarySort.Creator -> letters(cells.map { c -> (if (c.kind == ItemKind.ARTIST) c.title else c.subtitle)?.takeIf(String::isNotBlank)?.let { LibrarySorting.sortName(it, ignoreArticles) } })
        LibrarySort.RecentlyAdded -> timeline(cells.map { LibrarySorting.parseDate(it.addedAt) }, zone, words)
        LibrarySort.Recents -> recents(cells.map { lastSeen[it.key] }, nowMs, zone, firstDayOfWeek, words)
    }

    /** Runs of one letter ([letter]) in list order; an item with no name joins "#". */
    fun letters(names: List<String?>): List<ScrollSection> {
        val out = ArrayList<ScrollSection>()
        names.forEachIndexed { i, name ->
            val l = name?.let(::letter) ?: "#"
            if (out.lastOrNull()?.label != l) out += ScrollSection(i, l)
        }
        return out
    }

    private val KANA_ROWS = listOf("あ", "か", "さ", "た", "な", "は", "ま", "や", "ら", "わ")
    private const val HANGUL_INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"

    /**
     * The letter a name files under (Android's AlphabeticIndex buckets): its first Latin letter without accents
     * (Han as pinyin), a kana's row (あ か さ …), a Hangul syllable's initial consonant, else "#" (digits, symbols).
     */
    fun letter(name: String): String {
        val t = name.trimStart()
        if (t.isEmpty()) return "#"
        val cp = t.codePointAt(0)
        HanPinyin.of(cp)?.let { return it.first().uppercaseChar().toString() }
        val base = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFD).firstOrNull() ?: return "#"
        if (base in 'a'..'z' || base in 'A'..'Z') return base.uppercaseChar().toString()
        if (cp in 0xFF21..0xFF3A || cp in 0xFF41..0xFF5A) return ((cp - if (cp >= 0xFF41) 0xFF41 else 0xFF21) + 'A'.code).toChar().toString()
        kanaRow(cp)?.let { return it }
        if (cp in 0xAC00..0xD7A3) return HANGUL_INITIALS[(cp - 0xAC00) / (21 * 28)].toString()
        return "#"
    }

    /** A kana's gojūon row ("あ" … "わ"), hiragana and katakana alike; null for anything else. */
    private fun kanaRow(cp: Int): String? {
        val hira = when (cp) {
            in 0x3041..0x3096 -> cp
            in 0x30A1..0x30F6 -> cp - 0x60
            else -> return null
        }
        // Each row's first kana (small ones included), in code order: the last start at or before this one is its row.
        val ch = hira.toChar()
        var row = 0
        "ぁかさたなはまゃらゎ".forEachIndexed { i, s -> if (ch >= s) row = i }
        return KANA_ROWS[row]
    }

    private fun monthOf(ms: Long, zone: ZoneId): Int = Instant.ofEpochMilli(ms).atZone(zone).let { it.year * 12 + it.monthValue - 1 }

    /**
     * Runs of one month for a list in date order (Android `LibraryIndex.timeline`): the bubble is the year and month,
     * the tick the year, or the month when the dates span under two years (the year where a new one starts); an undated
     * item joins the run before it. None when over 20% is undated or one segment holds over 60%.
     */
    fun timeline(datesMs: List<Long?>, zone: ZoneId, words: Words): List<ScrollSection> {
        val dated = datesMs.filterNotNull()
        if (dated.isEmpty() || datesMs.size - dated.size > datesMs.size * MAX_UNDATED_SHARE) return emptyList()
        val byMonth = dated.max() - dated.min() < TWO_YEARS_MS
        val counts = dated.groupingBy { if (byMonth) monthOf(it, zone) else monthOf(it, zone) / 12 }.eachCount()
        if (counts.values.max() > dated.size * MAX_SEGMENT_SHARE) return emptyList()
        val out = ArrayList<ScrollSection>()
        var month = Int.MIN_VALUE
        var year = Int.MIN_VALUE
        datesMs.forEachIndexed { i, ms ->
            if (ms == null) return@forEachIndexed
            val m = monthOf(ms, zone)
            if (m == month) return@forEachIndexed
            month = m
            val y = m / 12
            out += ScrollSection(
                if (out.isEmpty()) 0 else i, words.month(ms, zone),
                if (byMonth && y == year) words.shortMonth(ms, zone) else y.toString(),
            )
            year = y
        }
        return out
    }

    /**
     * Recents' sections (Android `LibraryIndex.recents`): today, this week, this month, then by month (or by year once
     * the records reach back two years), and the items never opened or played here last. None with no record at all,
     * or when one segment holds over 60% of the recorded items.
     */
    fun recents(lastSeenMs: List<Long?>, nowMs: Long, zone: ZoneId, firstDayOfWeek: DayOfWeek, words: Words): List<ScrollSection> {
        val recorded = lastSeenMs.filterNotNull()
        if (recorded.isEmpty()) return emptyList()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val startOfWeek = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek)).atStartOfDay(zone).toInstant().toEpochMilli()
        val startOfMonth = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val byMonth = nowMs - recorded.min() < TWO_YEARS_MS
        fun segment(ms: Long): Int = when {
            ms >= startOfToday -> Int.MAX_VALUE
            ms >= startOfWeek -> Int.MAX_VALUE - 1
            ms >= startOfMonth -> Int.MAX_VALUE - 2
            byMonth -> monthOf(ms, zone)
            else -> monthOf(ms, zone) / 12
        }
        if (recorded.groupingBy(::segment).eachCount().values.max() > recorded.size * MAX_SEGMENT_SHARE) return emptyList()
        val out = ArrayList<ScrollSection>()
        var current: Int? = null
        var year = today.year
        var unrecorded = false
        lastSeenMs.forEachIndexed { i, ms ->
            if (ms == null) {
                if (!unrecorded) {
                    unrecorded = true
                    out += ScrollSection(i, words.notOpened)
                }
                return@forEachIndexed
            }
            val s = segment(ms)
            if (s == current) return@forEachIndexed
            current = s
            val start = if (out.isEmpty()) 0 else i
            out += when (s) {
                Int.MAX_VALUE -> ScrollSection(start, words.today)
                Int.MAX_VALUE - 1 -> ScrollSection(start, words.thisWeek)
                Int.MAX_VALUE - 2 -> ScrollSection(start, words.thisMonth)
                else -> {
                    val y = Instant.ofEpochMilli(ms).atZone(zone).year
                    val tick = if (byMonth && y == year) words.shortMonth(ms, zone) else y.toString()
                    year = y
                    ScrollSection(start, if (byMonth) words.month(ms, zone) else y.toString(), tick)
                }
            }
        }
        return out
    }
}
