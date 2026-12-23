package com.gpo.yoin.ui.landing

import com.gpo.yoin.ui.component.ReorderColumn
import com.gpo.yoin.ui.component.ReorderSegment
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.HomeLayout
import com.gpo.yoin.ui.home.HomeSection
import com.gpo.yoin.ui.home.HomeSectionState
import com.gpo.yoin.ui.home.supportingRes
import com.gpo.yoin.ui.home.titleRes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * The Home step: every section of Home's catalog, on/off and in order. Drag a row by its handle (or long-press
 * it) to move it. The same haptics as Home's edit mode (haptic-feedback.md §F): lift = DRAG_START, every slot
 * passed = SEGMENT_TICK, a drop that changed the order = CONFIRM; the switches = TOGGLE_ON / OFF. Row counts stay
 * with Home's edit mode — one line below says so.
 */
@Composable
internal fun HomeSectionsScene(
    layout: HomeLayout,
    onEnabled: (HomeSection, Boolean) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    // Sections this device can't fill (「歌词一句」 without Gemini Nano): left out of the list, kept in the layout.
    hidden: Set<HomeSection> = emptySet(),
) {
    val shown = remember(layout.sections, hidden) { layout.sections.filter { it.section !in hidden } }
    LandingSceneColumn {
        SectionList(shown, onEnabled) { from, to ->
            // The shown list's indices, onto the full list.
            val fullFrom = layout.sections.indexOf(shown.getOrNull(from) ?: return@SectionList)
            val fullTo = layout.sections.indexOf(shown.getOrNull(to) ?: return@SectionList)
            onMove(fullFrom, fullTo)
        }
        Text(
            text = stringResource(R.string.landing_home_rows_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp),
        )
    }
}

@Composable
private fun SectionList(
    sections: List<HomeSectionState>,
    onEnabled: (HomeSection, Boolean) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    val haptics = rememberYoinHaptics()
    ReorderColumn(keys = sections.map { it.section }, onMove = onMove) { index, lifted, modifier, handleModifier ->
        val state = sections[index]
        SectionRow(
            state = state,
            first = index == 0,
            last = index == sections.lastIndex,
            lifted = lifted,
            modifier = modifier,
            handleModifier = handleModifier,
            onEnabled = { on ->
                haptics.performToggle(on)
                onEnabled(state.section, on)
            },
        )
    }
}

@Composable
private fun SectionRow(
    state: HomeSectionState,
    first: Boolean,
    last: Boolean,
    lifted: Boolean,
    modifier: Modifier,
    handleModifier: Modifier,
    onEnabled: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dim by animateFloatAsState(if (state.enabled) 1f else 0.5f, YoinMotion.defaultEffectsSpec(), label = "rowDim")
    val title = stringResource(state.section.titleRes)
    ReorderSegment(first = first, last = last, lifted = lifted, modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 2.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Box(
                modifier = handleModifier
                    .size(width = 36.dp, height = 44.dp)
                    .semantics { },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YoinSymbols.DragHandle,
                    contentDescription = stringResource(R.string.landing_home_drag, title),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            SectionGlyph(state.section, scheme.primary, Modifier.graphicsLayer { alpha = dim })
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 10.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface.copy(alpha = dim),
                )
                Text(
                    text = stringResource(state.section.supportingRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.enabled, onCheckedChange = onEnabled, modifier = Modifier.handPointer())
        }
    }
}

/** A 36dp sketch of the section's layout on Home, in the primary colour. */
@Composable
private fun SectionGlyph(section: HomeSection, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(36.dp)) {
        val u = size.width / 36f
        fun box(x: Float, y: Float, w: Float, h: Float, a: Float, r: Float = 2.5f) =
            drawRoundRect(color.copy(alpha = a), Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
        fun dot(x: Float, y: Float, r: Float, a: Float) = drawCircle(color.copy(alpha = a), r * u, Offset(x * u, y * u))
        when (section) {
            HomeSection.Activities -> {
                box(4f, 6f, 16f, 24f, 1f, 3f); box(22f, 6f, 10f, 11f, 0.55f, 3f); box(22f, 19f, 10f, 11f, 0.3f, 3f)
            }
            HomeSection.JumpBackIn -> for (c in 0..2) for (r in 0..1) box(4f + c * 10f, 8f + r * 10f, 8f, 8f, if (r == 0) 0.9f else 0.45f, 2f)
            HomeSection.RecentlyAdded -> {
                for (c in 0..2) box(3f + c * 10.5f, 12f, 9f, 9f, 0.9f - c * 0.25f, 2f)
                box(3f, 24f, 14f, 2.5f, 0.35f, 1.2f)
            }
            HomeSection.Rediscover -> {
                // 回响 (this slot since 2026-11-30): the day's big card, the row under it.
                box(4f, 6f, 26f, 13f, 0.9f, 3f)
                for (c in 0..2) box(4f + c * 9.5f, 22f, 7f, 7f, 0.55f - c * 0.12f, 2f)
            }
            HomeSection.RecentlyPlayed -> {
                for (c in 0..2) dot(8.5f + c * 9.5f, 17f, 4.3f, 0.9f - c * 0.25f)
                box(6f, 25f, 22f, 2.4f, 0.35f, 1.2f)
            }
            HomeSection.YourPlaylists -> for (r in 0..2) {
                box(5f, 8f + r * 7.5f, 6f, 6f, 0.9f - r * 0.2f, 1.5f)
                box(14f, 9.8f + r * 7.5f, 16f - r * 3f, 2.4f, 0.4f, 1.2f)
            }
            HomeSection.OtherProfiles -> {
                box(4f, 10f, 12f, 12f, 0.9f, 3f); box(19f, 10f, 12f, 12f, 0.55f, 3f)
                box(4f, 25f, 8f, 2.4f, 0.35f, 1.2f); box(19f, 25f, 8f, 2.4f, 0.35f, 1.2f)
            }
            HomeSection.LyricHighlight -> {
                dot(10f, 17f, 6f, 0.9f)
                box(19f, 11f, 12f, 2.6f, 0.55f, 1.2f); box(19f, 16f, 10f, 2.6f, 0.55f, 1.2f)
                box(19f, 22f, 7f, 2.2f, 0.3f, 1.2f)
            }
            HomeSection.MemoryGrid -> for (c in 0 until 4) for (r in 0 until 3) {
                box(4f + c * 7.4f, 8f + r * 7.4f, 5.6f, 5.6f, 0.9f - (c + r) * 0.1f, 1.4f)
            }
            HomeSection.MadeForYou -> for (c in 0..2) {
                box(3f + c * 10.5f, 10f, 9f, 9f, 0.9f - c * 0.25f, 2f)
                box(3f + c * 10.5f, 22f, 7f, 2.4f, 0.35f, 1.2f)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeSectionsScenePreview() {
    YoinTheme {
        HomeSectionsScene(layout = HomeLayout.Default, onEnabled = { _, _ -> }, onMove = { _, _ -> })
    }
}
