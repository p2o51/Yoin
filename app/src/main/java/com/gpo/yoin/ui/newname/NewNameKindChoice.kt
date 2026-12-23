package com.gpo.yoin.ui.newname

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/** What 新建 makes (YOI-162): 播放列表 | 拼配, M3's connected buttons across the sheet. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NewNameKindChoice(
    kind: NewNameKind,
    choices: List<NewNameKind>,
    onKindChange: (NewNameKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        choices.forEachIndexed { index, choice ->
            ToggleButton(
                checked = choice == kind,
                onCheckedChange = {
                    if (choice != kind) {
                        haptics.performSegmentTick()
                        onKindChange(choice)
                    }
                },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    choices.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                // A step above the sheet, whose own colour the default sits on.
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                elevation = null,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .semantics { role = Role.RadioButton }
                    .handPointer(),
            ) {
                Icon(choice.icon, contentDescription = null, modifier = Modifier.size(ToggleButtonDefaults.IconSize))
                Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
                Text(stringResource(choice.labelRes), maxLines = 1)
            }
        }
    }
}

private val NewNameKind.icon: ImageVector
    get() = when (this) {
        NewNameKind.Playlist -> YoinSymbols.Playlist
        NewNameKind.Blend -> YoinSymbols.Waves
    }

private val NewNameKind.labelRes: Int
    get() = when (this) {
        NewNameKind.Playlist -> R.string.library_playlist_fallback
        NewNameKind.Blend -> R.string.blend_tab
    }
