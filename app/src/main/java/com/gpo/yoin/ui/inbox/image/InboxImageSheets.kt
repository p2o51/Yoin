@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.hidePaced
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.InboxTextListActions
import com.gpo.yoin.ui.inbox.InboxTextListContent
import com.gpo.yoin.ui.inbox.InboxTextListDraft
import com.gpo.yoin.ui.library.EntityMenuColumn
import com.gpo.yoin.ui.library.EntityRow
import kotlinx.coroutines.launch

/** A text that came back to the picture, line by line (YOI-226): the page pasted text has, over this one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImageTextSheet(draft: InboxTextListDraft?, actions: InboxImageActions) {
    SheetPresence(draft) { shown ->
        YoinModalBottomSheet(
            onDismissRequest = actions::closeText,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) },
        ) {
            InboxTextListContent(
                draft = shown,
                actions = InboxTextListActions(change = actions::changeText, save = { _, _ -> actions.saveText() }),
                modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp),
            )
        }
    }
}

/** The menu of what stands beside the songs, in the shape every long press has. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImageCopiedMenu(thing: ImageCopiedUi?, rows: List<EntityRow>, remove: EntityRow, onClose: () -> Unit) {
    if (thing == null) return
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    YoinModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) },
    ) {
        val text = thing.kind == ImageCopiedKind.Text
        EntityMenuColumn(
            title = if (text) stringResource(R.string.inbox_image_text) else thing.name,
            subtitle = if (text) pluralStringResource(R.plurals.inbox_image_songs, thing.songs, thing.songs) else thing.artist ?: stringResource(thing.kind.word),
            groups = listOf(rows, listOf(remove)),
            onRowClick = { row ->
                haptics.performContextClick()
                // The sheet goes first: what it is about may be gone after.
                scope.launch { sheet.hidePaced() }.invokeOnCompletion {
                    row.onClick()
                    onClose()
                }
            },
            modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp),
        ) { CopiedCover(thing, Modifier.size(56.dp)) }
    }
}
