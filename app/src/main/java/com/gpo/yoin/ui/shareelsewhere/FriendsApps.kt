package com.gpo.yoin.ui.shareelsewhere

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereServices
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.brand.ServiceLogo
import com.gpo.yoin.ui.component.FloatingActionsBox
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinButtonDefaults
import com.gpo.yoin.ui.component.floatingActionsField
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/*
 * "What do your friends listen on?" (owner 2026-12-02, 0.6.4): the landing's step, the one-time new-feature page
 * after the update, and Settings › Smart assist › Magic links & sharing all pick the same thing, the apps Share
 * elsewhere puts first. The parts here are shared by the three.
 */

/** Every app the panel can find a link on, as multi-select chips with their logos; picks keep their order. */
@Composable
internal fun FriendsAppsChips(
    selected: List<YoinMusicLinkService>,
    onToggle: (YoinMusicLinkService) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ShareElsewhereServices.order.forEach { service ->
            FriendsAppChip(service, service in selected) { onToggle(service) }
        }
    }
}

@Composable
private fun FriendsAppChip(service: YoinMusicLinkService, selected: Boolean, onClick: () -> Unit) {
    val haptics = rememberYoinHaptics()
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh,
        YoinMotion.defaultEffectsSpec(),
        label = "friendsChip",
    )
    val content by animateColorAsState(
        if (selected) scheme.onSecondaryContainer else scheme.onSurface,
        YoinMotion.defaultEffectsSpec(),
        label = "friendsChipText",
    )
    val outline by animateColorAsState(
        scheme.outlineVariant.copy(alpha = if (selected) 0f else scheme.outlineVariant.alpha),
        YoinMotion.defaultEffectsSpec(),
        label = "friendsChipOutline",
    )
    val reduced = rememberShareReducedMotion()
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(container)
            .border(1.dp, outline, CircleShape)
            .semantics {
                role = Role.Checkbox
                this.selected = selected
            }
            .handPointer()
            .clickable {
                haptics.performToggle(!selected)
                onClick()
            }
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ServiceBadge(service, size = 30.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = serviceName(service),
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
        )
        // Its gap comes and goes with it: as the row's own spacing it would jump in and out at either end.
        AnimatedVisibility(
            visible = selected,
            enter = YoinMotion.fadeIn(YoinMotionRole.Standard) +
                if (reduced) EnterTransition.None else YoinMotion.expandHorizontally(YoinMotionRole.Standard, expandFrom = Alignment.Start),
            exit = YoinMotion.fadeOut(YoinMotionRole.Standard) +
                if (reduced) ExitTransition.None else YoinMotion.shrinkHorizontally(YoinMotionRole.Standard, shrinkTowards = Alignment.Start),
        ) {
            Icon(
                YoinSymbols.Check,
                contentDescription = null,
                tint = content,
                modifier = Modifier.padding(start = 8.dp).size(16.dp),
            )
        }
    }
}

/**
 * The feature in one picture: a Share button held (a press ring breathing around the finger), then the panel's
 * tiles with the friends' apps first. [apps]: what to show on the tiles (the picks, or two examples).
 */
@Composable
internal fun HoldShareIllustration(
    apps: List<YoinMusicLinkService>,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val scheme = MaterialTheme.colorScheme
    val ring = if (animate) {
        val transition = rememberInfiniteTransition(label = "holdRing")
        // motion-allow: a looping press ring runs on a clock, a spring can't loop
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "holdRingProgress")
    } else {
        null
    }
    val shown = (apps.ifEmpty { listOf(YoinMusicLinkService.QQMusic, YoinMusicLinkService.AppleMusic) }).take(3)
    Surface(color = container, shape = RoundedCornerShape(20.dp), modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // The held Share button.
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                Box(
                    Modifier
                        .size(64.dp)
                        .graphicsLayer {
                            // Read here only: it never stops, and the rest of the picture is still.
                            val at = ring?.value ?: 0.6f
                            scaleX = 0.7f + 0.3f * at
                            scaleY = 0.7f + 0.3f * at
                            alpha = 1f - at
                        }
                        .background(scheme.primary.copy(alpha = 0.35f), CircleShape),
                )
                Box(Modifier.size(44.dp).background(scheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(YoinSymbols.Share, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(20.dp))
                }
            }
            Icon(YoinSymbols.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            // The panel's tiles, friends' apps first.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                shown.forEachIndexed { i, service ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (i == 0) serviceWash(service, scheme.surfaceContainerLow, 0.16f) else scheme.surfaceContainerLow)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ServiceBadge(service, size = 22.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = serviceName(service),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Box(Modifier.size(18.dp).background(scheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(YoinSymbols.Share, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(10.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * A link coming in, in one picture: a chat message holding a friend's link, then Yoin's card for it (the clipboard
 * card, or what "Open in Yoin" in the share menu brings up) with its Open in Yoin button.
 */
@Composable
internal fun ReceiveLinkIllustration(modifier: Modifier = Modifier, container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    val scheme = MaterialTheme.colorScheme
    Surface(color = container, shape = RoundedCornerShape(20.dp), modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // The friend's message: a link, with its app's logo.
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 4.dp))
                    .background(scheme.surfaceContainerLowest)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ServiceBadge(YoinMusicLinkService.Spotify, size = 22.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "open.spotify.com/track/…", // i18n-allow: a link, the same in every language
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Icon(YoinSymbols.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            // Yoin's card for it.
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainerLowest)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(scheme.tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(YoinSymbols.MusicNote, contentDescription = null, tint = scheme.onTertiaryContainer, modifier = Modifier.size(13.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.width(46.dp).height(5.dp).clip(CircleShape).background(scheme.onSurface.copy(alpha = 0.55f)))
                        Box(Modifier.width(30.dp).height(4.dp).clip(CircleShape).background(scheme.onSurface.copy(alpha = 0.3f)))
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(scheme.primary)
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.open_in_share_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 魔法链接与魔法分享 in two directions, one page: (1) links you get open in Yoin, (2) links you send go out as your
 * friends' apps' links, with the friends' apps question attached to (2) (its chips are the page's action).
 * [question]: show the question above the chips (the landing asks it in the mascot's bubble instead).
 */
@Composable
internal fun MagicTwoWays(
    friends: List<YoinMusicLinkService>,
    onToggle: (YoinMusicLinkService) -> Unit,
    modifier: Modifier = Modifier,
    question: Boolean = true,
    animate: Boolean = true,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainer,
) {
    // The pictures sit one step up from their section.
    val scheme = MaterialTheme.colorScheme
    val inner = if (container == scheme.surfaceContainerHigh) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WaySection(container, YoinSymbols.Link, stringResource(R.string.magic_receive_label), stringResource(R.string.magic_receive_body)) {
            ReceiveLinkIllustration(container = inner)
        }
        WaySection(container, YoinSymbols.Share, stringResource(R.string.magic_send_label), stringResource(R.string.magic_send_body)) {
            HoldShareIllustration(friends, animate = animate, container = inner)
            if (question) {
                Text(
                    text = stringResource(R.string.friends_apps_question),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 6.dp).seamFade().semantics { heading() },
                )
            }
            FriendsAppsChips(
                selected = friends,
                onToggle = onToggle,
                modifier = Modifier.padding(top = if (question) 0.dp else 4.dp).seamFade(),
            )
        }
    }
}

/** One direction: its symbol and label, one plain line, then its picture (and, for sending, the question). */
@Composable
private fun WaySection(
    container: androidx.compose.ui.graphics.Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    body: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    // Under a floating pill (the new-feature page) the section and its pictures break into the halftone;
    // its words and chips pass under whole. Outside a seam viewport both marks do nothing.
    Surface(color = container, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().seamDissolve()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.seamFade()) {
                Box(
                    Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.seamFade(),
            )
            content()
        }
    }
}

/**
 * 魔法链接与魔法分享 as a page of its own (新功能): after the update, once, for listeners who went through the landing
 * before it asked (docs/share-elsewhere.md). Both directions, the friends' apps question on the second. 完成 saves the picks
 * (with none picked it leaves them empty, as back does). Either way it doesn't come back; Settings › Smart assist › Magic
 * links & sharing keeps the same choice. 完成 floats in the bar's pill and the page scrolls on under it (YOI-54): no fixed
 * bottom bar, and no 跳过 beside it — back already skips, and 完成 with nothing picked does too.
 */
@Composable
internal fun FriendsAppsPromptPage(
    initial: List<YoinMusicLinkService>,
    onDone: (List<YoinMusicLinkService>) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    var picked by remember { mutableStateOf(initial) }
    BackHandler(onBack = onSkip)
    val page = MaterialTheme.colorScheme.surface
    val haptics = rememberYoinHaptics()
    Surface(color = page, modifier = modifier.fillMaxSize()) {
        FloatingActionsBox(
            modifier = Modifier
                .fillMaxSize()
                // The bottom is the pill's: it clears the navigation bar and the keyboard itself.
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
            actions = { buttonHeight ->
                YoinButton(
                    onClick = {
                        haptics.performConfirm()
                        if (picked.isEmpty()) onSkip() else onDone(picked)
                    },
                    colors = ButtonDefaults.buttonColors(),
                    contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
                    modifier = Modifier
                        .weight(1f)
                        .height(buttonHeight)
                        .handPointer(),
                ) {
                    Text(stringResource(R.string.friends_apps_done), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            },
        ) { bottomPadding ->
            val scroll = rememberScrollState()
            Column(
                Modifier
                    .fillMaxSize()
                    .floatingActionsField(scroll, page, top = SeamTop.None)
                    .verticalScroll(scroll),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .widthIn(max = 560.dp)
                        .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = bottomPadding),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    com.gpo.yoin.ui.component.doodle.ElsewhereDoodle(
                        Modifier
                            .padding(top = 16.dp)
                            .widthIn(max = 220.dp)
                            .fillMaxWidth()
                            .aspectRatio(260f / 170f)
                            .align(Alignment.CenterHorizontally),
                    )
                    Text(
                        text = stringResource(R.string.friends_apps_new),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.settings_music_links_title),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    MagicTwoWays(
                        friends = picked,
                        onToggle = { service -> picked = if (service in picked) picked - service else picked + service },
                        animate = animate,
                    )
                }
            }
        }
    }
}

/**
 * Mounted by MainActivity above the shell, after the landing: the new-feature page, decided once per launch
 * ([shouldAskFriendsApps]). A first run is still in the landing then (which asks the same question and marks it
 * seen), so only a listener who finished the landing on an earlier version sees it, once.
 */
@Composable
fun FriendsAppsPromptHost(landingShowing: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as? com.gpo.yoin.YoinApplication ?: return
    val store = app.container.friendsAppsStore
    val landing = remember(context) { com.gpo.yoin.ui.landing.SharedPrefsLandingStore(context) }
    var showing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Boolean?>(null) }
    val friendsApps by store.friendsApps.collectAsState()
    androidx.compose.runtime.LaunchedEffect(landingShowing) {
        if (showing == null) showing = shouldAskFriendsAppsNow(landing.isDone(), landingShowing, store)
    }
    // Over Home: the launch splash's mark has no header mark to land on (it fades instead).
    if (showing == true) androidx.compose.runtime.SideEffect { com.gpo.yoin.ui.launch.LaunchSplash.onHomeCovered() }
    AnimatedVisibility(
        visible = showing == true,
        enter = YoinMotion.fadeIn(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) +
            YoinMotion.slideInVertically(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) { it / 8 },
        exit = YoinMotion.fadeOut(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) +
            YoinMotion.slideOutVertically(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) { it / 8 },
    ) {
        FriendsAppsPromptPage(
            initial = friendsApps,
            onDone = { picked ->
                store.setFriendsApps(picked)
                store.markPromptSeen()
                showing = false
            },
            onSkip = {
                store.markPromptSeen()
                showing = false
            },
        )
    }
}

private fun shouldAskFriendsAppsNow(
    landingDone: Boolean,
    landingShowing: Boolean,
    store: com.gpo.yoin.data.shareelsewhere.FriendsAppsStore,
): Boolean = com.gpo.yoin.data.shareelsewhere.shouldAskFriendsApps(landingDone, landingShowing, store)
