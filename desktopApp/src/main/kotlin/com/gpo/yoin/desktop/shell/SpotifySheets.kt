package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.devices_current
import com.gpo.yoin.desktop.res.devices_refresh
import com.gpo.yoin.desktop.res.devices_spotify_empty
import com.gpo.yoin.desktop.res.devices_spotify_note
import com.gpo.yoin.desktop.res.devices_spotify_subtitle
import com.gpo.yoin.desktop.res.devices_this_mac
import com.gpo.yoin.desktop.res.devices_title
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.signin_err_keychain
import com.gpo.yoin.desktop.res.spotify_busy
import com.gpo.yoin.desktop.res.spotify_cancel
import com.gpo.yoin.desktop.res.spotify_client_help
import com.gpo.yoin.desktop.res.spotify_client_id
import com.gpo.yoin.desktop.res.spotify_continue
import com.gpo.yoin.desktop.res.spotify_copied
import com.gpo.yoin.desktop.res.spotify_copy
import com.gpo.yoin.desktop.res.spotify_devices_permission
import com.gpo.yoin.desktop.res.spotify_intro_connect_body
import com.gpo.yoin.desktop.res.spotify_intro_connect_title
import com.gpo.yoin.desktop.res.spotify_intro_extras_body
import com.gpo.yoin.desktop.res.spotify_intro_extras_title
import com.gpo.yoin.desktop.res.spotify_intro_hearts_body
import com.gpo.yoin.desktop.res.spotify_intro_hearts_title
import com.gpo.yoin.desktop.res.spotify_intro_library_body
import com.gpo.yoin.desktop.res.spotify_intro_library_title
import com.gpo.yoin.desktop.res.spotify_need_client
import com.gpo.yoin.desktop.res.spotify_needs
import com.gpo.yoin.desktop.res.spotify_open
import com.gpo.yoin.desktop.res.spotify_premium_required
import com.gpo.yoin.desktop.res.spotify_reconnect
import com.gpo.yoin.desktop.res.spotify_tagline
import com.gpo.yoin.desktop.res.spotify_unavailable
import com.gpo.yoin.desktop.res.spotify_waiting
import com.gpo.yoin.desktop.spotify.SpotifyAuthConfig
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import com.gpo.yoin.desktop.spotify.SpotifyDevice
import com.gpo.yoin.desktop.spotify.SpotifyEvent
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

object SpotifyTags {
    const val SHEET = "spotify-sheet"
    const val CLIENT_ID = "spotify-client-id"
    const val REDIRECT = "spotify-redirect"
    const val COPY = "spotify-copy"
    const val CONTINUE = "spotify-continue"
    const val CANCEL = "spotify-cancel"
    const val WAITING = "spotify-waiting"
    const val ERROR = "spotify-error"
    const val NEED_CLIENT = "spotify-need-client"
    const val DEVICES = "spotify-devices"
    const val DEVICES_EMPTY = "spotify-devices-empty"
    const val DEVICES_ERROR = "spotify-devices-error"
    const val REFRESH = "spotify-devices-refresh"
    const val OPEN_SPOTIFY = "spotify-open"
    fun device(id: String) = "spotify-device-$id"
}

/**
 * Add a Spotify account (Android's Spotify service setup, `ServiceSetupScreen`): what Spotify brings, what it
 * needs, the user's own Client ID (Yoin ships none) with the redirect URI to register, and Continue with
 * Spotify — the browser signs in and comes back on `yoin://auth/spotify/callback`. [reuseId] signs an account
 * in again.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddSpotifySheet(app: YoinApp, reuseId: String? = null) {
    val store by app.store.data.collectAsState()
    var clientId by remember { mutableStateOf(store.settings.spotifyClientId) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val keychainError = stringResource(Res.string.signin_err_keychain)
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_600)
            copied = false
        }
    }
    fun submit() {
        if (busy || clientId.isBlank()) return
        busy = true
        error = null
        scope.launch {
            val r = app.signInSpotify(clientId, reuseId)
            busy = false
            when (r) {
                null -> {
                    app.overlay = null
                    app.nav.root(Route.Home)
                }
                "" -> Unit // cancelled
                "keychain" -> error = keychainError
                else -> error = r
            }
        }
    }
    Surface(
        shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp,
        modifier = Modifier.width(520.dp).testTag(SpotifyTags.SHEET),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(com.gpo.yoin.desktop.data.Account("spotify", com.gpo.yoin.desktop.data.AccountKind.SPOTIFY, "Spotify · S"), Modifier.size(40.dp))
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text("Spotify", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(Res.string.spotify_tagline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RoundKey(YoinSymbols.Close, stringResource(Res.string.done), { app.spotifySignIn.cancel(); app.overlay = null }, keys = "Esc")
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 6.dp),
            ) {
                IntroRow(YoinSymbols.Library, Res.string.spotify_intro_library_title, Res.string.spotify_intro_library_body)
                IntroRow(YoinSymbols.FavoriteFilled, Res.string.spotify_intro_hearts_title, Res.string.spotify_intro_hearts_body)
                IntroRow(YoinSymbols.Devices, Res.string.spotify_intro_connect_title, Res.string.spotify_intro_connect_body)
                IntroRow(YoinSymbols.EditNote, Res.string.spotify_intro_extras_title, Res.string.spotify_intro_extras_body)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(YoinSymbols.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(Res.string.spotify_needs), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp))
            }
            OutlinedTextField(
                clientId, { clientId = it.trim(); error = null },
                label = { Text(stringResource(Res.string.spotify_client_id)) },
                singleLine = true, enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag(SpotifyTags.CLIENT_ID).onFocusChanged { if (it.isFocused) app.typing = true },
            )
            Text(stringResource(Res.string.spotify_client_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    SpotifyAuthConfig.REDIRECT_URI, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f).testTag(SpotifyTags.REDIRECT),
                )
                RoundKey(
                    if (copied) YoinSymbols.Check else YoinSymbols.Copy, stringResource(if (copied) Res.string.spotify_copied else Res.string.spotify_copy),
                    {
                        runCatching {
                            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(SpotifyAuthConfig.REDIRECT_URI), null)
                        }
                        copied = true
                    },
                    modifier = Modifier.testTag(SpotifyTags.COPY), size = 36.dp, iconSize = 18.dp,
                )
            }
            AnimatedVisibility(clientId.isBlank(), enter = fadeIn(YoinMotion.defaultEffectsSpec()), exit = fadeOut(YoinMotion.fastEffectsSpec())) {
                Text(stringResource(Res.string.spotify_need_client), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(SpotifyTags.NEED_CLIENT))
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag(SpotifyTags.ERROR)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = ::submit, enabled = !busy && clientId.isNotBlank(), modifier = Modifier.testTag(SpotifyTags.CONTINUE)) {
                    Text(stringResource(Res.string.spotify_continue))
                }
                if (busy) {
                    LoadingIndicator(Modifier.padding(start = 12.dp).size(32.dp))
                    Text(
                        stringResource(Res.string.spotify_waiting), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp).testTag(SpotifyTags.WAITING),
                    )
                    TextButton(onClick = { app.spotifySignIn.cancel() }, modifier = Modifier.testTag(SpotifyTags.CANCEL)) { Text(stringResource(Res.string.spotify_cancel)) }
                }
            }
        }
    }
}

@Composable
private fun IntroRow(icon: ImageVector, title: org.jetbrains.compose.resources.StringResource, body: org.jetbrains.compose.resources.StringResource) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 14.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The bar's Devices card on Spotify (Android's Now Playing devices sheet): Spotify Connect's devices from
 * `/me/player/devices`, the one playing marked; a click moves playback there (`PUT /me/player`). With none, Open
 * Spotify — the Spotify app opens only when this is clicked.
 */
@Composable
fun SpotifyDevicesCard(app: YoinApp, player: SpotifyConnectPlayer) {
    val ui by player.devices.collectAsState()
    val playback by player.state.collectAsState()
    LaunchedEffect(Unit) { player.refreshDevices() }
    Surface(
        shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 10.dp,
        modifier = Modifier.width(340.dp).testTag(SpotifyTags.DEVICES),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.devices_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    Text(stringResource(Res.string.devices_spotify_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RoundKey(YoinSymbols.Refresh, stringResource(Res.string.devices_refresh), { player.refreshDevices() }, modifier = Modifier.testTag(SpotifyTags.REFRESH), size = 36.dp, iconSize = 18.dp)
            }
            ui.error?.let { e ->
                Text(
                    stringResource(
                        when (e) {
                            SpotifyEvent.DEVICES_NEED_SCOPE -> Res.string.spotify_devices_permission
                            SpotifyEvent.BUSY -> Res.string.spotify_busy
                            SpotifyEvent.RECONNECT -> Res.string.spotify_reconnect
                            SpotifyEvent.PREMIUM_REQUIRED -> Res.string.spotify_premium_required
                            else -> Res.string.spotify_unavailable
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(SpotifyTags.DEVICES_ERROR),
                )
            }
            val active = player.activeDeviceId
            ui.devices.forEach { d ->
                DeviceRow(d, isThisMac = d.id == ui.thisMacId, current = d.isActive || d.id == active, playingHere = playback.isPlaying && (d.id == active || d.isActive)) {
                    d.id?.let(player::chooseDevice)
                }
            }
            if (ui.loaded && ui.devices.isEmpty() && ui.error == null) {
                Text(stringResource(Res.string.devices_spotify_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(SpotifyTags.DEVICES_EMPTY))
            }
            if (ui.loaded && ui.devices.none { it.id == ui.thisMacId && ui.thisMacId != null }) {
                FilledTonalButton(onClick = { app.openSpotify() }, modifier = Modifier.testTag(SpotifyTags.OPEN_SPOTIFY)) {
                    Icon(YoinSymbols.Launch, null, Modifier.size(18.dp))
                    Text(stringResource(Res.string.spotify_open), modifier = Modifier.padding(start = 8.dp))
                }
            }
            Text(stringResource(Res.string.devices_spotify_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DeviceRow(d: SpotifyDevice, isThisMac: Boolean, current: Boolean, playingHere: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg by animateColorAsState(
        when {
            current -> MaterialTheme.colorScheme.secondaryContainer
            hovered -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
            else -> Color.Transparent
        },
        YoinMotion.fastEffectsSpec(),
    )
    val fg = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, null, enabled = !d.isRestricted, onClick = onClick)
            .testTag(SpotifyTags.device(d.id.orEmpty()))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(deviceIcon(d.type), null, tint = fg)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(d.name, style = MaterialTheme.typography.bodyLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (isThisMac || current) {
                Text(
                    listOfNotNull(
                        if (isThisMac) stringResource(Res.string.devices_this_mac) else null,
                        if (current) stringResource(Res.string.devices_current) else null,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.72f),
                )
            }
        }
        if (current) Icon(if (playingHere) YoinSymbols.Equalizer else YoinSymbols.Check, null, tint = fg)
    }
}

private fun deviceIcon(type: String): ImageVector = when (type.lowercase()) {
    "computer" -> YoinSymbols.Computer
    "smartphone" -> YoinSymbols.Smartphone
    "tablet" -> YoinSymbols.Tablet
    "speaker", "avr", "stb", "audiodongle" -> YoinSymbols.Speaker
    "tv", "castvideo" -> YoinSymbols.Tv
    "automobile" -> YoinSymbols.Car
    "gameconsole" -> YoinSymbols.Gamepad
    "castaudio" -> YoinSymbols.Cast
    else -> YoinSymbols.DeviceOther
}
