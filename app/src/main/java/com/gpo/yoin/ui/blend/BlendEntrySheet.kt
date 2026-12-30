@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.hidePaced
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.library.EntityMenuColumn
import com.gpo.yoin.ui.library.EntityRow
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import kotlinx.coroutines.launch

/** The long-press sheet of a Blend's row that is no song to play: a linked playlist, or a song without its account. */
@Composable
internal fun BlendEntrySheet(
    title: String,
    subtitle: String,
    cover: CoverRef?,
    profileId: String?,
    coverResolver: BlendCoverResolver,
    groups: List<List<TrackMenuRow>>,
    onDismiss: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        BlendEntryMenu(
            title = title,
            subtitle = subtitle,
            cover = cover,
            profileId = profileId,
            coverResolver = coverResolver,
            groups = groups,
            onPicked = {
                haptics.performContextClick()
                scope.launch { sheetState.hidePaced() }.invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
            },
        )
    }
}

/** What the sheet holds: the app's long-press menu, about a Blend's row. */
@Composable
internal fun BlendEntryMenu(
    title: String,
    subtitle: String,
    cover: CoverRef?,
    profileId: String?,
    coverResolver: BlendCoverResolver,
    groups: List<List<TrackMenuRow>>,
    onPicked: () -> Unit,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    EntityMenuColumn(
        title = title,
        subtitle = subtitle,
        groups = groups.map { rows -> rows.map { EntityRow(it.label, it.icon, onClick = it.onClick) } },
        onRowClick = { row ->
            row.onClick()
            onPicked()
        },
        modifier = Modifier.padding(bottom = 16.dp + navBottom),
    ) {
        ExpressiveMediaArtwork(
            model = rememberBlendCoverUrl(coverResolver, profileId, cover, CoverSizes.rowPx),
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            shape = YoinArtworkShapes.Thumb,
            fallbackIcon = YoinSymbols.Playlist,
            tonalElevation = 0.dp,
        )
    }
}
