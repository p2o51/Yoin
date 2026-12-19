package com.gpo.yoin.ui.newname

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * Shows the naming surface of [variant] while [open], for the overlay variants: the dialog (drawn by [dialog], each
 * caller's existing one), A's sheet and C's page. B is the caller's own (a card in its grid / list, see
 * NewNameInPlace.kt) and draws nothing here. [onCreate] gets the trimmed name; the caller creates as before.
 * C's page is another Activity: [onDismiss] runs as it opens (so it isn't reopened on return), and the name
 * comes back to [onCreate] even if this screen was recreated meanwhile.
 */
@Composable
internal fun NewNameEntry(
    kind: NewNameKind,
    variant: NewNameVariant,
    open: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String) -> Unit,
    dialog: @Composable () -> Unit,
) {
    // Only C registers for a result (and only where there is a registry: previews and the tips' demos have none).
    if (variant == NewNameVariant.Page && LocalActivityResultRegistryOwner.current != null) {
        val create by rememberUpdatedState(onCreate)
        val page = rememberLauncherForActivityResult(NewNameContract) { name -> name?.let { create(it) } }
        LaunchedEffect(open) {
            if (open) {
                page.launch(kind)
                onDismiss()
            }
        }
    }
    if (!open) return
    when (variant) {
        NewNameVariant.Dialog -> dialog()
        NewNameVariant.Sheet -> NewNameSheet(kind = kind, onDismiss = onDismiss, onCreate = onCreate)
        NewNameVariant.InPlace, NewNameVariant.Page -> Unit
    }
}
