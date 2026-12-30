package com.gpo.yoin.shared.ondevice

import com.gpo.yoin.shared.release.YoinReleaseMarks
import com.gpo.yoin.shared.sync.SyncProviders

/**
 * When Home's on-device greetings are generated, kept and shown (pure; the state lives in each app's store:
 * Android `HomeGreetingStore` on SharedPreferences, iOS `HomeGreetingStore` on UserDefaults). Moved out of
 * Android's store on 2026-11-27 (parity p5) unchanged, so both apps decide the same:
 *
 * - three slots a day: morning 5–11, afternoon 11–18 (noon 11–13 shows no greeting that says "afternoon"),
 *   evening the rest;
 * - one generation a day per account and language, retried only when the listening cues changed; mid-day, new
 *   cues refresh only the slots still to come, at most [MAX_DAILY_REFRESHES] times, never in the evening;
 * - a time of day left without a line (nothing usable came back) is asked for again, at most [MAX_SLOT_MISSES]
 *   fruitless answers per time of day with the same cues and [MAX_DAILY_MISSES] a day, and the answer may fill the
 *   slot on screen: only the static greeting gives way, a line already there never changes (YOI-156);
 * - a 7-day phrase history per language so the model is told what not to repeat;
 * - in the evening, once today's own lines are settled, one more ask writes the next day's three ([nextDayAt],
 *   [nextDaySkip]), so that day's first opening already has a line: the greeting steps aside before a visit can write
 *   one (YOI-156). The set is kept beside today's and used by its date alone ([setFor]);
 * - the cues: the latest play (morning), the week's most-played other artist (afternoon), a rated / noted song
 *   not heard for 14+ days or else an album not played for 3+ days (evening).
 */
object HomeGreetingSchedule {

    const val MAX_DAILY_REFRESHES = 2

    /** Answers with the same cues that may leave a line missing in one time of day: the ask and one retry. */
    const val MAX_SLOT_MISSES = 2

    /** Answers a day (per account and language) that may leave a line missing, whatever the cues. */
    const val MAX_DAILY_MISSES = 4

    /** From this hour until midnight a visit also writes the next day's lines. */
    const val NEXT_DAY_FROM_HOUR = 18

    /** How many recent plays the cues read (Android `getRecentHistory` limit). */
    const val RECENT_HISTORY_LIMIT = 60

    /** How many Rediscover songs the evening cue reads. */
    const val REDISCOVER_LIMIT = 8

    /** How many albums (newest last play first) the evening cue falls back to. */
    const val ALBUM_AGGREGATE_LIMIT = 15

    const val DAY_MS = 86_400_000L
    const val SEVEN_DAYS_MS = 7L * DAY_MS

    /** A Rediscover song: rated or noted, and not played for this long. */
    const val REDISCOVER_AGE_MS = 14L * DAY_MS
    const val OLDER_ALBUM_AGE_MS = 3L * DAY_MS
    const val HISTORY_DAYS = 7L
    const val MAX_HISTORY_ITEMS = 21

    /** One play the cues read: who, which album, when (epoch ms). */
    data class CuePlay(val artist: String, val album: String, val playedAt: Long)

    /** One album's last play (epoch ms; 0 when unknown). */
    data class CueAlbum(val artist: String, val album: String, val lastPlayedAt: Long)

    /** The slot shown at [hour] (0–23, local). */
    fun slotAtHour(hour: Int): HomeGreetingSlot = when (hour) {
        in 5 until 11 -> HomeGreetingSlot.MORNING
        in 11 until 18 -> HomeGreetingSlot.AFTERNOON
        else -> HomeGreetingSlot.EVENING
    }

    /** 11–13: Home says noon, so an afternoon greeting that says "afternoon" waits ([cachedText]). */
    fun isNoonHour(hour: Int): Boolean = hour in 11 until 13

    /** Local calendar day number of [epochMs] at [utcOffsetMs] (Android `NanoBudget.dayOf`). */
    fun dayOf(epochMs: Long, utcOffsetMs: Long): Long = (epochMs + utcOffsetMs).floorDiv(DAY_MS)

    /** What the store keeps as "tried today with these cues". */
    fun attemptValue(day: Long, lang: String, cuesFp: String): String = "$day|$lang|$cuesFp"

    /** The greeting [cached] (the account's row) holds for [slot] today in [lang], or null for the static one. */
    fun cachedText(
        cached: DailyHomeGreetings?,
        slot: HomeGreetingSlot,
        today: Long,
        lang: String,
        isNoon: Boolean,
    ): String? {
        cached ?: return null
        if (cached.day != today || cached.localeTag != lang) return null
        val text = cached.textFor(slot) ?: return null
        if (isNoon && HomeGreetingPrompt.conflictsWithNoon(text)) return null
        return text
    }

    /**
     * The line of [today]'s occasion at [hour], for an app in [lang], or null: written by hand and shown whatever the
     * account holds, a night's in the evening, a day's from midnight until then (YOI-227).
     */
    fun occasionText(today: Long, lang: String, hour: Int): String? {
        val occasion = HomeGreetingCalendar.occasionOn(today, lang) ?: return null
        return occasion.line(lang).takeIf { occasion.night == (hour >= EVENING_FROM_HOUR) }
    }

    /**
     * The line on screen at [hour]: the day's own ([occasionText]), else [cachedText]. From midnight to five the
     * evening line of the new date is up, a day before its evening: one that talks about the day ("周日晚") waits.
     */
    fun textAt(cached: DailyHomeGreetings?, today: Long, lang: String, hour: Int): String? {
        occasionText(today, lang, hour)?.let { return it }
        val text = cachedText(cached, slotAtHour(hour), today, lang, isNoonHour(hour))
        return if (hour < SMALL_HOURS_END) text?.takeUnless { HomeGreetingDayCheck.talksOfTheDay(it) } else text
    }

    private const val SMALL_HOURS_END = 5
    private const val EVENING_FROM_HOUR = 18

    /**
     * Whether a visit should look at the greetings at all (before reading the cues): nothing for today yet and
     * not tried today, or an upcoming slot may still be refreshed. [lastAttempt] is the stored attempt value.
     */
    fun needsGeneration(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        lastAttempt: String?,
    ): Boolean {
        val hasTodayCache = cached != null && cached.day == today && cached.localeTag == lang && cached.hasAny()
        if (!hasTodayCache) {
            return lastAttempt != attemptValue(today, lang, "")
        }
        return currentSlot != HomeGreetingSlot.EVENING && cached!!.refreshCount < MAX_DAILY_REFRESHES
    }

    /** With the cues read ([cuesFp]): whether the model should be asked now. */
    fun shouldGenerate(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        cuesFp: String,
        lastAttempt: String?,
    ): Boolean {
        val existing = todays(cached, today, lang)
        val attemptVal = attemptValue(today, lang, cuesFp)
        if (existing != null) {
            return currentSlot != HomeGreetingSlot.EVENING &&
                existing.refreshCount < MAX_DAILY_REFRESHES &&
                existing.cuesFingerprint != cuesFp &&
                lastAttempt != attemptVal
        }
        return lastAttempt != attemptVal
    }

    /**
     * Whether the slot on screen or one still to come has no line today, so Home says (or will say) the static one.
     * One that shows the day's own line ([occasionText]) lacks none.
     */
    fun missesLine(cached: DailyHomeGreetings?, today: Long, lang: String, currentSlot: HomeGreetingSlot): Boolean {
        val existing = todays(cached, today, lang)
        val occasion = HomeGreetingCalendar.occasionOn(today, lang)
        return HomeGreetingSlot.entries.any { slot ->
            slot >= currentSlot && existing?.textFor(slot) == null &&
                (occasion == null || occasion.night != (slot == HomeGreetingSlot.EVENING))
        }
    }

    /**
     * [needsGeneration] with the retries: whether a visit should read the cues and ask [shouldAsk]. [misses] is the
     * stored [missesAfter] value.
     */
    fun needsAsk(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        lastAttempt: String?,
        misses: String?,
    ): Boolean {
        if (missesLine(cached, today, lang, currentSlot) &&
            missCounts(misses, today, lang, currentSlot).second < MAX_DAILY_MISSES
        ) {
            return true
        }
        return todays(cached, today, lang) != null && needsGeneration(cached, today, lang, currentSlot, lastAttempt)
    }

    /**
     * [shouldGenerate] with the retries: a missing line is asked for again while the counts in [misses] allow it
     * (cues not tried yet need only the day's count).
     */
    fun shouldAsk(
        cached: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
        cuesFp: String,
        lastAttempt: String?,
        misses: String?,
    ): Boolean {
        if (missesLine(cached, today, lang, currentSlot)) {
            val (inSlot, inDay) = missCounts(misses, today, lang, currentSlot)
            val newCues = lastAttempt != attemptValue(today, lang, cuesFp)
            if (inDay < MAX_DAILY_MISSES && (newCues || inSlot < MAX_SLOT_MISSES)) return true
        }
        return todays(cached, today, lang) != null &&
            shouldGenerate(cached, today, lang, currentSlot, cuesFp, lastAttempt)
    }

    /**
     * The miss counts to store after the model answered and [stored] is what the account now holds: one more when a
     * line is still missing, else [misses] as it was.
     */
    fun missesAfter(
        misses: String?,
        stored: DailyHomeGreetings?,
        today: Long,
        lang: String,
        currentSlot: HomeGreetingSlot,
    ): String? {
        if (!missesLine(stored, today, lang, currentSlot)) return misses
        val (inSlot, inDay) = missCounts(misses, today, lang, currentSlot)
        return "$today|$lang|${currentSlot.name}|${inSlot + 1}|${inDay + 1}"
    }

    /** Why a visit doesn't ask for [cached]'s account: every line is there, or the tries for the missing one are used. */
    fun idleReason(cached: DailyHomeGreetings?, today: Long, lang: String, currentSlot: HomeGreetingSlot): String =
        if (missesLine(cached, today, lang, currentSlot)) "skipped: no tries left for now" else "skipped: already written"

    // ── the next day's lines, written the evening before ────────────────────────────────────────────────

    /**
     * The day a visit at [hour] on [today] writes ahead for, or null when it is not evening. After midnight there is
     * none: the day to come is already today, and today's own lines cover it.
     */
    fun nextDayAt(today: Long, hour: Int): Long? = if (hour >= NEXT_DAY_FROM_HOUR) today + 1 else null

    /**
     * What the account holds for [day] in [lang]: its own row ([cached]), else the set written the evening before
     * ([ahead]). By date and language only, so a set can't show on another day, whatever the clock or zone did.
     */
    fun setFor(cached: DailyHomeGreetings?, ahead: DailyHomeGreetings?, day: Long, lang: String): DailyHomeGreetings? =
        todays(cached, day, lang) ?: todays(ahead, day, lang)

    /**
     * In the evening of [today]: why the next day's lines are not asked for, or null to ask. Today's own line comes
     * first, one usable answer is enough (what it lacks is asked for the next day, as ever), and a fruitless one is
     * retried once, within today's [MAX_DAILY_MISSES]. [misses] is the stored [missesAfter] / [missesAfterNextDay]
     * value, [nextTries] the stored [nextTriesAfter] one.
     */
    fun nextDaySkip(
        cached: DailyHomeGreetings?,
        ahead: DailyHomeGreetings?,
        today: Long,
        lang: String,
        misses: String?,
        nextTries: String?,
    ): String? {
        val (inEvening, inDay) = missCounts(misses, today, lang, HomeGreetingSlot.EVENING)
        val daySpent = inDay >= MAX_DAILY_MISSES
        val todayMisses = missesLine(setFor(cached, ahead, today, lang), today, lang, HomeGreetingSlot.EVENING)
        return when {
            todayMisses && !daySpent && inEvening < MAX_SLOT_MISSES -> "skipped: today's line comes first"
            setFor(cached, ahead, today + 1, lang) != null -> "skipped: already written"
            daySpent || nextTryCount(nextTries, today + 1, lang) >= MAX_SLOT_MISSES -> "skipped: no tries left for now"
            else -> null
        }
    }

    /** Today's miss counts after a fruitless answer for the next day: one more of the day's, none of the evening's. */
    fun missesAfterNextDay(misses: String?, today: Long, lang: String): String {
        val (inEvening, inDay) = missCounts(misses, today, lang, HomeGreetingSlot.EVENING)
        return "$today|$lang|${HomeGreetingSlot.EVENING.name}|$inEvening|${inDay + 1}"
    }

    /** The fruitless answers for [nextDay] to store after one more. */
    fun nextTriesAfter(nextTries: String?, nextDay: Long, lang: String): String =
        "$nextDay|$lang|${nextTryCount(nextTries, nextDay, lang) + 1}"

    private fun nextTryCount(raw: String?, nextDay: Long, lang: String): Int {
        val parts = raw?.split('|')?.takeIf { it.size == 3 } ?: return 0
        return if (parts[0] == nextDay.toString() && parts[1] == lang) parts[2].toIntOrNull() ?: 0 else 0
    }

    /**
     * The phrases the next day's lines must not repeat, today's included. Newest first: the prompt names only the
     * first few, and today's lines come from nearly the same cues.
     */
    fun nextDayAvoid(raw: String, today: Long): List<String> = recentHistory(raw, today + 1).asReversed()

    /**
     * A visit's one line in the exported diagnostics log (both apps' PlayTrace; an evening visit adds one for the
     * next day): what came of the greetings, the time of day, the service and, when the model answered, how many of its 3
     * lines passed the checks and the day's [occasion] ([HomeGreetingOccasion.id]). Never a name, an account id or
     * a greeting's text.
     */
    fun traceLine(
        outcome: String,
        slot: HomeGreetingSlot,
        provider: String?,
        passed: Int?,
        occasion: String? = null,
    ): String = buildString {
        append("greetings ").append(outcome).append(" · ").append(slot.name.lowercase())
        provider?.let { append(" · ").append(it) }
        passed?.let { append(" · ").append(it).append(" of 3 lines passed") }
        occasion?.let { append(" · day=").append(it) }
    }

    /** (this time of day's, today's) misses in the stored value; zeros for another day or language. */
    private fun missCounts(raw: String?, today: Long, lang: String, slot: HomeGreetingSlot): Pair<Int, Int> {
        val parts = raw?.split('|')?.takeIf { it.size == 5 } ?: return 0 to 0
        if (parts[0] != today.toString() || parts[1] != lang) return 0 to 0
        val inSlot = if (parts[2] == slot.name) parts[3].toIntOrNull() ?: 0 else 0
        return inSlot to (parts[4].toIntOrNull() ?: 0)
    }

    /** [cached] when it is today's in [lang] and holds a greeting; what a refresh merges into. */
    fun todays(cached: DailyHomeGreetings?, today: Long, lang: String): DailyHomeGreetings? =
        cached?.takeIf { it.day == today && it.localeTag == lang && it.hasAny() }

    /**
     * What to store after a generation: [fresh] as it is the first time today, else [existing] with the slots after
     * [currentSlot] refreshed from [fresh] when the cues changed, and any slot from [currentSlot] on that has no
     * line filled. A line on screen never changes under the listener.
     */
    fun merged(
        existing: DailyHomeGreetings?,
        fresh: DailyHomeGreetings,
        currentSlot: HomeGreetingSlot,
        cuesFp: String,
    ): DailyHomeGreetings = if (existing != null) {
        mergeUpcomingSlots(existing, fresh, currentSlot, cuesFp)
    } else {
        fresh.copy(cuesFingerprint = cuesFp, refreshCount = 0)
    }

    fun mergeUpcomingSlots(
        existing: DailyHomeGreetings,
        fresh: DailyHomeGreetings,
        currentSlot: HomeGreetingSlot,
        cuesFp: String,
    ): DailyHomeGreetings {
        // A retry with the same cues (or past the day's refreshes) only fills what is missing.
        val refreshes = existing.cuesFingerprint != cuesFp && existing.refreshCount < MAX_DAILY_REFRESHES
        fun line(slot: HomeGreetingSlot): String? {
            val old = existing.textFor(slot)
            val new = fresh.textFor(slot)
            return when {
                slot < currentSlot -> old
                slot > currentSlot && refreshes -> new ?: old
                else -> old ?: new
            }
        }
        return existing.copy(
            morning = line(HomeGreetingSlot.MORNING),
            afternoon = line(HomeGreetingSlot.AFTERNOON),
            evening = line(HomeGreetingSlot.EVENING),
            cuesFingerprint = if (refreshes) cuesFp else existing.cuesFingerprint,
            refreshCount = if (refreshes) existing.refreshCount + 1 else existing.refreshCount,
        )
    }

    /** The phrases of the last 7 days (before [today]) in the stored history [raw] ("day\tphrase" lines). */
    fun recentHistory(raw: String, today: Long): List<String> {
        if (raw.isEmpty()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val sep = line.indexOf('\t')
                if (sep <= 0) return@mapNotNull null
                val day = line.substring(0, sep).toLongOrNull() ?: return@mapNotNull null
                val phrase = line.substring(sep + 1).trim()
                if (phrase.isEmpty() || today - day >= HISTORY_DAYS || day >= today) null else phrase
            }
            .distinct()
            .toList()
    }

    /** [raw] with today's [phrases] added, older than 7 days dropped; null when there is nothing to write. */
    fun recordHistory(raw: String, today: Long, phrases: List<String>): String? {
        if (phrases.isEmpty()) return null
        val existing = raw
            .lineSequence()
            .mapNotNull { line ->
                val sep = line.indexOf('\t')
                if (sep <= 0) return@mapNotNull null
                val day = line.substring(0, sep).toLongOrNull() ?: return@mapNotNull null
                val phrase = line.substring(sep + 1).trim()
                if (phrase.isEmpty() || today - day >= HISTORY_DAYS) null else day to phrase
            }
            .toMutableList()
        for (phrase in phrases) {
            existing += today to phrase
        }
        return existing
            .distinctBy { (_, p) -> HomeGreetingPrompt.normalizePhrase(p) }
            .takeLast(MAX_HISTORY_ITEMS)
            .joinToString("\n") { (d, p) -> "$d\t$p" }
    }

    /**
     * An album's name as a cue: without Apple Music's " - Single" / " - EP" ([provider] applemusic), as every list
     * shows it. The suffix alone pushed a line past [HomeGreetingPrompt.MAX_ZH_WIDTH]. Other services' names stay.
     */
    fun cueAlbumName(album: String, provider: String): String =
        if (provider == SyncProviders.APPLE_MUSIC) {
            YoinReleaseMarks.nameWithoutKindSuffix(album, YoinReleaseMarks.appleMusicReleaseType(album, null, null))
        } else {
            album
        }

    /**
     * The three cues from local history: [recent] newest first (up to [RECENT_HISTORY_LIMIT]), [rediscover] the
     * rated / noted songs unplayed for [REDISCOVER_AGE_MS] (best rated first, then longest unplayed), [albums]
     * newest last play first. [albums] is read only when no Rediscover song gives an evening cue, so a caller
     * may pass the query lazily ([pickCuesNeedsAlbums]).
     */
    fun pickCues(
        recent: List<CuePlay>,
        rediscover: List<HomeGreetingPrompt.RecentPlay>,
        albums: List<CueAlbum>,
        now: Long,
    ): HomeGreetingPrompt.SlotCues {
        val morning = recent.firstNotNullOfOrNull { row ->
            HomeGreetingPrompt.RecentPlay(row.artist, row.album).clean()
        }
        val usedArtists = HashSet<String>()
        morning?.let { usedArtists += it.artist.lowercase() }

        // Afternoon cue: most-played artist/album over the last 7 days, distinct from morning.
        val weekCutoff = now - SEVEN_DAYS_MS
        val afternoon = recent.filter { it.playedAt >= weekCutoff }
            .mapNotNull { row -> HomeGreetingPrompt.RecentPlay(row.artist, row.album).clean() }
            .filter { it.artist.lowercase() !in usedArtists }
            .groupBy { it.artist.lowercase() }
            .values
            .maxByOrNull { it.size }
            ?.firstOrNull()
            ?: recent
                .mapNotNull { row -> HomeGreetingPrompt.RecentPlay(row.artist, row.album).clean() }
                .firstOrNull { it.artist.lowercase() !in usedArtists }
        afternoon?.let { usedArtists += it.artist.lowercase() }

        // Evening cue: a rated/noted Rediscover track unplayed for 14+ days, or an older played album.
        val evening = rediscoverCue(rediscover, usedArtists) ?: albums
            .filter { it.lastPlayedAt <= now - OLDER_ALBUM_AGE_MS }
            .mapNotNull { agg -> HomeGreetingPrompt.RecentPlay(agg.artist, agg.album).clean() }
            .firstOrNull { it.artist.lowercase() !in usedArtists }

        return HomeGreetingPrompt.SlotCues(morning = morning, afternoon = afternoon, evening = evening)
    }

    /** True when [pickCues] would read its albums (no Rediscover song gives the evening cue). */
    fun pickCuesNeedsAlbums(recent: List<CuePlay>, rediscover: List<HomeGreetingPrompt.RecentPlay>, now: Long): Boolean =
        pickCues(recent, rediscover, emptyList(), now).evening == null

    private fun rediscoverCue(
        rediscover: List<HomeGreetingPrompt.RecentPlay>,
        usedArtists: Set<String>,
    ): HomeGreetingPrompt.RecentPlay? = rediscover
        .mapNotNull(HomeGreetingPrompt.RecentPlay::clean)
        .firstOrNull { it.artist.lowercase() !in usedArtists }
}
