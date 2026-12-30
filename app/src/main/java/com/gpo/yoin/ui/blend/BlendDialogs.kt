@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.detail.RenamePlaylistDialog
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/** A Blend's new name, asked for as a playlist's is. */
@Composable
internal fun BlendRenameDialog(name: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) = RenamePlaylistDialog(
    initialName = name,
    onDismiss = onDismiss,
    onConfirm = onConfirm,
    title = stringResource(R.string.blend_rename_title),
)

@Composable
internal fun BlendDeleteDialog(
    blendTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blend_delete_title)) },
        text = { Text(stringResource(R.string.blend_delete_body, blendTitle)) },
        confirmButton = {
            TextButton(
                onClick = {
                    haptics.performReject()
                    onConfirm()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.handPointer(),
            ) { Text(stringResource(R.string.blend_delete_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.detail_playlist_cancel_delete))
            }
        },
    )
}
