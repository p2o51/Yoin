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
    fun should_keepTheDaysOwnWords() {
        keeps(dec31, "zh", "跨年夜，放张喜欢的唱片", "今年最后一晚，听《Discovery》", "跨年夜，明天就是新年", "新年快到了，再听一张", "明天元旦，今晚慢慢听")
        keeps(jan1, "zh", "元旦，先听一首", "新年快乐", "新年第一天，从孙燕姿开始", "新的一年，接着听")
        keeps(Triple(2027, 2, 5), "zh", "除夕，家里放点歌", "年夜饭后听一张", "春节快到了", "新年快乐")
        keeps(Triple(2027, 2, 6), "zh", "大年初一，放首热闹的", "春节，先听一首", "过年了，音量开大", "新年第一天")
        keeps(Triple(2027, 2, 7), "zh", "大年初二，接着听", "春节里，慢慢听")
        keeps(Triple(2027, 9, 15), "zh", "中秋，月亮和《Homogenic》", "中秋节快乐")
        keeps(Triple(2026, 12, 24), "zh", "平安夜，放一张唱片", "明天就是圣诞")
        keeps(Triple(2026, 12, 25), "zh", "圣诞快乐", "圣诞节的早上，先听一首")
        keeps(Triple(2027, 2, 14), "zh", "情人节，听《Homogenic》")
        keeps(Triple(2027, 12, 22), "zh", "冬至，夜最长", "冬至的冬夜，听一张")
        keeps(dec31, "en", "New Year's Eve with Homogenic", "Last night of the year, press play", "One more before New Year")
        keeps(jan1, "en", "Happy New Year", "First day of the year, Discovery", "New Year’s Day, press play")
        keeps(Triple(2027, 2, 6), "en", "Lunar New Year, press play", "Happy New Year")
        keeps(Triple(2026, 12, 24), "en", "Christmas Eve, one record", "Almost Christmas, press play")
        keeps(Triple(2026, 11, 26), "en", "Thanksgiving, one more record")
        keeps(Triple(2027, 3, 28), "en", "Easter Sunday, full album")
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
    fun should_dropAWishOnTheWrongSideOfTheDay() {
        drops(jan1, "zh", "元旦快到了", "新年快到了，先听一首", "明天就是新年", "元旦过完了，接着听", "即将新年，听一首")
        drops(dec31, "zh", "跨年夜快到了", "昨天跨年，今天慢听", "新年过完了")
        drops(Triple(2026, 12, 25), "zh", "明天圣诞，先听一首", "圣诞要来了", "平安夜，放一张")
        drops(Triple(2027, 9, 15), "zh", "中秋快到了", "中秋过了，听一张")
        drops(jan1, "en", "Almost New Year, press play", "New Year is coming", "Tomorrow is New Year's Day", "Day after New Year")
        drops(Triple(2026, 12, 25), "en", "Christmas is around the corner", "Nearly Christmas")
        drops(dec31, "en", "New Year is over")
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
        assertEquals("新年快乐，先听《Discovery》", kept("新年快乐！先听《Discovery》", jan1, "zh"))
        assertEquals("新年快乐", kept("新年快乐！", jan1, "zh"))
        assertEquals("Happy New Year. Discovery first", kept("Happy New Year! Discovery first", jan1, "en"))
        drops(jan1, "zh", "新年快乐🎉")
        val floyd = cues.copy(morning = play("Pink Floyd", "Wish You Were Here"))
        assertNotNull(kept("Wish You Were Here again", Triple(2027, 1, 12), "en", cues = floyd))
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
        val day = calendar.on(eve, "zh", "Asia/Tokyo")
        val all = HomeGreetingPrompt.validateSlots(
            "跨年夜前先听一首", "跨年夜，挑张专辑", "跨年夜，放《Homogenic》", eve, "zh", "p", cues.on(day),
        )
        assertEquals(listOf(null, null, "跨年夜，放《Homogenic》"), listOf(all?.morning, all?.afternoon, all?.evening))
        // Untrue ones do count against it.
        assertNull(HomeGreetingPrompt.validateSlots("圣诞快乐", "中秋快乐", "跨年夜，放一张", eve, "zh", "p", cues.on(day)))
    }

    // ── past midnight ───────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_openTheNewYearAtMidnight_notTheNightBefore() {
        val ofEve = DailyHomeGreetings(eve, "zh", "p", "早上接着听", "挑张专辑听", "跨年夜，放一张")
        val ofNewYear = DailyHomeGreetings(newYear, "zh", "p", "新年第一天，放张唱片", "挑张专辑听", "睡前留一首歌")
        for (hour in 0..4) {
            assertNull(schedule.textAt(ofEve, eve, "zh", hour), "$hour:00 on the 31st: its evening is far")
            assertEquals("新年第一天，放张唱片", schedule.textAt(ofNewYear, newYear, "zh", hour))
        }
        assertEquals("跨年夜，放一张", schedule.textAt(ofEve, eve, "zh", 23))
        assertNull(schedule.textAt(ofEve, newYear, "zh", 0), "the old year's line ends with it")
        val saysMorning = ofNewYear.copy(morning = "元旦早上，放张唱片")
        assertEquals("睡前留一首歌", schedule.textAt(saysMorning, newYear, "zh", 0))
        val sunday = DailyHomeGreetings(calendar.epochDay(2027, 1, 17), "zh", "p", null, null, "周日晚，留一首歌收尾")
        assertNull(schedule.textAt(sunday, sunday.day, "zh", 1), "Saturday's night still")
        val titled = sunday.copy(evening = "再放一遍《圣诞结》")
        assertEquals("再放一遍《圣诞结》", schedule.textAt(titled, titled.day, "zh", 1))
    }

    // ── what was written before ─────────────────────────────────────────────────────────────────────────

    @Test
    fun should_showAndKeepASetFromBeforeTheUpdate() {
        // As the last version wrote it on 31 December, weekday and all.
        val old = DailyHomeGreetings(eve, "zh", "p", "周四早，先泡杯热的听歌", "午间挑张专辑听", "天黑了，放张喜欢的唱片", cues.fingerprint())
        assertEquals("周四早，先泡杯热的听歌", schedule.textAt(old, eve, "zh", 9))
        assertEquals("天黑了，放张喜欢的唱片", schedule.textAt(old, eve, "zh", 20))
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
        for ((lang, said, unsaid) in listOf(Triple("zh", "元旦，新年第一天", "跨年"), Triple("en", "New Year's Day", "New Year's Eve"))) {
            val dated = YoinOnDeviceAi.nextDayCues(cues, YoinOnDeviceAi.greetingDay(newYear, lang, "Asia/Tokyo"))
            val prompt = HomeGreetingPrompt.userPrompt(dated, lang)
            assertTrue(said in prompt && unsaid !in prompt, prompt)
            assertTrue(prompt.startsWith(if (lang == "zh") "一月\n早·今天：" else "January\nMorning (today): "), prompt)
        }
        val dated = YoinOnDeviceAi.nextDayCues(cues, YoinOnDeviceAi.greetingDay(newYear, "zh", "Asia/Tokyo"))
        val set = HomeGreetingPrompt.validateSlots("新年快乐，先听《Discovery》", "最近常听孙燕姿", "昨晚跨年听的《Homogenic》", newYear, "zh", "p", dated)
        assertEquals("新年快乐，先听《Discovery》", set?.morning)
        assertNull(set?.evening)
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
