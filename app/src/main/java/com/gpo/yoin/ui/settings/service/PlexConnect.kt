@file:Suppress("ktlint:standard:function-naming")

package com.gpo.yoin.ui.settings.service

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.source.plex.PlexSignIn.Problem
import com.gpo.yoin.data.source.plex.PlexSignIn.State
import com.gpo.yoin.shared.data.plex.PlexLibrary
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.toUserMessageText
import com.gpo.yoin.ui.settings.ServiceMarks
import com.gpo.yoin.ui.settings.SettingsGroup
import com.gpo.yoin.ui.settings.SettingsItem
import com.gpo.yoin.ui.theme.YoinTheme

// Signing in to Plex, on the setup page and in the first-run landing. The flow itself is PlexSignIn's.

/** The [ServiceSetupViewModel]'s side of the flow, as the pages call it. */
class PlexSignInActions(
    val start: () -> Unit = {},
    val openAgain: () -> Unit = {},
    val cancel: () -> Unit = {},
    val pickServer: (String) -> Unit = {},
    val pickLibrary: (String) -> Unit = {},
    val otherServers: () -> Unit = {},
)

internal fun ServiceSetupViewModel.plexActions() = PlexSignInActions(
    start = ::startPlexSignIn,
    openAgain = ::openPlexPageAgain,
    cancel = ::cancelPlexSignIn,
    pickServer = ::pickPlexServer,
    pickLibrary = ::pickPlexLibrary,
    otherServers = ::otherPlexServers,
)

/** Settings › the account's page: connect, or sign in again. */
@Composable
internal fun PlexConnectGroup(state: ServiceSetupUiState, actions: PlexSignInActions) {
    val step = state.plex.step
    PlexChoices(step, actions)
    if (step is State.PickServer || step is State.PickLibrary) return
    SettingsGroup(
        title = stringResource(
            if (state.isManaging) R.string.settings_setup_section_account else R.string.settings_setup_section_connect,
        ),
    ) {
        item {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when {
                    step is State.Failed ->
                        StatusRow(YoinSymbols.Error, step.problem.text().asString(), MaterialTheme.colorScheme.error)
                    step != State.Idle -> PlexWaiting(step)
                    state.plex.needsReconnect -> PlexNote(R.string.settings_setup_spotify_reconnect_body)
                    state.isManaging -> PlexNote(R.string.settings_plex_connected)
                }
                if (!state.canAddProfile) InlineNotice(stringResource(R.string.settings_setup_limit_subsonic))
                if (step == State.InBrowser) {
                    PlexBrowserButtons(actions)
                } else {
                    val enabled = state.canAddProfile && (step == State.Idle || step is State.Failed)
                    YoinButton(
                        onClick = actions.start,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().testTag("plex_connect").handPointer(enabled = enabled),
                    ) {
                        Text(
                            stringResource(
                                if (state.isManaging) {
                                    R.string.settings_setup_spotify_sign_in_again
                                } else {
                                    R.string.settings_plex_sign_in
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** The servers or libraries to choose from; nothing in any other step. */
@Composable
internal fun PlexChoices(step: State, actions: PlexSignInActions) {
    when (step) {
        is State.PickServer -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsGroup(title = stringResource(R.string.settings_plex_pick_server)) {
                step.servers.forEach { server ->
                    item(key = server.id) {
                        SettingsItem(
                            icon = ServiceMarks.Plex,
                            title = server.name,
                            summary = if (server.owned) null else stringResource(R.string.settings_plex_shared_server),
                            onClick = { actions.pickServer(server.id) },
                        )
                    }
                }
            }
            step.problem?.let {
                StatusRow(YoinSymbols.Error, it.text().asString(), MaterialTheme.colorScheme.error)
            }
            PlexButtons(actions.cancel)
        }
        is State.PickLibrary -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsGroup(title = stringResource(R.string.settings_plex_pick_library)) {
                step.libraries.forEach { library ->
                    item(key = library.id) {
                        SettingsItem(
                            icon = YoinSymbols.Library,
                            title = library.title,
                            onClick = { actions.pickLibrary(library.id) },
                        )
                    }
                }
            }
            if (step.otherServers) {
                PlexButtons(actions.cancel, R.string.settings_plex_other_servers, actions.otherServers)
            } else {
                PlexButtons(actions.cancel)
            }
        }
        else -> Unit
    }
}

@Composable
internal fun PlexBrowserButtons(actions: PlexSignInActions) =
    PlexButtons(actions.cancel, R.string.settings_plex_open_again, actions.openAgain)

/** Out of the sign-in, and the step's other way on if it has one. */
@Composable
private fun PlexButtons(cancel: () -> Unit, other: Int? = null, onOther: () -> Unit = {}) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = cancel, modifier = Modifier.weight(1f).handPointer()) {
            Text(stringResource(R.string.settings_plex_cancel))
        }
        if (other != null) {
            OutlinedButton(onClick = onOther, modifier = Modifier.weight(1f).handPointer()) {
                Text(stringResource(other))
            }
        }
    }
}

@Composable
private fun PlexWaiting(step: State) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YoinLoadingIndicator(size = 24.dp)
        PlexNote(if (step == State.InBrowser) R.string.settings_plex_waiting else R.string.settings_setup_connecting)
    }
}

@Composable
private fun PlexNote(text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun Problem.text(): UiText = when (this) {
    is Problem.Plex -> error.toUserMessageText() ?: UiText.Res(R.string.settings_setup_server_error)
    Problem.Expired -> UiText.Res(R.string.settings_plex_expired)
    Problem.OtherAccount -> UiText.Res(R.string.settings_plex_other_account)
    Problem.NoServer -> UiText.Res(R.string.settings_plex_no_server)
    is Problem.ServerGone -> UiText.Res(R.string.settings_plex_server_gone, listOf(name))
    is Problem.NoMusic -> UiText.Res(R.string.settings_plex_no_music, listOf(server))
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlexInBrowserPreview() {
    YoinTheme {
        PlexConnectGroup(
            ServiceSetupUiState(SetupService.Plex, isManaging = false, plex = PlexSetupState(State.InBrowser)),
            PlexSignInActions(),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlexPickLibraryPreview() {
    YoinTheme {
        PlexChoices(State.PickLibrary(listOf(PlexLibrary("1", "Music"), PlexLibrary("2", "Scores")), true), PlexSignInActions())
    }
}
