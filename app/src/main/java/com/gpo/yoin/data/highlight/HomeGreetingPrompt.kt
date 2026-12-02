package com.gpo.yoin.data.highlight

import com.gpo.yoin.shared.ondevice.HomeGreetingPrompt
import java.time.DayOfWeek
import java.time.Month

/**
 * Android `java.time` overloads and typealiases for `:shared`'s [HomeGreetingPrompt]
 * (`com.gpo.yoin.shared.ondevice`), adapting [DayOfWeek] / [Month] to ISO day and month numbers.
 */

typealias HomeGreetingSlot = com.gpo.yoin.shared.ondevice.HomeGreetingSlot
typealias DailyHomeGreetings = com.gpo.yoin.shared.ondevice.DailyHomeGreetings

fun HomeGreetingPrompt.userPrompt(
    cues: HomeGreetingPrompt.SlotCues,
    dayOfWeek: DayOfWeek,
    month: Month? = null,
    localeTag: String,
    avoidRecent: Collection<String> = emptyList(),
): String = userPrompt(cues, dayOfWeek.value, month?.value, localeTag, avoidRecent)

fun HomeGreetingPrompt.userPrompt(
    recentPlays: List<HomeGreetingPrompt.RecentPlay>,
    dayOfWeek: DayOfWeek,
    month: Month? = null,
    localeTag: String,
): String = userPrompt(recentPlays, dayOfWeek.value, month?.value, localeTag)

fun HomeGreetingPrompt.buildPrompt(
    cues: HomeGreetingPrompt.SlotCues,
    dayOfWeek: DayOfWeek,
    month: Month? = null,
    localeTag: String,
    avoidRecent: Collection<String> = emptyList(),
): String = buildPrompt(cues, dayOfWeek.value, month?.value, localeTag, avoidRecent)

fun HomeGreetingPrompt.buildPrompt(
    recentArtists: List<String>,
    dayOfWeek: DayOfWeek,
    localeTag: String,
    month: Month? = null,
): String = buildPrompt(recentArtists, dayOfWeek.value, localeTag, month?.value)
