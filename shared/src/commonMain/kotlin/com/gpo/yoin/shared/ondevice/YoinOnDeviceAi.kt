package com.gpo.yoin.shared.ondevice

/*
 * The facade over the on-device AI words and rules (parity p5, 2026-11-27): Home's three daily greetings and
 * Now Playing About's suggested follow-up questions, as Android asks Gemini Nano and iOS asks Apple Intelligence
 * (FoundationModels). Android, and iOS through YoinShared, answer exactly as
 * shared/src/commonTest/resources/golden/ondevice-ai.json says.
 *
 * Swift calls it as `YoinOnDeviceAi.shared.…`. Plain types only and every argument passed (Swift sees no Kotlin
 * defaults): a day is counted from 1970-01-01, times are epoch ms. The apps keep the model
 * session, the cache's storage, the history reads and the switches.
 */
object YoinOnDeviceAi {

    // ── greetings ───────────────────────────────────────────────────────────────────────────────────────

    const val greetingMaxOutputTokens = HomeGreetingPrompt.MAX_OUTPUT_TOKENS
    const val greetingTemperature = HomeGreetingPrompt.TEMPERATURE
    const val greetingTopK = HomeGreetingPrompt.TOP_K
    const val maxDailyRefreshes = HomeGreetingSchedule.MAX_DAILY_REFRESHES
    const val recentHistoryLimit = HomeGreetingSchedule.RECENT_HISTORY_LIMIT
    const val rediscoverLimit = HomeGreetingSchedule.REDISCOVER_LIMIT
    const val albumAggregateLimit = HomeGreetingSchedule.ALBUM_AGGREGATE_LIMIT
    const val rediscoverAgeMs = HomeGreetingSchedule.REDISCOVER_AGE_MS

    /** "zh" or "en": the prompt language for an app language tag. */
    fun normalizeLocale(languageTag: String): String = HomeGreetingPrompt.normalizeLocale(languageTag)

    fun recentPlay(artist: String, album: String): HomeGreetingPrompt.RecentPlay =
        HomeGreetingPrompt.RecentPlay(artist, album)

    fun slotCues(
        morning: HomeGreetingPrompt.RecentPlay?,
        afternoon: HomeGreetingPrompt.RecentPlay?,
        evening: HomeGreetingPrompt.RecentPlay?,
    ): HomeGreetingPrompt.SlotCues = HomeGreetingPrompt.SlotCues(morning, afternoon, evening)

    /** The instructions for the structured (guided) call. */
    fun greetingInstructions(hasAnyCue: Boolean, localeTag: String): String =
        HomeGreetingPrompt.systemInstruction(hasAnyCue, localeTag)

    /** [greetingInstructions] for [cues], which may be the next day's ([nextDayCues]). */
    fun greetingInstructionsFor(cues: HomeGreetingPrompt.SlotCues, localeTag: String): String =
        HomeGreetingPrompt.systemInstruction(cues.hasAny(), localeTag, cues.nextDay)

    /** What the lines for [day] may know about it, for an app in [localeTag] on a device in [zoneId] (IANA). */
    fun greetingDay(day: Long, localeTag: String, zoneId: String): HomeGreetingDay =
        HomeGreetingCalendar.on(day, localeTag, zoneId)

    /** [cues] for lines of [today] written at [currentSlot], the account holding [existing] for it. */
    fun todayCues(
        cues: HomeGreetingPrompt.SlotCues,
        today: HomeGreetingDay,
        currentSlot: HomeGreetingSlot,
        existing: DailyHomeGreetings?,
    ): HomeGreetingPrompt.SlotCues = cues.on(today.at(currentSlot, existing))

    /** [cues] for lines that show on [nextDay], the day after they are written. */
    fun nextDayCues(cues: HomeGreetingPrompt.SlotCues, nextDay: HomeGreetingDay): HomeGreetingPrompt.SlotCues =
        cues.forNextDay().on(nextDay)

    /** The input paired with [greetingInstructions]. */
    fun greetingUserPrompt(
        cues: HomeGreetingPrompt.SlotCues,
        localeTag: String,
        avoidRecent: List<String>,
    ): String = HomeGreetingPrompt.userPrompt(cues, localeTag, avoidRecent)

    /** The one-string prompt for a plain-text call (when the structured one can't be decoded). */
    fun greetingPlainPrompt(
        cues: HomeGreetingPrompt.SlotCues,
        localeTag: String,
        avoidRecent: List<String>,
    ): String = HomeGreetingPrompt.buildPrompt(cues, localeTag, avoidRecent)

    /** The structured answer's three fields checked; null when fewer than two survive. */
    fun validateGreetings(
        morning: String?,
        afternoon: String?,
        evening: String?,
        day: Long,
        localeTag: String,
        profileId: String,
        cues: HomeGreetingPrompt.SlotCues,
        avoidRecent: List<String>,
    ): DailyHomeGreetings? =
        HomeGreetingPrompt.validateSlots(morning, afternoon, evening, day, localeTag, profileId, cues, avoidRecent)

    /** A plain-text answer read and checked as [validateGreetings]. */
    fun parseGreetings(
        answer: String?,
        day: Long,
        localeTag: String,
        profileId: String,
        cues: HomeGreetingPrompt.SlotCues,
        avoidRecent: List<String>,
    ): DailyHomeGreetings? = HomeGreetingPrompt.parse(answer, day, localeTag, profileId, cues, avoidRecent)

    /** How many of the raw lines pass the checks of [validateGreetings], for the diagnostics log. */
    fun passedGreetings(
        morning: String?,
        afternoon: String?,
        evening: String?,
        localeTag: String,
        cues: HomeGreetingPrompt.SlotCues,
        avoidRecent: List<String>,
    ): Int = HomeGreetingPrompt.passed(listOf(morning, afternoon, evening), localeTag, cues, avoidRecent)

    /** [passedGreetings] for a plain-text answer. */
    fun passedInAnswer(
        answer: String,
        localeTag: String,
        cues: HomeGreetingPrompt.SlotCues,
        avoidRecent: List<String>,
    ): Int = HomeGreetingPrompt.passed(HomeGreetingPrompt.slotsIn(answer), localeTag, cues, avoidRecent)

    fun greetingIdleReason(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
    ): String = HomeGreetingSchedule.idleReason(cached, today, lang, currentSlot)

    fun greetingTraceLine(
        outcome: String,
        slot: HomeGreetingSlot,
        provider: String?,
        passed: Int?,
        occasion: String?,
    ): String = HomeGreetingSchedule.traceLine(outcome, slot, provider, passed, occasion)

    fun greetings(
        day: Long,
        localeTag: String,
        profileId: String,
        morning: String?,
        afternoon: String?,
        evening: String?,
        cuesFingerprint: String,
        refreshCount: Int,
    ): DailyHomeGreetings =
        DailyHomeGreetings(day, localeTag, profileId, morning, afternoon, evening, cuesFingerprint, refreshCount)

    fun conflictsWithNoon(text: String): Boolean = HomeGreetingPrompt.conflictsWithNoon(text)

    // ── greeting schedule ───────────────────────────────────────────────────────────────────────────────

    fun slotAtHour(hour: Int): HomeGreetingSlot = HomeGreetingSchedule.slotAtHour(hour)

    fun isNoonHour(hour: Int): Boolean = HomeGreetingSchedule.isNoonHour(hour)

    fun dayOf(epochMs: Long, utcOffsetMs: Long): Long = HomeGreetingSchedule.dayOf(epochMs, utcOffsetMs)

    fun attemptValue(day: Long, lang: String, cuesFingerprint: String): String =
        HomeGreetingSchedule.attemptValue(day, lang, cuesFingerprint)

    fun cachedText(
        cached: DailyHomeGreetings?,
        slot: HomeGreetingSlot,
        today: Long,
        lang: String,
        isNoon: Boolean,
    ): String? = HomeGreetingSchedule.cachedText(cached, slot, today, lang, isNoon)

    /** The line Home shows at [hour] of [today], null for the static greeting. */
    fun greetingText(cached: DailyHomeGreetings?, today: Long, lang: String, hour: Int): String? =
        HomeGreetingSchedule.textAt(cached, today, lang, hour)

    fun needsGeneration(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        lastAttempt: String?,
    ): Boolean = HomeGreetingSchedule.needsGeneration(cached, today, lang, currentSlot, lastAttempt)

    fun shouldGenerate(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        cuesFingerprint: String,
        lastAttempt: String?,
    ): Boolean = HomeGreetingSchedule.shouldGenerate(cached, today, lang, currentSlot, cuesFingerprint, lastAttempt)

    /** [needsGeneration] with the retries for a missing line ([misses]: the stored [missesAfter]). */
    fun needsAsk(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        lastAttempt: String?,
        misses: String?,
    ): Boolean = HomeGreetingSchedule.needsAsk(cached, today, lang, currentSlot, lastAttempt, misses)

    /** [shouldGenerate] with the retries for a missing line. */
    fun shouldAsk(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        cuesFingerprint: String,
        lastAttempt: String?,
        misses: String?,
    ): Boolean =
        HomeGreetingSchedule.shouldAsk(cached, today, lang, currentSlot, cuesFingerprint, lastAttempt, misses)

    fun missesAfter(
        misses: String?,
        stored: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
    ): String? = HomeGreetingSchedule.missesAfter(misses, stored, today, lang, currentSlot)

    fun todays(cached: DailyHomeGreetings?, today: Long, lang: String): DailyHomeGreetings? =
        HomeGreetingSchedule.todays(cached, today, lang)

    /** The day an evening visit writes ahead for, null at any other hour. */
    fun nextDayAt(today: Long, hour: Int): Long? = HomeGreetingSchedule.nextDayAt(today, hour)

    /** The set the account holds for [day]: its own row, else the one written the evening before. */
    fun setFor(cached: DailyHomeGreetings?, ahead: DailyHomeGreetings?, day: Long, lang: String): DailyHomeGreetings? =
        HomeGreetingSchedule.setFor(cached, ahead, day, lang)

    /** Why the next day's lines are not asked for this evening, null to ask. */
    fun nextDaySkip(
        cached: DailyHomeGreetings?,
        ahead: DailyHomeGreetings?,
        today: Long,
        lang: String,
        misses: String?,
        nextTries: String?,
    ): String? = HomeGreetingSchedule.nextDaySkip(cached, ahead, today, lang, misses, nextTries)

    fun missesAfterNextDay(misses: String?, today: Long, lang: String): String =
        HomeGreetingSchedule.missesAfterNextDay(misses, today, lang)

    fun nextTriesAfter(nextTries: String?, nextDay: Long, lang: String): String =
        HomeGreetingSchedule.nextTriesAfter(nextTries, nextDay, lang)

    fun nextDayAvoid(raw: String, today: Long): List<String> = HomeGreetingSchedule.nextDayAvoid(raw, today)

    fun merged(
        existing: DailyHomeGreetings?,
        fresh: DailyHomeGreetings,
        currentSlot: HomeGreetingSlot,
        cuesFingerprint: String,
    ): DailyHomeGreetings = HomeGreetingSchedule.merged(existing, fresh, currentSlot, cuesFingerprint)

    fun recentHistory(raw: String, today: Long): List<String> = HomeGreetingSchedule.recentHistory(raw, today)

    fun recordHistory(raw: String, today: Long, phrases: List<String>): String? =
        HomeGreetingSchedule.recordHistory(raw, today, phrases)

    fun cuePlay(artist: String, album: String, playedAt: Long): HomeGreetingSchedule.CuePlay =
        HomeGreetingSchedule.CuePlay(artist, album, playedAt)

    fun cueAlbum(artist: String, album: String, lastPlayedAt: Long): HomeGreetingSchedule.CueAlbum =
        HomeGreetingSchedule.CueAlbum(artist, album, lastPlayedAt)

    fun cueAlbumName(album: String, provider: String): String = HomeGreetingSchedule.cueAlbumName(album, provider)

    fun pickCues(
        recent: List<HomeGreetingSchedule.CuePlay>,
        rediscover: List<HomeGreetingPrompt.RecentPlay>,
        albums: List<HomeGreetingSchedule.CueAlbum>,
        now: Long,
    ): HomeGreetingPrompt.SlotCues = HomeGreetingSchedule.pickCues(recent, rediscover, albums, now)

    // ── About follow-ups ────────────────────────────────────────────────────────────────────────────────

    const val followUpMaxOutputTokens = AboutFollowUpPrompt.MAX_OUTPUT_TOKENS
    const val followUpTemperature = AboutFollowUpPrompt.TEMPERATURE
    const val followUpTopK = AboutFollowUpPrompt.TOP_K
    const val followUpMaxQuestions = AboutFollowUpPrompt.MAX_QUESTIONS

    fun aboutEntry(
        kind: String,
        entryKey: String,
        titleDisplay: String,
        artistDisplay: String,
        titleText: String?,
        promptText: String?,
        answerText: String,
    ): AboutFollowUpEntry =
        AboutFollowUpEntry(kind, entryKey, titleDisplay, artistDisplay, titleText, promptText, answerText)

    /** The About text the model reads, or null when there is too little to ground a question. */
    fun prepareFollowUps(
        entries: List<AboutFollowUpEntry>,
        asked: List<String>,
        localeTag: String,
    ): AboutFollowUpPrompt.Prepared? = AboutFollowUpPrompt.prepare(entries, asked, localeTag)

    fun followUpInstructions(localeTag: String): String = AboutFollowUpPrompt.systemInstruction(localeTag)

    fun followUpUserPrompt(prepared: AboutFollowUpPrompt.Prepared): String = AboutFollowUpPrompt.userPrompt(prepared)

    fun followUpPlainPrompt(prepared: AboutFollowUpPrompt.Prepared): String = AboutFollowUpPrompt.buildPrompt(prepared)

    fun validateFollowUps(questions: List<String>, asked: List<String>, localeTag: String): List<String> =
        AboutFollowUpPrompt.validateQuestions(questions, asked, localeTag)

    fun parseFollowUps(answer: String?, asked: List<String>, localeTag: String): List<String> =
        AboutFollowUpPrompt.parse(answer, asked, localeTag)

    /** The model's questions ahead of the static quick prompts, less the asked ones and repeats. */
    fun mergeFollowUps(suggested: List<String>, fallback: List<String>, asked: List<String>): List<String> =
        AboutFollowUpPrompt.mergeWithFallback(suggested, fallback, asked)
}
