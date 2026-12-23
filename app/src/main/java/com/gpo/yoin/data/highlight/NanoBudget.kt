package com.gpo.yoin.data.highlight

/**
 * How much on-device inference the lyric highlights may spend (pure; the state is persisted by
 * [LyricHighlightProcessor]).
 *
 * - At most [DAILY_LIMIT] answers per local day; songs stop at [LYRICS_DAILY_LIMIT], so an account opened late in
 *   the day still gets its Home greetings; the next day's greetings stop at [NEXT_DAY_LIMIT], after today's own.
 *   [PER_VISIT_LIMIT] songs per visit to the app, [GAP_MS] apart.
 * - AICore says BUSY → back off 30 s, 2 min, 10 min (then stays at 10 min) before trying again.
 * - AICore says the app's long-term battery quota is used up → nothing more until the next day.
 */
data class NanoBudget(
    /** The local day ([dayOf]) [usedToday] counts for. */
    val day: Long = 0L,
    val usedToday: Int = 0,
    /** No inference before this time (BUSY backoff). */
    val pausedUntil: Long = 0L,
    /** Consecutive BUSY answers; picks the next backoff. */
    val busyStreak: Int = 0,
    /** The day AICore reported the battery quota exhausted; nothing more that day. */
    val quotaExhaustedDay: Long = -1L,
) {
    fun rolled(today: Long): NanoBudget =
        if (today == day) this else copy(day = today, usedToday = 0, busyStreak = 0)

    /** Whether one more answer may run now. */
    fun allows(now: Long, today: Long): Boolean = allows(now, today, DAILY_LIMIT)

    /** Whether one more song may run now. */
    fun allowsLyrics(now: Long, today: Long): Boolean = allows(now, today, LYRICS_DAILY_LIMIT)

    /** Whether the next day's greetings may be written now. */
    fun allowsNextDay(now: Long, today: Long): Boolean = allows(now, today, NEXT_DAY_LIMIT)

    private fun allows(now: Long, today: Long, limit: Int): Boolean {
        val current = rolled(today)
        return current.quotaExhaustedDay != today &&
            current.usedToday < limit &&
            now >= current.pausedUntil
    }

    fun afterSuccess(today: Long): NanoBudget =
        rolled(today).let { it.copy(usedToday = it.usedToday + 1, busyStreak = 0) }

    fun afterBusy(now: Long, today: Long): NanoBudget {
        val current = rolled(today)
        val wait = BUSY_BACKOFF_MS[current.busyStreak.coerceAtMost(BUSY_BACKOFF_MS.lastIndex)]
        return current.copy(pausedUntil = now + wait, busyStreak = current.busyStreak + 1)
    }

    fun afterQuotaExhausted(today: Long): NanoBudget = rolled(today).copy(quotaExhaustedDay = today)

    companion object {
        const val DAILY_LIMIT = 40

        /** The last answers of the day are kept for the greetings: one for each account Yoin holds. */
        const val LYRICS_DAILY_LIMIT = 35

        /** Writing ahead leaves the very last answers to an account that still has no line today. */
        const val NEXT_DAY_LIMIT = 38
        const val PER_VISIT_LIMIT = 5
        const val GAP_MS = 8_000L
        val BUSY_BACKOFF_MS = longArrayOf(30_000L, 120_000L, 600_000L)

        /** Local calendar day number for [epochMs] at [utcOffsetMs]. */
        fun dayOf(epochMs: Long, utcOffsetMs: Int): Long = Math.floorDiv(epochMs + utcOffsetMs, 86_400_000L)
    }
}
