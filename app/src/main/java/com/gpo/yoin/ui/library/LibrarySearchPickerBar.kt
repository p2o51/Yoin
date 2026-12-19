@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.home.HomeAccountQuickSwitch
import com.gpo.yoin.ui.home.HomeAccountSwitcherDialog
import com.gpo.yoin.ui.settings.ProfileCard

/*
 * The pickers that search the library (YOI-146, owner: are the other searches hooked into Search?): the note's @
 * picker and Blend's add sources take Search's own top — its pill, and the account avatar at its end — so the
 * three can't drift. A picker searches an account without switching to it, so the avatar's card here is the
 * accounts alone (pickOnly) and a pick only re-targets the picker.
 */

/**
 * Search's pill ([field], [placeholder]; a spinner while [searching], else ✕ once there is text) and, where there
 * is more than one account to search, the account avatar at its end ([PickerAccountAvatar]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibrarySearchPickerBar(
    field: TextFieldState,
    placeholder: String,
    searching: Boolean,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    accounts: List<ProfileCard> = emptyList(),
    selectedAccount: String? = null,
    onSelectAccount: (String) -> Unit = {},
) {
    val haptics = rememberYoinHaptics()
    val keyboard = LocalSoftwareKeyboardController.current
    val withAvatar = accounts.size > 1 && accounts.any { it.id == selectedAccount }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = if (withAvatar) 8.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Search's collapsed pill: the same shape and the same step up from the page under it.
        Surface(
            shape = SearchBarDefaults.inputFieldShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.weight(1f),
        ) {
            SearchBarDefaults.InputField(
                state = field,
                onSearch = { keyboard?.hide() },
                expanded = false,
                onExpandedChange = {},
                modifier = fieldModifier.fillMaxWidth(),
                placeholder = { Text(placeholder) },
                leadingIcon = { Icon(YoinSymbols.Search, contentDescription = null) },
                trailingIcon = {
                    if (searching) {
                        YoinLoadingIndicator(modifier = Modifier.size(18.dp), size = 18.dp)
                    } else if (field.text.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                haptics.performTick()
                                field.setTextAndPlaceCursorAtEnd("")
                            },
                            modifier = Modifier.handPointer(),
                        ) {
                            Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.library_cd_clear_search))
                        }
                    }
                },
            )
        }
        if (withAvatar && selectedAccount != null) {
            PickerAccountAvatar(
                accounts = accounts,
                selected = selectedAccount,
                onSelect = onSelectAccount,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/**
 * Search's account avatar for a picker: the account [selected] (searched now), its card out of it on a tap, the
 * other accounts on a hold, as in Search and on Home. A pick only calls [onSelect]: nothing switches.
 */
@Composable
private fun PickerAccountAvatar(
    accounts: List<ProfileCard>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shownCards = remember(accounts, selected) { accounts.map { it.copy(isActive = it.id == selected) } }
    val card = shownCards.firstOrNull { it.isActive } ?: return
    // Shown = the card's window exists; open = the card is in (it springs back into the avatar before it goes).
    var shown by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var avatarUp by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    if (shown) {
        HomeAccountSwitcherDialog(
            visible = open,
            anchor = anchor,
            cards = shownCards,
            onRequestClose = { open = false },
            onDismissed = {
                avatarUp = false
                shown = false
            },
            onSwitch = { picked, _ ->
                onSelect(picked.id)
                open = false
            },
            onManageAccounts = {},
            onAddAccount = {},
            onOpenSettings = {},
            onEditHome = null,
            onAvatarTaken = { avatarUp = true },
            onAvatarHandedBack = { avatarUp = false },
            pickOnly = true,
        )
    }
    val others = shownCards.filter { !it.isActive }
    HomeAccountButton(
        card = card,
        onClick = {
            shown = true
            open = true
        },
        hidden = shown && avatarUp,
        onAvatarPositioned = { anchor = it },
        quickSwitch = others.takeIf { it.isNotEmpty() && !shown }
            ?.let { HomeAccountQuickSwitch(it) { picked -> onSelect(picked.id) } },
        modifier = modifier.testTag(LibrarySearchPickerAccountTag),
    )
}

internal const val LibrarySearchPickerAccountTag = "librarySearchPickerAccount"
