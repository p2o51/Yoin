package com.gpo.yoin.ui.memories.decks

import android.text.format.DateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * YOI-96: how All Memories cuts the cards into decks (owner, 2026-12-17):
 *  - one deck a month; months with nothing are skipped;
 *  - a month with fewer than [minPerDeck] cards joins the earlier months next to it until the deck has enough
 *    (labelled as a range); one still short at the very end joins the deck before it;
 *  - a month with more than [maxPerMonth] cards is cut into weeks of the month (1–7, 8–14, 15–21, 22–end); a
 *    week short of [minPerDeck] joins the earlier week next to it (or the later one, at the month's start).
 *    A month cut into weeks never takes part in the merging of short months.
 */

/** What a deck covers. */
internal sealed interface MemoryDeckSpan {
    /** One month ([from] == [to]) or a run of months, oldest first. */
    data class Months(val from: YearMonth, val to: YearMonth) : MemoryDeckSpan

    /** Days [firstDay]..[lastDay] of one [month]. */
    data class Days(val month: YearMonth, val firstDay: Int, val lastDay: Int) : MemoryDeckSpan
}

/** One deck: its span and its items, newest first. */
internal data class MemoryDeckGroup<T>(val span: MemoryDeckSpan, val items: List<T>)

internal fun <T> groupMemoryDecks(
    items: List<T>,
    dateOf: (T) -> LocalDate,
    maxPerMonth: Int = 12,
    minPerDeck: Int = 2,
): List<MemoryDeckGroup<T>> {
    val newestFirst = items.sortedByDescending(dateOf)
    val months = newestFirst.groupBy { YearMonth.from(dateOf(it)) }.toSortedMap(reverseOrder())

    // the units: a month, or a month's weeks; only whole months may merge across months
    class Unit(val group: MemoryDeckGroup<T>, val mergeable: Boolean)
    val units = months.flatMap { (month, inMonth) ->
        if (inMonth.size > maxPerMonth) {
            weeks(month, inMonth, dateOf, minPerDeck).map { Unit(it, mergeable = false) }
        } else {
            listOf(Unit(MemoryDeckGroup(MemoryDeckSpan.Months(month, month), inMonth), mergeable = true))
        }
    }

    val out = mutableListOf<Unit>()
    var i = 0
    while (i < units.size) {
        var unit = units[i++]
        if (unit.mergeable) {
            // a short month takes in the earlier months beside it until it has enough
            while (unit.group.items.size < minPerDeck && i < units.size && units[i].mergeable) {
                unit = Unit(join(unit.group, units[i++].group), mergeable = true)
            }
            val before = out.lastOrNull()
            if (unit.group.items.size < minPerDeck && before != null && before.mergeable) {
                out[out.lastIndex] = Unit(join(before.group, unit.group), mergeable = true)
                continue
            }
        }
        out += unit
    }
    return out.map { it.group }
}

/** [newer] and the [older] deck right before it in time, as one deck of months. */
private fun <T> join(newer: MemoryDeckGroup<T>, older: MemoryDeckGroup<T>): MemoryDeckGroup<T> {
    val a = newer.span as MemoryDeckSpan.Months
    val b = older.span as MemoryDeckSpan.Months
    return MemoryDeckGroup(MemoryDeckSpan.Months(from = b.from, to = a.to), newer.items + older.items)
}

private fun <T> weeks(
    month: YearMonth,
    inMonth: List<T>,
    dateOf: (T) -> LocalDate,
    minPerDeck: Int,
): List<MemoryDeckGroup<T>> {
    val last = month.lengthOfMonth()
    fun block(day: Int) = min3((day - 1) / 7)
    // newest week first, each [first, last] day
    val blocks = inMonth.groupBy { block(dateOf(it).dayOfMonth) }.toSortedMap(reverseOrder())
        .map { (b, items) -> Triple(b * 7 + 1, if (b == 3) last else b * 7 + 7, items) }
        .toMutableList()
    var i = 0
    while (i < blocks.size) {
        val (first, lastDay, items) = blocks[i]
        if (items.size < minPerDeck && blocks.size > 1) {
            if (i + 1 < blocks.size) {
                val (eFirst, _, eItems) = blocks[i + 1]
                blocks[i] = Triple(eFirst, lastDay, items + eItems)
                blocks.removeAt(i + 1)
            } else {
                val (_, nLast, nItems) = blocks[i - 1]
                blocks[i - 1] = Triple(first, nLast, nItems + items)
                blocks.removeAt(i)
            }
            continue
        }
        i++
    }
    return blocks.map { (first, lastDay, items) -> MemoryDeckGroup(MemoryDeckSpan.Days(month, first, lastDay), items) }
}

private fun min3(x: Int) = if (x > 3) 3 else x

/** The deck's name, as the owner wrote them: 「12 月」「10–11 月」「2025 年 12 月–2026 年 1 月」「12 月 1–7 日」. */
internal fun memoryDeckLabelZh(span: MemoryDeckSpan, today: LocalDate): String = when (span) {
    is MemoryDeckSpan.Months -> {
        val (a, b) = span.from to span.to
        val year = if (b.year == today.year) "" else "${b.year} 年 " // i18n-allow: zh date label
        when {
            a == b -> "$year${b.monthValue} 月" // i18n-allow: zh date label
            a.year == b.year -> "$year${a.monthValue}–${b.monthValue} 月" // i18n-allow: zh date label
            else -> "${a.year} 年 ${a.monthValue} 月–${b.year} 年 ${b.monthValue} 月" // i18n-allow: zh date label
        }
    }
    is MemoryDeckSpan.Days -> {
        val year = if (span.month.year == today.year) "" else "${span.month.year} 年 " // i18n-allow: zh date label
        val days = if (span.firstDay == span.lastDay) "${span.firstDay}" else "${span.firstDay}–${span.lastDay}"
        "$year${span.month.monthValue} 月 $days 日" // i18n-allow: zh date label
    }
}

/**
 * The deck's name in [locale]: Chinese as the owner wrote them ([memoryDeckLabelZh]); elsewhere the locale's own
 * month names, the year only when it isn't this one: "December", "Oct–Nov", "Jul 2024–Dec 2025", "Sep 22–30".
 */
internal fun memoryDeckLabel(span: MemoryDeckSpan, today: LocalDate, locale: Locale): String {
    if (locale.language == "zh") return memoryDeckLabelZh(span, today)
    fun format(skeleton: String, date: java.time.temporal.TemporalAccessor) =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)
    return when (span) {
        is MemoryDeckSpan.Months -> {
            val (a, b) = span.from to span.to
            val thisYear = b.year == today.year
            when {
                a == b -> format(if (thisYear) "MMMM" else "yMMMM", b)
                a.year == b.year -> {
                    val range = "${format("MMM", a)}–${format("MMM", b)}"
                    if (thisYear) range else "$range ${b.year}"
                }
                else -> "${format("yMMM", a)}–${format("yMMM", b)}"
            }
        }
        is MemoryDeckSpan.Days -> {
            val first = span.month.atDay(span.firstDay)
            val day = format(if (span.month.year == today.year) "MMMd" else "yMMMd", first)
            if (span.firstDay == span.lastDay) day else day.replaceFirst("${span.firstDay}", "${span.firstDay}–${span.lastDay}")
        }
    }
}
