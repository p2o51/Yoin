package com.gpo.yoin.data.highlight

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.gpo.yoin.data.local.PlayHistoryDao
import com.gpo.yoin.shared.ondevice.HomeGreetingCalendar
import com.gpo.yoin.shared.ondevice.HomeGreetingPrompt
import com.gpo.yoin.shared.ondevice.HomeGreetingSchedule
import com.gpo.yoin.util.runSuspendCatching
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Persists today's pre-generated 3-slot Home greetings (morning / afternoon / evening) per account profile so
 * Home's title renders immediately on cold start with zero Nano load wait.
 *
 * Improvements from Fold 8 hardware tuning & review (2026-11-22):
 * - **Per-profile cache buckets**: switching between Apple Music / Spotify / Subsonic never overwrites another
 *   account's cached greetings.
 * - **Three distinct local cues**: morning uses the latest play, afternoon uses the week's top artist/album,
 *   and evening uses a rediscover or older favorite.
 * - **Upcoming-slot refresh**: when today's listening cues change mid-day (e.g. a new album played this morning),
 *   background generation refreshes ONLY upcoming slots (never flickering the currently displayed slot), capped
 *   at [MAX_DAILY_REFRESHES] per day.
 * - **7-day rolling phrase dedup**: tracks phrases shown over the last 7 days per language to keep copy fresh.
 * - **The next day's lines** (YOI-156): an evening visit also writes the next day's three ([generateNextDay]), kept
 *   beside today's and used once that day is today, so its first opening already has a line.
 *
 * - **The day** (YOI-227): at most one of the three lines knows it is Friday or the start of spring; :shared's
 *   [HomeGreetingCalendar] works out which, from the date the lines are for and the device's zone. New Year's Eve and
 *   the other holidays show a line of their own ([HomeGreetingSchedule.occasionText]), whatever the model wrote.
 *
 * The decisions (slots, when to generate, the merge, the history, the cue picks) are :shared's
 * [HomeGreetingSchedule] since parity p5 (2026-11-27), so iOS's store decides the same; this class keeps the
 * SharedPreferences and Room reads.
 */
class HomeGreetingStore(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: () -> ZoneId = ZoneId::systemDefault,
    private val localeProvider: () -> Locale = Locale::getDefault,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _greetings = MutableStateFlow(loadAllCached())

    /** The sets written the evening before, by profile; each counts only on its own day ([HomeGreetingSchedule.setFor]). */
    @Volatile
    private var ahead: Map<String, DailyHomeGreetings> = loadAllCached(NEXT)

    /** Cached daily greetings keyed by profileId; read synchronously at startup, updated after generation. */
    val greetings: StateFlow<Map<String, DailyHomeGreetings>> = _greetings.asStateFlow()

    enum class GenerationOutcome { GENERATED, ALREADY_READY, UNUSABLE, BUSY, QUOTA_EXHAUSTED, NOT_FOREGROUND, FAILED }

    /**
     * Returns today's cached greeting for [slot] and [profileId], or null when absent/stale/mismatched.
     * When [isNoon] is true (11:00–13:00), drops any middle-slot greeting containing "下午"/"afternoon" so Home
     * falls back cleanly to static "中午好". Between midnight and five the evening's line is the new day's
     * ([HomeGreetingSchedule.textAt]). A holiday's own line comes before any of it.
     */
    fun cachedFor(
        slot: HomeGreetingSlot,
        profileId: String?,
        isNoon: Boolean = false,
    ): String? {
        val now = clock()
        val today = dayOf(now)
        val lang = lang()
        val set = setFor(profileId.orEmpty(), today, lang)
        val hour = hourOf(now)
        if (currentSlotAt(now) == slot) HomeGreetingSchedule.occasionText(today, lang, hour)?.let { return it }
        return if (slot == HomeGreetingSlot.EVENING && currentSlotAt(now) == slot) {
            HomeGreetingSchedule.textAt(set, today, lang, hour)
        } else {
            HomeGreetingSchedule.cachedText(set, slot, today, lang, isNoon)
        }
    }

    private fun lang(): String = HomeGreetingPrompt.normalizeLocale(localeProvider().toLanguageTag())

    /** What [profileId] holds for [day]: written that day, or the evening before. */
    private fun setFor(profileId: String, day: Long, lang: String): DailyHomeGreetings? =
        HomeGreetingSchedule.setFor(_greetings.value[profileId], ahead[profileId], day, lang)

    /**
     * True when [profileId] either needs initial generation today, still misses a line it may ask for again, or may
     * be eligible for an upcoming-slot refresh (checked against actual listening cues inside [generateIfNeeded] before calling Nano).
     */
    fun needsGeneration(profileId: String): Boolean {
        val now = clock()
        val today = dayOf(now)
        val lang = lang()
        return HomeGreetingSchedule.needsAsk(
            cached = setFor(profileId, today, lang),
            today = today,
            lang = lang,
            currentSlot = currentSlotAt(now),
            lastAttempt = prefs.getString(attemptedKey(profileId), null),
            misses = prefs.getString(missesKey(profileId), null),
        )
    }

    /** For the diagnostics log: how many of the last answer's 3 lines passed the checks, null without an answer. */
    var lastPassed: Int? = null
        private set

    /** For the diagnostics log: AICore's error code when the last ask failed. */
    var lastErrorCode: Int? = null
        private set

    /** For the diagnostics log: the occasion on the day the last answer was written for (an id, "newyear"), null on other days. */
    var lastOccasion: String? = null
        private set

    /** The time of day Home shows now. */
    fun slotNow(): HomeGreetingSlot = currentSlotAt(clock())

    /** Why a visit has nothing to ask for [profileId] ([HomeGreetingSchedule.idleReason]). */
    fun idleReason(profileId: String): String {
        val now = clock()
        val today = dayOf(now)
        val lang = lang()
        return HomeGreetingSchedule.idleReason(setFor(profileId, today, lang), today, lang, currentSlotAt(now))
    }

    /** True in the evening, when a visit also writes the next day's lines. */
    fun writesNextDay(): Boolean = clock().let { HomeGreetingSchedule.nextDayAt(dayOf(it), hourOf(it)) } != null

    /** Why a visit doesn't ask for [profileId]'s next day, or null to ask ([HomeGreetingSchedule.nextDaySkip]). */
    fun nextDaySkip(profileId: String): String? = HomeGreetingSchedule.nextDaySkip(
        cached = _greetings.value[profileId],
        ahead = ahead[profileId],
        today = dayOf(clock()),
        lang = lang(),
        misses = prefs.getString(missesKey(profileId), null),
        nextTries = prefs.getString(nextTriesKey(profileId), null),
    )

    /**
     * Generates (or refreshes upcoming slots of) today's 3 daily greetings using only local listening history.
     * Returns [GenerationOutcome.ALREADY_READY] with zero AICore calls if today's greetings are already up to date.
     */
    suspend fun generateIfNeeded(
        profileId: String,
        provider: String,
        playHistoryDao: PlayHistoryDao?,
        model: LyricHighlightModel,
    ): GenerationOutcome {
        lastPassed = null
        lastErrorCode = null
        lastOccasion = null
        val now = clock()
        val today = dayOf(now)
        val lang = lang()
        val currentSlot = currentSlotAt(now)
        val existing = setFor(profileId, today, lang)

        val cues = loadSlotCues(profileId, provider, playHistoryDao, now)
        val cuesFp = cues.fingerprint()
        val attemptVal = HomeGreetingSchedule.attemptValue(today, lang, cuesFp)

        val misses = prefs.getString(missesKey(profileId), null)
        val generate = HomeGreetingSchedule.shouldAsk(
            cached = existing,
            today = today,
            lang = lang,
            currentSlot = currentSlot,
            cuesFp = cuesFp,
            lastAttempt = prefs.getString(attemptedKey(profileId), null),
            misses = misses,
        )
        if (!generate) return GenerationOutcome.ALREADY_READY

        val day = dayFor(today, lang).at(currentSlot, existing)
        val answer = ask(model, profileId, today, lang, cues.on(day), loadRecentHistory(lang, today))
        answer.refusal?.let { return it }

        // The slot on screen as the answer lands: the hour may have turned while the model wrote.
        val slotNow = currentSlotAt(clock())
        // Lines already there for past slots and the one on screen stay; upcoming ones refresh, missing ones fill.
        val finalGreetings = answer.lines?.let { HomeGreetingSchedule.merged(existing, it, slotNow, cuesFp) }
        prefs.edit {
            putString(attemptedKey(profileId), attemptVal)
            putString(
                missesKey(profileId),
                HomeGreetingSchedule.missesAfter(misses, finalGreetings ?: existing, today, lang, slotNow),
            )
        }
        if (finalGreetings == null) return GenerationOutcome.UNUSABLE
        saveProfileGreetings(finalGreetings)
        recordRecentHistory(
            lang = lang,
            today = today,
            phrases = listOfNotNull(finalGreetings.morning, finalGreetings.afternoon, finalGreetings.evening),
        )
        return GenerationOutcome.GENERATED
    }

    /**
     * Writes tomorrow's three lines, in the evening and once today's own are settled ([nextDaySkip]; else
     * [GenerationOutcome.ALREADY_READY] with no AICore call): tomorrow's weekday, the cues as they will stand by then,
     * and nothing today's lines already say.
     */
    suspend fun generateNextDay(
        profileId: String,
        provider: String,
        playHistoryDao: PlayHistoryDao?,
        model: LyricHighlightModel,
    ): GenerationOutcome {
        lastPassed = null
        lastErrorCode = null
        lastOccasion = null
        val now = clock()
        val today = dayOf(now)
        val lang = lang()
        val nextDay = HomeGreetingSchedule.nextDayAt(today, hourOf(now))
        if (nextDay == null || nextDaySkip(profileId) != null) return GenerationOutcome.ALREADY_READY

        val cues = loadSlotCues(profileId, provider, playHistoryDao, now + HomeGreetingSchedule.DAY_MS)
            .forNextDay()
            .on(dayFor(nextDay, lang))
        val avoidRecent = HomeGreetingSchedule.nextDayAvoid(prefs.getString(historyKey(lang), null).orEmpty(), today)
        val answer = ask(model, profileId, nextDay, lang, cues, avoidRecent)
        answer.refusal?.let { return it }
        val lines = answer.lines
        if (lines == null) {
            val misses = prefs.getString(missesKey(profileId), null)
            val tries = prefs.getString(nextTriesKey(profileId), null)
            prefs.edit {
                putString(missesKey(profileId), HomeGreetingSchedule.missesAfterNextDay(misses, today, lang))
                putString(nextTriesKey(profileId), HomeGreetingSchedule.nextTriesAfter(tries, nextDay, lang))
            }
            return GenerationOutcome.UNUSABLE
        }
        persist(lines, NEXT)
        ahead = ahead + (profileId to lines)
        recordRecentHistory(lang, nextDay, listOfNotNull(lines.morning, lines.afternoon, lines.evening))
        return GenerationOutcome.GENERATED
    }

    /** What the model said: [refusal] when it didn't answer, else [lines] (null when they weren't usable). */
    private class Answer(val refusal: GenerationOutcome? = null, val lines: DailyHomeGreetings? = null)

    /** What the lines of [day] may know about it, where this device is. */
    private fun dayFor(day: Long, lang: String) = HomeGreetingCalendar.on(day, lang, zoneId().id)

    /** One ask for the lines of [day] ([HomeGreetingPrompt.SlotCues.day] says what is special about it), checked. */
    private suspend fun ask(
        model: LyricHighlightModel,
        profileId: String,
        day: Long,
        lang: String,
        cues: HomeGreetingPrompt.SlotCues,
        avoidRecent: List<String>,
    ): Answer {
        lastOccasion = cues.day?.occasion?.id
        val typed = model.answerTyped(
            schema = HomeGreetingSchema::class,
            userPrompt = HomeGreetingPrompt.userPrompt(
                cues = cues,
                localeTag = lang,
                avoidRecent = avoidRecent,
            ),
            systemInstruction = HomeGreetingPrompt.systemInstruction(
                hasAnyCue = cues.hasAny(),
                localeTag = lang,
                nextDay = cues.nextDay,
            ),
            maxOutputTokens = HomeGreetingPrompt.MAX_OUTPUT_TOKENS,
            temperature = TEMPERATURE,
            topK = TOP_K,
        )

        val candidate: DailyHomeGreetings? = when (typed) {
            is NanoTypedAnswer.Value -> {
                val slots = listOf(typed.value.morning, typed.value.afternoon, typed.value.evening)
                lastPassed = HomeGreetingPrompt.passed(slots, lang, cues, avoidRecent)
                HomeGreetingPrompt.validateSlots(
                    morning = typed.value.morning,
                    afternoon = typed.value.afternoon,
                    evening = typed.value.evening,
                    day = day,
                    localeTag = lang,
                    profileId = profileId,
                    cues = cues,
                    avoidRecent = avoidRecent,
                )
            }
            NanoTypedAnswer.Unsupported -> {
                val prompt = HomeGreetingPrompt.buildPrompt(
                    cues = cues,
                    localeTag = lang,
                    avoidRecent = avoidRecent,
                )
                when (
                    val answer = model.answer(
                        prompt = prompt,
                        maxOutputTokens = HomeGreetingPrompt.MAX_OUTPUT_TOKENS,
                        temperature = TEMPERATURE,
                        topK = TOP_K,
                    )
                ) {
                    is NanoAnswer.Text -> {
                        val slots = HomeGreetingPrompt.slotsIn(answer.text)
                        lastPassed = HomeGreetingPrompt.passed(slots, lang, cues, avoidRecent)
                        HomeGreetingPrompt.parse(
                            answer = answer.text,
                            day = day,
                            localeTag = lang,
                            profileId = profileId,
                            cues = cues,
                            avoidRecent = avoidRecent,
                        )
                    }
                    NanoAnswer.Busy -> return Answer(GenerationOutcome.BUSY)
                    NanoAnswer.QuotaExhausted -> return Answer(GenerationOutcome.QUOTA_EXHAUSTED)
                    NanoAnswer.NotForeground -> return Answer(GenerationOutcome.NOT_FOREGROUND)
                    is NanoAnswer.Failed -> {
                        lastErrorCode = answer.code
                        return Answer(GenerationOutcome.FAILED)
                    }
                }
            }
            NanoTypedAnswer.Busy -> return Answer(GenerationOutcome.BUSY)
            NanoTypedAnswer.QuotaExhausted -> return Answer(GenerationOutcome.QUOTA_EXHAUSTED)
            NanoTypedAnswer.NotForeground -> return Answer(GenerationOutcome.NOT_FOREGROUND)
            is NanoTypedAnswer.Failed -> {
                lastErrorCode = typed.code
                return Answer(GenerationOutcome.FAILED)
            }
        }
        return Answer(lines = candidate)
    }

    /** Clears all cached greetings and 7-day dedup history (used in tests or data reset). */
    fun clear() {
        prefs.edit { clear() }
        _greetings.value = emptyMap()
        ahead = emptyMap()
    }

    private suspend fun loadSlotCues(
        profileId: String,
        provider: String,
        playHistoryDao: PlayHistoryDao?,
        now: Long,
    ): HomeGreetingPrompt.SlotCues {
        if (playHistoryDao == null) return HomeGreetingPrompt.SlotCues()
        fun albumName(album: String) = HomeGreetingSchedule.cueAlbumName(album, provider)
        return withTimeoutOrNull(HISTORY_TIMEOUT_MS) {
            runSuspendCatching {
                val recent = playHistoryDao.getRecentHistory(profileId, provider, RECENT_HISTORY_LIMIT).first()
                    .map { row -> HomeGreetingSchedule.CuePlay(row.artist, albumName(row.album), row.playedAt) }
                // Evening cue: a rated/noted Rediscover track unplayed for 14+ days, or an older played album.
                val rediscoverCutoff = now - REDISCOVER_AGE_MS
                val rediscover = runSuspendCatching {
                    playHistoryDao.getRediscoverSongs(profileId, provider, rediscoverCutoff, REDISCOVER_LIMIT)
                }.getOrDefault(emptyList())
                    .map { song -> HomeGreetingPrompt.RecentPlay(song.artist, albumName(song.album)) }
                // The album aggregates are read only when no Rediscover song gives the evening cue.
                val albums = if (HomeGreetingSchedule.pickCuesNeedsAlbums(recent, rediscover, now)) {
                    runSuspendCatching {
                        playHistoryDao.getAlbumAggregates(profileId, provider, ALBUM_AGGREGATE_LIMIT)
                    }.getOrDefault(emptyList())
                        .map { agg ->
                            HomeGreetingSchedule.CueAlbum(agg.artistName, albumName(agg.albumName), agg.lastPlayedAt ?: 0L)
                        }
                } else {
                    emptyList()
                }
                HomeGreetingSchedule.pickCues(recent, rediscover, albums, now)
            }.getOrNull()
        } ?: HomeGreetingPrompt.SlotCues()
    }

    private fun saveProfileGreetings(greetings: DailyHomeGreetings) {
        persist(greetings)
        _greetings.value = _greetings.value + (greetings.profileId to greetings)
    }

    /** [kind]: today's row, or [NEXT] for the one written ahead. */
    private fun persist(greetings: DailyHomeGreetings, kind: String = "") {
        val id = greetings.profileId
        val prefix = profilePrefix(id) + kind
        val knownProfiles = prefs.getStringSet(KEY_PROFILES, emptySet()).orEmpty().toMutableSet()
        knownProfiles += id
        prefs.edit {
            putStringSet(KEY_PROFILES, knownProfiles)
            putLong(prefix + SUFFIX_DAY, greetings.day)
            putString(prefix + SUFFIX_LOCALE, greetings.localeTag)
            putString(prefix + SUFFIX_MORNING, greetings.morning)
            putString(prefix + SUFFIX_AFTERNOON, greetings.afternoon)
            putString(prefix + SUFFIX_EVENING, greetings.evening)
            putString(prefix + SUFFIX_CUES_FP, greetings.cuesFingerprint)
            putInt(prefix + SUFFIX_REFRESH_COUNT, greetings.refreshCount)
        }
    }

    private fun loadAllCached(kind: String = ""): Map<String, DailyHomeGreetings> {
        val out = LinkedHashMap<String, DailyHomeGreetings>()
        val profiles = prefs.getStringSet(KEY_PROFILES, emptySet()).orEmpty()
        for (id in profiles) {
            val prefix = profilePrefix(id) + kind
            val day = prefs.getLong(prefix + SUFFIX_DAY, -1L)
            if (day < 0L) continue
            val locale = prefs.getString(prefix + SUFFIX_LOCALE, null) ?: continue
            val morning = prefs.getString(prefix + SUFFIX_MORNING, null)?.takeIf(String::isNotBlank)
            val afternoon = prefs.getString(prefix + SUFFIX_AFTERNOON, null)?.takeIf(String::isNotBlank)
            val evening = prefs.getString(prefix + SUFFIX_EVENING, null)?.takeIf(String::isNotBlank)
            val cuesFp = prefs.getString(prefix + SUFFIX_CUES_FP, "").orEmpty()
            val refreshCount = prefs.getInt(prefix + SUFFIX_REFRESH_COUNT, 0)
            val loaded = DailyHomeGreetings(
                day = day,
                localeTag = locale,
                profileId = id,
                morning = morning,
                afternoon = afternoon,
                evening = evening,
                cuesFingerprint = cuesFp,
                refreshCount = refreshCount,
            )
            if (loaded.hasAny()) out[id] = loaded
        }
        return out
    }

    private fun loadRecentHistory(lang: String, today: Long): List<String> =
        HomeGreetingSchedule.recentHistory(prefs.getString(historyKey(lang), null).orEmpty(), today)

    private fun recordRecentHistory(lang: String, today: Long, phrases: List<String>) {
        val compacted = HomeGreetingSchedule.recordHistory(
            raw = prefs.getString(historyKey(lang), null).orEmpty(),
            today = today,
            phrases = phrases,
        ) ?: return
        prefs.edit { putString(historyKey(lang), compacted) }
    }

    private fun currentSlotAt(now: Long): HomeGreetingSlot = HomeGreetingSchedule.slotAtHour(hourOf(now))

    private fun hourOf(now: Long): Int = Instant.ofEpochMilli(now).atZone(zoneId()).hour

    private fun dayOf(now: Long): Long {
        val offsetMs = zoneId().rules.getOffset(Instant.ofEpochMilli(now)).totalSeconds * 1_000
        return NanoBudget.dayOf(now, offsetMs)
    }

    private fun profilePrefix(profileId: String): String = "p_${profileId.hashCode().toUInt().toString(16)}_"
    private fun attemptedKey(profileId: String): String = profilePrefix(profileId) + SUFFIX_ATTEMPTED
    private fun missesKey(profileId: String): String = profilePrefix(profileId) + SUFFIX_MISSES
    private fun nextTriesKey(profileId: String): String = profilePrefix(profileId) + NEXT + SUFFIX_MISSES
    private fun historyKey(lang: String): String = "recent_history_$lang"

    companion object {
        private const val PREFS = "on_device_home_greetings"
        private const val KEY_PROFILES = "cached_profiles"

        /** Before the suffixes of the row written the evening before. */
        private const val NEXT = "next_"
        private const val SUFFIX_DAY = "day"
        private const val SUFFIX_LOCALE = "locale"
        private const val SUFFIX_MORNING = "morning"
        private const val SUFFIX_AFTERNOON = "afternoon"
        private const val SUFFIX_EVENING = "evening"
        private const val SUFFIX_CUES_FP = "cues_fp"
        private const val SUFFIX_REFRESH_COUNT = "refresh_count"
        private const val SUFFIX_ATTEMPTED = "attempted"
        private const val SUFFIX_MISSES = "misses"

        private const val RECENT_HISTORY_LIMIT = HomeGreetingSchedule.RECENT_HISTORY_LIMIT
        private const val REDISCOVER_LIMIT = HomeGreetingSchedule.REDISCOVER_LIMIT
        private const val ALBUM_AGGREGATE_LIMIT = HomeGreetingSchedule.ALBUM_AGGREGATE_LIMIT
        private const val HISTORY_TIMEOUT_MS = 2_000L
        private const val REDISCOVER_AGE_MS = HomeGreetingSchedule.REDISCOVER_AGE_MS
        private const val TEMPERATURE = HomeGreetingPrompt.TEMPERATURE
        private const val TOP_K = HomeGreetingPrompt.TOP_K
    }
}
