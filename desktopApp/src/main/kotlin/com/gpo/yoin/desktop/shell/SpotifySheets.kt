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
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.signin_err_keychain
import com.gpo.yoin.desktop.res.signin_err_keychain_win
import com.gpo.yoin.desktop.res.spotify_cancel
import com.gpo.yoin.desktop.res.spotify_client_help
import com.gpo.yoin.desktop.res.spotify_client_id
import com.gpo.yoin.desktop.res.spotify_continue
import com.gpo.yoin.desktop.res.spotify_copied
import com.gpo.yoin.desktop.res.spotify_copy
import com.gpo.yoin.desktop.res.spotify_needs
import com.gpo.yoin.desktop.res.spotify_waiting
import com.gpo.yoin.desktop.spotify.SpotifyAuthConfig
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
    const val DEVICES = "spotify-devices"
    const val DEVICES_EMPTY = "spotify-devices-empty"
    const val DEVICES_ERROR = "spotify-devices-error"
    const val REFRESH = "spotify-devices-refresh"
    const val OPEN_SPOTIFY = "spotify-open"
    const val PLAY_HERE = "spotify-play-here"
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
    val keychainError = stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.signin_err_keychain, Res.string.signin_err_keychain_win))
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
        shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 12.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (com.gpo.yoin.desktop.theme.LocalYoinDark.current) 0.55f else 0.45f)),
        modifier = Modifier.width(520.dp).testTag(SpotifyTags.SHEET),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(com.gpo.yoin.desktop.data.Account("spotify", com.gpo.yoin.desktop.data.AccountKind.SPOTIFY, "Spotify · S"), Modifier.size(40.dp))
                Text("Spotify", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(start = 14.dp))
                RoundKey(YoinSymbols.Close, stringResource(Res.string.done), { app.spotifySignIn.cancel(); app.overlay = null }, keys = "Esc")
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
                    SpotifyAuthConfig.redirectUri, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f).testTag(SpotifyTags.REDIRECT),
                )
                RoundKey(
                    if (copied) YoinSymbols.Check else YoinSymbols.Copy, stringResource(if (copied) Res.string.spotify_copied else Res.string.spotify_copy),
                    {
                        runCatching {
                            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(SpotifyAuthConfig.redirectUri), null)
                        }
                        copied = true
                    },
                    modifier = Modifier.testTag(SpotifyTags.COPY), size = 36.dp, iconSize = 18.dp,
                )
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag(SpotifyTags.ERROR)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                YoinButton(onClick = ::submit, enabled = !busy && clientId.isNotBlank(), modifier = Modifier.handCursor(!busy && clientId.isNotBlank()).testTag(SpotifyTags.CONTINUE)) {
                    Text(stringResource(Res.string.spotify_continue))
                }
                if (busy) {
                    LoadingIndicator(Modifier.padding(start = 12.dp).size(32.dp))
                    Text(
                        stringResource(Res.string.spotify_waiting), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp).testTag(SpotifyTags.WAITING),
                    )
                    TextButton(onClick = { app.spotifySignIn.cancel() }, modifier = Modifier.handCursor().testTag(SpotifyTags.CANCEL)) { Text(stringResource(Res.string.spotify_cancel)) }
                }
            }
        }
    }
}

internal fun deviceIcon(type: String): ImageVector = when (type.lowercase()) {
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
