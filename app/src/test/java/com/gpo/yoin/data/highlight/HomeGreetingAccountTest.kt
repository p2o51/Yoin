package com.gpo.yoin.data.highlight

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.PlayHistoryDao
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.home.memoryBubbleIdleRange
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * YOI-156: an Apple Music account that only ever said 下午好. One test per suspected cause: the ones that were
 * real are fixed here, the ones ruled out stay ruled out.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HomeGreetingAccountTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** 2027-01-15T14:00Z: afternoon. */
    private val afternoon = 1_800_000_000_000L + 6 * HOUR

    private var now = afternoon
    private var zone: ZoneOffset = ZoneOffset.UTC
    private var locale = Locale.SIMPLIFIED_CHINESE

    private val profileId = MutableStateFlow<String?>("spotify-1")
    private val providerId = MutableStateFlow<String?>(MediaId.PROVIDER_SPOTIFY)

    private val repository = mockk<YoinRepository> {
        every { currentProfileId() } answers { profileId.value }
        every { currentProviderId() } answers { providerId.value }
        every { currentProfileIdFlow } returns profileId
        every { activeProviderId } returns providerId
    }

    /** Answers [reply] after [callMs]; counts the calls and how many ran at once. */
    private class FakeModel(var callMs: Long = 1_000L, val stubborn: Boolean = false) : LyricHighlightModel {
        var reply: (Int) -> NanoAnswer = { n ->
            NanoAnswer.Text("""{"morning":"早上第${n}句歌词","afternoon":"午后第${n}句歌词","evening":"夜里第${n}句歌词"}""")
        }
        val prompts = mutableListOf<String>()
        var running = 0
        var mostAtOnce = 0

        override suspend fun status(): NanoStatus = NanoStatus.AVAILABLE
        override suspend fun baseModelName(): String = "nano-test"
        override suspend fun download(): Boolean = true
        override suspend fun answer(prompt: String): NanoAnswer {
            prompts += prompt
            val n = prompts.size
            running++
            mostAtOnce = maxOf(mostAtOnce, running)
            try {
                if (stubborn) withContext(NonCancellable) { delay(callMs) } else delay(callMs)
            } finally {
                running--
            }
            return reply(n)
        }
    }

    private lateinit var store: HomeGreetingStore

    /** What went to the exported log. */
    private val traced = mutableListOf<String>()

    @Before
    fun freshStore() {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { clear() }
        store = openStore().also { it.clear() }
    }

    /** The store as a new process reads it. */
    private fun openStore() = HomeGreetingStore(
        context = app,
        clock = { now },
        zoneId = { zone },
        localeProvider = { locale },
    )

    private fun TestScope.processor(model: FakeModel, playHistoryDao: PlayHistoryDao? = null): LyricHighlightProcessor =
        LyricHighlightProcessor(
            context = app,
            repository = repository,
            dao = mockk(),
            albumRatingDao = mockk(),
            model = model,
            currentTrack = { null },
            profileStartupDone = MutableStateFlow(true),
            clock = { now },
            playHistoryDao = playHistoryDao,
            homeGreetingStore = store,
            dispatcher = StandardTestDispatcher(testScheduler),
            trace = { traced += it },
        ).also { it.setGreetingsEnabled(true) }

    private fun switchToAppleMusic() {
        // ProfileManager.switchTo publishes the source first, then the id.
        providerId.value = MediaId.PROVIDER_APPLE_MUSIC
        profileId.value = APPLE
    }

    private fun line(id: String, slot: HomeGreetingSlot = HomeGreetingSlot.AFTERNOON) = store.cachedFor(slot, id)

    // ── a) the account switch ───────────────────────────────────────────────────────────────────────────

    @Test
    fun should_writeTheNewAccountsLines_when_theAccountChangesInFront() = runTest {
        val model = FakeModel()
        val processor = processor(model)
        processor.onForeground()
        advanceTimeBy(60_000L)
        assertEquals("午后第1句歌词", line("spotify-1"))
        assertNull(line(APPLE))

        switchToAppleMusic()
        advanceTimeBy(LyricHighlightProcessor.START_DELAY_MS - 1)
        assertEquals("the start delay holds for a switch too", 1, model.prompts.size)
        advanceTimeBy(5_000L)

        assertEquals("午后第2句歌词", line(APPLE))
        assertEquals("午后第1句歌词", line("spotify-1"))
        advanceTimeBy(600_000L)
        assertEquals("one ask per account", 2, model.prompts.size)
        processor.onBackground()
    }

    @Test
    fun should_dropTheOldAccountsAsk_when_theAccountChangesDuringIt() = runTest {
        val model = FakeModel(callMs = 20_000L)
        val processor = processor(model)
        processor.onForeground()
        advanceTimeBy(LyricHighlightProcessor.START_DELAY_MS + 5_000L)
        assertEquals(1, model.running)

        switchToAppleMusic()
        runCurrent()
        assertEquals("the old ask is let go at once", 0, model.running)
        advanceTimeBy(60_000L)

        assertNull(line("spotify-1"))
        assertEquals("午后第2句歌词", line(APPLE))
        assertEquals(1, model.mostAtOnce)
        processor.onBackground()
    }

    @Test
    fun should_keepEachLineWithItsAccount_when_theOldAskCannotBeStopped() = runTest {
        val model = FakeModel(callMs = 40_000L, stubborn = true)
        val processor = processor(model)
        processor.onForeground()
        advanceTimeBy(LyricHighlightProcessor.START_DELAY_MS + 1_000L)

        switchToAppleMusic()
        // Back and forth while the old call is still at work: none of the later visits may overtake it.
        providerId.value = MediaId.PROVIDER_SPOTIFY
        profileId.value = "spotify-1"
        runCurrent()
        switchToAppleMusic()
        advanceTimeBy(200_000L)

        assertEquals("午后第1句歌词", line("spotify-1"))
        assertEquals("午后第2句歌词", line(APPLE))
        assertEquals("never two model calls at once", 1, model.mostAtOnce)
        processor.onBackground()
    }

    @Test
    fun should_waitForTheSource_when_theAccountIsReadyAfterTheVisitBegan() = runTest {
        profileId.value = APPLE
        providerId.value = null
        val model = FakeModel()
        val processor = processor(model)
        processor.onForeground()
        advanceTimeBy(30_000L)
        assertEquals(0, model.prompts.size)

        providerId.value = MediaId.PROVIDER_APPLE_MUSIC
        advanceTimeBy(30_000L)
        assertNotNull(line(APPLE))
        processor.onBackground()
    }

    @Test
    fun should_askNothing_when_theAccountChangesBehindOrTheSwitchIsOff() = runTest {
        val model = FakeModel()
        val processor = processor(model)
        processor.onForeground()
        processor.onBackground()
        switchToAppleMusic()
        advanceTimeBy(60_000L)
        assertEquals("AICore refuses in the background", 0, model.prompts.size)

        processor.setGreetingsEnabled(false)
        processor.onForeground()
        profileId.value = "spotify-1"
        providerId.value = MediaId.PROVIDER_SPOTIFY
        advanceTimeBy(60_000L)
        assertEquals(0, model.prompts.size)
        processor.onBackground()
    }

    // ── c) the retry, and the day's budget ──────────────────────────────────────────────────────────────

    @Test
    fun should_tryAgainOnce_when_theAnswerWasThrownAway() = runTest {
        profileId.value = APPLE
        providerId.value = MediaId.PROVIDER_APPLE_MUSIC
        val model = FakeModel()
        val good = model.reply
        model.reply = { NanoAnswer.Text("放松一下") }
        val processor = processor(model)
        repeat(6) {
            processor.onForeground()
            advanceTimeBy(60_000L)
            processor.onBackground()
            runCurrent()
        }
        assertEquals("the ask and one retry this afternoon", 2, model.prompts.size)
        assertNull(line(APPLE))

        // The evening gets a try of its own.
        now = afternoon + 5 * HOUR
        model.reply = good
        processor.onForeground()
        advanceTimeBy(60_000L)
        assertNotNull(line(APPLE, HomeGreetingSlot.EVENING))
        processor.onBackground()
    }

    @Test
    fun should_leaveRoomForGreetings_when_songsHaveUsedTheirShareOfTheDay() = runTest {
        val today = NanoBudget.dayOf(now, java.util.TimeZone.getDefault().getOffset(now))
        var songs = NanoBudget()
        while (songs.allowsLyrics(now, today)) songs = songs.afterSuccess(today)
        assertEquals(NanoBudget.LYRICS_DAILY_LIMIT, songs.usedToday)
        spend(today, songs.usedToday)
        val model = FakeModel()
        val processor = processor(model)
        processor.onForeground()
        advanceTimeBy(60_000L)
        assertNotNull(line("spotify-1"))
        processor.onBackground()

        // The whole day's 40 spent: nobody asks.
        spend(today, NanoBudget.DAILY_LIMIT)
        switchToAppleMusic()
        val late = processor(model)
        late.onForeground()
        advanceTimeBy(60_000L)
        assertNull(line(APPLE))
        assertEquals(1, model.prompts.size)
        late.onBackground()
    }

    private fun spend(today: Long, used: Int) =
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putLong("budget_day", today)
            putInt("budget_used", used)
        }

    // ── the exported log ────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_logOneLineAVisit_withoutNamesOrText() = runTest {
        profileId.value = APPLE
        providerId.value = MediaId.PROVIDER_APPLE_MUSIC
        val model = FakeModel()
        val good = model.reply
        val processor = processor(model)
        fun visit(ms: Long = 60_000L) {
            processor.onForeground()
            advanceTimeBy(ms)
            processor.onBackground()
            runCurrent()
        }
        visit(3_000L)
        model.reply = { NanoAnswer.Failed(4) }
        visit()
        // One good line of three: the answer is thrown away, and the log says how close it was.
        model.reply = { NanoAnswer.Text("""{"morning":"放松一下","afternoon":"午后来一首","evening":"放松一下"}""") }
        visit()
        visit()
        visit()
        now = afternoon + 5 * HOUR
        model.reply = good
        visit()
        visit()
        processor.setGreetingsEnabled(false)
        visit()

        assertEquals(
            listOf(
                "greetings stopped before it began · afternoon · applemusic",
                "greetings failed (code 4) · afternoon · applemusic",
                "greetings unusable · afternoon · applemusic · 1 of 3 lines passed",
                "greetings unusable · afternoon · applemusic · 1 of 3 lines passed",
                "greetings skipped: no tries left for now · afternoon · applemusic",
                "greetings generated · evening · applemusic · 3 of 3 lines passed",
                "greetings next day generated · evening · applemusic · 3 of 3 lines passed",
                "greetings skipped: already written · evening · applemusic",
                "greetings next day skipped: already written · evening · applemusic",
                "greetings skipped: switch off · evening · applemusic",
            ),
            traced,
        )
    }

    // ── the next day's lines, written in the evening ────────────────────────────────────────────────────

    private fun TestScope.visit(processor: LyricHighlightProcessor, ms: Long = 60_000L) {
        processor.onForeground()
        advanceTimeBy(ms)
        processor.onBackground()
        runCurrent()
    }

    @Test
    fun should_haveALineAtTheNextDaysFirstOpening_when_theEveningBeforeWroteIt() = runTest {
        now = EVENING
        val model = FakeModel()
        visit(processor(model))

        assertEquals("today's own first, then the next day's", 2, model.prompts.size)
        assertTrue(model.prompts[0], "输入：一月\n晚·今天：周五" in model.prompts[0])
        assertTrue(model.prompts[1], "输入：一月\n早·今天：周六" in model.prompts[1])
        assertTrue("today's lines are not to be repeated", "夜里第1句歌词 / 午后第1句歌词 / 早上第1句歌词" in model.prompts[1])
        assertEquals("夜里第1句歌词", line("spotify-1", HomeGreetingSlot.EVENING))

        // A new process the next morning: the line is there before any visit, and nothing new was heard, so none asks.
        now = EVENING + 13 * HOUR
        store = openStore()
        assertEquals("早上第2句歌词", line("spotify-1", HomeGreetingSlot.MORNING))
        visit(processor(model))
        assertEquals(2, model.prompts.size)
        assertEquals("午后第2句歌词", line("spotify-1"))

        // The day after that it is past.
        now += 24 * HOUR
        HomeGreetingSlot.entries.forEach { assertNull(line("spotify-1", it)) }
    }

    /** YOI-227: New Year's Eve's evening visit, midnight, and the first day, over an update on the way. */
    @Test
    fun should_openTheNewYearWithItsOwnLine_whateverTheModelSays() = runTest {
        now = NEW_YEARS_EVE
        zone = ZoneOffset.ofHours(8)
        val model = FakeModel()
        model.reply = { NanoAnswer.Text("""{"morning":"新年快乐","afternoon":"换张唱片","evening":"睡前留一首歌"}""") }
        visit(processor(model))
        assertEquals("the evening has its line: only the next day is asked for", 1, model.prompts.size)
        assertTrue(model.prompts[0], "今天：" !in model.prompts[0].substringAfterLast("输入："))
        assertEquals("今年最后一晚，用哪首歌收尾？", line("spotify-1", HomeGreetingSlot.EVENING))
        assertTrue(traced.toString(), traced.last().endsWith("2 of 3 lines passed · day=newyear"))

        now = NEW_YEARS_EVE + 5 * HOUR // 00:30
        store = openStore()
        assertEquals("新年第一天，先听哪首？", line("spotify-1", HomeGreetingSlot.EVENING))
        now += 8 * HOUR
        assertEquals("新年第一天，先听哪首？", line("spotify-1", HomeGreetingSlot.MORNING))
        now += 12 * HOUR // 20:30
        assertEquals("睡前留一首歌", line("spotify-1", HomeGreetingSlot.EVENING))
    }

    @Test
    fun should_sayTheHolidaysLine_when_theModelNeverAnswered() {
        now = NEW_YEARS_EVE
        zone = ZoneOffset.ofHours(8)
        store = openStore()
        assertEquals("今年最后一晚，用哪首歌收尾？", line("spotify-1", HomeGreetingSlot.EVENING))
        assertNull(line("spotify-1", HomeGreetingSlot.MORNING))
        now -= 12 * HOUR
        assertNull(line("spotify-1", HomeGreetingSlot.MORNING))
    }

    @Test
    fun should_showWhatTheLastVersionWrote_andAskNothing_when_updatedOnTheDay() = runTest {
        now = NEW_YEARS_EVE
        zone = ZoneOffset.ofHours(8)
        val today = LocalDate.of(2026, 12, 31).toEpochDay()
        val prefix = "p_${"spotify-1".hashCode().toUInt().toString(16)}_"
        // The rows exactly as the version before YOI-227 kept them, today's and the next day's.
        app.getSharedPreferences("on_device_home_greetings", Context.MODE_PRIVATE).edit {
            putStringSet("cached_profiles", setOf("spotify-1"))
            for ((kind, day, tag) in listOf(Triple("", today, "周四"), Triple("next_", today + 1, "周五"))) {
                putLong("$prefix${kind}day", day)
                putString("$prefix${kind}locale", "zh")
                putString("$prefix${kind}morning", "${tag}早，先泡杯热的")
                putString("$prefix${kind}afternoon", "午间挑张专辑听")
                putString("$prefix${kind}evening", "天黑了，放张唱片")
                putString("$prefix${kind}cues_fp", "||")
                putInt("$prefix${kind}refresh_count", 0)
            }
            putString("${prefix}attempted", "$today|zh|||")
        }
        store = openStore()
        val model = FakeModel()
        visit(processor(model))
        assertEquals("今年最后一晚，用哪首歌收尾？", line("spotify-1", HomeGreetingSlot.EVENING))
        now = NEW_YEARS_EVE + 13 * HOUR
        visit(processor(model))
        assertEquals("新年第一天，先听哪首？", line("spotify-1", HomeGreetingSlot.MORNING))
        assertEquals(0, model.prompts.size)
    }

    @Test
    fun should_writeNothingAhead_when_itIsDaytimeOrPastMidnight() = runTest {
        val model = FakeModel()
        visit(processor(model))
        assertEquals("afternoon: today's only", 1, model.prompts.size)
        now = EVENING + 6 * HOUR // 01:00
        visit(processor(model))
        assertEquals("01:00: the new day's own, not the one after", 2, model.prompts.size)
        assertTrue(model.prompts[1], "周六" in model.prompts[1])
        assertTrue(traced.none { "next day" in it })
    }

    @Test
    fun should_showOnlyTheRightDaysLine_when_theZoneTheLanguageOrTheAccountChanges() = runTest {
        now = EVENING
        val model = FakeModel()
        visit(processor(model))
        // 09:00 on Saturday in UTC is still Friday 21:00 at UTC-12, and Saturday 23:00 at UTC+14.
        now = EVENING + 14 * HOUR
        zone = ZoneOffset.ofHours(-12)
        assertEquals("夜里第1句歌词", line("spotify-1", HomeGreetingSlot.EVENING))
        zone = ZoneOffset.ofHours(14)
        assertEquals("夜里第2句歌词", line("spotify-1", HomeGreetingSlot.EVENING))
        now += 2 * HOUR // Sunday there.
        assertNull(line("spotify-1", HomeGreetingSlot.EVENING))

        now = EVENING + 14 * HOUR
        zone = ZoneOffset.UTC
        assertNotNull(line("spotify-1", HomeGreetingSlot.MORNING))
        assertNull(line(APPLE, HomeGreetingSlot.MORNING))
        locale = Locale.ENGLISH
        assertNull(line("spotify-1", HomeGreetingSlot.MORNING))
    }

    @Test
    fun should_keepWaitingForTodaysLine_when_theAnswerWasThrownAway() = runTest {
        now = EVENING
        val model = FakeModel()
        val good = model.reply
        model.reply = { NanoAnswer.Text("放松一下") }
        val processor = processor(model)
        visit(processor)
        assertEquals("today's retry comes before the next day", 1, model.prompts.size)
        repeat(5) { visit(processor) }
        assertEquals("today's ask and retry, then the next day's", 4, model.prompts.size)
        assertEquals(
            listOf(
                "greetings unusable · evening · spotify · 0 of 3 lines passed",
                "greetings next day skipped: today's line comes first · evening · spotify",
                "greetings unusable · evening · spotify · 0 of 3 lines passed",
                "greetings next day unusable · evening · spotify · 0 of 3 lines passed",
                "greetings skipped: no tries left for now · evening · spotify",
                "greetings next day unusable · evening · spotify · 0 of 3 lines passed",
                "greetings skipped: no tries left for now · evening · spotify",
                "greetings next day skipped: no tries left for now · evening · spotify",
            ),
            traced.take(8),
        )

        // Nothing was written ahead: the next day goes as it always did.
        now = EVENING + 13 * HOUR
        assertNull(line("spotify-1", HomeGreetingSlot.MORNING))
        model.reply = good
        visit(processor)
        assertNotNull(line("spotify-1", HomeGreetingSlot.MORNING))
    }

    @Test
    fun should_showTheLineWrittenAhead_when_todayNeverGotOne() = runTest {
        now = EVENING
        val model = FakeModel()
        val good = model.reply
        model.reply = { n -> if (n <= 2) NanoAnswer.Text("放松一下") else good(n) }
        val processor = processor(model)
        repeat(2) { visit(processor) }
        assertNull(line("spotify-1", HomeGreetingSlot.EVENING))
        now = EVENING + 13 * HOUR
        store = openStore()
        assertEquals("早上第3句歌词", line("spotify-1", HomeGreetingSlot.MORNING))
    }

    @Test
    fun should_leaveTheLastAnswersToTodaysLines_when_theBudgetIsNearlySpent() = runTest {
        now = EVENING
        val today = NanoBudget.dayOf(now, java.util.TimeZone.getDefault().getOffset(now))
        spend(today, NanoBudget.NEXT_DAY_LIMIT - 1)
        val model = FakeModel()
        visit(processor(model))
        switchToAppleMusic()
        visit(processor(model))
        assertNotNull(line("spotify-1", HomeGreetingSlot.EVENING))
        assertNotNull(line(APPLE, HomeGreetingSlot.EVENING))
        assertEquals("both accounts' today, neither's tomorrow", 2, model.prompts.size)
        assertEquals(
            "greetings next day skipped: today's budget is spent or AICore asked to wait · evening · applemusic",
            traced.last(),
        )
    }

    @Test
    fun should_writeAheadForTheAccountInUse_when_itChangesDuringTheAsk() = runTest {
        now = EVENING
        val model = FakeModel(callMs = 5_000L)
        val processor = processor(model)
        processor.onForeground()
        // 10 s, today's 5 s, the 8 s gap, then the next day's ask is at work.
        advanceTimeBy(25_000L)
        assertEquals(2, model.prompts.size)
        assertEquals(1, model.running)
        switchToAppleMusic()
        advanceTimeBy(60_000L)
        processor.onBackground()
        assertTrue("greetings next day stopped while the model wrote · evening · applemusic" in traced)
        assertEquals(1, model.mostAtOnce)

        now = EVENING + 13 * HOUR
        assertNull("the dropped answer is nobody's", line("spotify-1", HomeGreetingSlot.MORNING))
        assertEquals("早上第4句歌词", line(APPLE, HomeGreetingSlot.MORNING))
    }

    @Test
    fun should_notWriteAhead_when_theSwitchGoesOffAfterTodaysLines() = runTest {
        now = EVENING
        val model = FakeModel()
        val processor = processor(model)
        // Lyric cards stay on, so the visit itself goes on.
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("opted_in", true) }
        val cards = processor(model)
        cards.onForeground()
        advanceTimeBy(LyricHighlightProcessor.START_DELAY_MS + 2_000L)
        assertEquals(1, model.prompts.size)
        cards.setGreetingsEnabled(false)
        advanceTimeBy(60_000L)
        assertEquals(1, model.prompts.size)
        cards.onBackground()
        processor.onBackground()
    }

    // ── what the account reads and shows ────────────────────────────────────────────────────────────────

    @Test
    fun should_readAppleMusicsOwnHistory_andNameAlbumsAsTheListsDo() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(app, YoinDatabase::class.java).allowMainThreadQueries().build()
        try {
            fun play(profile: String, provider: String, artist: String, album: String, agoMs: Long) = PlayHistory(
                songId = "$artist-$agoMs", profileId = profile, provider = provider, title = "t", artist = artist,
                album = album, albumId = album, coverArtId = null, playedAt = now - agoMs, durationMs = 1L,
                completedPercent = 0f,
            )
            val dao = database.playHistoryDao()
            dao.insert(play("spotify-1", MediaId.PROVIDER_SPOTIFY, "Radiohead", "In Rainbows", HOUR / 2))
            dao.insert(play(APPLE, MediaId.PROVIDER_APPLE_MUSIC, "SZA", "girl, get up. - Single", HOUR))
            dao.insert(play(APPLE, MediaId.PROVIDER_APPLE_MUSIC, "ILLIT", "SUPER REAL ME - EP", 2 * HOUR))

            val model = FakeModel(callMs = 0L)
            val outcome = store.generateIfNeeded(APPLE, MediaId.PROVIDER_APPLE_MUSIC, dao, model)

            assertEquals(HomeGreetingStore.GenerationOutcome.GENERATED, outcome)
            val prompt = model.prompts.single()
            assertTrue(prompt, "早·刚听过：SZA《girl, get up.》\n" in prompt)
            assertTrue(prompt, "午·这周常听：ILLIT《SUPER REAL ME》" in prompt)
            assertFalse(prompt, "Radiohead" in prompt)
            assertEquals("午后第1句歌词", line(APPLE))
        } finally {
            database.close()
        }
    }

    @Test
    fun should_writeEverydayLines_when_theAccountHasNoHistoryHere() = runBlocking {
        val model = FakeModel(callMs = 0L)
        assertTrue(store.needsGeneration(APPLE))
        assertEquals(
            HomeGreetingStore.GenerationOutcome.GENERATED,
            store.generateIfNeeded(APPLE, MediaId.PROVIDER_APPLE_MUSIC, null, model),
        )
        assertNotNull(line(APPLE))
    }

    @Test
    fun should_neverSwapTheLineOnScreen_when_theHourTurnsWhileTheModelWrites() = runBlocking {
        now = afternoon - 4 * HOUR // 10:00, morning
        val model = FakeModel(callMs = 0L)
        store.generateIfNeeded(APPLE, MediaId.PROVIDER_APPLE_MUSIC, null, model)
        val good = model.reply
        model.reply = { n ->
            now = afternoon // the answer lands in the afternoon
            good(n)
        }
        val history = mockk<PlayHistoryDao> {
            every { getRecentHistory(any(), any(), any()) } returns MutableStateFlow(
                listOf(
                    PlayHistory(
                        songId = "s", title = "t", artist = "SZA", album = "SOS", albumId = "a", coverArtId = null,
                        playedAt = now, durationMs = 1L, completedPercent = 0f,
                    ),
                ),
            )
            coEvery { getRediscoverSongs(any(), any(), any(), any()) } returns emptyList()
            coEvery { getAlbumAggregates(any(), any(), any()) } returns emptyList()
        }
        store.generateIfNeeded(APPLE, MediaId.PROVIDER_APPLE_MUSIC, history, model)
        assertEquals(2, model.prompts.size)
        assertEquals("午后第1句歌词", line(APPLE))
        assertEquals("夜里第2句歌词", line(APPLE, HomeGreetingSlot.EVENING))
    }

    /**
     * Why an evening visit writes the next day's lines: on a cold start the greeting steps aside for the Memories
     * bubble before any visit has written a line, so what that first opening says must already be there.
     */
    @Test
    fun should_haveStoodAside_when_theFirstOpeningsVisitIsStillWaiting() {
        assertTrue(memoryBubbleIdleRange(greetingUp = true).last < LyricHighlightProcessor.START_DELAY_MS)
    }

    private companion object {
        const val APPLE = "apple-1"
        const val PREFS = "lyric_highlights"
        const val HOUR = 3_600_000L

        /** The same Friday, 19:00. */
        const val EVENING = 1_800_000_000_000L + 11 * HOUR

        /** 2026-12-31T19:30 at +08:00. */
        const val NEW_YEARS_EVE = 1_798_716_600_000L
    }
}
