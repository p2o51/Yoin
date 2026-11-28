package com.gpo.yoin.ui.openin

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInAccountChoice
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberExpandSymbolPainter
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.continueon.continueOnCardScheme
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.delay

/**
 * The clipboard prompt (docs/open-in-yoin.md): a small card at the bottom of the shell, non-modal, on the
 * inverse surface the Continue On card and YoinSnackbar stand on. Two looks, kept visibly apart:
 *
 * - a **hit** (default target profile is on the link's service): cover, title, artist, the service's name;
 * - a **found** link (default target profile is on another service): text only, "title · artist".
 *
 * Both carry an Expressive Play Split Button whose menu starts with "Play in [current account logo]" and lists
 * any other configured profiles so the user can directly open or search across accounts. Until the link's
 * title is read the card says "<service> link in clipboard". Auto-dismisses after a short timeout while its
 * menu is closed (longer under TalkBack).
 */
@Composable
fun OpenInCard(
    prompt: OpenInPrompt?,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** Execute [prompt] on a specific profile picked from the Split Button menu. */
    onAcceptProfile: (String) -> Unit = { onAccept() },
    /** The account in use's provider: a found link's Search names it to TalkBack ("Search on Subsonic"). */
    currentProvider: String? = null,
) {
    // The last card stays drawn while it leaves.
    var shown by remember { mutableStateOf(prompt) }
    if (prompt != null) shown = prompt
    var menuOpen by remember(prompt?.serial) { mutableStateOf(false) }
    val accessibility = LocalAccessibilityManager.current
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(prompt?.serial, menuOpen) {
        if (prompt == null || menuOpen) return@LaunchedEffect
        val timeout = accessibility?.calculateRecommendedTimeoutMillis(
            AUTO_DISMISS_MS,
            containsIcons = true,
            containsText = true,
            containsControls = true,
        ) ?: AUTO_DISMISS_MS
        delay(timeout)
        dismiss()
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = prompt != null,
            enter = YoinMotion.slideInVertically(role = YoinMotionRole.Expressive) { it / 2 } +
                YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.92f) +
                YoinMotion.fadeIn(role = YoinMotionRole.Expressive),
            exit = YoinMotion.slideOutVertically(role = YoinMotionRole.Standard) { it / 2 } +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            shown?.let { card ->
                CardBody(
                    prompt = card,
                    currentProvider = currentProvider,
                    menuOpen = menuOpen,
                    onMenuOpenChange = { menuOpen = it },
                    onAccept = onAccept,
                    onAcceptProfile = onAcceptProfile,
                    onDismiss = onDismiss,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CardBody(
    prompt: OpenInPrompt,
    currentProvider: String?,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onAccept: () -> Unit,
    onAcceptProfile: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val page = MaterialTheme.colorScheme
    val cardScheme = remember(page) { continueOnCardScheme(page) }
    val hit = prompt.target is OpenInTarget.Hit
    val serviceName = stringResource(serviceNameRes(prompt.link.service))
    val targetProvider = prompt.target.provider.ifEmpty { currentProvider }
    val searchLabel = targetProvider?.let { stringResource(R.string.open_in_search_on, serviceName(it)) }
    val currentChoice = prompt.accounts.firstOrNull { it.isCurrent }
        ?: OpenInAccountChoice(
            profileId = prompt.target.profileId,
            displayName = prompt.target.profileName,
            provider = targetProvider.orEmpty(),
            isCurrent = true,
            directOpen = hit,
        )
    val otherChoices = prompt.accounts.filterNot { it.profileId == currentChoice.profileId }
    MaterialTheme(colorScheme = cardScheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        Surface(
            modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
            shape = YoinShapeTokens.ExtraLarge,
            color = cardScheme.surface,
            contentColor = cardScheme.onSurface,
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (hit) Cover(prompt.metadata?.artworkUrl, prompt.link.kind) else FoundMark()
                AnimatedContent(
                    targetState = prompt.metadata,
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    contentKey = { it != null },
                    label = "openInLines",
                    modifier = Modifier.weight(1f),
                ) { metadata ->
                    Lines(hit = hit, metadata = metadata, serviceName = serviceName)
                }
                OpenInPlaySplitButton(
                    hit = hit,
                    searchLabel = searchLabel,
                    menuOpen = menuOpen,
                    onMenuOpenChange = onMenuOpenChange,
                    currentChoice = currentChoice,
                    otherChoices = otherChoices,
                    onPlayClick = {
                        haptics.performConfirm()
                        onAccept()
                    },
                    onSelectProfile = { profileId ->
                        onMenuOpenChange(false)
                        haptics.performConfirm()
                        onAcceptProfile(profileId)
                    },
                )
                IconButton(
                    onClick = {
                        haptics.performClick()
                        onDismiss()
                    },
                    modifier = Modifier.handPointer(),
                ) {
                    Icon(
                        imageVector = YoinSymbols.Close,
                        contentDescription = stringResource(R.string.cmp_snackbar_dismiss),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OpenInPlaySplitButton(
    hit: Boolean,
    searchLabel: String?,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    currentChoice: OpenInAccountChoice,
    otherChoices: List<OpenInAccountChoice>,
    onPlayClick: () -> Unit,
    onSelectProfile: (String) -> Unit,
) {
    val buttonColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    )
    val playLabel = stringResource(R.string.cmp_play_label)
    val playInLabel = stringResource(R.string.open_in_play_in)
    val switchLabel = stringResource(R.string.open_in_switch_account)
    val openLabel = stringResource(R.string.open_in_action_open)
    val searchActionLabel = stringResource(R.string.open_in_action_search)
    Row(
        horizontalArrangement = Arrangement.spacedBy(SplitButtonDefaults.Spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SplitButtonDefaults.LeadingButton(
            onClick = onPlayClick,
            colors = buttonColors,
            modifier = Modifier
                .height(SPLIT_BUTTON_HEIGHT)
                .handPointer()
                .then(
                    if (!hit && searchLabel != null) {
                        Modifier.semantics { contentDescription = searchLabel }
                    } else {
                        Modifier
                    },
                ),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Icon(
                imageVector = YoinSymbols.PlayFilled,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = playLabel,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
        Box {
            SplitButtonDefaults.TrailingButton(
                checked = menuOpen,
                onCheckedChange = onMenuOpenChange,
                colors = buttonColors,
                modifier = Modifier.height(SPLIT_BUTTON_HEIGHT).handPointer(),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Icon(
                    painter = rememberExpandSymbolPainter(menuOpen),
                    contentDescription = stringResource(R.string.cmp_play_cd_more),
                    modifier = Modifier.size(18.dp),
                )
            }
            YoinDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { onMenuOpenChange(false) },
                shadowElevation = 0.dp,
            ) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = playInLabel,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Icon(
                                imageVector = providerLogo(currentChoice.provider),
                                contentDescription = serviceName(currentChoice.provider),
                                modifier = Modifier.size(18.dp),
                            )
                            currentChoice.displayName.takeIf(String::isNotBlank)?.let { name ->
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    onClick = { onSelectProfile(currentChoice.profileId) },
                    modifier = Modifier.handPointer(),
                )
                if (otherChoices.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = switchLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    otherChoices.forEach { account ->
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = providerLogo(account.provider),
                                    contentDescription = serviceName(account.provider),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            text = {
                                Text(
                                    text = account.displayName.ifBlank { serviceName(account.provider) },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingIcon = {
                                Text(
                                    text = if (account.directOpen) openLabel else searchActionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (account.directOpen) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            onClick = { onSelectProfile(account.profileId) },
                            modifier = Modifier.handPointer(),
                        )
                    }
                }
            }
        }
    }
}

private fun providerLogo(provider: String?): ImageVector = when (provider) {
    MediaId.PROVIDER_SPOTIFY -> ProviderKind.SPOTIFY.serviceIdentity.glyph
    MediaId.PROVIDER_APPLE_MUSIC -> ProviderKind.APPLE_MUSIC.serviceIdentity.glyph
    else -> ProviderKind.SUBSONIC.serviceIdentity.glyph
}

private val SPLIT_BUTTON_HEIGHT = 40.dp

@Composable
private fun Lines(hit: Boolean, metadata: MusicLinkMetadata?, serviceName: String) {
    val fallback = stringResource(R.string.open_in_link_in_clipboard, serviceName)
    val title = metadata?.title?.takeIf(String::isNotBlank)
    val artist = metadata?.artist?.takeIf(String::isNotBlank)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (hit) {
            Text(
                text = serviceName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = title ?: fallback,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (title != null && artist != null) {
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            // Found: text only, "title · artist".
            Text(
                text = when {
                    title != null && artist != null -> "$title · $artist"
                    title != null -> title
                    else -> fallback
                },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Cover(url: String?, kind: YoinMusicLinkKind) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(if (kind == YoinMusicLinkKind.Artist) YoinShapeTokens.Full else YoinArtworkShapes.Thumb)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = when (kind) {
                YoinMusicLinkKind.Artist -> YoinSymbols.Artist
                YoinMusicLinkKind.Playlist -> YoinSymbols.Playlist
                YoinMusicLinkKind.Track -> YoinSymbols.MusicNote
                else -> YoinSymbols.Album
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** A found link's lead: the link glyph, no cover (it isn't on the user's service). */
@Composable
private fun FoundMark() {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(YoinShapeTokens.Full)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = YoinSymbols.Link,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

internal fun serviceNameRes(service: YoinMusicLinkService): Int = when (service) {
    YoinMusicLinkService.Spotify -> R.string.settings_service_name_spotify
    YoinMusicLinkService.AppleMusic -> R.string.settings_service_name_apple
}

private const val AUTO_DISMISS_MS = 12_000L

private fun samplePrompt(target: OpenInTarget, metadata: MusicLinkMetadata?) = OpenInPrompt(
    serial = 1,
    link = YoinMusicLink(
        YoinMusicLinkService.Spotify,
        YoinMusicLinkKind.Track,
        "0VjIjW4GlUZAMYd2vXMi3b",
        storefront = null,
        url = "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b",
    ),
    target = target,
    metadata = metadata,
    accounts = listOf(
        OpenInAccountChoice("p", "Spotify", MediaId.PROVIDER_SPOTIFY, isCurrent = target.profileId == "p", directOpen = true),
        OpenInAccountChoice("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, isCurrent = target.profileId == "nav", directOpen = false),
    ),
)

private val sampleMetadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Blinding Lights", "The Weeknd")

@Preview(name = "Hit")
@Composable
private fun OpenInCardHitPreview() {
    YoinTheme {
        OpenInCard(
            samplePrompt(OpenInTarget.Hit("p", "Spotify", MediaId.PROVIDER_SPOTIFY), sampleMetadata),
            onAccept = {},
            onDismiss = {},
        )
    }
}

@Preview(name = "Found")
@Composable
private fun OpenInCardFoundPreview() {
    YoinTheme {
        OpenInCard(
            samplePrompt(OpenInTarget.Found("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC), sampleMetadata),
            onAccept = {},
            onDismiss = {},
        )
    }
}

@Preview(name = "Hit, title not read yet")
@Composable
private fun OpenInCardPendingPreview() {
    YoinTheme {
        OpenInCard(
            samplePrompt(OpenInTarget.Hit("p", "Spotify", MediaId.PROVIDER_SPOTIFY), null),
            onAccept = {},
            onDismiss = {},
        )
    }
}
