@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.newname

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddField
import com.gpo.yoin.ui.addpanel.AddLayout
import com.gpo.yoin.ui.addpanel.AddPanelFrame
import com.gpo.yoin.ui.addpanel.AddPanelState
import com.gpo.yoin.ui.addpanel.AddStage
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/**
 * Library's 新建 (Inbox v3: the button is the whole panel, as the Inbox's + is): the cover the name makes, over a field for
 * the name. [choices]: two kinds or more put the choice between them on top (YOI-162); the placeholder and the cover change
 * with it and what is typed stays. The keyboard opens with the panel; Done, Enter and the check create.
 */
@Composable
internal fun NewNamePanel(
    state: AddPanelState,
    // Null: the panel closes.
    kind: NewNameKind?,
    choices: List<NewNameKind>,
    onKindChange: (NewNameKind) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (kind: NewNameKind, name: String) -> Unit,
    initialName: String = "",
) {
    val open = kind != null
    // What closes keeps showing what it was.
    val held = remember { mutableStateOf(kind ?: NewNameKind.Playlist) }
    if (kind != null) held.value = kind
    val shown = held.value
    val haptics = rememberYoinHaptics()
    var name by rememberSaveable { mutableStateOf(initialName) }
    val focus = remember { FocusRequester() }
    val offersKinds = choices.size > 1
    fun create() {
        val picked = name.trim()
        if (picked.isEmpty() || !open) return
        haptics.performConfirm()
        onCreate(shown, picked)
    }
    // The choice's 48dp and the air around it; its words grow with the font.
    val choice = if (offersKinds) 48f * LocalDensity.current.fontScale.coerceIn(1f, 1.5f) + 16f else 0f
    AddPanelFrame(
        state = state,
        title = stringResource(shown.titleRes),
        open = open,
        layout = AddLayout(stage = AddStage.New, keys = emptySet(), choice = choice),
        onClose = onDismiss,
        bar = {
            AddField(
                state = state,
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(shown.titleRes),
                submitIcon = YoinSymbols.Check,
                submitLabel = stringResource(shown.createRes),
                onSubmit = ::create,
                enabled = open,
                leading = YoinSymbols.Edit,
                focus = focus,
                capitalization = KeyboardCapitalization.Sentences,
            )
            LaunchedEffect(open) { if (open) runCatching { focus.requestFocus() } }
        },
        rows = if (offersKinds) {
            {
                Box(Modifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.TopCenter) {
                    NewNameKindChoice(kind = shown, choices = choices, onKindChange = { if (open) onKindChange(it) }, modifier = Modifier.padding(top = 8.dp))
                }
            }
        } else {
            null
        },
        cover = { NewNameCover(name = name, kind = shown, modifier = Modifier.fillMaxSize()) },
    )
}
