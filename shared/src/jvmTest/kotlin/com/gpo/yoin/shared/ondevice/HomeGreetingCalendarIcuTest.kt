package com.gpo.yoin.shared.ondevice

import com.gpo.yoin.shared.ondevice.HomeGreetingOccasion as Day
import com.ibm.icu.util.ChineseCalendar
import com.ibm.icu.util.TimeZone
import com.ibm.icu.util.ULocale
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * YOI-227: Yoin's table of lunar festivals (from the Hong Kong Observatory) against ICU4J's Chinese calendar, which
 * works them out from the sun and the moon. ICU4J is a test-only dependency; the app ships the table.
 */
class HomeGreetingCalendarIcuTest {

    @Test
    fun should_agreeWithIcu_onEveryDayOfTheTable() {
        val china = TimeZone.getTimeZone("Asia/Shanghai")
        val lunar = ChineseCalendar(china, ULocale.CHINA)
        fun festival(day: Long): Day? {
            lunar.timeInMillis = day * 86_400_000L + 4 * 3_600_000L // noon in China
            if (lunar.get(ChineseCalendar.IS_LEAP_MONTH) == 1) return null
            return when (lunar.get(ChineseCalendar.MONTH) + 1 to lunar.get(ChineseCalendar.DAY_OF_MONTH)) {
                1 to 1 -> Day.LUNAR_NEW_YEAR
                1 to 2 -> Day.LUNAR_NEW_YEAR_2
                1 to 3 -> Day.LUNAR_NEW_YEAR_3
                1 to 15 -> Day.LANTERN
                5 to 5 -> Day.DRAGON_BOAT
                7 to 7 -> Day.QIXI
                8 to 15 -> Day.MID_AUTUMN
                else -> null
            }
        }
        for (year in HomeGreetingCalendar.FIRST_YEAR..HomeGreetingCalendar.LAST_YEAR) {
            val first = LocalDate.of(year, 1, 1).toEpochDay()
            val last = LocalDate.of(year, 12, 31).toEpochDay()
            val icu = (first..last).mapNotNull { day -> festival(day)?.let { it to day } }.toMap()
            assertEquals(7, icu.size, "$year")
            icu.forEach { (occasion, day) ->
                val off = if (occasion in FIRST_MONTH) ICU_OFF[year] ?: 0 else 0
                assertEquals(
                    LocalDate.ofEpochDay(day - off),
                    LocalDate.ofEpochDay(HomeGreetingCalendar.dayOf(occasion, year)!!),
                    "$year $occasion",
                )
            }
        }
    }

    private companion object {
        /**
         * ICU4J's days too many. Both new moons fall minutes from midnight in China, 23:56 on 6 February 2027 and 00:07
         * on 3 February 2030, and its moon is off by more. The Observatory, macOS's own Chinese calendar and the moon
         * by Meeus (HomeGreetingCalendarTest) agree with the table.
         */
        val ICU_OFF = mapOf(2027 to 1, 2030 to -1)
        val FIRST_MONTH = setOf(Day.LUNAR_NEW_YEAR, Day.LUNAR_NEW_YEAR_2, Day.LUNAR_NEW_YEAR_3, Day.LANTERN)
    }
}
