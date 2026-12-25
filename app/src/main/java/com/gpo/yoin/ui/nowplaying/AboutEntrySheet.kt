package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.aiString
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.hidePaced
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString
import com.gpo.yoin.ui.detail.TrackMenuGroup
import com.gpo.yoin.ui.detail.TrackMenuRowItem
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/*
 * Now Playing's About rows answer a long-press (owner-approved prototype v3, 2026-11-02): a sheet in the
 * song menu's style offers the row in the scrapbook, where it can be edited, and a fresh answer from Gemini
 * for a row that may have gone out of date (undoable from the snackbar).
 */

/** What a long-pressed About row can do; Now Playing's host provides it. */
@Stable
internal class AboutEntryActions(
    /** The rows Gemini is writing again right now. */
    val regenerating: StateFlow<Set<AlbumScrapbookAboutRef>>,
    /** Whether the song on show has an album page to open (its scrapbook is there). */
    val canManage: () -> Boolean,
    val onManage: (SongAboutEntry) -> Unit,
    val onRegenerate: (SongAboutEntry) -> Unit,
    /** Opens the share sheet on 关于 with this row's paragraph (null: no Share row). */
    val onShare: ((SongAboutEntry) -> Unit)? = null,
)

/** Null in previews and harnesses: the rows then have no long-press. */
internal val LocalAboutEntryActions = staticCompositionLocalOf<AboutEntryActions?> { null }

private data class AboutEntryAction(val label: String, val icon: ImageVector, val run: () -> Unit)

/**
 * The long-pressed row's sheet: its heading and the start of its text, then Manage in Scrapbook (when the
 * song has an album page), Regenerate with Gemini (not for the listener's own entry) and Share as image
 * (owner 2026-11-25; not for the listener's own entry either — About's image carries only the AI's words).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutEntrySheet(
    entry: SongAboutEntry,
    label: String,
    actions: AboutEntryActions,
    onDismissRequest: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close: () -> Unit = {
        scope.launch { sheetState.hidePaced() }.invokeOnCompletion {
            if (!sheetState.isVisible) onDismissRequest()
        }
    }
    val rows = listOfNotNull(
        AboutEntryAction(stringResource(R.string.np_about_manage), YoinSymbols.Note) {
            actions.onManage(entry)
        }.takeIf { actions.canManage() },
        AboutEntryAction(aiString(R.string.ai_regenerate_with), YoinSymbols.Sparkle) {
            actions.onRegenerate(entry)
        }.takeIf { entry.kind != SongAboutEntry.KIND_OWN },
        actions.onShare?.let { share ->
            AboutEntryAction(stringResource(R.string.np_share_sheet_title), YoinSymbols.Share) { share(entry) }
        }?.takeIf { entry.kind != SongAboutEntry.KIND_OWN },
    )
    YoinModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp + navBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 4.dp)) {
                // The sheet's title scrolls rather than ending in "…" (YOI-71).
                MarqueeText(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                )
                Text(
                    text = markdownBoldAnnotatedString(entry.answerText),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (rows.isNotEmpty()) {
                TrackMenuGroup(count = rows.size) { index, shape ->
                    val row = rows[index]
                    TrackMenuRowItem(
                        label = row.label,
                        icon = row.icon,
                        shape = shape,
                        onClick = {
                            haptics.performContextClick()
                            row.run()
                            close()
                        },
                    )
                }
            }
        }
    }
}
