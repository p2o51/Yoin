package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/*
 * Settings' grouped list, Android's (`ui/settings/SettingsComponents.kt`): a small primary group label 8 dp in from the
 * rows' edge, then the group's rows as segments on surfaceBright — outer corners 20, inner 4, 2 dp apart — each led by
 * a 24 dp line icon in onSurfaceVariant. One container language for the whole page instead of a card per setting.
 */

private val SegmentOuter = 20.dp
private val SegmentInner = 4.dp
private val SegmentGap = 2.dp

/** First / middle / last / only: outer corners round, inner corners tight. */
fun settingsSegmentShape(index: Int, count: Int): Shape {
    val top = if (index == 0) SegmentOuter else SegmentInner
    val bottom = if (index == count - 1) SegmentOuter else SegmentInner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
}

/** Collects a [SettingsGroup]'s rows; each [item] becomes one segment. */
class SettingsGroupScope {
    internal val rows = mutableListOf<@Composable () -> Unit>()

    fun item(content: @Composable () -> Unit) {
        rows += content
    }
}

/** A labelled group of segments ([title] null: the segments alone). */
@Composable
fun SettingsGroup(title: String?, modifier: Modifier = Modifier, content: SettingsGroupScope.() -> Unit) {
    val rows = SettingsGroupScope().apply(content).rows
    if (rows.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title?.let { SettingsGroupLabel(it) }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
            rows.forEachIndexed { i, row ->
                Box(Modifier.fillMaxWidth().clip(settingsSegmentShape(i, rows.size)).background(MaterialTheme.colorScheme.surfaceBright)) { row() }
            }
        }
    }
}

/** The group's label: labelLarge in primary, 8 dp inside the rows' edge (Pixel's settings). */
@Composable
fun SettingsGroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 8.dp).semantics { heading() },
    )
}

/**
 * One row: a line icon (or [leading], e.g. an account's avatar), the title and an optional summary, then [trailing].
 * [onClick]: the whole row is the key (hover and press on the segment). [titleModifier]: e.g. a test tag on the title.
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    summary: String? = null,
    summaryContent: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    titleModifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.desktopClickable(onClick = onClick) else Modifier)
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            leading != null -> leading()
            icon != null -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = titleModifier)
            summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            summaryContent?.invoke()
        }
        if (trailing != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
    }
}

/**
 * A single choice inside a group: its title (with the line icon's inset when [icon] is given), then the chips; [title]
 * null when the group's label already names it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsChoices(title: String?, modifier: Modifier = Modifier, icon: ImageVector? = null, chips: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                icon?.let {
                    Box(Modifier.size(40.dp, 24.dp), contentAlignment = Alignment.Center) {
                        Icon(it, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        FlowRow(
            Modifier.padding(start = if (icon != null && title != null) 52.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { chips() }
    }
}
