package com.gpo.yoin.shared.ondevice

/**
 * What a line the model wrote may say about its day (YOI-227), checked against [HomeGreetingDay]: no holiday, no other
 * weekday or season, no greeting-card phrases, and a word about the day only in the line it belongs to. A cue's own
 * name says what it likes ("Merry Christmas Mr. Lawrence").
 */
internal object HomeGreetingDayCheck {

    enum class Verdict {
        FINE,

        /** Untrue that day, or in a tone Yoin doesn't use. */
        WRONG,

        /** True, but another line's to say. */
        EXTRA,
    }

    /**
     * Words that name a holiday or stand for one: never the model's to say, whatever the day. Its own line is written
     * in [HomeGreetingOccasion]; 重阳节 and Boxing Day stand in the prompt's examples, so a copy never shows. English
     * words are matched whole, apostrophes left out.
     */
    private val HOLIDAYS = listOf(
        "新年", "新的一年", "今年最后", "一年最后", "年最后一晚", "年最后一天", "元旦", "跨年", "除夕", "年三十", "年夜饭",
        "守岁", "春节", "新春", "过年", "拜年", "年初一", "年初二", "年初三", "元宵", "正月十五", "灯会", "情人节", "复活节",
        "端午", "粽子", "龙舟", "七夕", "牛郎", "织女", "中秋", "月饼", "万圣", "不给糖", "感恩节", "冬至", "平安夜", "圣诞",
        "重阳", "国庆", "劳动节", "清明", "腊八", "小年夜", "母亲节", "父亲节", "儿童节", "妇女节", "教师节", "青年节", "光棍节",
        "双十一", "中元节",
        "new year", "first day of the year", "first morning of the year", "last night of the year",
        "last day of the year", "years last night", "last evening of the year", "new years day", "new years eve",
        "spring festival", "lantern festival", "valentine", "valentines", "easter", "dragon boat", "qixi",
        "mid autumn", "moon festival", "mooncake", "mooncakes", "halloween", "trick or treat", "thanksgiving",
        "winter solstice", "christmas", "xmas", "boxing day", "labor day", "labour day", "memorial day",
        "independence day", "fourth of july", "veterans day", "mothers day", "fathers day", "st patricks",
        "good friday", "black friday", "earth day", "national day", "hanukkah", "diwali", "ramadan",
    )

    /** Set phrases of cards and speeches. */
    private val CARD_PHRASES = listOf(
        "恭喜发财", "恭贺", "恭祝", "阖家", "合家", "万事如意", "心想事成", "身体健康", "大吉", "吉祥", "财源", "福星", "祝你", "祝您",
        "祝大家", "愿你", "愿您", "wishing you", "wish you", "may your", "may you", "best wishes", "warm wishes",
        "seasons greetings", "tidings", "prosperity", "prosperous",
    )

    private val SEASONS = mapOf(
        HomeGreetingSeason.SPRING to listOf("春天", "春日", "春夜", "春季", "入春", "立春", "初春", "开春", "spring"),
        HomeGreetingSeason.SUMMER to listOf("夏天", "夏日", "夏夜", "夏季", "入夏", "立夏", "初夏", "盛夏", "summer"),
        HomeGreetingSeason.AUTUMN to listOf("秋天", "秋日", "秋夜", "秋季", "入秋", "立秋", "初秋", "autumn"),
        HomeGreetingSeason.WINTER to listOf("冬天", "冬日", "冬夜", "冬季", "入冬", "立冬", "初冬", "寒冬", "winter"),
    )

    private const val ZH_DAY_NAMES = "一二三四五六日天"
    private val EN_WEEKDAYS = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    private val WEEKEND = listOf("周末", "weekend")

    /** A clause's end, in the text as checked. */
    private const val STOP = '|'

    fun verdict(line: String, slot: HomeGreetingSlot, day: HomeGreetingDay, names: Set<String>): Verdict {
        val text = plain(line, names)
        val mine = slot == day.slot
        return when {
            CARD_PHRASES.any { text.has(it) } || HOLIDAYS.any { text.has(it) } -> Verdict.WRONG
            weekdaysIn(text).any { !weekdayFits(it, text, day) } -> Verdict.WRONG
            mine && seasonsIn(text).any { it != day.season } -> Verdict.WRONG
            !mine && talks(text) -> Verdict.EXTRA
            else -> Verdict.FINE
        }
    }

    /** True when [line], kept from an earlier ask, names a holiday, a weekday, the weekend or a season outside 《》. */
    fun talksOfTheDay(line: String): Boolean = talks(plain(line.replace(TITLE, "《》"), emptySet()))

    private val TITLE = Regex("《[^》]*》")

    private fun talks(text: String): Boolean =
        HOLIDAYS.any { text.has(it) } || weekdaysIn(text).isNotEmpty() || WEEKEND.any { name -> text.has(name) } ||
            seasonsIn(text).isNotEmpty()

    private fun weekdaysIn(text: String): Set<Int> {
        val found = HashSet<Int>()
        EN_WEEKDAYS.forEachIndexed { i, name -> if (text.has(name) || text.has("${name}s")) found += i + 1 }
        for (i in 0 until text.length - 1) {
            val end = when {
                text[i] == '周' -> i + 1
                text.startsWith("星期", i) || text.startsWith("礼拜", i) -> i + 2
                else -> continue
            }
            val name = text.getOrNull(end)?.let(ZH_DAY_NAMES::indexOf) ?: -1
            if (name < 0) continue
            // "这周一直在听": a week, then 一直.
            if (name == 0 && text.getOrNull(end + 1).let { it != null && it in "直起些样共半" }) continue
            found += minOf(name, 6) + 1
        }
        return found
    }

    private fun weekdayFits(weekday: Int, text: String, day: HomeGreetingDay): Boolean =
        weekday == day.weekday ||
            (weekday == day.weekday % 7 + 1 && ("明天" in text || text.has("tomorrow")))

    private fun seasonsIn(text: String): List<HomeGreetingSeason> =
        SEASONS.filterValues { words -> words.any { name -> text.has(name) } }.keys.toList()

    /** English words whole (the text keeps a space on each side of every one), Chinese ones anywhere. */
    private fun String.has(word: String): Boolean = if (word[0] < '\u0080') " $word " in this else word in this

    /** [line] in lower case without [names], punctuation as [STOP]s, a space around every Latin word. */
    private fun plain(line: String, names: Set<String>): String {
        var text = spaced(line)
        for (name in names.sortedByDescending { it.length }) {
            val words = spaced(name).split(' ').filter { it.isNotEmpty() && it != "$STOP" }
            // A one-letter name would take pieces out of other words.
            if (words.sumOf { it.length } < 2) continue
            // Its punctuation may be the model's own, its words not; Latin ones whole.
            val pattern = words.joinToString("[ |]+", if (latin(words.first()[0])) " " else "", if (latin(words.last().last())) " " else "")
            text = text.replace(Regex(pattern), " $STOP ")
        }
        return text
    }

    private fun latin(ch: Char): Boolean = ch.isLetterOrDigit() && ch < '\u0370'

    private fun spaced(line: String): String = buildString {
        append(' ')
        var latin = false
        for (raw in line.lowercase()) {
            if (raw == '\'' || raw == '’') continue
            val isLatin = latin(raw)
            if (isLatin != latin && last() != ' ') append(' ')
            latin = isLatin
            when {
                raw.isLetterOrDigit() -> append(raw)
                raw == ' ' || raw == '-' || raw == '·' -> if (last() != ' ') append(' ')
                else -> append(STOP).append(' ')
            }
        }
        if (last() != ' ') append(' ')
    }
}
