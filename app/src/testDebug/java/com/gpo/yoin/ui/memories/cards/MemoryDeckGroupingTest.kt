package com.gpo.yoin.ui.memories.cards

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryDeckGroupingTest {

    private val today = LocalDate.of(2026, 12, 17)

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    private fun group(vararg dates: LocalDate) = groupMemoryDecks(dates.toList(), { it })

    private fun labels(groups: List<MemoryDeckGroup<LocalDate>>) = groups.map { memoryDeckLabelZh(it.span, today) }

    @Test fun aMonthWithEnoughIsOneDeckAndEmptyMonthsAreSkipped() {
        val groups = group(d(2026, 12, 12), d(2026, 12, 3), d(2026, 9, 22), d(2026, 9, 1))
        assertEquals(listOf("12 月", "9 月"), labels(groups))
        assertEquals(listOf(d(2026, 12, 12), d(2026, 12, 3)), groups[0].items)
    }

    @Test fun aShortMonthTakesInTheEarlierMonthsBesideIt() {
        val groups = group(d(2026, 12, 1), d(2026, 12, 2), d(2026, 11, 20), d(2026, 10, 14), d(2026, 9, 1), d(2026, 9, 2))
        assertEquals(listOf("12 月", "10–11 月", "9 月"), labels(groups))
        assertEquals(listOf(d(2026, 11, 20), d(2026, 10, 14)), groups[1].items)
    }

    @Test fun aRunOfShortMonthsGrowsUntilItHasEnough() {
        val groups = group(d(2026, 11, 20), d(2026, 8, 1), d(2026, 3, 1))
        assertEquals(listOf("8–11 月", "3 月"), labels(group(d(2026, 11, 20), d(2026, 8, 1), d(2026, 3, 1), d(2026, 3, 2))))
        // the last one alone at the very end joins the deck before it
        assertEquals(listOf("3–11 月"), labels(groups))
    }

    @Test fun aRangeAcrossYearsNamesBothYears() {
        val groups = group(d(2026, 1, 5), d(2025, 12, 17), d(2025, 6, 2), d(2025, 6, 3))
        assertEquals(listOf("2025 年 12 月–2026 年 1 月", "2025 年 6 月"), labels(groups))
    }

    @Test fun aRangeInAnEarlierYearNamesItOnce() {
        val groups = group(d(2025, 12, 17), d(2025, 6, 2))
        assertEquals(listOf("2025 年 6–12 月"), labels(groups))
    }

    @Test fun aFullMonthIsCutIntoWeeks() {
        val sep = listOf(3, 6, 10, 12, 13, 15, 17, 19, 22, 24, 26, 28, 30).map { d(2026, 9, it) }
        val groups = groupMemoryDecks(sep, { it })
        assertEquals(listOf("9 月 22–30 日", "9 月 15–21 日", "9 月 8–14 日", "9 月 1–7 日"), labels(groups))
        assertEquals(13, groups.sumOf { it.items.size })
        assertEquals(MemoryDeckSpan.Days(YearMonth.of(2026, 9), 22, 30), groups[0].span)
    }

    @Test fun aShortWeekJoinsTheEarlierWeekOrAtTheStartTheLaterOne() {
        val dec = listOf(31, 30, 29, 23, 22, 20, 12, 11, 10, 9, 8, 8, 1).map { d(2026, 12, it) }
        // 22–31: 5, 15–21: 1 → joins 8–14 (6), 1–7: 1 → joins the later 8–21
        assertEquals(listOf("12 月 22–31 日", "12 月 1–21 日"), labels(groupMemoryDecks(dec, { it })))
    }

    @Test fun aMonthCutIntoWeeksIsNeverMergedIntoAShortMonth() {
        val sep = List(13) { d(2026, 9, 1 + it * 2) }
        val groups = groupMemoryDecks(listOf(d(2026, 10, 1)) + sep, { it })
        assertEquals("10 月", labels(groups).first())
        assertEquals(1, groups.first().items.size)
    }

    @Test fun nothingKeptIsNoDeck() {
        assertEquals(emptyList<MemoryDeckGroup<LocalDate>>(), group())
    }
}
