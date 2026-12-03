package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/*
 * The About / Notes shelf (owner 2026-12-03): on the two-column player the lyrics keep the right
 * column, and About and Notes wait in the room between the controls and the title. Short of room it
 * is the spine laid flat — About's facts one at a time, as on a Fold's outer screen beside the cover
 * — and a tap opens About; with room, the About and Note tabs show under it. Either opens the phone's
 * expanded page over the left column (Notes is also the top bar's Write icon).
 */

/** Whether [this] page opens over the left column (About, Notes); Lyrics stays on the right. */
internal val NowPlayingDetailPage.opensSpine: Boolean
    get() = this != NowPlayingDetailPage.Lyrics

/**
 * The shelf, [length] wide: the flat spine of [items] (restarting on [songKey]) and, with [tabs], the
 * About and Note tabs under it. [onOpen] gets About or Note.
 */
@Composable
internal fun AboutNoteShelf(
    items: List<SpineItem>,
    songKey: String,
    length: Dp,
    tabs: Boolean,
    onOpen: (NowPlayingDetailPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val aboutLabel = stringResource(R.string.np_text_tab_about)
    Column(modifier = modifier.testTag(AboutNoteShelfTag)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ShelfStrip)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = aboutLabel,
                    role = Role.Button,
                ) {
                    haptics.performSegmentTick()
                    onOpen(NowPlayingDetailPage.About)
                }
                .handPointer()
                .testTag(AboutNoteShelfSpineTag),
        ) {
            NowPlayingSpine(
                items = items,
                songKey = songKey,
                length = length,
                thickness = ShelfStrip,
                horizontal = true,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (tabs) {
            Spacer(modifier = Modifier.height(ShelfTabsGap))
            // The expanded page's own tabs, none chosen yet: the page opens on the one tapped.
            FullscreenTabGroup(
                selected = NowPlayingDetailPage.Lyrics,
                onSelect = onOpen,
                pages = ShelfPages,
                modifier = Modifier.testTag(AboutNoteShelfTabsTag),
            )
        }
    }
}

private val ShelfPages = listOf(NowPlayingDetailPage.About, NowPlayingDetailPage.Note)

/** Test tags of the shelf, its flat spine and its tabs. */
internal const val AboutNoteShelfTag = "np_about_note_shelf"
internal const val AboutNoteShelfSpineTag = "np_about_note_shelf_spine"
internal const val AboutNoteShelfTabsTag = "np_about_note_shelf_tabs"
