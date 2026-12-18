package com.gpo.yoin.ui.memories.decks

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** YOI-96: a deck's name outside Chinese is the locale's own month names, the year only when it isn't this one. */
@RunWith(RobolectricTestRunner::class)
class MemoryDeckLabelTest {

    private val today = LocalDate.of(2026, 12, 17)

    private fun label(span: MemoryDeckSpan, locale: Locale = Locale.US) = memoryDeckLabel(span, today, locale)

    private fun months(from: YearMonth, to: YearMonth = from) = MemoryDeckSpan.Months(from, to)

    @Test fun english() {
        assertEquals("December", label(months(YearMonth.of(2026, 12))))
        assertEquals("December 2025", label(months(YearMonth.of(2025, 12))))
        assertEquals("Oct–Nov", label(months(YearMonth.of(2026, 10), YearMonth.of(2026, 11))))
        assertEquals("Jul 2024–Dec 2025", label(months(YearMonth.of(2024, 7), YearMonth.of(2025, 12))))
        assertEquals("Sep 22–30", label(MemoryDeckSpan.Days(YearMonth.of(2026, 9), 22, 30)))
    }

    @Test fun chineseIsTheOwnersWording() {
        assertEquals("10–11 月", label(months(YearMonth.of(2026, 10), YearMonth.of(2026, 11)), Locale.SIMPLIFIED_CHINESE))
        assertEquals("9 月 22–30 日", label(MemoryDeckSpan.Days(YearMonth.of(2026, 9), 22, 30), Locale.SIMPLIFIED_CHINESE))
    }
}
