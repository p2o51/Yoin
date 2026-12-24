package com.gpo.yoin.shared.ondevice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YOI-156: an evening visit writes the next day's lines, so that day's first opening already has one. */
class HomeGreetingNextDayTest {

    private val today = 20_444L
    private val schedule = HomeGreetingSchedule
    private val evening = HomeGreetingSlot.EVENING

    private fun day(day: Long, tag: String, lang: String = "zh", e: String? = "$tag 晚") =
        DailyHomeGreetings(day, lang, "p", "$tag 早", "$tag 午", e, "cues")

    private val full = day(today, "今")
    private val ahead = day(today + 1, "明")

    private fun shown(
        cached: DailyHomeGreetings?,
        ahead: DailyHomeGreetings?,
        day: Long,
        slot: HomeGreetingSlot,
        lang: String = "zh",
    ) = schedule.cachedText(schedule.setFor(cached, ahead, day, lang), slot, day, lang, isNoon = false)

    // ── when, and for which day ─────────────────────────────────────────────────────────────────────────

    @Test
    fun should_writeForTheNextDay_onlyFromSixToMidnight() {
        for (hour in 0..23) {
            assertEquals(if (hour >= 18) today + 1 else null, schedule.nextDayAt(today, hour), "$hour:00")
        }
    }

    @Test
    fun should_letTodaysOwnLineComeFirst_untilItIsThereOrItsTriesAreUsed() {
        fun skip(cached: DailyHomeGreetings?, misses: String?) =
            schedule.nextDaySkip(cached, null, today, "zh", misses, null)
        val noEvening = day(today, "今", e = null)
        assertEquals("skipped: today's line comes first", skip(null, null))
        assertEquals("skipped: today's line comes first", skip(noEvening, "$today|zh|EVENING|1|1"))
        assertNull(skip(noEvening, "$today|zh|EVENING|2|2"))
        assertNull(skip(full, null))
        // A line missing from a time of day already past is not waited for.
        assertNull(skip(full.copy(morning = null, afternoon = null), null))
    }

    @Test
    fun should_askOnce_whenTheAnswerWasUsable_evenWithALineMissing() {
        assertEquals("skipped: already written", schedule.nextDaySkip(full, ahead, today, "zh", null, null))
        val partial = ahead.copy(afternoon = null, evening = null)
        assertEquals("skipped: already written", schedule.nextDaySkip(full, partial, today, "zh", null, null))
        assertNull(schedule.nextDaySkip(day(today, "en", "en"), ahead, today, "en", null, null), "another language")
    }

    /** Opens Yoin over and over in the evening; every answer for the next day is thrown away. */
    private fun fruitlessAsks(missesBefore: String?): Int {
        var misses = missesBefore
        var tries: String? = null
        var asked = 0
        repeat(20) {
            if (schedule.nextDaySkip(full, null, today, "zh", misses, tries) != null) return@repeat
            asked++
            misses = schedule.missesAfterNextDay(misses, today, "zh")
            tries = schedule.nextTriesAfter(tries, today + 1, "zh")
        }
        return asked
    }

    @Test
    fun should_retryOnce_withinTheDaysFourFruitlessAnswers() {
        assertEquals(2, fruitlessAsks(null))
        assertEquals(2, fruitlessAsks("$today|zh|AFTERNOON|2|2"))
        assertEquals(1, fruitlessAsks("$today|zh|AFTERNOON|1|3"))
        assertEquals(0, fruitlessAsks("$today|zh|AFTERNOON|2|4"))
        assertEquals(2, fruitlessAsks("${today - 1}|zh|EVENING|2|4"), "yesterday's do not count")
    }

    @Test
    fun should_leaveTheEveningsAndTheNextDaysOwnTriesAlone_when_anAnswerForTheNextDayIsFruitless() {
        val misses = schedule.missesAfterNextDay("$today|zh|EVENING|1|2", today, "zh")
        assertEquals("$today|zh|EVENING|1|3", misses)
        // The next morning starts afresh: the behaviour without a set written ahead.
        assertTrue(schedule.shouldAsk(null, today + 1, "zh", HomeGreetingSlot.MORNING, "a", null, misses))
    }

    // ── what shows, and when ────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_showTheSetOnItsOwnDayOnly_whateverTheClockOrTheZoneDid() {
        // 23:59 today, then 00:00.
        assertEquals("今 晚", shown(full, ahead, today, evening))
        assertEquals("明 晚", shown(full, ahead, today + 1, evening))
        assertEquals("明 早", shown(full, ahead, today + 1, HomeGreetingSlot.MORNING))
        // Flown west it is today again (or the day before); flown east, or not opened for a day, it is past.
        assertEquals("今 早", shown(full, ahead, today, HomeGreetingSlot.MORNING))
        for (other in listOf(today - 1, today + 2, today + 7)) {
            HomeGreetingSlot.entries.forEach { assertNull(shown(full, ahead, other, it), "$other $it") }
        }
        assertNull(shown(full, ahead, today + 1, HomeGreetingSlot.MORNING, lang = "en"))
    }

    @Test
    fun should_keepTheNextDaysOwnRow_overTheOneWrittenAhead() {
        val refreshed = day(today + 1, "新")
        assertEquals("新 晚", shown(refreshed, ahead, today + 1, evening))
        assertNull(schedule.nextDaySkip(refreshed, ahead, today + 1, "zh", null, null), "the evening after writes again")
    }

    @Test
    fun should_buildOnTheSetWrittenAhead_when_itsDayComes() {
        val set = schedule.setFor(full, ahead, today + 1, "zh")
        val morning = HomeGreetingSlot.MORNING
        // Same cues: nothing asked. New cues: only what is still to come changes, as with any day's set.
        assertFalse(schedule.shouldAsk(set, today + 1, "zh", morning, "cues", "$today|zh|cues", null))
        assertTrue(schedule.shouldAsk(set, today + 1, "zh", morning, "other", "$today|zh|cues", null))
        val merged = schedule.merged(set, day(today + 1, "新"), morning, "other")
        assertEquals(listOf("明 早", "新 午", "新 晚"), listOf(merged.morning, merged.afternoon, merged.evening))
        // A time of day it lacks is asked for as ever.
        val partial = schedule.setFor(full, ahead.copy(afternoon = null), today + 1, "zh")
        assertTrue(schedule.needsAsk(partial, today + 1, "zh", HomeGreetingSlot.AFTERNOON, null, null))
    }

    // ── the words ───────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_notRepeatTodaysLines_andNameThemFirst() {
        val raw = "${today - 6}\t六天前\n${today - 1}\t昨日句\n$today\t今早\n$today\t今午\n$today\t今晚"
        val avoid = schedule.nextDayAvoid(raw, today)
        assertEquals(listOf("今晚", "今午", "今早", "昨日句"), avoid)
        val prompt = HomeGreetingPrompt.userPrompt(HomeGreetingPrompt.SlotCues(), 3, 12, "zh", avoid)
        assertTrue("今晚 / 今午 / 今早" in prompt, prompt)
    }

    @Test
    fun should_sayNothingThatIsOnlyTrueTonight() {
        val play = HomeGreetingPrompt.RecentPlay("Radiohead", "In Rainbows")
        val cues = HomeGreetingPrompt.SlotCues(play, play, play).forNextDay()
        for (lang in listOf("zh", "en")) {
            val prompt = HomeGreetingPrompt.buildPrompt(cues, 3, 12, lang)
            for (wrong in listOf("刚听过", "昨晚", "这周", "just played", "Still spinning", "all week")) {
                assertFalse(wrong in prompt, "$lang: $wrong")
            }
        }
        fun morning(text: String, c: HomeGreetingPrompt.SlotCues) =
            HomeGreetingPrompt.validateSlots(text, "午间挑张专辑听", "天黑了，放张唱片", today, "zh", "p", c)?.morning
        assertNull(morning("昨晚的《In Rainbows》还没听完", cues))
        assertNotNull(morning("昨晚的《In Rainbows》还没听完", cues.copy(nextDay = false)))
        assertNotNull(morning("早上接着听《In Rainbows》", cues))
        val named = HomeGreetingPrompt.SlotCues(HomeGreetingPrompt.RecentPlay("周杰伦", "昨日之歌")).forNextDay()
        assertNotNull(morning("早上接着听《昨日之歌》", named), "an album's own name is no claim about yesterday")
    }

    @Test
    fun should_giveTheSameCuesTheNextDay_when_theyWereReadADayAhead() {
        // Read as of the next day, so its first visit finds the cues unchanged and asks for nothing.
        val now = 1_800_000_000_000L
        val recent = listOf(
            HomeGreetingSchedule.CuePlay("A", "a", now - 1_000L),
            HomeGreetingSchedule.CuePlay("B", "b", now - 7 * HomeGreetingSchedule.DAY_MS + 1_000L),
            HomeGreetingSchedule.CuePlay("B", "b", now - 7 * HomeGreetingSchedule.DAY_MS + 2_000L),
            HomeGreetingSchedule.CuePlay("C", "c", now - 2 * HomeGreetingSchedule.DAY_MS),
        ).sortedByDescending { it.playedAt }
        val read = schedule.pickCues(recent, emptyList(), emptyList(), now + HomeGreetingSchedule.DAY_MS)
        assertEquals("C", read.afternoon?.artist, "B's plays are over a week old by then")
        val nextMorning = schedule.pickCues(recent, emptyList(), emptyList(), now + 11 * 3_600_000L)
        assertEquals(nextMorning.fingerprint(), read.forNextDay().fingerprint())
    }
}
