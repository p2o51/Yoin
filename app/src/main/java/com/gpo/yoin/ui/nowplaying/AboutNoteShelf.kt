package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/*
 * The About / Notes shelf (owner 2026-12-03): on the two-column player the lyrics keep the right
 * column, and About and Notes wait in the room between the controls and the title as one slim row
 * read like a book's spine — "ABOUT · NOTE 3", left-aligned, a chevron at its end. Either word opens
 * the phone's expanded page for it over the left column; the rest of the row opens About.
 */

/** Whether [this] page opens over the left column (About, Notes); Lyrics stays on the right. */
internal val NowPlayingDetailPage.opensSpine: Boolean
    get() = this != NowPlayingDetailPage.Lyrics

/** The spine: one [ShelfStrip]-tall row; [noteCount] follows Note; [onOpen] gets About or Note. */
@Composable
internal fun AboutNoteShelf(
    noteCount: Int,
    onOpen: (NowPlayingDetailPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val open: (NowPlayingDetailPage) -> Unit = { page ->
        haptics.performSegmentTick()
        onOpen(page)
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val aboutLabel = stringResource(R.string.np_text_tab_about)
    Row(
        modifier = modifier
            .clip(SpineShape)
            .background(ink.copy(alpha = SpineWashAlpha))
            .border(1.dp, ink.copy(alpha = SpineHairlineAlpha), SpineShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                onClickLabel = aboutLabel,
                role = Role.Button,
            ) { open(NowPlayingDetailPage.About) }
            .handPointer()
            .padding(start = 8.dp, end = 12.dp)
            .testTag(AboutNoteShelfTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpineWord(aboutLabel, count = null) { open(NowPlayingDetailPage.About) }
        Text(
            text = "·",
            style = MaterialTheme.typography.labelMedium,
            color = ink.copy(alpha = SpineCountAlpha),
        )
        SpineWord(stringResource(R.string.np_text_tab_note), count = noteCount.takeIf { it > 0 }) {
            open(NowPlayingDetailPage.Note)
        }
        Spacer(modifier = Modifier.weight(1f))
        Icon(
            imageVector = YoinSymbols.ChevronUp,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** One word on the spine, small and letter-spaced, the row's full height its touch target. */
@Composable
private fun SpineWord(label: String, count: Int?, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false),
                role = Role.Button,
                onClick = onClick,
            )
            .handPointer()
            .padding(horizontal = 8.dp)
            .testTag(AboutNoteShelfTabTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = SpineLetterSpacing,
            ),
            color = ink.copy(alpha = SpineLabelAlpha),
            maxLines = 1,
        )
        if (count != null) {
            Box(modifier = Modifier.width(5.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = ink.copy(alpha = SpineCountAlpha),
                maxLines = 1,
            )
        }
    }
}

private val SpineShape = RoundedCornerShape(12.dp)
private val SpineLetterSpacing = 1.6.sp
private const val SpineWashAlpha = 0.04f
private const val SpineHairlineAlpha = 0.12f
private const val SpineLabelAlpha = 0.78f
private const val SpineCountAlpha = 0.55f

/** Test tags of the spine and of its two words. */
internal const val AboutNoteShelfTag = "np_about_note_shelf"
internal const val AboutNoteShelfTabTag = "np_about_note_shelf_tab"
