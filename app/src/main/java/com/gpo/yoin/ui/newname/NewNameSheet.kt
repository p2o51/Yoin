package com.gpo.yoin.ui.newname

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import kotlinx.coroutines.launch

/**
 * A (YOI-146): naming in a sheet that rises like Yoin's other sheets. The name is the sheet's title, typed in
 * large borderless type (its placeholder, 新建播放列表 / 新建 Blend, is the only heading); under it the cover the
 * name makes ([NewNameCover]) and 创建. The keyboard opens with the sheet; Done creates as the button does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewNameSheet(
    kind: NewNameKind,
    onDismiss: () -> Unit,
    onCreate: (name: String) -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable { mutableStateOf("") }
    val trimmed = name.trim()
    val focus = remember { FocusRequester() }
    val wide = LocalYoinWindowInfo.current.isWidthAtLeastMedium
    fun create() {
        if (trimmed.isEmpty()) return
        haptics.performConfirm()
        val picked = trimmed
        // The sheet sinks first, then the playlist is made (and Library's toast says so).
        scope.launch { sheetState.hide() }.invokeOnCompletion { onCreate(picked) }
    }
    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = if (wide) NewNameSheetWideWidth else BottomSheetDefaults.SheetMaxWidth,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 20.dp + navBottom),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            NewNameTitleField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(kind.titleRes),
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Medium),
                onDone = ::create,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                NewNameCover(name = name, kind = kind, modifier = Modifier.size(NewNameSheetCover))
                Spacer(Modifier.weight(1f))
                YoinButton(
                    onClick = ::create,
                    enabled = trimmed.isNotEmpty(),
                    modifier = Modifier.handPointer(enabled = trimmed.isNotEmpty()),
                ) {
                    Text(stringResource(kind.createRes), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

private val NewNameSheetCover = 132.dp
private val NewNameSheetWideWidth = 560.dp
