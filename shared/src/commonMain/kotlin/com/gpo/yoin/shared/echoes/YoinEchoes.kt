package com.gpo.yoin.shared.echoes

/*
 * The facade over 回响 / Echoes (Android first, 2026-11-29; iOS and HarmonyOS planned): which dates echo on
 * today (February 29 included), the anniversary count, how a day's writings, anniversaries and listened days
 * are merged, ranked and put in showing order, and what an empty day looks ahead to. Android, iOS (Swift,
 * through YoinShared) and a HarmonyOS port answer exactly as shared/src/commonTest/resources/golden/echoes.json
 * says.
 *
 * Swift calls it as `YoinEchoes.shared.…`. Plain types only and every argument passed (Swift sees no Kotlin
 * defaults). The platforms keep the reading (their own rows → [EchoWriting] / [EchoRelease] / [EchoListen],
 * each timestamp turned into a date in the device's time zone), the strings and the drawing.
 */
object YoinEchoes {

    fun isLeapYear(year: Int): Boolean = EchoRules.isLeapYear(year)

    /** The day [month]-[day] falls on in [year]: February 29 falls on February 28 in a common year. */
    fun observedOn(month: Int, day: Int, year: Int): EchoDate = EchoRules.observedOn(month, day, year)

    /** Whether [date] echoes on [today]: today's month-day ([observedOn]) in an earlier year. */
    fun onThisDay(date: EchoDate, today: EchoDate): Boolean = EchoRules.onThisDay(date, today)

    /**
     * The month-days a platform reads its (month, day) index at for [today]: today's own, plus February 29 on a
     * common year's February 28. Each comes back with today's year.
     */
    fun queryDays(today: EchoDate): List<EchoDate> = EchoRules.queryDays(today)

    /** The anniversary an album released on [released] has on [today]: the difference in years. */
    fun anniversaryYears(released: EchoDate, today: EchoDate): Int = EchoRules.anniversaryYears(released, today)

    /** Whole days from [from] to [to] (negative when [to] is earlier). */
    fun daysBetween(from: EchoDate, to: EchoDate): Int = EchoRules.daysBetween(from, to)

    /**
     * Everything for [today] from the listener's [writings], library [releases] (only the ones dated today take
     * part; give the account in use first) and [listens] (one per album per day). Anything not on today's
     * month-day is ignored, so a platform may hand over more than it needs. An empty day's look ahead
     * ([EchoesDay.upcoming]) is chosen from these [releases]; a platform that read only today's dates calls
     * [upcoming] with the whole library.
     */
    fun day(
        today: EchoDate,
        writings: List<EchoWriting>,
        releases: List<EchoRelease>,
        listens: List<EchoListen>,
    ): EchoesDay = EchoRules.day(today, writings, releases, listens)

    /** The next anniversary after [today] in [releases]: the soonest, then the roundest, the oldest, by name. */
    fun upcoming(today: EchoDate, releases: List<EchoRelease>): EchoUpcoming? = EchoRules.upcoming(today, releases)

    /** The most big cards Home's 回响 pages through ([home]'s cap); the day's other writings join the row. */
    const val HOME_MAX_CARDS: Int = 5

    /**
     * Home's 回响 for [day] (owner 2026-11-30, direction A): the notes and reviews with words as big cards (at most
     * [maxCards], in showing order: [HOME_MAX_CARDS] on every platform), the rest of the day as the row, and the
     * [EchoesHomeMode]. [fallbackCount] is how many Rediscover picks the platform has for an empty day.
     */
    fun home(day: EchoesDay, maxCards: Int, fallbackCount: Int): EchoesHome = EchoRules.home(day, maxCards, fallbackCount)
}
