package com.gpo.yoin.shared.ondevice

import com.gpo.yoin.shared.ondevice.HomeGreetingOccasion as Day
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YOI-227: which day is what, 2026–2045 and on. ICU's word on the lunar days is in jvmTest (HomeGreetingCalendarIcuTest). */
class HomeGreetingCalendarTest {

    private val calendar = HomeGreetingCalendar
    private val morning = HomeGreetingSlot.MORNING
    private val afternoon = HomeGreetingSlot.AFTERNOON
    private val evening = HomeGreetingSlot.EVENING

    private fun date(year: Int, month: Int, day: Int) = calendar.epochDay(year, month, day)

    private fun on(year: Int, month: Int, day: Int, lang: String = "zh", zone: String = "Asia/Tokyo") =
        calendar.on(date(year, month, day), lang, zone)

    // ── dates ───────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_countDaysAndBack() {
        assertEquals(0L, date(1970, 1, 1))
        assertEquals(20_818L, date(2026, 12, 31))
        for (day in date(2024, 1, 1)..date(2051, 1, 1)) {
            val (y, m, d) = calendar.civil(day)
            assertEquals(day, date(y, m, d))
        }
        assertEquals(4, on(2026, 12, 31).weekday)
        assertEquals(7, on(2027, 1, 3).weekday)
    }

    /** Western Easter 2026–2045, from the published tables (U.S. Census Bureau, "Easter Dates from 1600 to 2099"). */
    @Test
    fun should_knowEaster() {
        val easters = listOf(
            405, 328, 416, 401, 421, 413, 328, 417, 409, 325, 413, 405, 425, 410, 401, 421, 406, 329, 417, 409,
        )
        easters.forEachIndexed { i, monthDay ->
            assertEquals(date(2026 + i, monthDay / 100, monthDay % 100), calendar.dayOf(Day.EASTER, 2026 + i), "${2026 + i}")
        }
    }

    @Test
    fun should_knowThanksgiving_asTheFourthThursday() {
        for (year in 2026..2045) {
            val day = calendar.dayOf(Day.THANKSGIVING, year)!!
            val (y, m, d) = calendar.civil(day)
            assertEquals(Triple(year, 11, 4), Triple(y, m, on(y, m, d).weekday))
            assertTrue(d in 22..28, "$year-11-$d")
        }
        assertEquals(date(2026, 11, 26), calendar.dayOf(Day.THANKSGIVING, 2026))
        assertEquals(date(2029, 11, 22), calendar.dayOf(Day.THANKSGIVING, 2029))
    }

    /** The sun itself: Meeus, Astronomical Algorithms ch. 27, the December solstice in Chinese time. */
    @Test
    fun should_knowTheWinterSolstice_byTheSun() {
        for (year in calendar.FIRST_YEAR..calendar.LAST_YEAR) {
            val y = (year - 2000) / 1000.0
            val jde0 = 2_451_900.05952 + 365_242.74049 * y - 0.06223 * y.pow(2) - 0.00823 * y.pow(3) + 0.00032 * y.pow(4)
            val t = (jde0 - 2_451_545.0) / 36_525
            val w = (35_999.373 * t - 2.47) * PI / 180
            val lambda = 1 + 0.0334 * cos(w) + 0.0007 * cos(2 * w)
            val s = TERMS.sumOf { (a, b, c) -> a * cos((b + c * t) * PI / 180) }
            val jde = jde0 + 0.00001 * s / lambda
            val chinese = jde - UNIX_EPOCH - TT_AHEAD + CHINA
            val fromMidnight = abs(chinese - round(chinese)) * 1_440
            assertTrue(fromMidnight > 5, "$year is within five minutes of midnight: too close for this formula")
            assertEquals(floor(chinese).toLong(), calendar.dayOf(Day.WINTER_SOLSTICE, year), "$year")
        }
    }

    /**
     * The moon itself: Meeus, ch. 49. A lunar month begins on the day of its new moon in Chinese time, so counting back
     * from each festival must land on one. February 2027 is the close call: 23:56.
     */
    @Test
    fun should_beginEveryFestivalsMonth_onADayWithANewMoon() {
        val dayInMonth = mapOf(Day.LUNAR_NEW_YEAR to 1, Day.DRAGON_BOAT to 5, Day.QIXI to 7, Day.MID_AUTUMN to 15)
        for (year in calendar.FIRST_YEAR..calendar.LAST_YEAR) {
            for ((festival, n) in dayInMonth) {
                val first = calendar.dayOf(festival, year)!! - (n - 1)
                val k = round((first + 0.5 - NEW_MOON_2000) / 29.530588861)
                assertEquals(first, floor(newMoonInChina(k)).toLong(), "$year $festival")
            }
        }
        val close = newMoonInChina(round((date(2027, 2, 6) + 0.5 - NEW_MOON_2000) / 29.530588861))
        assertEquals(23 * 60 + 56.0, (close - floor(close)) * 1_440, absoluteTolerance = 1.0)
    }

    /** The [k]th new moon since January 2000, in days since 1970 by Chinese time. */
    private fun newMoonInChina(k: Double): Double {
        val t = k / 1236.85
        val e = 1 - 0.002516 * t - 0.0000074 * t * t
        fun rad(deg: Double) = deg * PI / 180
        val m = rad(2.5534 + 29.10535670 * k - 0.0000014 * t * t)
        val mp = rad(201.5643 + 385.81693528 * k + 0.0107582 * t * t)
        val f = rad(160.7108 + 390.67050284 * k - 0.0016118 * t * t)
        val om = rad(124.7746 - 1.56375588 * k + 0.0020672 * t * t)
        val moon = -0.40720 * sin(mp) + 0.17241 * e * sin(m) + 0.01608 * sin(2 * mp) + 0.01039 * sin(2 * f) +
            0.00739 * e * sin(mp - m) - 0.00514 * e * sin(mp + m) + 0.00208 * e * e * sin(2 * m) -
            0.00111 * sin(mp - 2 * f) - 0.00057 * sin(mp + 2 * f) + 0.00056 * e * sin(2 * mp + m) -
            0.00042 * sin(3 * mp) + 0.00042 * e * sin(m + 2 * f) + 0.00038 * e * sin(m - 2 * f) -
            0.00024 * e * sin(2 * mp - m) - 0.00017 * sin(om) - 0.00007 * sin(mp + 2 * m)
        val planets = PLANETS.sumOf { (a, b, c) -> a * 1e-6 * sin(rad(b + c * k)) }
        return NEW_MOON_2000 + 29.530588861 * k + 0.00015437 * t * t + moon + planets - TT_AHEAD + CHINA
    }

    @Test
    fun should_putNewYearsEveTheDayBeforeTheFirst_whateverTheMonthsLength() {
        // In 2026 and 2027 除夕 is 腊月廿九: there is no 三十.
        for (year in calendar.FIRST_YEAR..calendar.LAST_YEAR) {
            val first = calendar.dayOf(Day.LUNAR_NEW_YEAR, year)!!
            assertEquals(Day.LUNAR_NEW_YEARS_EVE, calendar.occasionOn(first - 1, "zh"), "$year")
            assertEquals(Day.LUNAR_NEW_YEAR, calendar.occasionOn(first, "zh"), "$year")
        }
        assertEquals(Day.LUNAR_NEW_YEARS_EVE, on(2027, 2, 5).occasion)
        assertEquals(Day.LUNAR_NEW_YEAR, on(2027, 2, 6).occasion)
    }

    @Test
    fun should_haveNoLunarDays_outsideTheTable() {
        assertNull(calendar.dayOf(Day.MID_AUTUMN, 2025))
        assertNull(calendar.dayOf(Day.MID_AUTUMN, 2051))
        assertEquals(Day.NEW_YEARS_EVE, on(2051, 12, 31).occasion)
    }

    // ── who knows which ─────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_knowEachLanguagesOwnDays() {
        val zh = Day.entries.toSet()
        val en = setOf(
            Day.NEW_YEARS_EVE, Day.NEW_YEARS_DAY, Day.LUNAR_NEW_YEAR, Day.VALENTINES, Day.EASTER, Day.HALLOWEEN,
            Day.THANKSGIVING, Day.CHRISTMAS_EVE, Day.CHRISTMAS,
        )
        assertEquals(zh, calendar.occasionsIn("zh-Hans").toSet())
        assertEquals(en, calendar.occasionsIn("en-GB").toSet())
        for ((lang, known) in listOf("zh" to zh, "en" to en)) {
            for (year in 2026..2045) {
                val met = (date(year, 1, 1)..date(year, 12, 31)).mapNotNull { calendar.occasionOn(it, lang) }
                // One a day at most, each once a year, and only a tie can hide one.
                assertEquals(met.toSet().size, met.size)
                for (missing in known - met.toSet()) {
                    val hiding = calendar.occasionOn(calendar.dayOf(missing, year)!!, lang)
                    assertNotNull(hiding, "$lang $year $missing")
                    assertTrue(calendar.occasionsIn(lang).let { it.indexOf(hiding) < it.indexOf(missing) })
                }
            }
        }
    }

    @Test
    fun should_putTheLunarDayFirstInChinese_andTheWesternInEnglish_when_twoFallOnOne() {
        // 14 February: 元宵 in 2033, 大年初二 in 2029, 春节 itself in 2048.
        assertEquals(Day.LANTERN, on(2033, 2, 14).occasion)
        assertEquals(Day.LUNAR_NEW_YEAR_2, on(2029, 2, 14).occasion)
        assertEquals(Day.LUNAR_NEW_YEAR, on(2048, 2, 14).occasion)
        assertEquals(Day.VALENTINES, on(2033, 2, 14, "en").occasion)
        assertEquals(Day.VALENTINES, on(2048, 2, 14, "en").occasion)
    }

    // ── which line ──────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_giveANightToTheEvening_andADayToTheMorning() {
        val nights = setOf(
            Day.NEW_YEARS_EVE, Day.LUNAR_NEW_YEARS_EVE, Day.LANTERN, Day.VALENTINES, Day.QIXI, Day.MID_AUTUMN,
            Day.HALLOWEEN, Day.THANKSGIVING, Day.WINTER_SOLSTICE, Day.CHRISTMAS_EVE,
        )
        for (day in Day.entries) assertEquals(day in nights, day.night, day.name)
    }

    @Test
    fun should_letTheOccasionBeatTheWeekday_andTheWeekdayTheSeason() {
        // 2027-01-01 is a Friday, 2027-03-01 a Monday and the first day of spring, the 2nd a plain Tuesday.
        assertEquals(Day.NEW_YEARS_DAY, on(2027, 1, 1).occasion)
        assertNull(on(2027, 1, 1).slot)
        assertNull(on(2027, 1, 1).hint("zh"))
        assertNull(on(2027, 3, 1).season)
        assertEquals("周一，一周刚开始", on(2027, 3, 1).hint("zh"))
        assertEquals(HomeGreetingSeason.SPRING, on(2027, 3, 2).season)
        assertEquals("刚入春", on(2027, 3, 2).hint("zh"))
        val week = (11..17).map { on(2027, 1, it).slot }
        assertEquals(listOf(morning, null, afternoon, null, afternoon, morning, evening), week)
        assertNull(on(2027, 1, 12).hint("zh"))
    }

    @Test
    fun should_saySomethingOnOneLineAtMost() {
        for (day in date(2026, 1, 1)..date(2030, 12, 31)) {
            for (lang in listOf("zh", "en")) {
                val on = calendar.on(day, lang, "Asia/Tokyo")
                assertEquals(on.slot == null, on.hint(lang) == null)
                val prompt = HomeGreetingPrompt.userPrompt(HomeGreetingPrompt.SlotCues(day = on), lang)
                assertTrue(prompt.lines().count { "今天" in it || "today" in it } == if (on.slot == null) 0 else 1, prompt)
            }
        }
    }

    @Test
    fun should_moveThePastLinesSayToTheOneOnScreen_unlessItWasSaid() {
        val monday = on(2027, 1, 11)
        fun held(m: String?, a: String?) = DailyHomeGreetings(monday.day, "zh", "p", m, a, null)
        assertEquals(morning, monday.at(morning, null).slot)
        assertEquals(afternoon, monday.at(afternoon, null).slot, "first opened after lunch")
        assertEquals(evening, monday.at(evening, held("早上接着听", "午间挑张专辑")).slot)
        assertEquals(morning, monday.at(evening, held("周一，先听这张", "午间挑张专辑")).slot, "said this morning")
        assertEquals(morning, monday.at(evening, held(null, "星期一，放张唱片")).slot, "said this afternoon")
        assertEquals(evening, on(2027, 1, 17).at(morning, null).slot, "still to come")
        assertNull(on(2027, 1, 12).at(evening, null).slot)
    }

    // ── the season ──────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_turnTheSeasonsByHemisphere_forTheirFirstDaysOnly() {
        val north = listOf(3 to "SPRING", 6 to "SUMMER", 9 to "AUTUMN", 12 to "WINTER")
        val south = listOf(3 to "AUTUMN", 6 to "WINTER", 9 to "SPRING", 12 to "SUMMER")
        for ((zone, seasons) in listOf("America/New_York" to north, "Pacific/Auckland" to south)) {
            for (year in 2026..2045) {
                for ((month, season) in seasons) {
                    val told = (1..28).filter { on(year, month, it, "en", zone).season != null }
                    assertTrue(told.isNotEmpty(), "$zone $year-$month: a Tuesday or a Thursday in the first five")
                    assertTrue(told.all { it <= calendar.SEASON_DAYS })
                    told.forEach { assertEquals(season, on(year, month, it, "en", zone).season?.name) }
                }
                for (month in listOf(1, 2, 4, 5, 7, 8, 10, 11)) {
                    assertTrue((1..28).all { on(year, month, it, "en", zone).season == null })
                }
            }
        }
    }

    @Test
    fun should_haveNoSeason_inTheTropicsOrAnUnknownPlace() {
        for (zone in listOf("Asia/Singapore", "Asia/Bangkok", "Australia/Darwin", "Pacific/Honolulu", "America/Bogota", "UTC", "GMT+08:00", "")) {
            assertNull(HomeGreetingHemisphere.of(zone), zone)
            assertNull(on(2027, 3, 2, "zh", zone).season, zone)
        }
        for (zone in listOf("Asia/Shanghai", "Asia/Tokyo", "Europe/London", "America/Los_Angeles", "America/Indiana/Knox")) {
            assertEquals(HomeGreetingHemisphere.NORTH, HomeGreetingHemisphere.of(zone), zone)
        }
        for (zone in listOf("Australia/Sydney", "Africa/Johannesburg", "America/Argentina/Ushuaia", "America/Santiago")) {
            assertEquals(HomeGreetingHemisphere.SOUTH, HomeGreetingHemisphere.of(zone), zone)
        }
    }

    private companion object {
        const val UNIX_EPOCH = 2_440_587.5
        const val NEW_MOON_2000 = 2_451_550.09766 - UNIX_EPOCH

        /** Terrestrial time runs a little over a minute ahead of UTC; Chinese time is eight hours on. */
        const val TT_AHEAD = 75.0 / 86_400
        const val CHINA = 8.0 / 24

        /** Meeus p. 351–352: the planets' pull on the new moon (millionths of a day; the first without its tiny T² term). */
        val PLANETS = listOf(
            Triple(325.0, 299.77, 0.107408), Triple(165.0, 251.88, 0.016321), Triple(164.0, 251.83, 26.651886),
            Triple(126.0, 349.42, 36.412478), Triple(110.0, 84.66, 18.206239), Triple(62.0, 141.74, 53.303771),
            Triple(60.0, 207.14, 2.453732), Triple(56.0, 154.84, 7.306860), Triple(47.0, 34.52, 27.261239),
            Triple(42.0, 207.19, 0.121824), Triple(40.0, 291.34, 1.844379), Triple(37.0, 161.72, 24.198154),
            Triple(35.0, 239.56, 25.513099), Triple(23.0, 331.55, 3.592518),
        )

        /** Meeus table 27.C. */
        val TERMS = listOf(
            Triple(485.0, 324.96, 1934.136), Triple(203.0, 337.23, 32964.467), Triple(199.0, 342.08, 20.186),
            Triple(182.0, 27.85, 445267.112), Triple(156.0, 73.14, 45036.886), Triple(136.0, 171.52, 22518.443),
            Triple(77.0, 222.54, 65928.934), Triple(74.0, 296.72, 3034.906), Triple(70.0, 243.58, 9037.513),
            Triple(58.0, 119.81, 33718.147), Triple(52.0, 297.17, 150.678), Triple(50.0, 21.02, 2281.226),
            Triple(45.0, 247.54, 29929.562), Triple(44.0, 325.15, 31555.956), Triple(29.0, 60.93, 4443.417),
            Triple(18.0, 155.12, 67555.328), Triple(17.0, 288.79, 4562.452), Triple(16.0, 198.04, 62894.029),
            Triple(14.0, 199.76, 31436.921), Triple(12.0, 95.39, 14577.848), Triple(12.0, 287.11, 31931.756),
            Triple(12.0, 320.81, 34777.259), Triple(9.0, 227.73, 1222.114), Triple(8.0, 15.45, 16859.074),
        )
    }
}
