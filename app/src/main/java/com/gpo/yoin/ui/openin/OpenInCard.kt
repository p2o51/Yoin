package com.gpo.yoin.ui.openin

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.graphics.graphicsLayer
import com.gpo.yoin.ui.brand.ServiceLogo
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonShapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInAccountChoice
import com.gpo.yoin.data.openin.OpenInAction
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberExpandSymbolPainter
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.continueon.continueOnCardScheme
import com.gpo.yoin.ui.detail.openInLinkLabel
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.InboxAddedCard
import com.gpo.yoin.ui.inbox.InboxCardAction
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.demoTarget
import kotlinx.coroutines.delay

/**
 * The card's 加入收件箱: whether [canAdd] a prompt (a playlist or an artist, a song or album with a title), the receipt of
 * the last add ([added], shown in place of the card it came from), and the add and its Undo.
 */
@androidx.compose.runtime.Immutable
class OpenInCardInbox(
    val added: com.gpo.yoin.data.inbox.OpenInInbox.Added?,
    val canAdd: (OpenInPrompt) -> Boolean,
    val onAdd: (prompt: OpenInPrompt, serviceName: String) -> Unit,
    val onUndo: (serial: Long) -> Unit,
)

/** The card's 加入收件箱 over the app's [OpenInInbox][com.gpo.yoin.data.inbox.OpenInInbox]. */
@Composable
fun rememberOpenInCardInbox(inbox: com.gpo.yoin.data.inbox.OpenInInbox): OpenInCardInbox {
    val added by inbox.added.collectAsState()
    return remember(inbox, added) { OpenInCardInbox(added, inbox::canAdd, inbox::add, inbox::undo) }
}

/**
 * The clipboard / share prompt (docs/open-in-yoin.md): a small card at the bottom of the shell, non-modal, on
 * the inverse surface the Continue On card and YoinSnackbar stand on. Two looks, kept visibly apart:
 *
 * - a **hit** (default target profile is on the link's service): cover, title, artist, the service's name;
 * - a **found** link (default target profile is on another service): text only, "title · artist".
 *
 * Both carry an Expressive "Open in Yoin" Split Button that says what its tap does ([OpenInPrompt.action]) and whose
 * menu shows the default account and any other configured profiles so the user can directly open or search across
 * accounts. A playlist or an artist is never searched: its menu has only the accounts on its own service, and with
 * none the button has no menu. Until the link's title is read the card says "<service> link in clipboard" (or "Shared
 * <service> link"). Auto-dismisses after a short timeout while its menu is closed (longer under TalkBack); one that
 * answers a link typed into search ([OpenInPrompt.pastedQuery]) stays, until its receipt has had its time.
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
    /** 加入收件箱 (docs/design.md › Inbox); null draws the card without it. */
    inbox: OpenInCardInbox? = null,
) {
    // The last card stays drawn while it leaves.
    var shown by remember { mutableStateOf(prompt) }
    if (prompt != null) shown = prompt
    var menuOpen by remember(prompt?.serial) { mutableStateOf(false) }
    val accessibility = LocalAccessibilityManager.current
    val dismiss by rememberUpdatedState(onDismiss)
    // A tap on 加入收件箱 turns the card into its receipt: the countdown starts again for its Undo.
    val receiptShown = inbox?.added?.serial?.let { it == prompt?.serial } == true
    LaunchedEffect(prompt?.serial, menuOpen, receiptShown) {
        if (prompt == null || menuOpen || (prompt.pastedQuery != null && !receiptShown)) return@LaunchedEffect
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
                val cardModifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                val added = inbox?.added?.takeIf { it.serial == card.serial }
                // Kept in the Inbox: the card turns into its receipt in place (same surface, same slot).
                AnimatedContent(
                    targetState = added,
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    contentKey = { it != null },
                    label = "openInInbox",
                ) { receipt ->
                    val serviceName = stringResource(serviceNameRes(card.link.service))
                    if (receipt != null) {
                        InboxAddedCard(
                            // A link kept before it could be read: "QQ Music link", as the Inbox lists it.
                            title = receipt.title.ifEmpty { stringResource(R.string.inbox_source_link, serviceName) },
                            artist = receipt.artist,
                            onUndo = { inbox?.onUndo?.invoke(receipt.serial) },
                            modifier = cardModifier,
                        )
                    } else {
                        OpenInCardBody(
                            prompt = card,
                            currentProvider = currentProvider,
                            menuOpen = menuOpen,
                            onMenuOpenChange = { menuOpen = it },
                            onAccept = onAccept,
                            onAcceptProfile = onAcceptProfile,
                            onDismiss = onDismiss,
                            modifier = cardModifier,
                            secondaryAction = if (inbox != null && inbox.canAdd(card)) {
                                { InboxCardAction { inbox.onAdd(card, serviceName) } }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

/** The card itself, without the bottom slot and timeout (also drawn by Settings › Smart assist's header). */
@Composable
internal fun OpenInCardBody(
    prompt: OpenInPrompt,
    currentProvider: String?,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onAccept: () -> Unit,
    onAcceptProfile: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** A second action before the Split Button: the Inbox's 加入收件箱. Null draws the card without it. */
    secondaryAction: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberYoinHaptics()
    val page = MaterialTheme.colorScheme
    val cardScheme = remember(page) { continueOnCardScheme(page) }
    val serviceName = stringResource(serviceNameRes(prompt.link.service))
    val targetProvider = prompt.target.provider.ifEmpty { currentProvider }
    val searchLabel = targetProvider?.let { stringResource(R.string.open_in_search_on, serviceName(it)) }
    // A playlist's or artist's menu is only the accounts on its own service: the one in use may not be among them.
    val currentChoice = prompt.accounts.firstOrNull { it.isCurrent }
        ?: OpenInAccountChoice(
            profileId = prompt.target.profileId,
            displayName = prompt.target.profileName,
            provider = targetProvider.orEmpty(),
            isCurrent = true,
            directOpen = prompt.target is OpenInTarget.Hit,
        ).takeIf { prompt.way == OpenInWay.Routed }
    val otherChoices = prompt.accounts.filterNot { it.profileId == currentChoice?.profileId }
    val sourceLabel = stringResource(if (prompt.fromShare) R.string.open_in_from_share else R.string.open_in_from_clipboard)
    MaterialTheme(colorScheme = cardScheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        Surface(
            modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
            shape = YoinShapeTokens.ExtraLarge,
            color = cardScheme.surface,
            contentColor = cardScheme.onSurface,
        ) {
            Box {
                OpenInCausticVeil(
                    pulseKey = prompt.serial,
                    loading = prompt.metadata == null,
                    modifier = Modifier.matchParentSize(),
                )
                Column(
                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 13.dp, end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Option A eyebrow: source platform logo + "来自剪贴板 / 来自分享" + close.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            ServiceLogo(service = prompt.link.service, size = 15.dp)
                            Text(
                                text = sourceLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
                                haptics.performClick()
                                onDismiss()
                            },
                            modifier = Modifier.size(32.dp).handPointer(),
                        ) {
                            Icon(
                                imageVector = YoinSymbols.Close,
                                contentDescription = stringResource(R.string.cmp_snackbar_dismiss),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    // Unified media row: artwork with smooth spring-fade reveal + high-contrast title/subtitle.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Cover(prompt.metadata?.artworkUrl, prompt.link.kind)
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
                            Lines(fromShare = prompt.fromShare, metadata = metadata, serviceName = serviceName)
                        }
                    }
                    // Option A dedicated action row: primary Split Button + explicit tonal "加入收件箱".
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OpenInSplitButton(
                            label = actionLabel(prompt),
                            searchLabel = searchLabel.takeIf { prompt.action == OpenInAction.Search },
                            menuColorScheme = page,
                            menuOpen = menuOpen,
                            onMenuOpenChange = onMenuOpenChange,
                            currentChoice = currentChoice,
                            otherChoices = otherChoices,
                            onOpenClick = {
                                haptics.performConfirm()
                                onAccept()
                            },
                            onSelectProfile = { profileId ->
                                onMenuOpenChange(false)
                                haptics.performConfirm()
                                onAcceptProfile(profileId)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        // Comes in beside the button when a link turns out one that can be kept.
                        AnimatedVisibility(
                            visible = secondaryAction != null,
                            enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                            exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                        ) {
                            Box(Modifier.padding(start = 8.dp)) { secondaryAction?.invoke() }
                        }
                    }
                }
            }
        }
    }
}

/** What the button says, from where its tap goes ([OpenInPrompt.action]). */
@Composable
private fun actionLabel(prompt: OpenInPrompt): String = when (prompt.action) {
    OpenInAction.Open -> stringResource(R.string.open_in_open)
    OpenInAction.Search -> stringResource(R.string.open_in_search)
    OpenInAction.Outside -> openInLinkLabel((prompt.way as? OpenInWay.External)?.url)
        ?: stringResource(R.string.open_in_open_in_browser)
}

/** The Split Button; a plain pill when there is no account to pick ([currentChoice] null and no [otherChoices]). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OpenInSplitButton(
    label: String,
    searchLabel: String?,
    menuColorScheme: androidx.compose.material3.ColorScheme,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    currentChoice: OpenInAccountChoice?,
    otherChoices: List<OpenInAccountChoice>,
    onOpenClick: () -> Unit,
    onSelectProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttonColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    )
    val openLabel = stringResource(R.string.open_in_open)
    val searchActionLabel = stringResource(R.string.open_in_search)
    val hasMenu = currentChoice != null || otherChoices.isNotEmpty()
    val currentAccountHeader = stringResource(R.string.open_in_current_account)
    val otherAccountsHeader = stringResource(R.string.open_in_other_accounts)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SplitButtonDefaults.LeadingButton(
            onClick = onOpenClick,
            colors = buttonColors,
            shapes = if (hasMenu) {
                SplitButtonDefaults.leadingButtonShapesFor(SPLIT_BUTTON_HEIGHT)
            } else {
                SplitButtonShapes(shape = YoinShapeTokens.Full, pressedShape = YoinShapeTokens.Full, checkedShape = null)
            },
            modifier = Modifier
                .weight(1f)
                .height(SPLIT_BUTTON_HEIGHT)
                .demoTarget("openInOpen")
                .handPointer()
                .then(
                    if (searchLabel != null) {
                        Modifier.semantics { onClick(label = searchLabel, action = null) }
                    } else {
                        Modifier
                    },
                ),
            contentPadding = PaddingValues(horizontal = 12.dp),
            elevation = null,
        ) {
            Icon(
                imageVector = YoinSymbols.Launch,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(6.dp))
            // A short link followed changes the word in place.
            AnimatedContent(
                targetState = label,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "openInAction",
            ) { shown ->
                Text(
                    text = shown,
                    // "Open in Apple Music" beside 加入收件箱 on a narrow phone: a little smaller rather than cut.
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 11.sp,
                        maxFontSize = MaterialTheme.typography.labelLarge.fontSize,
                        stepSize = 0.5.sp,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        AnimatedVisibility(
            visible = hasMenu,
            enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            Box(Modifier.padding(start = SplitButtonDefaults.Spacing)) {
                SplitButtonDefaults.TrailingButton(
                    checked = menuOpen,
                    onCheckedChange = onMenuOpenChange,
                    colors = buttonColors,
                    modifier = Modifier.height(SPLIT_BUTTON_HEIGHT).handPointer(),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    elevation = null,
                ) {
                    Icon(
                        painter = rememberExpandSymbolPainter(menuOpen),
                        contentDescription = stringResource(R.string.open_in_cd_more_accounts),
                        modifier = Modifier.size(18.dp),
                    )
                }
                // DropdownMenu renders on the page's surface tokens rather than the card's inverted scheme.
                MaterialTheme(
                    colorScheme = menuColorScheme,
                    typography = MaterialTheme.typography,
                    shapes = MaterialTheme.shapes,
                ) {
                    YoinDropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { onMenuOpenChange(false) },
                        shadowElevation = 0.dp,
                    ) {
                        if (currentChoice != null) {
                            MenuSectionHeader(text = currentAccountHeader)
                            AccountChoiceMenuItem(
                                account = currentChoice,
                                serviceLabel = serviceName(currentChoice.provider),
                                openLabel = openLabel,
                                searchActionLabel = searchActionLabel,
                                onClick = { onSelectProfile(currentChoice.profileId) },
                            )
                        }
                        if (otherChoices.isNotEmpty()) {
                            if (currentChoice != null) HorizontalDivider()
                            MenuSectionHeader(text = otherAccountsHeader)
                            otherChoices.forEach { account ->
                                AccountChoiceMenuItem(
                                    account = account,
                                    serviceLabel = serviceName(account.provider),
                                    openLabel = openLabel,
                                    searchActionLabel = searchActionLabel,
                                    onClick = { onSelectProfile(account.profileId) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .semantics { heading() },
    )
}

@Composable
private fun AccountChoiceMenuItem(
    account: OpenInAccountChoice,
    serviceLabel: String,
    openLabel: String,
    searchActionLabel: String,
    onClick: () -> Unit,
) {
    YoinDropdownMenuItem(
        text = account.displayName.ifBlank { serviceLabel },
        leadingIcon = {
            Icon(
                imageVector = providerLogo(account.provider),
                contentDescription = serviceLabel,
                modifier = Modifier.size(22.dp),
            )
        },
        trailingIcon = {
            Text(
                text = if (account.directOpen) openLabel else searchActionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (account.directOpen) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        onClick = onClick,
        textStyle = MaterialTheme.typography.titleMedium,
        contentPadding = MenuItemPadding,
    )
}

private val MenuItemPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)

private fun providerLogo(provider: String?): ImageVector = when (provider) {
    MediaId.PROVIDER_SPOTIFY -> ProviderKind.SPOTIFY.serviceIdentity.glyph
    MediaId.PROVIDER_APPLE_MUSIC -> ProviderKind.APPLE_MUSIC.serviceIdentity.glyph
    MediaId.PROVIDER_PLEX -> ProviderKind.PLEX.serviceIdentity.glyph
    else -> ProviderKind.SUBSONIC.serviceIdentity.glyph
}

private val SPLIT_BUTTON_HEIGHT = 40.dp

@Composable
private fun Lines(fromShare: Boolean, metadata: MusicLinkMetadata?, serviceName: String) {
    val fallback = stringResource(
        if (fromShare) R.string.open_in_link_shared else R.string.open_in_link_in_clipboard,
        serviceName,
    )
    val title = metadata?.title?.takeIf(String::isNotBlank)
    val artist = metadata?.artist?.takeIf(String::isNotBlank)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (title != null) {
            // The song and its artist scroll rather than ending in "…" (YOI-71), each hugging its text.
            val running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced
            MarqueeText(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                running = running,
                modifier = Modifier.width(IntrinsicSize.Max),
            )
            if (artist != null) {
                MarqueeText(
                    text = artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    running = running,
                    modifier = Modifier.width(IntrinsicSize.Max),
                )
            }
        } else {
            Text(
                text = fallback,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Unified 54dp artwork slot with smooth spring-scale + fade reveal when loaded (never hard-cuts in). */
@Composable
private fun Cover(url: String?, kind: YoinMusicLinkKind) {
    var loaded by remember(url) { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "openInCoverAlpha",
    )
    val scale by animateFloatAsState(
        targetValue = if (loaded) 1f else 0.90f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "openInCoverScale",
    )
    Box(
        modifier = Modifier
            .size(54.dp)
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
            modifier = Modifier.graphicsLayer {
                this.alpha = 1f - alpha
            },
        )
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        this.alpha = alpha
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
    }
}

internal fun serviceNameRes(service: YoinMusicLinkService): Int = when (service) {
    YoinMusicLinkService.Spotify -> R.string.settings_service_name_spotify
    YoinMusicLinkService.AppleMusic -> R.string.settings_service_name_apple
    YoinMusicLinkService.Tidal -> R.string.open_in_service_tidal
    YoinMusicLinkService.Qobuz -> R.string.open_in_service_qobuz
    YoinMusicLinkService.QQMusic -> R.string.open_in_service_qq_music
    YoinMusicLinkService.NetEaseMusic -> R.string.open_in_service_netease
    YoinMusicLinkService.AmazonMusic -> R.string.open_in_service_amazon
    YoinMusicLinkService.LineMusic -> R.string.open_in_service_line
    YoinMusicLinkService.Deezer -> R.string.open_in_service_deezer
}

@Composable
private fun serviceName(provider: String?): String = stringResource(
    when (provider) {
        MediaId.PROVIDER_SPOTIFY -> R.string.settings_service_name_spotify
        MediaId.PROVIDER_APPLE_MUSIC -> R.string.settings_service_name_apple
        MediaId.PROVIDER_PLEX -> R.string.settings_service_name_plex
        MediaId.PROVIDER_LOCAL -> R.string.settings_service_name_local
        else -> R.string.settings_service_name_subsonic
    },
)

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
    way = OpenInWay.Routed,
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
