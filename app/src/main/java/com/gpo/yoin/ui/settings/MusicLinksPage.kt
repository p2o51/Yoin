package com.gpo.yoin.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereServices
import com.gpo.yoin.ui.brand.ServiceLogo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.openin.serviceNameRes
import com.gpo.yoin.ui.component.seamFade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.openin.OpenInSettingsStore
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.demoTarget

/*
 * Settings › Smart assist › Magic links & sharing (Carbon + Rebecca, owner-approved 2026-11-24; under Smart assist since
 * 2026-12-02; docs/open-in-yoin.md): a SettingsFeatureActivity page, in the right pane on wide windows. The
 * clipboard toggle on top, then each app whose links Yoin reads with its switch (all on by default), then two
 * read-only rows on how links reach Yoin. Since 0.6.4 (Magic sharing) also the friends' music apps, which holding
 * Share puts first (docs/share-elsewhere.md).
 */

/** The app's clipboard-detection setting, or null in previews/tests that have no app container. */
@Composable
internal fun rememberOpenInSettingsStore(): OpenInSettingsStore? {
    val app = LocalContext.current.applicationContext as? YoinApplication
    return remember(app) { app?.container?.openInSettingsStore }
}

@Composable
internal fun MusicLinksPageContent(modifier: Modifier = Modifier) {
    val store = rememberOpenInSettingsStore()
    if (store == null) {
        var enabled by remember { mutableStateOf(true) }
        var off by remember { mutableStateOf(emptySet<String>()) }
        var friends by remember { mutableStateOf(emptyList<YoinMusicLinkService>()) }
        MusicLinksPageBody(
            enabled = enabled,
            onEnabledChange = { enabled = it },
            disabledServices = off,
            onServiceChange = { name, on -> off = if (on) off - name else off + name },
            friends = friends,
            onToggleFriend = { friends = if (it in friends) friends - it else friends + it },
            modifier = modifier,
        )
        return
    }
    val friendsStore = rememberFriendsAppsStore()
    val enabled by store.clipboardDetectionEnabled.collectAsState()
    val off by store.disabledServices.collectAsState()
    val friends by (friendsStore?.friendsApps ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())).collectAsState()
    MusicLinksPageBody(
        enabled = enabled,
        onEnabledChange = store::setClipboardDetectionEnabled,
        disabledServices = off,
        onServiceChange = store::setServiceEnabled,
        friends = friends,
        onToggleFriend = { service ->
            friendsStore?.let {
                it.setFriendsApps(if (service in friends) friends - service else friends + service)
                // Answered here: the new-feature page has nothing left to ask.
                it.markPromptSeen()
            }
        },
        modifier = modifier,
    )
}

/** The friends' music apps (Share elsewhere's order), or null in previews/tests without an app container. */
@Composable
internal fun rememberFriendsAppsStore(): com.gpo.yoin.data.shareelsewhere.FriendsAppsStore? {
    val app = LocalContext.current.applicationContext as? YoinApplication
    return remember(app) { app?.container?.friendsAppsStore }
}

/** The page itself, stateless. [disabledServices]: [MusicLinkServices] keys turned off. */
@Composable
internal fun MusicLinksPageBody(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    disabledServices: Set<String> = emptySet(),
    onServiceChange: (String, Boolean) -> Unit = { _, _ -> },
    friends: List<YoinMusicLinkService> = emptyList(),
    onToggleFriend: (YoinMusicLinkService) -> Unit = {},
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        SettingsSegments {
            item(key = "clipboard-links") { ClipboardLinksRow(enabled = enabled, onEnabledChange = onEnabledChange) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsGroup(title = stringResource(R.string.assist_link_services_label)) {
                MusicLinkServices.forEach { service ->
                    item(key = service.key) {
                        LinkServiceRow(
                            service = service,
                            on = service.key !in disabledServices,
                            onChange = { onServiceChange(service.key, it) },
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.assist_link_services_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp).seamFade(),
            )
        }
        // Magic sharing (0.6.4): the apps holding Share puts first (docs/share-elsewhere.md).
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsGroup(title = stringResource(R.string.friends_apps_settings_label)) {
                ShareElsewhereServices.order.forEach { service ->
                    item(key = "friend-" + service.name) {
                        FriendAppRow(service = service, rank = friends.indexOf(service), onToggle = { onToggleFriend(service) })
                    }
                }
            }
            Text(
                text = stringResource(R.string.friends_apps_settings_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp).seamFade(),
            )
        }
        SettingsSegments {
            item(key = "share") {
                SettingsItem(
                    icon = YoinSymbols.Share,
                    title = stringResource(R.string.settings_music_links_share_title),
                    summary = stringResource(R.string.settings_music_links_share_body),
                )
            }
            item(key = "cross-service") {
                SettingsItem(
                    icon = YoinSymbols.Search,
                    title = stringResource(R.string.settings_music_links_cross_title),
                    summary = stringResource(R.string.settings_music_links_cross_body),
                )
            }
        }
    }
}

/** Magic links › Detect music links in clipboard; on by default. A switch to TalkBack, state included. */
@Composable
internal fun ClipboardLinksRow(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    val haptics = rememberYoinHaptics()
    SettingsItem(
        icon = YoinSymbols.Link,
        title = stringResource(R.string.settings_clipboard_links_title),
        summary = stringResource(R.string.settings_clipboard_links_summary),
        onClick = {
            haptics.performContextClick()
            onEnabledChange(!enabled)
        },
        checked = enabled,
        trailing = { Switch(checked = enabled, onCheckedChange = null, modifier = Modifier.handPointer()) },
    )
}

@Preview(showBackground = true)
@Composable
private fun MusicLinksPagePreview() {
    YoinTheme {
        MusicLinksPageBody(enabled = true, onEnabledChange = {}, modifier = Modifier.padding(16.dp))
    }
}

/**
 * One app whose music links Yoin reads: [key] is its [YoinMusicLinkService] name (what the settings store
 * keeps). [mark]: the service's mark in the Yoin Symbols hand; services without one show [monogram].
 */
internal data class LinkService(
    val key: String,
    @StringRes val name: Int,
    val mark: ImageVector? = null,
    val monogram: String? = null,
)

/** Every app whose links the open-in parser understands, in [YoinMusicLinkService] order. */
internal val MusicLinkServices: List<LinkService> = YoinMusicLinkService.entries.map { service ->
    LinkService(
        key = service.name,
        name = serviceNameRes(service),
        mark = when (service) {
            YoinMusicLinkService.Spotify -> ServiceMarks.Spotify
            YoinMusicLinkService.AppleMusic -> ServiceMarks.AppleMusic
            else -> null
        },
        monogram = when (service) {
            YoinMusicLinkService.Spotify, YoinMusicLinkService.AppleMusic -> null
            YoinMusicLinkService.Tidal -> "T"
            YoinMusicLinkService.Qobuz -> "Q"
            YoinMusicLinkService.QQMusic -> "QQ"
            YoinMusicLinkService.NetEaseMusic -> "网" // i18n-allow: brand monogram glyph
            YoinMusicLinkService.AmazonMusic -> "a"
            YoinMusicLinkService.LineMusic -> "L"
            YoinMusicLinkService.Deezer -> "D"
        },
    )
}

/** An app's row: its badge, its name, its switch (the whole row toggles; TalkBack hears a switch). */
@Composable
private fun LinkServiceRow(service: LinkService, on: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberYoinHaptics()
    SettingsItem(
        icon = YoinSymbols.Link,
        title = stringResource(service.name),
        leading = { LinkServiceBadge(service) },
        onClick = {
            haptics.performContextClick()
            onChange(!on)
        },
        checked = on,
        trailing = { Switch(checked = on, onCheckedChange = null, modifier = Modifier.handPointer()) },
    )
}

/**
 * The service's logo (ui/brand/ServiceLogos: Simple Icons where Yoin has one, else its monogram) on a neutral
 * circle: the same badge for every app, no brand colour.
 */
@Composable
private fun LinkServiceBadge(service: LinkService) {
    val known = YoinMusicLinkService.entries.firstOrNull { it.name == service.key }
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            known != null -> ServiceLogo(known, size = 22.dp, ink = MaterialTheme.colorScheme.onSurfaceVariant)
            service.mark != null -> Icon(
                imageVector = service.mark,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            else -> Text(
                text = service.monogram.orEmpty(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * A friends' app row: its badge, its name, and its place in the order (1, 2, …) once picked; the whole row picks
 * it or lets it go. TalkBack hears a checkbox.
 */
@Composable
private fun FriendAppRow(service: YoinMusicLinkService, rank: Int, onToggle: () -> Unit) {
    val haptics = rememberYoinHaptics()
    val picked = rank >= 0
    SettingsItem(
        icon = YoinSymbols.Share,
        title = stringResource(serviceNameRes(service)),
        leading = { LinkServiceBadge(MusicLinkServices.first { it.key == service.name }) },
        onClick = {
            haptics.performToggle(!picked)
            onToggle()
        },
        // A pick among several (a checkbox, its place in the order as its state), not an on/off switch.
        modifier = Modifier
            .semantics {
                selected = picked
                stateDescription = if (picked) (rank + 1).toString() else ""
            }
            .demoTarget("friendApp-${service.name}"),
        trailing = {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .then(
                        if (picked) {
                            Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                        } else {
                            Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (picked) {
                    Text(
                        text = (rank + 1).toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        },
    )
}
