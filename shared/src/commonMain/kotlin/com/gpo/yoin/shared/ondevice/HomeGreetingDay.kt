package com.gpo.yoin.shared.ondevice

/**
 * The days Home's greeting knows by name (YOI-227). Festive days only, by the owner's list; which ones a language
 * knows, and which wins when two fall on one day, is [HomeGreetingCalendar]'s.
 *
 * [id] is what the exported log may say. [slot] is the one line of the three that talks about the day: a night's
 * occasion in the evening, a day's in the morning.
 */
enum class HomeGreetingOccasion(
    val id: String,
    val slot: HomeGreetingSlot,
    internal val zh: String,
    internal val en: String,
) {
    NEW_YEARS_EVE("newyearseve", HomeGreetingSlot.EVENING, "跨年夜，今年最后一晚", "New Year's Eve, the last night of the year"),
    NEW_YEARS_DAY("newyear", HomeGreetingSlot.MORNING, "元旦，新年第一天", "New Year's Day, the first day of the year"),
    LUNAR_NEW_YEARS_EVE("lunareve", HomeGreetingSlot.EVENING, "除夕，农历年最后一晚", "Lunar New Year's Eve"),
    LUNAR_NEW_YEAR("lunarnewyear", HomeGreetingSlot.MORNING, "春节，大年初一", "Lunar New Year"),
    LUNAR_NEW_YEAR_2("lunarnewyear", HomeGreetingSlot.MORNING, "大年初二，还在春节里", "Lunar New Year"),
    LUNAR_NEW_YEAR_3("lunarnewyear", HomeGreetingSlot.MORNING, "大年初三，还在春节里", "Lunar New Year"),
    LANTERN("lantern", HomeGreetingSlot.EVENING, "元宵节，正月十五", "Lantern Festival"),
    VALENTINES("valentine", HomeGreetingSlot.EVENING, "情人节", "Valentine's Day"),
    EASTER("easter", HomeGreetingSlot.MORNING, "复活节", "Easter Sunday"),
    DRAGON_BOAT("dragonboat", HomeGreetingSlot.MORNING, "端午节", "Dragon Boat Festival"),
    QIXI("qixi", HomeGreetingSlot.EVENING, "七夕", "Qixi"),
    MID_AUTUMN("midautumn", HomeGreetingSlot.EVENING, "中秋节的晚上", "Mid-Autumn Festival"),
    HALLOWEEN("halloween", HomeGreetingSlot.EVENING, "万圣夜", "Halloween"),
    THANKSGIVING("thanksgiving", HomeGreetingSlot.EVENING, "感恩节", "Thanksgiving"),
    WINTER_SOLSTICE("solstice", HomeGreetingSlot.EVENING, "冬至", "Winter solstice"),
    CHRISTMAS_EVE("christmaseve", HomeGreetingSlot.EVENING, "平安夜", "Christmas Eve"),
    CHRISTMAS("christmas", HomeGreetingSlot.MORNING, "圣诞节", "Christmas Day"),
}

enum class HomeGreetingSeason(internal val zh: String, internal val en: String) {
    SPRING("刚入春", "the first days of spring"),
    SUMMER("刚入夏", "the first days of summer"),
    AUTUMN("刚入秋", "the first days of autumn"),
    WINTER("刚入冬", "the first days of winter"),
}

/**
 * What the lines for one date may know about it: computed here, never guessed by the model. At most one thing, an
 * occasion before the weekday, the weekday before the season, in one line of the three ([slot]); a day with none of
 * them (most Tuesdays and Thursdays) leaves all three to the listening cues.
 */
data class HomeGreetingDay(
    /** Days since 1970-01-01, the date the lines show. */
    val day: Long,
    /** ISO, Monday = 1. */
    val weekday: Int,
    val month: Int,
    val occasion: HomeGreetingOccasion? = null,
    val season: HomeGreetingSeason? = null,
    /** The line that talks about the day; null when none does. */
    val slot: HomeGreetingSlot? = null,
) {
    /**
     * What the marked line is told. A hint in plain words: the sentence is the model's. Written in [lang] ("zh"/"en").
     */
    fun hint(lang: String): String? = when {
        slot == null -> null
        occasion != null -> if (lang == "zh") occasion.zh else occasion.en
        season != null -> if (lang == "zh") season.zh else season.en
        else -> WEEKDAY_HINTS[weekday]?.let { if (lang == "zh") it.first else it.second }
    }

    /**
     * The same day for a visit at [current]: a line already behind can't say it, so the one on screen does, unless
     * one of [existing]'s lines (what the account holds for this day) has said it.
     */
    fun at(current: HomeGreetingSlot, existing: DailyHomeGreetings?): HomeGreetingDay {
        if (slot == null || slot >= current) return this
        val said = existing != null && HomeGreetingSlot.entries.any { line ->
            existing.textFor(line)?.let { HomeGreetingDayCheck.talksOfTheDay(it) } == true
        }
        return if (said) this else copy(slot = current)
    }

    internal companion object {
        /** The weekdays with a feeling of their own, and the line that has it. */
        val WEEKDAY_SLOTS = mapOf(
            1 to HomeGreetingSlot.MORNING,
            3 to HomeGreetingSlot.AFTERNOON,
            5 to HomeGreetingSlot.AFTERNOON,
            6 to HomeGreetingSlot.MORNING,
            7 to HomeGreetingSlot.EVENING,
        )
        val WEEKDAY_HINTS = mapOf(
            1 to ("周一，一周刚开始" to "Monday, the week starts"),
            3 to ("周三，一周过半" to "Wednesday, half way through the week"),
            5 to ("周五，快到周末了" to "Friday, nearly the weekend"),
            6 to ("周六，休息日" to "Saturday, a day off"),
            7 to ("周日晚，周末快过完了" to "Sunday evening, the weekend winds down"),
        )
    }
}

/** Which day is what (pure; YOI-227). */
object HomeGreetingCalendar {

    /**
     * The lunar festivals and the winter solstice, [FIRST_YEAR] to [LAST_YEAR], as month * 100 + day: Spring Festival
     * (1st of the 1st month), Dragon Boat (5th of the 5th), Qixi (7th of the 7th), Mid-Autumn (15th of the 8th) and the
     * solstice, all in Chinese time wherever the phone is, as the calendar on every wall has them. From the Hong Kong
     * Observatory's conversion tables (hko.gov.hk, "Gregorian-Lunar Calendar Conversion Table"); checked against the
     * new moons and solstices themselves (HomeGreetingCalendarTest) and ICU4J's Chinese calendar
     * (HomeGreetingCalendarIcuTest). A table rather than the platform's calendar: ICU4J has Spring
     * Festival a day off in 2027 and in 2030.
     */
    private val LUNAR = arrayOf(
        intArrayOf(2026, 217, 619, 819, 925, 1222),
        intArrayOf(2027, 206, 609, 808, 915, 1222),
        intArrayOf(2028, 126, 528, 826, 1003, 1221),
        intArrayOf(2029, 213, 616, 816, 922, 1221),
        intArrayOf(2030, 203, 605, 805, 912, 1222),
        intArrayOf(2031, 123, 624, 824, 1001, 1222),
        intArrayOf(2032, 211, 612, 812, 919, 1221),
        intArrayOf(2033, 131, 601, 801, 908, 1221),
        intArrayOf(2034, 219, 620, 820, 927, 1222),
        intArrayOf(2035, 208, 610, 810, 916, 1222),
        intArrayOf(2036, 128, 530, 828, 1004, 1221),
        intArrayOf(2037, 215, 618, 817, 924, 1221),
        intArrayOf(2038, 204, 607, 807, 913, 1222),
        intArrayOf(2039, 124, 527, 826, 1002, 1222),
        intArrayOf(2040, 212, 614, 814, 920, 1221),
        intArrayOf(2041, 201, 603, 803, 910, 1221),
        intArrayOf(2042, 122, 622, 822, 928, 1222),
        intArrayOf(2043, 210, 611, 811, 917, 1222),
        intArrayOf(2044, 130, 531, 731, 1005, 1221),
        intArrayOf(2045, 217, 619, 819, 925, 1221),
        intArrayOf(2046, 206, 608, 808, 915, 1222),
        intArrayOf(2047, 126, 529, 827, 1004, 1222),
        intArrayOf(2048, 214, 615, 816, 922, 1221),
        intArrayOf(2049, 202, 604, 805, 911, 1221),
        intArrayOf(2050, 123, 623, 823, 930, 1222),
    )
    const val FIRST_YEAR = 2026
    const val LAST_YEAR = 2050

    /** The first days of a season that may be mentioned: any five in a row hold a day without a weekday feeling. */
    const val SEASON_DAYS = 5

    /** The Western days, in the order that settles a tie. */
    private val WESTERN = listOf(
        HomeGreetingOccasion.NEW_YEARS_EVE, HomeGreetingOccasion.NEW_YEARS_DAY, HomeGreetingOccasion.CHRISTMAS_EVE,
        HomeGreetingOccasion.CHRISTMAS, HomeGreetingOccasion.EASTER, HomeGreetingOccasion.THANKSGIVING,
        HomeGreetingOccasion.HALLOWEEN, HomeGreetingOccasion.VALENTINES,
    )

    /** The days of the Chinese calendar, in the order that settles a tie. */
    private val CHINESE = listOf(
        HomeGreetingOccasion.LUNAR_NEW_YEARS_EVE, HomeGreetingOccasion.LUNAR_NEW_YEAR,
        HomeGreetingOccasion.LUNAR_NEW_YEAR_2, HomeGreetingOccasion.LUNAR_NEW_YEAR_3, HomeGreetingOccasion.LANTERN,
        HomeGreetingOccasion.DRAGON_BOAT, HomeGreetingOccasion.QIXI, HomeGreetingOccasion.MID_AUTUMN,
        HomeGreetingOccasion.WINTER_SOLSTICE,
    )

    /** What each language's app knows, first one wins: Chinese puts the lunar festival first, English the Western one. */
    fun occasionsIn(localeTag: String): List<HomeGreetingOccasion> =
        if (HomeGreetingPrompt.normalizeLocale(localeTag) == "zh") {
            CHINESE + WESTERN
        } else {
            WESTERN + HomeGreetingOccasion.LUNAR_NEW_YEAR
        }

    /** The occasion on [day] (since 1970-01-01) for an app in [localeTag], or null. */
    fun occasionOn(day: Long, localeTag: String): HomeGreetingOccasion? {
        val (year, _, _) = civil(day)
        return occasionsIn(localeTag).firstOrNull { dayOf(it, year) == day }
    }

    /**
     * What the lines for [day] may know, for an app in [localeTag] on a device in [zoneId] (IANA). The season follows
     * the meteorological ones (they turn on the 1st of March, June, September and December): they sit with the
     * weather one feels, in both hemispheres, where 立春 falls in the cold and beside Spring Festival.
     */
    fun on(day: Long, localeTag: String, zoneId: String): HomeGreetingDay {
        val (_, month, dayOfMonth) = civil(day)
        val weekday = (day + 3).mod(7L).toInt() + 1
        val plain = HomeGreetingDay(day, weekday, month)
        occasionOn(day, localeTag)?.let { return plain.copy(occasion = it, slot = it.slot) }
        HomeGreetingDay.WEEKDAY_SLOTS[weekday]?.let { return plain.copy(slot = it) }
        val season = if (dayOfMonth <= SEASON_DAYS) seasonStartingIn(month, HomeGreetingHemisphere.of(zoneId)) else null
        return if (season == null) plain else plain.copy(season = season, slot = HomeGreetingSlot.MORNING)
    }

    private fun seasonStartingIn(month: Int, hemisphere: HomeGreetingHemisphere?): HomeGreetingSeason? {
        if (hemisphere == null || month % 3 != 0) return null
        val north = month / 3 - 1
        val turn = if (hemisphere == HomeGreetingHemisphere.NORTH) north else north + 2
        return HomeGreetingSeason.entries[turn % 4]
    }

    /** The day of [occasion] in [year], or null for a lunar one outside the table. */
    fun dayOf(occasion: HomeGreetingOccasion, year: Int): Long? = when (occasion) {
        HomeGreetingOccasion.NEW_YEARS_EVE -> epochDay(year, 12, 31)
        HomeGreetingOccasion.NEW_YEARS_DAY -> epochDay(year, 1, 1)
        // The day before the first, whether the last month had 29 days or 30.
        HomeGreetingOccasion.LUNAR_NEW_YEARS_EVE -> lunar(year, 1)?.minus(1)
        HomeGreetingOccasion.LUNAR_NEW_YEAR -> lunar(year, 1)
        HomeGreetingOccasion.LUNAR_NEW_YEAR_2 -> lunar(year, 1)?.plus(1)
        HomeGreetingOccasion.LUNAR_NEW_YEAR_3 -> lunar(year, 1)?.plus(2)
        HomeGreetingOccasion.LANTERN -> lunar(year, 1)?.plus(14)
        HomeGreetingOccasion.DRAGON_BOAT -> lunar(year, 2)
        HomeGreetingOccasion.QIXI -> lunar(year, 3)
        HomeGreetingOccasion.MID_AUTUMN -> lunar(year, 4)
        HomeGreetingOccasion.WINTER_SOLSTICE -> lunar(year, 5)
        HomeGreetingOccasion.VALENTINES -> epochDay(year, 2, 14)
        HomeGreetingOccasion.EASTER -> easter(year)
        HomeGreetingOccasion.HALLOWEEN -> epochDay(year, 10, 31)
        // The fourth Thursday of November (1970-01-01 was a Thursday).
        HomeGreetingOccasion.THANKSGIVING -> epochDay(year, 11, 1).let { it + (-it).mod(7L) + 21 }
        HomeGreetingOccasion.CHRISTMAS_EVE -> epochDay(year, 12, 24)
        HomeGreetingOccasion.CHRISTMAS -> epochDay(year, 12, 25)
    }

    private fun lunar(year: Int, column: Int): Long? {
        val monthDay = LUNAR.getOrNull(year - FIRST_YEAR)?.get(column) ?: return null
        return epochDay(year, monthDay / 100, monthDay % 100)
    }

    /** Western Easter Sunday (the anonymous Gregorian computus). */
    private fun easter(year: Int): Long {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return epochDay(year, n / 31, n % 31 + 1)
    }

    /** Howard Hinnant's days_from_civil. */
    internal fun epochDay(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1L else year.toLong()
        val era = y.floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
        return era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
    }

    /** (year, month, day) of [epochDay]: civil_from_days. */
    internal fun civil(epochDay: Long): Triple<Int, Int, Int> {
        val z = epochDay + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val month = if (mp < 10) mp + 3 else mp - 9
        val year = yoe + era * 400 + if (month <= 2) 1 else 0
        return Triple(year.toInt(), month.toInt(), (doy - (153 * mp + 2) / 5 + 1).toInt())
    }
}

/** The half of the Earth a device's time zone lies in, where it has four seasons; null in the tropics or unknown. */
enum class HomeGreetingHemisphere {
    NORTH,
    SOUTH,
    ;

    companion object {
        /**
         * By IANA zone, the one thing a device knows of where it is without asking. Only zones whose city lies outside
         * the tropics are named; anything else ("UTC", Asia/Singapore, a new zone) has no season, which only means the
         * season is never mentioned.
         */
        fun of(zoneId: String): HomeGreetingHemisphere? = when {
            zoneId in SOUTH_ZONES || zoneId.startsWith("America/Argentina/") -> SOUTH
            zoneId in NORTH_ZONES || NORTH_PREFIXES.any(zoneId::startsWith) -> NORTH
            else -> null
        }

        private val NORTH_PREFIXES = listOf(
            "Europe/", "America/Indiana/", "America/Kentucky/", "America/North_Dakota/",
        )
        private val NORTH_ZONES = zones(
            "Asia/",
            "Shanghai Chongqing Chungking Harbin Urumqi Kashgar Taipei Tokyo Seoul Pyongyang Ulaanbaatar Hovd " +
                "Almaty Qyzylorda Aqtau Aqtobe Atyrau Oral Qostanay Bishkek Tashkent Samarkand Dushanbe Ashgabat " +
                "Kabul Tehran Baghdad Baku Tbilisi Yerevan Istanbul Nicosia Famagusta Beirut Damascus Amman " +
                "Jerusalem Tel_Aviv Gaza Hebron Kathmandu Yekaterinburg Omsk Novosibirsk Barnaul Tomsk Novokuznetsk " +
                "Krasnoyarsk Irkutsk Chita Yakutsk Khandyga Vladivostok Ust-Nera Magadan Sakhalin Srednekolymsk " +
                "Kamchatka Anadyr",
        ) + zones(
            "America/",
            "New_York Detroit Toronto Montreal Halifax Moncton Glace_Bay Goose_Bay St_Johns Chicago Menominee " +
                "Winnipeg Regina Swift_Current Indianapolis Louisville Denver Boise Edmonton Phoenix Los_Angeles " +
                "Vancouver Whitehorse Dawson Dawson_Creek Fort_Nelson Creston Anchorage Juneau Sitka Metlakatla " +
                "Yakutat Nome Adak Tijuana Ensenada Hermosillo Ciudad_Juarez Chihuahua Ojinaga Matamoros Monterrey",
        ) + zones("Atlantic/", "Reykjavik Faroe Azores Madeira Canary Bermuda") +
            zones("Africa/", "Cairo Tripoli Tunis Algiers Casablanca Ceuta") +
            setOf("PRC", "ROC", "ROK", "Japan", "GB", "Iceland", "Turkey", "US/Eastern", "US/Central", "US/Mountain", "US/Pacific")

        private val SOUTH_ZONES = zones(
            "Australia/",
            "Sydney Melbourne Brisbane Hobart Adelaide Perth Canberra Broken_Hill Eucla Lord_Howe Currie",
        ) + zones("Pacific/", "Auckland Chatham Norfolk") + zones("Africa/", "Johannesburg Maseru Mbabane") +
            zones("America/", "Santiago Punta_Arenas Coyhaique Montevideo Asuncion Buenos_Aires") +
            setOf("Atlantic/Stanley", "NZ")

        private fun zones(area: String, names: String): Set<String> = names.split(' ').mapTo(HashSet()) { area + it }
    }
}
