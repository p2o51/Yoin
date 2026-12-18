package com.gpo.yoin.desktop.pages

import androidx.compose.runtime.Composable
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.time_days_ago
import com.gpo.yoin.desktop.res.time_hours_ago
import com.gpo.yoin.desktop.res.time_just_now
import com.gpo.yoin.desktop.res.time_minutes_ago
import com.gpo.yoin.desktop.res.time_weeks_ago
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.jetbrains.compose.resources.stringResource

/** "Just now", "12 min ago", "17h ago", "3d ago", "2w ago", then a short date. */
@Composable
fun timeAgo(atMs: Long?, nowMs: Long = System.currentTimeMillis()): String? {
    if (atMs == null || atMs <= 0) return null
    val m = (nowMs - atMs) / 60_000
    return when {
        m < 1 -> stringResource(Res.string.time_just_now)
        m < 60 -> stringResource(Res.string.time_minutes_ago, m.toInt())
        m < 60 * 24 -> stringResource(Res.string.time_hours_ago, (m / 60).toInt())
        m < 60 * 24 * 7 -> stringResource(Res.string.time_days_ago, (m / 1440).toInt())
        m < 60 * 24 * 35 -> stringResource(Res.string.time_weeks_ago, (m / 10080).toInt())
        else -> shortDate(atMs)
    }
}

fun shortDate(ms: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

/** Mmm d (12月17日 in Chinese: "MMM d" would give "12月 17"), the Jump Back In date stamp. */
fun monthDay(ms: Long, locale: java.util.Locale = java.util.Locale.getDefault()): String =
    DateTimeFormatter.ofPattern(if (locale.language == "zh") "M月d日" else "MMM d", locale).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

/**
 * A release date as the service gave it (ISO at its precision: "2021-05-03", "2021-05", "2021") in [locale]'s style:
 * "May 3, 2021" / "2021年5月3日", "May 2021" / "2021年5月", "2021". Anything else comes back as it is.
 */
fun releaseDateText(iso: String?, locale: java.util.Locale = java.util.Locale.getDefault()): String? {
    val s = iso?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val zh = locale.language == "zh"
    return runCatching {
        when {
            Regex("""\d{4}-\d{2}-\d{2}.*""").matches(s) ->
                DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(java.time.LocalDate.parse(s.take(10)))
            Regex("""\d{4}-\d{2}""").matches(s) ->
                DateTimeFormatter.ofPattern(if (zh) "y年M月" else "MMMM y", locale).format(java.time.YearMonth.parse(s))
            else -> s
        }
    }.getOrDefault(s)
}
