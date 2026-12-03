package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme

/*
 * The About / Notes spine (owner 2026-12-03): on the two-column player the lyrics keep the right
 * column, and About and Notes move into a box between the cover and the controls. Closed, the box is
 * a slim strip that reads like a book's spine, the two names side by side with the note count; open,
 * the strip turns into two tabs over the page, and the cover gives up the height the page takes.
 * The host owns the open progress (one spring for the box, the cover and the strip).
 */

/** Whether [page] opens the spine: Lyrics is the closed spine (the lyrics are always on the right). */
internal val NowPlayingDetailPage.opensSpine: Boolean
    get() = this != NowPlayingDetailPage.Lyrics

/**
 * The spine's box, [open] 0 (the strip) … 1 (the tabs over the page), read in the draw phase.
 * [page] is the model's page: About or Note shows that tab, Lyrics closes the box. [onSelect] gets
 * the tab tapped, or Lyrics to close; [content] draws About or Notes. The caller sizes the box: the
 * strip is the top [SpineStrip] of it.
 */
@Composable
internal fun AboutNoteSpine(
    page: NowPlayingDetailPage,
    noteCount: Int,
    open: () -> Float,
    onSelect: (NowPlayingDetailPage) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (NowPlayingDetailPage) -> Unit,
) {
    val haptics = rememberYoinHaptics()
    // The tab the box shows: the open one, else the last one opened (it stays drawn as the box closes).
    var lastOpen by remember { mutableStateOf(NowPlayingDetailPage.About) }
    SideEffect { if (page.opensSpine) lastOpen = page }
    val shown = if (page.opensSpine) page else lastOpen
    val indicator by animateFloatAsState(
        targetValue = if (shown == NowPlayingDetailPage.Note) 1f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "spineTabIndicator",
    )
    val colors = MaterialTheme.colorScheme
    val wash = colors.onSurface.copy(alpha = NeutralTabAlpha)
    val chosen = colors.primary
    val showsPage by remember { derivedStateOf { open() > 0.01f } }
    val select: (NowPlayingDetailPage) -> Unit = { tapped ->
        haptics.performSegmentTick()
        onSelect(if (page == tapped) NowPlayingDetailPage.Lyrics else tapped)
    }
    Column(
        modifier = modifier
            .clip(SpineShape)
            .background(wash)
            .testTag(AboutNoteSpineTag),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(SpineStrip)
                // The chosen tab's pill, sliding between the halves; it rises with the box.
                .drawBehind {
                    val reveal = open().coerceIn(0f, 1f)
                    if (reveal <= 0f) return@drawBehind
                    val inset = SpineTabInset.toPx()
                    val half = (size.width - SpineToggleWidth.toPx()) / 2f
                    val pill = Size(half - inset * 2, size.height - inset * 2)
                    drawRoundRect(
                        color = chosen.copy(alpha = chosen.alpha * reveal),
                        topLeft = Offset(inset + half * indicator, inset),
                        size = pill,
                        cornerRadius = CornerRadius(pill.height / 2f),
                    )
                },
        ) {
            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                SpineTab(
                    label = stringResource(R.string.np_text_tab_about),
                    count = null,
                    chosen = shown == NowPlayingDetailPage.About,
                    open = open,
                    selected = page == NowPlayingDetailPage.About,
                    onClick = { select(NowPlayingDetailPage.About) },
                    modifier = Modifier.weight(1f),
                )
                // The spine's rule between the two names; the tabs need none.
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(SpineRuleHeight)
                        .graphicsLayer { alpha = 1f - open().coerceIn(0f, 1f) }
                        .background(colors.onSurface.copy(alpha = SpineRuleAlpha)),
                )
                SpineTab(
                    label = stringResource(R.string.np_text_tab_note),
                    count = noteCount.takeIf { it > 0 },
                    chosen = shown == NowPlayingDetailPage.Note,
                    open = open,
                    selected = page == NowPlayingDetailPage.Note,
                    onClick = { select(NowPlayingDetailPage.Note) },
                    modifier = Modifier.weight(1f),
                )
                val toggleLabel = stringResource(
                    if (page.opensSpine) R.string.np_spine_box_cd_close else R.string.np_spine_box_cd_open,
                )
                Box(
                    modifier = Modifier
                        .width(SpineToggleWidth)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = toggleLabel,
                            role = Role.Button,
                        ) {
                            haptics.performSegmentTick()
                            onSelect(if (page.opensSpine) NowPlayingDetailPage.Lyrics else lastOpen)
                        }
                        .handPointer()
                        .testTag(AboutNoteSpineToggleTag),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YoinSymbols.ChevronUp,
                        contentDescription = toggleLabel,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = 180f * open().coerceIn(0f, 1f) },
                    )
                }
            }
        }
        if (showsPage || page.opensSpine) {
            AnimatedContent(
                targetState = shown,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "spinePage",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .graphicsLayer { alpha = open().coerceIn(0f, 1f) },
            ) { tab ->
                content(tab)
            }
        }
    }
}

/**
 * One name on the spine: a quiet label (and the count) while closed; open, the [chosen] one sits in
 * its pill in the pill's ink. [open] is read in the draw phase.
 */
@Composable
private fun SpineTab(
    label: String,
    count: Int?,
    chosen: Boolean,
    open: () -> Float,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface
    val onChosen = colors.onPrimary
    val ink0 = ink.copy(alpha = SpineLabelAlpha)
    val labelColor = ColorProducer {
        val reveal = open().coerceIn(0f, 1f)
        if (chosen) lerp(ink0, onChosen, reveal) else lerp(ink0, ink.copy(alpha = UnselectedTextTabAlpha), reveal)
    }
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
            .handPointer()
            .testTag(AboutNoteSpineTabTag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (chosen && selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count != null) {
            Spacer(modifier = Modifier.width(6.dp))
            BasicText(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = ColorProducer { labelColor().let { it.copy(alpha = it.alpha * SpineCountAlpha) } },
                maxLines = 1,
            )
        }
    }
}

private val SpineShape = RoundedCornerShape(SpineStrip / 2)
private val SpineTabInset = 4.dp
private val SpineToggleWidth: Dp = 48.dp
private val SpineRuleHeight = 16.dp
private const val SpineRuleAlpha = 0.24f
private const val SpineLabelAlpha = 0.82f
private const val SpineCountAlpha = 0.62f

/** The side padding of the page inside the open box. */
internal val SpinePageInset = 16.dp

/** Test tags of the spine's box, its two tabs and its open / close chevron. */
internal const val AboutNoteSpineTag = "np_about_note_spine"
internal const val AboutNoteSpineTabTag = "np_about_note_spine_tab"
internal const val AboutNoteSpineToggleTag = "np_about_note_spine_toggle"

@Preview(name = "About / Notes spine · closed", widthDp = 380, heightDp = 64)
@Composable
private fun AboutNoteSpineClosedPreview() {
    YoinTheme {
        AboutNoteSpine(
            page = NowPlayingDetailPage.Lyrics,
            noteCount = 3,
            open = { 0f },
            onSelect = {},
            modifier = Modifier.padding(8.dp).height(SpineStrip),
        ) {}
    }
}

@Preview(name = "About / Notes spine · open on Notes", widthDp = 380, heightDp = 280)
@Composable
private fun AboutNoteSpineOpenPreview() {
    YoinTheme {
        AboutNoteSpine(
            page = NowPlayingDetailPage.Note,
            noteCount = 3,
            open = { 1f },
            onSelect = {},
            modifier = Modifier.padding(8.dp).fillMaxSize(),
        ) { tab ->
            Text(text = tab.name, modifier = Modifier.padding(SpinePageInset))
        }
    }
}
