package com.gpo.yoin.shared.ondevice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YOI-156: why an account could say the plain greeting all day, and the rules that end it. */
class HomeGreetingMissingLineTest {

    private val today = 20_444L
    private val noCues = HomeGreetingPrompt.SlotCues()

    private fun day(m: String?, a: String?, e: String?, fp: String = "a", refresh: Int = 0) =
        DailyHomeGreetings(today, "zh", "apple", m, a, e, fp, refresh)

    private fun validate(m: String?, a: String?, e: String?, cues: HomeGreetingPrompt.SlotCues, avoid: List<String>) =
        HomeGreetingPrompt.validateSlots(m, a, e, today, "zh-Hans", "apple", cues, avoid)

    // ── what the validator does with an account that has no history ─────────────────────────────────────

    @Test
    fun should_acceptEverydayChineseLines_when_theAccountHasNoHistory() {
        val lines = validate("周二早，先泡杯热的听歌", "午间挑张专辑听", "天黑了，放张喜欢的唱片", noCues, emptyList())
        assertNotNull(lines)
        assertTrue(lines.hasAny())
        assertEquals("午间挑张专辑听", lines.afternoon)
    }

    @Test
    fun should_keepTheGoodLine_when_theOthersRepeatThisWeek() {
        // Two everyday lines come back from yesterday: they are dropped, the new afternoon line is not at fault.
        val avoid = listOf("周二早，先泡杯热的听歌", "天黑了，放张喜欢的唱片")
        val lines = validate("周二早，先泡杯热的听歌", "午后换一张没听过的", "天黑了，放张喜欢的唱片", noCues, avoid)
        assertEquals("午后换一张没听过的", lines?.afternoon)
        assertNull(lines?.morning)
        assertNull(lines?.evening)
    }

    @Test
    fun should_stillRejectTheAnswer_when_twoLinesAreUnfitOrAllRepeat() {
        assertNull(validate("放松一下吧", "午后换一张没听过的", "🎧", noCues, emptyList()))
        assertNull(validate("放松一下吧", "午后换一张没听过的", null, noCues, listOf("天黑了，放张喜欢的唱片")))
        val all = listOf("周二早，先泡杯热的听歌", "午间挑张专辑听", "天黑了，放张喜欢的唱片")
        assertNull(validate(all[0], all[1], all[2], noCues, all))
    }

    // ── Apple Music's album names ───────────────────────────────────────────────────────────────────────

    @Test
    fun should_fitTheLine_when_appleMusicsSuffixIsLeftOutOfTheCue() {
        val raw = "girl, get up. - Single"
        assertNull(HomeGreetingPrompt.sanitize("昨晚的《$raw》还没听完", "zh"), "the store's suffix alone is too wide")
        val name = HomeGreetingSchedule.cueAlbumName(raw, "applemusic")
        assertEquals("girl, get up.", name)
        assertEquals("昨晚的《girl, get up.》还没听完", HomeGreetingPrompt.sanitize("昨晚的《$name》还没听完", "zh"))
        assertEquals("Live - EP", HomeGreetingSchedule.cueAlbumName("Live - EP", "subsonic"))
    }

    // ── noon ────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_showTheAfternoonLineFromOne_when_itWaitedAtNoon() {
        val g = day("早上的一句", "下午接着听", "晚上的一句")
        assertNull(HomeGreetingSchedule.cachedText(g, HomeGreetingSlot.AFTERNOON, today, "zh", isNoon = true))
        assertEquals("下午接着听", HomeGreetingSchedule.cachedText(g, HomeGreetingSlot.AFTERNOON, today, "zh", isNoon = false))
        // Waiting is not missing: nothing is asked for again.
        assertFalse(HomeGreetingSchedule.missesLine(g, today, "zh", HomeGreetingSlot.AFTERNOON))
    }

    // ── filling the slot on screen ──────────────────────────────────────────────────────────────────────

    @Test
    fun should_fillTheSlotOnScreen_when_itHasNoLine_butNeverReplaceOne() {
        val fresh = day("新早", "新午", "新晚", fp = "a")
        val filled = HomeGreetingSchedule.merged(day("旧早", null, "旧晚"), fresh, HomeGreetingSlot.AFTERNOON, "a")
        assertEquals(day("旧早", "新午", "旧晚"), filled, "a retry with the same cues fills only the gap")

        val refreshed = HomeGreetingSchedule.merged(day("旧早", null, "旧晚"), fresh, HomeGreetingSlot.AFTERNOON, "b")
        assertEquals(day("旧早", "新午", "新晚", fp = "b", refresh = 1), refreshed)

        for (slot in HomeGreetingSlot.entries) {
            for (fp in listOf("a", "b")) {
                val kept = HomeGreetingSchedule.merged(day("旧早", "旧午", "旧晚"), fresh, slot, fp)
                assertEquals(day("旧早", "旧午", "旧晚").textFor(slot), kept.textFor(slot), "$slot $fp")
            }
        }
    }

    // ── the bound on retries ────────────────────────────────────────────────────────────────────────────

    /** Opens Yoin over and over with a model whose every answer is thrown away; returns how often it was asked. */
    private fun asks(slots: List<HomeGreetingSlot>, cues: (Int) -> String): Int {
        var attempt: String? = null
        var misses: String? = null
        var asked = 0
        slots.forEachIndexed { i, slot ->
            if (!HomeGreetingSchedule.needsAsk(null, today, "zh", slot, attempt, misses)) return@forEachIndexed
            val fp = cues(i)
            if (!HomeGreetingSchedule.shouldAsk(null, today, "zh", slot, fp, attempt, misses)) return@forEachIndexed
            asked++
            attempt = HomeGreetingSchedule.attemptValue(today, "zh", fp)
            misses = HomeGreetingSchedule.missesAfter(misses, null, today, "zh", slot)
        }
        return asked
    }

    @Test
    fun should_retryOnceATimeOfDay_andFourTimesADay_when_nothingUsableComesBack() {
        val afternoon = List(30) { HomeGreetingSlot.AFTERNOON }
        assertEquals(2, asks(afternoon) { "same" })
        assertEquals(4, asks(HomeGreetingSlot.entries.flatMap { slot -> List(10) { slot } }) { "same" })
        assertEquals(4, asks(afternoon) { "cues $it" }, "new cues every time are bounded too")
    }

    @Test
    fun should_neverAskAgain_when_everyLineIsThereAndTheCuesAreTheSame() {
        val g = day("早", "午", "晚")
        for (slot in HomeGreetingSlot.entries) {
            assertFalse(HomeGreetingSchedule.shouldAsk(g, today, "zh", slot, "a", null, null))
        }
        // Past slots do not count: only the one on screen and those to come.
        assertFalse(HomeGreetingSchedule.missesLine(day(null, "午", "晚"), today, "zh", HomeGreetingSlot.AFTERNOON))
        assertTrue(HomeGreetingSchedule.missesLine(day("早", "午", null), today, "zh", HomeGreetingSlot.MORNING))
    }

    @Test
    fun should_countThePassedLines_alsoOfAnAnswerThatIsThrownAway() {
        val answer = """{"morning":"放松一下","afternoon":"午后来一首","evening":"放松一下"}"""
        assertNull(HomeGreetingPrompt.parse(answer, today, "zh-Hans", "apple"))
        assertEquals(1, HomeGreetingPrompt.passed(HomeGreetingPrompt.slotsIn(answer), "zh-Hans"))
        assertEquals(0, HomeGreetingPrompt.passed(HomeGreetingPrompt.slotsIn("no json"), "zh-Hans"))
    }

    @Test
    fun should_sayWhatCameOfTheVisit_inOneLine() {
        assertEquals(
            "greetings unusable · afternoon · applemusic · 1 of 3 lines passed",
            HomeGreetingSchedule.traceLine("unusable", HomeGreetingSlot.AFTERNOON, "applemusic", 1),
        )
        assertEquals(
            "greetings busy · evening",
            HomeGreetingSchedule.traceLine("busy", HomeGreetingSlot.EVENING, null, null),
        )
        val noEvening = day("早", "午", null)
        assertEquals(
            "skipped: no tries left for now",
            HomeGreetingSchedule.idleReason(noEvening, today, "zh", HomeGreetingSlot.AFTERNOON),
        )
        assertEquals(
            "skipped: already written",
            HomeGreetingSchedule.idleReason(day("早", "午", "晚"), today, "zh", HomeGreetingSlot.AFTERNOON),
        )
    }
}
