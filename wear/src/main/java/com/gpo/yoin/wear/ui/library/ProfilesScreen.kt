package com.gpo.yoin.wear.ui.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.ui.components.serviceMark

/**
 * The phone's accounts, opened from the Library page's account button. The one in use is filled and checked;
 * tapping another asks first — switching runs the phone's own account-card switch, which stops what plays —
 * then switches Yoin on the phone ([onSwitch]); the screen closes once the phone has it in use.
 */
@Composable
fun ProfilesScreen(
    profiles: List<WearProfile>,
    switchingTo: String?,
    connected: Boolean,
    onSwitch: (WearProfile) -> Unit,
    modifier: Modifier = Modifier,
    confirmInitially: WearProfile? = null,
) {
    val listState = rememberTransformingLazyColumnState()
    var confirm by remember { mutableStateOf(confirmInitially) }
    ScreenScaffold(scrollState = listState, modifier = modifier) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(stringResource(R.string.wear_profiles_title)) } }
            items(profiles, key = { it.id }) { profile ->
                val switching = switchingTo == profile.id
                val subtitle = profile.subtitle
                Button(
                    // The account in use stays lit (it's where you are), but tapping it does nothing.
                    onClick = { if (!profile.active) confirm = profile },
                    enabled = profile.active || (connected && switchingTo == null && profile.available),
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (profile.active) {
                        ButtonDefaults.buttonColors()
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    icon = { Icon(serviceMark(profile.provider), contentDescription = null) },
                    secondaryLabel = when {
                        switching -> ({ Text(stringResource(R.string.wear_profile_switching)) })
                        !profile.available -> ({ Text(stringResource(R.string.wear_profile_unavailable)) })
                        subtitle != null -> ({ Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                        else -> null
                    },
                    label = {
                        Text(
                            profile.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (profile.active) {
                            Icon(
                                YoinSymbols.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                )
            }
        }
    }
    AlertDialog(
        visible = confirm != null,
        onDismissRequest = { confirm = null },
        title = {
            Text(
                text = stringResource(R.string.wear_profile_switch_title, confirm?.title.orEmpty()),
                textAlign = TextAlign.Center,
            )
        },
        text = { Text(stringResource(R.string.wear_profile_switch_body), textAlign = TextAlign.Center) },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = {
                    confirm?.let(onSwitch)
                    confirm = null
                },
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = { confirm = null }) },
    )
}
