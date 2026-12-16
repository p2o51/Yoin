package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.player.DesktopSource
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Library fast scroller's sections (Android `LibraryIndex`): letters with Han read as pinyin, kana rows and Hangul
 * initials, "#" for the rest; Recently added's months (none when too much is undated or one month holds most); Recents'
 * Today / This week / This month / months / Not opened. Alphabetical sorts Han by its pinyin, so its letters run in order.
 */
class LibraryIndexTest {
    private val utc: ZoneId = ZoneOffset.UTC

    private object Words : LibraryIndex.Words {
        override val today = "Today"
        override val thisWeek = "This week"
        override val thisMonth = "This month"
        override val notOpened = "Not opened"
        override fun month(ms: Long, zone: ZoneId) = java.time.format.DateTimeFormatter.ofPattern("MMM y", Locale.ENGLISH).format(Instant.ofEpochMilli(ms).atZone(zone))
        override fun shortMonth(ms: Long, zone: ZoneId) = java.time.format.DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH).format(Instant.ofEpochMilli(ms).atZone(zone))
    }

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun album(title: String, added: String? = null) = LibraryItem(title, ItemKind.ALBUM, DesktopSource.SUBSONIC, title, "A", null, addedAt = added)

    @Test
    fun lettersReadHanAsPinyinKanaByRowHangulByInitial() {
        assertEquals("Z", LibraryIndex.letter("周杰伦"))
        assertEquals("C", LibraryIndex.letter("陈奕迅"))
        assertEquals("E", LibraryIndex.letter("Élan"))
        assertEquals("A", LibraryIndex.letter("  abc"))
        assertEquals("か", LibraryIndex.letter("ガラス"))
        assertEquals("さ", LibraryIndex.letter("すずめ"))
        assertEquals("ㅂ", LibraryIndex.letter("방탄"))
        assertEquals("#", LibraryIndex.letter("1989"))
        assertEquals("#", LibraryIndex.letter("★"))
        assertEquals("zhou jie lun", HanPinyin.romanize("周杰伦"))
    }

    @Test
    fun alphabeticalSortsHanByPinyinSoTheLettersRunInOrder() {
        val items = listOf("周杰伦", "Adele", "陈奕迅", "Beck", "Zero 7").map { album(it) }
        val sorted = LibrarySorting.sorted(items, LibrarySort.Alphabetical, emptyMap(), ignoreArticles = false, collator = java.text.Collator.getInstance(Locale.ENGLISH))
        assertEquals(listOf("Adele", "Beck", "陈奕迅", "Zero 7", "周杰伦"), sorted.map { it.title }, "zhou after zero")
        val sections = LibraryIndex.of(sorted, LibrarySort.Alphabetical, false, emptyMap(), 0, utc, DayOfWeek.MONDAY, Words)
        assertEquals(listOf("A" to 0, "B" to 1, "C" to 2, "Z" to 3), sections.map { it.label to it.start })
    }

    @Test
    fun recentlyAddedCutsByMonthUnderTwoYearsWithTheYearWhereANewOneStarts() {
        val dates = listOf("2026-12-03T00:00:00Z", "2026-12-01T00:00:00Z", "2026-11-20T00:00:00Z", "2026-10-02T00:00:00Z", "2025-12-30T00:00:00Z", "2025-11-01T00:00:00Z")
        val sections = LibraryIndex.timeline(dates.map(::ms), utc, Words)
        assertEquals(listOf("Dec 2026", "Nov 2026", "Oct 2026", "Dec 2025", "Nov 2025"), sections.map { it.label })
        assertEquals(listOf("2026", "Nov", "Oct", "2025", "Nov"), sections.map { it.tick })
        assertEquals(listOf(0, 2, 3, 4, 5), sections.map { it.start })
        assertTrue(LibraryIndex.timeline(listOf(ms("2026-12-01T00:00:00Z"), null, null, ms("2026-11-01T00:00:00Z")), utc, Words).isEmpty(), "over 20% undated: none")
        assertTrue(LibraryIndex.timeline(List(5) { ms("2026-12-01T00:00:00Z") } + ms("2026-01-01T00:00:00Z"), utc, Words).isEmpty(), "one month holds most: none")
    }

    @Test
    fun recentsTodayThisWeekThisMonthMonthsThenNotOpened() {
        val now = ms("2026-12-16T12:00:00Z") // a Wednesday
        val seen = listOf(ms("2026-12-16T08:00:00Z"), ms("2026-12-14T08:00:00Z"), ms("2026-12-02T08:00:00Z"), ms("2026-10-02T08:00:00Z"), null, null)
        val sections = LibraryIndex.recents(seen, now, utc, DayOfWeek.MONDAY, Words)
        assertEquals(listOf("Today", "This week", "This month", "Oct 2026", "Not opened"), sections.map { it.label })
        assertEquals(listOf(0, 1, 2, 3, 4), sections.map { it.start })
        assertTrue(LibraryIndex.recents(listOf(null, null), now, utc, DayOfWeek.MONDAY, Words).isEmpty())
    }
}
