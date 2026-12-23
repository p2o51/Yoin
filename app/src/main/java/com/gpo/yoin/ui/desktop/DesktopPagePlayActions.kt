@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.handPointer

/** A detail page's Play ▾ and Shuffle (the touch shell's bar carries them), at the stage's top end. */
@Composable
internal fun DesktopPagePlayActions(actions: BarPlaySplitActions, modifier: Modifier = Modifier) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YoinButton(
            onClick = actions.onPlay,
            modifier = Modifier.handPointer(),
            colors = ButtonDefaults.buttonColors(
                containerColor = actions.playContainer,
                contentColor = actions.playContent,
            ),
            contentPadding = PaddingValues(start = 16.dp, end = 20.dp),
        ) {
            Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.shortcut_play),
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Box {
            FilledTonalIconButton(
                onClick = { menuOpen = true },
                modifier = Modifier.handPointer(),
            ) {
                Icon(YoinSymbols.ChevronDown, contentDescription = null)
            }
            YoinDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                actions.menuItems(this) { menuOpen = false }
            }
        }
        FilledTonalIconButton(onClick = actions.onShuffle, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Shuffle, contentDescription = stringResource(R.string.cmp_bar_label_shuffle))
        }
    }
}
