package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.YoinButton
import com.gpo.yoin.desktop.shell.YoinTonalButton
import com.gpo.yoin.desktop.shell.YoinOutlinedButton
import com.gpo.yoin.desktop.shell.handCursor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.musickit.AppleMusicAuthorization
import com.gpo.yoin.desktop.musickit.AppleMusicTokens
import com.gpo.yoin.desktop.ported.theme.YoinContainerShapes
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRoundedDisplay
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.signin_note_win
import com.gpo.yoin.desktop.res.signin_err_keychain_win
import com.gpo.yoin.desktop.res.settings_keychain_note_win
import com.gpo.yoin.desktop.res.settings_error_log
import com.gpo.yoin.desktop.res.settings_stream_quality_note_win
import com.gpo.yoin.desktop.res.signout_body_win
import com.gpo.yoin.desktop.res.apple_unavailable_win
import com.gpo.yoin.desktop.res.settings_player_real_win
import com.gpo.yoin.desktop.res.settings_player_fake_win
import com.gpo.yoin.desktop.res.settings_about_win
import com.gpo.yoin.desktop.res.apple_denied
import com.gpo.yoin.desktop.res.apple_unavailable
import com.gpo.yoin.desktop.res.nav_back
import com.gpo.yoin.desktop.res.settings
import com.gpo.yoin.desktop.res.settings_about_mac
import com.gpo.yoin.desktop.res.app_about_version
import com.gpo.yoin.desktop.res.settings_about_yoin
import com.gpo.yoin.desktop.res.settings_licenses
import com.gpo.yoin.desktop.res.settings_accounts
import com.gpo.yoin.desktop.res.settings_active
import com.gpo.yoin.desktop.res.settings_add_apple
import com.gpo.yoin.desktop.res.settings_add_spotify
import com.gpo.yoin.desktop.res.settings_add_subsonic
import com.gpo.yoin.desktop.res.spotify_plan_premium_required
import com.gpo.yoin.desktop.res.spotify_reconnect_body
import com.gpo.yoin.desktop.res.spotify_sign_in_again
import com.gpo.yoin.desktop.res.settings_spotify_background_body
import com.gpo.yoin.desktop.res.settings_spotify_background_missing
import com.gpo.yoin.desktop.res.settings_spotify_background_title
import com.gpo.yoin.desktop.res.settings_spotify_get
import com.gpo.yoin.desktop.res.settings_keychain_note
import com.gpo.yoin.desktop.res.settings_no_accounts
import com.gpo.yoin.desktop.res.settings_player_fake
import com.gpo.yoin.desktop.res.settings_player_real
import com.gpo.yoin.desktop.res.settings_reload
import com.gpo.yoin.desktop.res.settings_sign_out
import com.gpo.yoin.desktop.res.signout_title
import com.gpo.yoin.desktop.res.signout_body
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.settings_theme
import com.gpo.yoin.desktop.res.settings_playback
import com.gpo.yoin.desktop.res.settings_stream_quality
import com.gpo.yoin.desktop.res.settings_lyrics
import com.gpo.yoin.desktop.res.settings_translation_language
import com.gpo.yoin.desktop.res.settings_translation_note
import com.gpo.yoin.desktop.res.settings_stream_quality_kbps
import com.gpo.yoin.desktop.res.settings_stream_quality_note
import com.gpo.yoin.desktop.res.settings_volume_leveling
import com.gpo.yoin.desktop.res.settings_volume_leveling_album
import com.gpo.yoin.desktop.res.settings_volume_leveling_note
import com.gpo.yoin.desktop.res.settings_volume_leveling_off
import com.gpo.yoin.desktop.res.settings_volume_leveling_track
import com.gpo.yoin.desktop.res.settings_stream_quality_original
import com.gpo.yoin.desktop.res.settings_use
import com.gpo.yoin.desktop.res.signin_button
import com.gpo.yoin.desktop.res.signin_err_credentials
import com.gpo.yoin.desktop.res.signin_err_keychain
import com.gpo.yoin.desktop.res.signin_err_unreachable
import com.gpo.yoin.desktop.res.signin_note
import com.gpo.yoin.desktop.res.signin_password
import com.gpo.yoin.desktop.res.signin_server
import com.gpo.yoin.desktop.res.signin_title
import com.gpo.yoin.desktop.res.signin_user
import com.gpo.yoin.desktop.res.sync_lead
import com.gpo.yoin.desktop.res.sync_open
import com.gpo.yoin.desktop.res.sync_title
import com.gpo.yoin.desktop.res.theme_dark
import com.gpo.yoin.desktop.res.theme_light
import com.gpo.yoin.desktop.res.theme_system
import com.gpo.yoin.desktop.shell.Avatar
import com.gpo.yoin.desktop.shell.Chip
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.SectionTitle
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Settings: accounts (Navidrome / Subsonic, Apple Music), appearance, and what this build is. */
@Composable
fun SettingsPage(app: YoinApp) {
    val store by app.store.data.collectAsState()
    val scope = rememberCoroutineScope()
    var appleMessage by remember { mutableStateOf<String?>(null) }
    val unavailable = stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.apple_unavailable, Res.string.apple_unavailable_win))
    val denied = stringResource(Res.string.apple_denied)
    val pageScroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(pageScroll).padding(start = 20.dp, end = 32.dp, top = 16.dp, bottom = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundKey(YoinSymbols.Back, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "Esc", size = 44.dp)
            Text(stringResource(Res.string.settings), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = googleSansFlexRoundedDisplay(), fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 12.dp))
        }
        Column(Modifier.padding(start = 56.dp, top = 20.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle(stringResource(Res.string.settings_accounts))
            if (store.accounts.isEmpty()) Text(stringResource(Res.string.settings_no_accounts), color = MaterialTheme.colorScheme.onSurfaceVariant)
            store.accounts.forEach { a ->
                val active = a.id == store.activeAccount?.id
                Row(
                    Modifier.fillMaxWidth().clip(YoinContainerShapes.Card)
                        .background(if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(a, Modifier.size(40.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(a.label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                        val detail = when {
                            a.kind != AccountKind.SPOTIFY -> a.serverUrl ?: "MusicKit"
                            a.needsReconnect -> stringResource(Res.string.spotify_reconnect_body)
                            a.plan != null && a.plan != "premium" -> stringResource(Res.string.spotify_plan_premium_required)
                            else -> "Spotify Connect"
                        }
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = if (a.needsReconnect) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (a.kind == AccountKind.SPOTIFY && a.needsReconnect) {
                        TextButton(onClick = { app.overlay = com.gpo.yoin.desktop.app.Overlay.AddSpotify(reuseId = a.id) }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.spotify_sign_in_again)) }
                    }
                    if (active) {
                        Text(stringResource(Res.string.settings_active), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp))
                    } else {
                        TextButton(onClick = { app.switchAccount(a.id) }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_use)) }
                    }
                    val signOutLabel = stringResource(Res.string.settings_sign_out)
                    val signOutTitle = stringResource(Res.string.signout_title, a.label)
                    val signOutBody = stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.signout_body, Res.string.signout_body_win))
                    val cancelLabel = stringResource(Res.string.dialog_cancel)
                    YoinOutlinedButton(
                        onClick = {
                            // Signing out spans the account's library and its sign-in: a confirm dialog (focus on Cancel).
                            app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(
                                title = signOutTitle, body = signOutBody, confirm = signOutLabel, cancel = cancelLabel,
                                icon = com.gpo.yoin.symbols.YoinSymbols.Logout, objectTitle = a.label,
                                objectSubtitle = a.serverUrl ?: if (a.kind == AccountKind.SPOTIFY) "Spotify Connect" else "MusicKit",
                                onConfirm = { app.signOut(a.id) },
                            )
                        },
                        modifier = Modifier.handCursor().testTag("settings.signout.${a.id}"),
                    ) { Text(signOutLabel) }
                }
            }
            // Spotify's account area: background playback through the Spotify app (Mac only; hidden on Windows).
            if (store.accounts.any { it.kind == AccountKind.SPOTIFY }) {
                app.spotifyBackground?.let { SpotifyBackgroundSetting(app, it, store.settings.spotifyBackground) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                YoinButton(onClick = { app.nav.go(Route.SignIn) }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_add_subsonic)) }
                // Apple Music only where MusicKit is (the Mac); Windows has no MusicKit (YOI-80: the button showed and
                // could only say it's unavailable).
                if (com.gpo.yoin.desktop.DesktopOs.isMac && store.accounts.none { it.kind == AccountKind.APPLE_MUSIC }) {
                    YoinTonalButton(onClick = {
                        scope.launch {
                            if (!AppleMusicTokens.isAvailable) {
                                appleMessage = unavailable
                                return@launch
                            }
                            when (AppleMusicTokens.requestAuthorization()) {
                                AppleMusicAuthorization.AUTHORIZED -> { appleMessage = null; app.addAppleMusic(); app.nav.root(Route.Home) }
                                else -> appleMessage = denied
                            }
                        }
                    }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_add_apple)) }
                }
                YoinTonalButton(onClick = { app.overlay = com.gpo.yoin.desktop.app.Overlay.AddSpotify() }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_add_spotify)) }
                TextButton(onClick = { app.reload() }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_reload)) }
            }
            appleMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Text(stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.settings_keychain_note, Res.string.settings_keychain_note_win)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            app.cloudSync?.let { sync ->
                Spacer(Modifier.height(16.dp))
                SectionTitle(stringResource(Res.string.sync_title))
                val syncState by sync.state.collectAsState()
                val now = com.gpo.yoin.desktop.shell.rememberNow()
                Row(
                    Modifier.fillMaxWidth().clip(YoinContainerShapes.Card).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .handCursor().clickable { app.overlay = com.gpo.yoin.desktop.app.Overlay.CloudSync }
                        .testTag(com.gpo.yoin.desktop.shell.CloudSyncTags.SETTINGS_ROW).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Icon(YoinSymbols.Cloud, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(stringResource(Res.string.sync_lead), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                        Text(com.gpo.yoin.desktop.shell.cloudSyncSummary(syncState, now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    YoinTonalButton(onClick = { app.overlay = com.gpo.yoin.desktop.app.Overlay.CloudSync }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.sync_open)) }
                }
            }

            // Backup and migration (Android Cloud sync's 备份与迁移): Download all data, Import from backup, Transfer Memories.
            // Its one-time tip waits until the section is scrolled wholly into view.
            Spacer(Modifier.height(16.dp))
            com.gpo.yoin.desktop.portability.BackupSettingsSection(app)

            Spacer(Modifier.height(16.dp))
            SectionTitle(stringResource(Res.string.settings_playback))
            StreamQualitySetting(app, store.settings.streamQuality)
            Spacer(Modifier.height(12.dp))
            VolumeLevelingSetting(app, store.settings.volumeLeveling)
            if (app.sing != null) {
                Spacer(Modifier.height(12.dp))
                SingCacheSetting(app)
            }

            Spacer(Modifier.height(16.dp))
            com.gpo.yoin.desktop.offline.StorageSettings(app)

            Spacer(Modifier.height(16.dp))
            SectionTitle(stringResource(Res.string.settings_lyrics))
            TranslationLanguageSetting(app, app.translationLanguage)

            Spacer(Modifier.height(16.dp))
            SectionTitle(stringResource(Res.string.settings_theme))
            val mode = runCatching { ThemeMode.valueOf(store.settings.themeMode) }.getOrDefault(ThemeMode.SYSTEM)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.SYSTEM to Res.string.theme_system, ThemeMode.LIGHT to Res.string.theme_light, ThemeMode.DARK to Res.string.theme_dark).forEach { (m, r) ->
                    Chip(stringResource(r), mode == m) { app.store.settings { it.copy(themeMode = m.name) } }
                }
            }
            Spacer(Modifier.height(16.dp))
            // What this build is: the version, and About Yoin / Open-source licenses (the app menu and Help have them too).
            Text(
                stringResource(Res.string.app_about_version, com.gpo.yoin.desktop.about.BuildInfo.version, com.gpo.yoin.desktop.about.BuildInfo.build),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(stringResource(if (com.gpo.yoin.desktop.DesktopOs.isMac) Res.string.settings_about_mac else Res.string.settings_about_win), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YoinOutlinedButton(onClick = { app.windows.showAbout() }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_about_yoin)) }
                YoinOutlinedButton(onClick = { app.windows.showLicenses() }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_licenses)) }
                // Windows has no menu bar (51, YOI-75): Help's error log lives here instead.
                if (!com.gpo.yoin.desktop.DesktopOs.isMac) {
                    YoinOutlinedButton(onClick = { app.windows.showLogs() }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.settings_error_log)) }
                }
            }
            Text(
                stringResource(if (app.player is com.gpo.yoin.desktop.player.FakeDesktopPlayer) com.gpo.yoin.desktop.shell.osRes(Res.string.settings_player_fake, Res.string.settings_player_fake_win) else com.gpo.yoin.desktop.shell.osRes(Res.string.settings_player_real, Res.string.settings_player_real_win)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    PageScrollbar(pageScroll)
    }
}

/** Test tags of Settings › Streaming quality and Lyrics. */
object SettingsTags {
    const val SPOTIFY_BACKGROUND = "settings.spotifyBackground"
    const val SPOTIFY_BACKGROUND_GET = "settings.spotifyBackground.get"
    fun quality(key: String) = "settings.quality.$key"
    fun leveling(key: String) = "settings.leveling.$key"
    fun language(name: String) = "settings.translationLanguage.$name"
}

/**
 * Settings › Spotify › Play through Spotify in the background (hidden), Mac only: a switch, what it does (the Dock icon
 * stays), and — when the Spotify app isn't installed — that it's needed, with a link to get it (the switch is off
 * then). Installed is read again every few seconds while Settings is open, so installing Spotify needs no restart.
 */
@Composable
private fun SpotifyBackgroundSetting(app: YoinApp, background: com.gpo.yoin.desktop.spotify.SpotifyBackground, on: Boolean) {
    val first = remember(background) { background.host.installed() }
    val installed by androidx.compose.runtime.produceState(first, background) {
        while (true) {
            kotlinx.coroutines.delay(3_000)
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { background.host.installed() }
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(YoinContainerShapes.Card).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(Res.string.settings_spotify_background_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (installed) Res.string.settings_spotify_background_body else Res.string.settings_spotify_background_missing),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!installed) {
                TextButton(onClick = { app.getSpotify() }, modifier = Modifier.offset(x = (-12).dp).handCursor().testTag(SettingsTags.SPOTIFY_BACKGROUND_GET)) {
                    Text(stringResource(Res.string.settings_spotify_get))
                }
            }
        }
        androidx.compose.material3.Switch(
            checked = on && installed, onCheckedChange = { app.setSpotifyBackground(it) }, enabled = installed,
            modifier = Modifier.testTag(SettingsTags.SPOTIFY_BACKGROUND).handCursor(),
        )
    }
}

/**
 * Settings › Lyrics › Translate lyrics into (Android's translation language, the same eight): what Translate (⌘T) asks
 * for. The Mac serves the Chinese ones from the lyrics providers; the note says so.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TranslationLanguageSetting(app: YoinApp, current: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.settings_translation_language), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.widthIn(max = 640.dp),
        ) {
            com.gpo.yoin.desktop.data.TranslationLanguages.ALL.forEach { lang ->
                Box(Modifier.testTag(SettingsTags.language(lang))) {
                    Chip(stringResource(com.gpo.yoin.desktop.app.languageName(lang)), current == lang) { app.setTranslationLanguage(lang) }
                }
            }
        }
        Text(
            com.gpo.yoin.desktop.shell.platformText(stringResource(Res.string.settings_translation_note)), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 560.dp),
        )
    }
}

/**
 * Settings › Playback › Streaming quality (Android's Settings › Playback quality, one choice: a Mac has no mobile data):
 * Original or a cap Android offers, for Navidrome / Subsonic songs ([com.gpo.yoin.desktop.player.MacStreams]).
 */
@Composable
private fun StreamQualitySetting(app: YoinApp, current: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.settings_stream_quality), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.gpo.yoin.desktop.player.MacStreams.choices.forEach { q ->
                val label = q.maxBitRateKbps?.let { stringResource(Res.string.settings_stream_quality_kbps, it) }
                    ?: stringResource(Res.string.settings_stream_quality_original)
                Box(Modifier.testTag(SettingsTags.quality(q.key))) {
                    Chip(label, current == q.key) { app.setStreamQuality(q) }
                }
            }
        }
        Text(
            stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.settings_stream_quality_note, Res.string.settings_stream_quality_note_win)), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 560.dp),
        )
    }
}

/**
 * Settings › Playback › Volume leveling (Android's Settings › Playback › Volume leveling, iOS's Subsonic account page):
 * Off / By track / By album, one choice, applied at once — to the song playing too. Navidrome / Subsonic songs with
 * ReplayGain tags only ([com.gpo.yoin.desktop.player.ReplayGainRules]).
 */
@Composable
private fun VolumeLevelingSetting(app: YoinApp, current: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.settings_volume_leveling), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.gpo.yoin.desktop.player.ReplayGainMode.entries.forEach { m ->
                val label = stringResource(
                    when (m) {
                        com.gpo.yoin.desktop.player.ReplayGainMode.OFF -> Res.string.settings_volume_leveling_off
                        com.gpo.yoin.desktop.player.ReplayGainMode.TRACK -> Res.string.settings_volume_leveling_track
                        com.gpo.yoin.desktop.player.ReplayGainMode.ALBUM -> Res.string.settings_volume_leveling_album
                    },
                )
                Box(Modifier.testTag(SettingsTags.leveling(m.key))) {
                    Chip(label, current == m.key) { if (current != m.key) app.setVolumeLeveling(m) }
                }
            }
        }
        Text(
            stringResource(Res.string.settings_volume_leveling_note), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 560.dp),
        )
    }
}

/** Sign in to Navidrome / Subsonic: the password becomes a Subsonic token pair in the Keychain. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SignInPage(app: YoinApp) {
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val errs = mapOf(
        "credentials" to stringResource(Res.string.signin_err_credentials),
        "unreachable" to stringResource(Res.string.signin_err_unreachable),
        "keychain" to stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.signin_err_keychain, Res.string.signin_err_keychain_win)),
    )
    fun submit() {
        if (busy || server.isBlank() || user.isBlank()) return
        busy = true
        error = null
        scope.launch {
            val r = app.signInSubsonic(server, user, password)
            busy = false
            if (r == null) {
                password = ""
                app.nav.replace(Route.Home)
            } else {
                error = errs[r] ?: r
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.padding(start = 20.dp, top = 16.dp)) {
            RoundKey(YoinSymbols.Back, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "Esc", size = 44.dp)
        }
        Column(Modifier.align(Alignment.Center).width(400.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.signin_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = googleSansFlexRoundedDisplay(), fontWeight = FontWeight.SemiBold))
            val fieldMod = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) app.typing = true }
            OutlinedTextField(server, { server = it }, label = { Text(stringResource(Res.string.signin_server)) }, placeholder = { Text("https://music.example.com") }, singleLine = true, modifier = fieldMod)
            OutlinedTextField(user, { user = it }, label = { Text(stringResource(Res.string.signin_user)) }, singleLine = true, modifier = fieldMod)
            OutlinedTextField(
                password, { password = it }, label = { Text(stringResource(Res.string.signin_password)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                modifier = fieldMod,
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                YoinButton(onClick = ::submit, enabled = !busy && server.isNotBlank() && user.isNotBlank(), modifier = Modifier.handCursor(!busy && server.isNotBlank() && user.isNotBlank())) { Text(stringResource(Res.string.signin_button)) }
                if (busy) LoadingIndicator(Modifier.padding(start = 12.dp).size(32.dp))
            }
            Text(stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.signin_note, Res.string.signin_note_win)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
