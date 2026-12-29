package com.gpo.yoin.shared.ondevice

import com.gpo.yoin.shared.ondevice.HomeGreetingOccasion as Day

/**
 * What a line the model wrote may say about its day (YOI-227), checked against [HomeGreetingDay]: no holiday that is
 * not that day's, none on the wrong side of itself ("元旦快到了" on 元旦), no other weekday or season, no
 * greeting-card phrases, and a word about the day only in the line it belongs to. A cue's own name says what it likes
 * ("Merry Christmas Mr. Lawrence").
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
     * Words that name a holiday. [on]: the days they are about; [ahead]: the days before, when they may be spoken of as
     * still to come (and a [date] only so: "明天元旦"). In neither, the word is untrue. English words are matched whole,
     * apostrophes left out.
     */
    private class Word(
        val texts: List<String>,
        val on: Set<Day> = emptySet(),
        val ahead: Set<Day> = emptySet(),
        val date: Boolean = false,
    )

    private val SPRING_FESTIVAL = setOf(Day.LUNAR_NEW_YEAR, Day.LUNAR_NEW_YEAR_2, Day.LUNAR_NEW_YEAR_3)
    private val LUNAR_EVE = setOf(Day.LUNAR_NEW_YEARS_EVE)

    private val HOLIDAYS = listOf(
        Word(
            listOf("新年", "新的一年", "new year"),
            on = SPRING_FESTIVAL + Day.NEW_YEARS_DAY,
            ahead = LUNAR_EVE + Day.NEW_YEARS_EVE,
        ),
        Word(
            listOf("新年第一", "新年头", "first day of the year", "first day of the new year", "first morning of the year"),
            on = setOf(Day.NEW_YEARS_DAY, Day.LUNAR_NEW_YEAR),
        ),
        Word(
            listOf(
                "今年最后", "一年最后", "年最后一晚", "年最后一天", "last night of the year", "last day of the year",
                "years last night", "last evening of the year",
            ),
            on = LUNAR_EVE + Day.NEW_YEARS_EVE,
        ),
        Word(
            listOf("元旦", "new years day"),
            on = setOf(Day.NEW_YEARS_DAY),
            ahead = setOf(Day.NEW_YEARS_EVE),
            date = true,
        ),
        Word(listOf("跨年", "new years eve"), on = setOf(Day.NEW_YEARS_EVE)),
        Word(listOf("除夕", "年三十", "年夜饭", "守岁"), on = LUNAR_EVE),
        Word(
            listOf("春节", "新春", "过年", "拜年", "农历新年", "lunar new year", "chinese new year", "spring festival"),
            on = SPRING_FESTIVAL,
            ahead = LUNAR_EVE,
        ),
        Word(listOf("年初一"), on = setOf(Day.LUNAR_NEW_YEAR), ahead = LUNAR_EVE, date = true),
        Word(listOf("年初二"), on = setOf(Day.LUNAR_NEW_YEAR_2)),
        Word(listOf("年初三"), on = setOf(Day.LUNAR_NEW_YEAR_3)),
        Word(listOf("元宵", "正月十五", "灯会", "lantern festival"), on = setOf(Day.LANTERN)),
        Word(
            listOf("情人节", "valentine", "valentines", "valentines day"),
            on = setOf(Day.VALENTINES, Day.QIXI),
        ),
        Word(listOf("复活节", "easter"), on = setOf(Day.EASTER)),
        Word(listOf("端午", "粽子", "龙舟", "dragon boat"), on = setOf(Day.DRAGON_BOAT)),
        Word(listOf("七夕", "牛郎", "织女", "qixi"), on = setOf(Day.QIXI)),
        Word(listOf("中秋", "月饼", "mid autumn", "moon festival", "mooncake", "mooncakes"), on = setOf(Day.MID_AUTUMN)),
        Word(listOf("万圣", "不给糖", "halloween", "trick or treat"), on = setOf(Day.HALLOWEEN)),
        Word(listOf("感恩节", "thanksgiving"), on = setOf(Day.THANKSGIVING)),
        Word(listOf("冬至", "winter solstice"), on = setOf(Day.WINTER_SOLSTICE)),
        Word(listOf("平安夜", "christmas eve"), on = setOf(Day.CHRISTMAS_EVE)),
        Word(listOf("圣诞", "christmas", "xmas"), on = setOf(Day.CHRISTMAS), ahead = setOf(Day.CHRISTMAS_EVE)),
        // Days Yoin doesn't mark (重阳节 and Boxing Day stand in the prompt's examples, so a copy never shows).
        Word(
            listOf(
                "重阳", "国庆", "劳动节", "清明", "腊八", "小年夜", "母亲节", "父亲节", "儿童节", "妇女节", "教师节", "青年节",
                "光棍节", "双十一", "中元节", "boxing day", "labor day", "labour day", "memorial day", "independence day",
                "fourth of july", "veterans day", "mothers day", "fathers day", "st patricks", "good friday",
                "black friday", "earth day", "national day", "hanukkah", "diwali", "ramadan",
            ),
        ),
    )

    // What puts a day on the wrong side of itself, beside its name and in the same clause.
    private val ZH_BEFORE_COMING = listOf("明天", "后天", "即将", "马上", "快到", "快要", "就要", "等到", "离", "迎接")
    private val ZH_AFTER_COMING = listOf("快到", "就要到", "要到了", "快来", "要来", "将至", "即将", "马上", "前夕", "前夜")
    private val ZH_BEFORE_GONE = listOf("昨天", "昨晚", "刚过", "过完", "过了")
    private val ZH_AFTER_GONE = listOf("过完", "过了", "过去", "刚过", "已过", "结束", "之后")
    private val EN_BEFORE_COMING = listOf(
        "almost", "nearly", "soon", "tomorrow", "before", "until", "till", "awaiting", "waiting for", "countdown to",
        "counting down to",
    )
    private val EN_AFTER_COMING = listOf("coming", "is near", "nears", "almost here", "tomorrow", "approaches", "soon", "around the", "round the")
    private val EN_BEFORE_GONE = listOf("after", "yesterday")
    private val EN_AFTER_GONE = listOf("is over", "is done", "has passed", "was yesterday", "is behind")

    /** Set phrases of cards and speeches; "新年快乐" / "Happy New Year" is what a friend says too. */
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
    private const val NEAR_CHARS = 4
    private const val NEAR_WORDS = 4

    fun verdict(line: String, slot: HomeGreetingSlot, day: HomeGreetingDay, names: Set<String>): Verdict {
        val text = plain(line, names)
        val mine = slot == day.slot
        return when {
            CARD_PHRASES.any { text.has(it) } -> Verdict.WRONG
            HOLIDAYS.any { word -> word.texts.any { text.has(it) && untrue(text, it, word, day.occasion) } } -> Verdict.WRONG
            weekdaysIn(text).any { !weekdayFits(it, text, day) } -> Verdict.WRONG
            mine && WEEKEND.any { name -> text.has(name) } && day.occasion != null && day.weekday < 5 -> Verdict.WRONG
            mine && seasonsIn(text).any { !seasonFits(it, day) } -> Verdict.WRONG
            !mine && talks(text) -> Verdict.EXTRA
            else -> Verdict.FINE
        }
    }

    /** True when [line], kept from an earlier ask, names a holiday, a weekday, the weekend or a season outside 《》. */
    fun talksOfTheDay(line: String): Boolean = talks(plain(line.replace(TITLE, "《》"), emptySet()))

    private val TITLE = Regex("《[^》]*》")

    /** True when [line] names [occasion] outside 《》. */
    fun names(line: String, occasion: Day): Boolean {
        val text = plain(line.replace(TITLE, "《》"), emptySet())
        return HOLIDAYS.any { occasion in it.on && it.texts.any { name -> text.has(name) } }
    }

    private fun talks(text: String): Boolean =
        HOLIDAYS.any { it.texts.any { name -> text.has(name) } } || weekdaysIn(text).isNotEmpty() || WEEKEND.any { name -> text.has(name) } ||
            seasonsIn(text).isNotEmpty()

    private fun untrue(text: String, name: String, word: Word, today: Day?): Boolean {
        val isToday = today != null && today in word.on
        val isTomorrow = today != null && today in word.ahead
        if (!isToday && !isTomorrow) return true
        val (before, after) = around(text, name)
        val latin = name[0] < '\u0080'
        val gone = (if (latin) EN_BEFORE_GONE else ZH_BEFORE_GONE).any { before.has(it) } ||
            (if (latin) EN_AFTER_GONE else ZH_AFTER_GONE).any { after.has(it) }
        val coming = (if (latin) EN_BEFORE_COMING else ZH_BEFORE_COMING).any { before.has(it) } ||
            (if (latin) EN_AFTER_COMING else ZH_AFTER_COMING).any { after.has(it) }
        return gone || (if (isToday) coming else word.date && !coming)
    }

    /** What stands right before and right after [name] in its clause. */
    private fun around(text: String, name: String): Pair<String, String> {
        if (name[0] < '\u0080') {
            val at = text.indexOf(" $name ")
            val before = text.substring(0, at + 1).substringAfterLast(STOP).trim().split(' ').takeLast(NEAR_WORDS)
            val after = text.substring(at + name.length + 1).substringBefore(STOP).trim().split(' ').take(NEAR_WORDS)
            return before.joinToString(" ", " ", " ") to after.joinToString(" ", " ", " ")
        }
        val at = text.indexOf(name)
        return text.substring(0, at).substringAfterLast(STOP).trimEnd().takeLast(NEAR_CHARS) to
            text.substring(at + name.length).substringBefore(STOP).trimStart().take(NEAR_CHARS + 1)
    }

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

    private fun seasonFits(season: HomeGreetingSeason, day: HomeGreetingDay): Boolean =
        season == day.season || (season == HomeGreetingSeason.WINTER && day.occasion == Day.WINTER_SOLSTICE)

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
