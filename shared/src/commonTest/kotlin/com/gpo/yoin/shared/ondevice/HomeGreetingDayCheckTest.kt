package com.gpo.yoin.shared.ondevice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YOI-227: what a line may say about its day, and what Home does with it past midnight and over an update. */
class HomeGreetingDayCheckTest {

    private val calendar = HomeGreetingCalendar
    private val eve = calendar.epochDay(2026, 12, 31)
    private val newYear = calendar.epochDay(2027, 1, 1)
    private val schedule = HomeGreetingSchedule

    private fun play(artist: String, album: String = "") = HomeGreetingPrompt.RecentPlay(artist, album)

    private val cues = HomeGreetingPrompt.SlotCues(
        play("Daft Punk", "Discovery"), play("孙燕姿", "风筝"), play("Björk", "Homogenic"),
    )

    /** What is left of [line] on its day, in the slot that talks about it (or [slot]), the other two being plain. */
    private fun kept(
        line: String,
        date: Triple<Int, Int, Int>,
        lang: String,
        slot: HomeGreetingSlot? = null,
        cues: HomeGreetingPrompt.SlotCues = this.cues,
    ): String? {
        val day = calendar.on(calendar.epochDay(date.first, date.second, date.third), lang, "Asia/Tokyo")
        val at = slot ?: day.slot ?: HomeGreetingSlot.MORNING
        val plain = if (lang == "zh") listOf("先放一首歌", "挑张专辑听", "睡前留一首歌") else listOf("Press play", "Pick an album", "One last track")
        val lines = plain.toMutableList().also { it[at.ordinal] = line }
        return HomeGreetingPrompt.validateSlots(
            lines[0], lines[1], lines[2], day.day, lang, "p", cues.on(day),
        )?.textFor(at)
    }

    private fun keeps(date: Triple<Int, Int, Int>, lang: String, vararg lines: String) =
        lines.forEach { assertNotNull(kept(it, date, lang), "$date: $it") }

    private fun drops(date: Triple<Int, Int, Int>, lang: String, vararg lines: String) =
        lines.forEach { assertNull(kept(it, date, lang), "$date: $it") }

    private val dec31 = Triple(2026, 12, 31)
    private val jan1 = Triple(2027, 1, 1)

    @Test
    fun should_leaveAHolidayToItsOwnLine_evenThatDay() {
        drops(dec31, "zh", "跨年夜，放张喜欢的唱片", "今年最后一晚，听《Discovery》", "新年快到了，再听一张", "明天元旦，今晚慢慢听")
        drops(jan1, "zh", "元旦的第一天听了什么", "新年快乐", "新的一年，接着听", "元旦快到了")
        drops(Triple(2027, 2, 6), "zh", "大年初一的氛围", "春节，先听一首", "过年了，音量开大")
        drops(Triple(2027, 9, 15), "zh", "中秋，月亮和《Homogenic》")
        drops(Triple(2027, 12, 22), "zh", "冬至，夜最长", "冬夜里听一张")
        drops(dec31, "en", "New Year's Eve with Homogenic", "Last night of the year, press play")
        drops(jan1, "en", "Happy New Year", "First day of the year, Discovery", "New Year’s Day, press play")
        drops(Triple(2026, 12, 24), "en", "Christmas Eve, one record", "Almost Christmas, press play")
    }

    @Test
    fun should_dropAnotherDaysHoliday() {
        drops(dec31, "zh", "圣诞快乐", "除夕夜，放张唱片", "新年第一天", "春节听一张", "重阳节的晚上，放张老唱片", "元旦，先听一首")
        drops(jan1, "zh", "跨年夜，挑张唱片", "春节快乐", "圣诞快乐", "除夕听一张", "大年初一，先听")
        drops(Triple(2027, 2, 6), "zh", "元旦，先听一首", "大年初二，接着听", "跨年听一张")
        drops(Triple(2027, 1, 12), "zh", "新年快乐", "国庆听一张", "中秋听一张", "Merry Christmas 听一张")
        drops(dec31, "en", "Merry Christmas", "Halloween record", "New Year's Day, press play", "Boxing Day, one more record")
        drops(jan1, "en", "New Year's Eve, one record", "Lunar New Year, press play")
        drops(Triple(2027, 1, 12), "en", "Happy New Year", "Thanksgiving record", "Christmas Eve, press play")
        // A Western day an English app does not mark is no news to it either.
        drops(Triple(2027, 9, 15), "en", "Mid-Autumn, one record")
    }

    @Test
    fun should_letACueSayItsOwnName() {
        val tuesday = Triple(2027, 1, 12)
        val lawrence = cues.copy(morning = play("Ryuichi Sakamoto", "Merry Christmas Mr. Lawrence"))
        assertNotNull(kept("Merry Christmas, Mr. Lawrence again", tuesday, "en", cues = lawrence))
        assertNotNull(kept("再听《Merry Christmas Mr. Lawrence》", tuesday, "zh", cues = lawrence))
        assertNull(kept("Merry Christmas", tuesday, "en", cues = lawrence))
        assertNull(kept("Merry Christmas, Mr. Lawrence again", tuesday, "en"))
        val named = HomeGreetingPrompt.SlotCues(play("Friday Night Band"), play("新年乐队", "春天"), play("Wham!", "Last Christmas"))
        assertNotNull(kept("Friday Night Band again", tuesday, "en", cues = named))
        assertNotNull(kept("还在听新年乐队的《春天》", tuesday, "zh", cues = named))
        assertNotNull(kept("Last Christmas by Wham!", tuesday, "en", cues = named))
        assertNull(kept("春天了，再听一张", tuesday, "zh", cues = cues))
    }

    @Test
    fun should_dropCardPhrases_andSayAnExclamationPlainly() {
        drops(Triple(2027, 2, 6), "zh", "恭喜发财，新年快乐", "春节快乐，阖家欢乐", "祝你新年快乐", "新年万事如意")
        drops(jan1, "en", "Wishing you a happy New Year", "Best wishes for the New Year", "May your New Year be bright")
        val tuesday = Triple(2027, 1, 12)
        assertEquals("早上好，先听《Discovery》", kept("早上好！先听《Discovery》", tuesday, "zh"))
        assertEquals("音量开大一点", kept("音量开大一点！", tuesday, "zh"))
        assertEquals("Up already. Discovery first", kept("Up already! Discovery first", tuesday, "en"))
        drops(tuesday, "zh", "先放一首歌🎉")
        val floyd = cues.copy(morning = play("Pink Floyd", "Wish You Were Here"))
        assertNotNull(kept("Wish You Were Here again", tuesday, "en", cues = floyd))
    }

    @Test
    fun should_tellOnlyTheRightWeekday() {
        val monday = Triple(2027, 1, 11)
        keeps(monday, "zh", "周一，从《Discovery》开始", "一周刚开始，先听一首", "星期一，先听一首")
        drops(monday, "zh", "周五了，先听一首", "礼拜天，慢慢听", "周二早，先听一首")
        keeps(monday, "en", "Monday starts with Discovery")
        drops(monday, "en", "Friday at last")
        keeps(Triple(2027, 1, 17), "zh", "周日晚，明天又是周一", "周末最后一张唱片")
        keeps(Triple(2027, 1, 15), "zh", "周五，快到周末了")
        // "这周一直" is a week, not a Monday.
        assertNotNull(kept("这周一直在听孙燕姿", Triple(2027, 1, 12), "zh"))
        assertNotNull(kept("这周一直在听孙燕姿", Triple(2027, 1, 13), "zh", HomeGreetingSlot.EVENING))
        assertNull(kept("周二早，先听一首", Triple(2027, 1, 12), "zh"), "a plain Tuesday is not talked about")
        assertNotNull(kept("In an easterly mood, spring back", Triple(2027, 3, 2), "en"))
    }

    @Test
    fun should_tellOnlyTheSeasonThatBegins() {
        val spring = Triple(2027, 3, 2)
        keeps(spring, "zh", "刚入春，再放《Discovery》", "春天了，先听一首")
        drops(spring, "zh", "冬天了，先听一首", "入秋了，先听一首")
        assertNull(kept("冬夜里放一张", Triple(2027, 1, 12), "zh"))
        assertNotNull(kept("青春里的一张唱片", Triple(2027, 1, 12), "zh"))
        assertNull(kept("Winter calls for Homogenic", Triple(2027, 1, 12), "en"))
    }

    @Test
    fun should_keepTheDayToItsOwnLine_withoutThrowingTheAnswerAway() {
        val monday = calendar.epochDay(2027, 1, 11)
        val dated = cues.on(calendar.on(monday, "zh", "Asia/Tokyo"))
        fun lines(m: String, a: String, e: String) = HomeGreetingPrompt.validateSlots(m, a, e, monday, "zh", "p", dated)
        val all = lines("周一，从《Discovery》开始", "周一，挑张专辑", "周一晚上放《Homogenic》")
        assertEquals(listOf("周一，从《Discovery》开始", null, null), listOf(all?.morning, all?.afternoon, all?.evening))
        // Untrue ones do count against it.
        assertNull(lines("周一，先听一首", "中秋快乐", "圣诞快乐"))
    }

    // ── past midnight ───────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_openTheNewYearAtMidnight_notTheNightBefore() {
        val plain = DailyHomeGreetings(eve, "zh", "p", "早上接着听", "挑张专辑听", "睡前留一首歌")
        for (hour in 0..4) {
            assertEquals("睡前留一首歌", schedule.textAt(plain, eve, "zh", hour), "$hour:00 on the 31st: its evening is far")
        }
        for (hour in 0..17) {
            assertEquals("新年第一天，先听哪首？", schedule.textAt(plain.copy(day = newYear), newYear, "zh", hour), "$hour:00")
        }
        assertEquals("早上接着听", schedule.textAt(plain, eve, "zh", 9))
        for (hour in 18..23) assertEquals("今年最后一晚，用哪首歌收尾？", schedule.textAt(plain, eve, "zh", hour), "$hour:00")
        assertEquals("睡前留一首歌", schedule.textAt(plain.copy(day = newYear), newYear, "zh", 20))
        val sunday = DailyHomeGreetings(calendar.epochDay(2027, 1, 17), "zh", "p", null, null, "周日晚，留一首歌收尾")
        assertNull(schedule.textAt(sunday, sunday.day, "zh", 1), "Saturday's night still")
        assertEquals("周日晚，留一首歌收尾", schedule.textAt(sunday, sunday.day, "zh", 19))
        val titled = sunday.copy(evening = "再放一遍《圣诞结》")
        assertEquals("再放一遍《圣诞结》", schedule.textAt(titled, titled.day, "zh", 1))
    }

    @Test
    fun should_sayTheHolidaysLine_withNothingFromTheModel() {
        assertEquals("Last night of the year. One more song?", schedule.textAt(null, eve, "en", 21))
        assertNull(schedule.textAt(null, eve, "en", 12))
        assertNull(schedule.textAt(null, newYear, "en", 18))
        // Only the Chinese app marks the eve of the Lunar New Year.
        val lunarEve = calendar.epochDay(2027, 2, 5)
        assertEquals("除夕夜，给家里放点歌", schedule.textAt(null, lunarEve, "zh", 20))
        assertNull(schedule.textAt(null, lunarEve, "en", 20))
    }

    @Test
    fun should_missNoLine_whereTheHolidayHasItsOwn() {
        val (morning, afternoon, evening) = HomeGreetingSlot.entries
        assertFalse(schedule.missesLine(null, eve, "zh", evening), "New Year's Eve asks only for the next day")
        assertNull(schedule.nextDaySkip(null, null, eve, "zh", null, null))
        val noEvening = DailyHomeGreetings(eve, "zh", "p", "早上接着听", "挑张专辑听", null)
        assertFalse(schedule.missesLine(noEvening, eve, "zh", morning))
        assertTrue(schedule.missesLine(null, eve, "zh", afternoon))
        val onlyEvening = DailyHomeGreetings(newYear, "zh", "p", null, null, "睡前留一首歌")
        assertFalse(schedule.missesLine(onlyEvening, newYear, "zh", morning))
        assertTrue(schedule.missesLine(null, newYear, "zh", evening))
    }

    @Test
    fun should_haveALineForEveryDayALanguageKnows_withinWhatHomeShows() {
        for (lang in listOf("zh", "en")) {
            for (occasion in calendar.occasionsIn(lang)) {
                val line = assertNotNull(occasion.line(lang), "$occasion $lang")
                assertEquals(line, HomeGreetingPrompt.sanitize(line, lang))
                assertFalse(HomeGreetingPrompt.conflictsWithNoon(line), line)
            }
            HomeGreetingOccasion.entries.filter { it.line(lang) != null }
                .forEach { assertTrue(it in calendar.occasionsIn(lang), "$it $lang") }
        }
    }

    // ── what was written before ─────────────────────────────────────────────────────────────────────────

    @Test
    fun should_showAndKeepASetFromBeforeTheUpdate() {
        // As the last version wrote it on 31 December, weekday and all.
        val old = DailyHomeGreetings(eve, "zh", "p", "周四早，先泡杯热的听歌", "午间挑张专辑听", "天黑了，放张喜欢的唱片", cues.fingerprint())
        assertEquals("周四早，先泡杯热的听歌", schedule.textAt(old, eve, "zh", 9))
        assertEquals("今年最后一晚，用哪首歌收尾？", schedule.textAt(old, eve, "zh", 20))
        // The day is no part of the cues' fingerprint: nothing is asked for anew.
        val dated = cues.on(calendar.on(eve, "zh", "Asia/Tokyo"))
        assertEquals(old.cuesFingerprint, dated.fingerprint())
        for (slot in HomeGreetingSlot.entries) {
            assertFalse(schedule.needsAsk(old.copy(refreshCount = 2), eve, "zh", slot, null, null))
            assertFalse(schedule.shouldAsk(old, eve, "zh", slot, dated.fingerprint(), null, null))
        }
    }

    @Test
    fun should_countAFruitlessHolidayAnswerAsAnyOther() {
        // Every answer names the wrong holiday: the day's four tries are the end of it, New Year or not.
        var misses: String? = null
        var asked = 0
        for (hour in 5..23) {
            val slot = schedule.slotAtHour(hour)
            repeat(3) {
                if (!schedule.shouldAsk(null, newYear, "zh", slot, "cues", "$newYear|zh|cues", misses)) return@repeat
                asked++
                val day = calendar.on(newYear, "zh", "Asia/Tokyo").at(slot, null)
                val answer = HomeGreetingPrompt.validateSlots("圣诞快乐", "中秋快乐", "跨年夜", newYear, "zh", "p", cues.on(day))
                assertNull(answer)
                misses = schedule.missesAfter(misses, answer, newYear, "zh", slot)
            }
        }
        assertEquals(HomeGreetingSchedule.MAX_DAILY_MISSES, asked)
    }

    // ── New Year's Eve writes New Year's Day ────────────────────────────────────────────────────────────

    @Test
    fun should_writeNewYearsDay_onNewYearsEve() {
        assertEquals(newYear, schedule.nextDayAt(eve, 20))
        for (lang in listOf("zh", "en")) {
            val dated = YoinOnDeviceAi.nextDayCues(cues, YoinOnDeviceAi.greetingDay(newYear, lang, "Asia/Tokyo"))
            val prompt = HomeGreetingPrompt.userPrompt(dated, lang)
            assertTrue(prompt.startsWith(if (lang == "zh") "一月\n早·最近听过：" else "January\nMorning (played lately): "), prompt)
            assertTrue("今天" !in prompt && "today" !in prompt && "元旦" !in prompt && "New Year" !in prompt, prompt)
        }
    }

    @Test
    fun should_nameTheOccasionInTheLog_byItsIdAlone() {
        val slot = HomeGreetingSlot.EVENING
        assertEquals(
            "greetings next day generated · evening · spotify · 3 of 3 lines passed · day=newyear",
            schedule.traceLine("next day generated", slot, "spotify", 3, HomeGreetingOccasion.NEW_YEARS_DAY.id),
        )
        assertEquals("greetings generated · evening · spotify · 3 of 3 lines passed", schedule.traceLine("generated", slot, "spotify", 3))
        HomeGreetingOccasion.entries.forEach { assertTrue(it.id.all { c -> c in 'a'..'z' }, it.id) }
    }
}
