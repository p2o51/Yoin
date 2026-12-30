package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.noRippleClickable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/* The Inbox's days: its pieces by the day they came, and how a day and a picture are named. */

/** A day's pieces under its header: [key] the day (epoch day), newest day first, the list's order kept within. */
internal data class InboxDay(val key: Long, val rows: List<InboxRowUi>)

/** [rows] (newest first) grouped by the day they were listed, in [zone]. */
internal fun inboxDays(rows: List<InboxRowUi>, zone: ZoneId = ZoneId.systemDefault()): List<InboxDay> {
    val days = LinkedHashMap<Long, MutableList<InboxRowUi>>()
    rows.forEach { row ->
        val day = Instant.ofEpochMilli(row.listedAt).atZone(zone).toLocalDate().toEpochDay()
        days.getOrPut(day) { mutableListOf() } += row
    }
    return days.map { (key, list) -> InboxDay(key, list) }
}

/** 今天, 昨天, else the date as the locale writes it short ("12月14日", "Dec 14"). */
@Composable
internal fun dayLabel(day: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
    return when (day) {
        today -> stringResource(R.string.inbox_day_today)
        today - 1 -> stringResource(R.string.inbox_day_yesterday)
        else -> {
            val date = LocalDate.ofEpochDay(day)
            val locale = LocalLocale.current.platformLocale
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(
                locale,
                if (date.year == LocalDate.ofEpochDay(today).year) "MMMd" else "yMMMd",
            )
            runCatching { DateTimeFormatter.ofPattern(pattern, locale).format(date) }
                .getOrElse { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date) }
        }
    }
}

/** A quiet press: the piece squeezes a little, no ripple, no shadow. */
internal fun Modifier.squeezeClick(label: String? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    this
        .elasticPress(source)
        .noRippleClickable(source, onClickLabel = label, onClick = onClick)
}

/** "微博截图", "截图", "照片"; of several, how many ("3 张图片"). */
@Composable
internal fun imageName(image: InboxImageUi): String = when {
    image.count > 1 -> pluralStringResource(R.plurals.inbox_image_pictures, image.count, image.count)
    image.screenshot && image.appName != null -> stringResource(R.string.inbox_image_screenshot_from, image.appName)
    image.screenshot -> stringResource(R.string.inbox_image_screenshot)
    image.appName != null -> image.appName
    else -> stringResource(R.string.inbox_image_photo)
}
