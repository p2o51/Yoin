package com.gpo.yoin.ui.nowplaying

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/*
 * The About / Notes shelf (owner 2026-12-03): on the two-column player the lyrics keep the right
 * column, and About and Notes wait in the room between the controls and the title. Short of room
 * the shelf is a slim spine with the two names; with room it is two tiles that show what is inside.
 * Either one opens the phone's expanded page for it over the left column.
 */

/** Whether [this] page opens over the left column (About, Notes); Lyrics stays on the right. */
internal val NowPlayingDetailPage.opensSpine: Boolean
    get() = this != NowPlayingDetailPage.Lyrics

/**
 * The shelf: two [tiles] or the slim spine. [spineItems] are the song's credits and facts (the About
 * tile reads the first of them), [notes] the listener's notes for it; [onOpen] gets About or Note.
 */
@Composable
internal fun AboutNoteShelf(
    tiles: Boolean,
    state: NowPlayingUiState.Playing,
    spineItems: List<SpineItem>,
    notes: List<SongNote>,
    onOpen: (NowPlayingDetailPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val open: (NowPlayingDetailPage) -> Unit = { page ->
        haptics.performSegmentTick()
        onOpen(page)
    }
    val aboutLabel = stringResource(R.string.np_text_tab_about)
    val noteLabel = stringResource(R.string.np_text_tab_note)
    val noteCount = notes.size.takeIf { it > 0 }
    if (!tiles) {
        Row(
            modifier = modifier
                .clip(ShelfShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = NeutralTabAlpha))
                .testTag(AboutNoteShelfTag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SpineName(aboutLabel, null, onClick = { open(NowPlayingDetailPage.About) }, modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(SpineRuleHeight)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = SpineRuleAlpha)),
            )
            SpineName(noteLabel, noteCount, onClick = { open(NowPlayingDetailPage.Note) }, modifier = Modifier.weight(1f))
        }
        return
    }
    val aboutPeek = remember(spineItems) {
        spineItems.take(PeekLines).joinToString("\n") { item ->
            if (item.label.isEmpty()) item.value else "${item.label}  ${item.value}"
        }
    }
    val emptyNotes = stringResource(R.string.np_note_empty)
    val notePeek = remember(notes, emptyNotes) {
        notes.maxByOrNull { it.updatedAt }
            ?.let { NoteMarkup.plainText(it.content, " ").trim() }
            ?.takeIf { it.isNotEmpty() }
            ?: emptyNotes
    }
    Row(
        modifier = modifier.testTag(AboutNoteShelfTag),
        horizontalArrangement = Arrangement.spacedBy(TileGap),
    ) {
        ShelfTile(aboutLabel, null, aboutPeek, onClick = { open(NowPlayingDetailPage.About) }, modifier = Modifier.weight(1f))
        ShelfTile(noteLabel, noteCount, notePeek, onClick = { open(NowPlayingDetailPage.Note) }, modifier = Modifier.weight(1f))
    }
}

/** One name on the slim spine, the whole half its touch target. */
@Composable
private fun SpineName(label: String, count: Int?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                role = Role.Button,
                onClick = onClick,
            )
            .handPointer()
            .testTag(AboutNoteShelfTabTag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = SpineLabelAlpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (count != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = SpineCountAlpha),
                maxLines = 1,
            )
        }
    }
}

/** One tile: the page's name (and count), then what it holds, as many lines as fit. */
@Composable
private fun ShelfTile(label: String, count: Int?, peek: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(TileShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = NeutralTabAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                role = Role.Button,
                onClick = onClick,
            )
            .handPointer()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(AboutNoteShelfTabTag),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (count != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = SpineCountAlpha),
                    maxLines = 1,
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = peek,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private val ShelfShape = RoundedCornerShape(ShelfStrip / 2)
private val TileShape = RoundedCornerShape(20.dp)
private val TileGap = 8.dp
private val SpineRuleHeight = 16.dp
private const val SpineRuleAlpha = 0.24f
private const val SpineLabelAlpha = 0.82f
private const val SpineCountAlpha = 0.62f
private const val PeekLines = 4

/** Test tags of the shelf and of each of its two names / tiles. */
internal const val AboutNoteShelfTag = "np_about_note_shelf"
internal const val AboutNoteShelfTabTag = "np_about_note_shelf_tab"
