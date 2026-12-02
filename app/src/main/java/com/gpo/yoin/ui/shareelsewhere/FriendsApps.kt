package com.gpo.yoin.ui.shareelsewhere

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion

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
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(container)
            .then(if (selected) Modifier else Modifier.border(1.dp, scheme.outlineVariant, CircleShape))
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
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ServiceBadge(service, size = 30.dp)
        Text(
            text = serviceName(service),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
            maxLines = 1,
        )
        AnimatedVisibility(visible = selected) {
            Icon(YoinSymbols.Check, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * The feature in one picture: a Share button held (a press ring breathing around the finger), then the panel's
 * tiles with the friends' apps first. [apps]: what to show on the tiles (the picks, or two examples).
 */
@Composable
internal fun HoldShareIllustration(apps: List<YoinMusicLinkService>, modifier: Modifier = Modifier, animate: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    val ring = if (animate) {
        val transition = rememberInfiniteTransition(label = "holdRing")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "holdRingProgress").value
    } else {
        0.6f
    }
    val shown = (apps.ifEmpty { listOf(YoinMusicLinkService.QQMusic, YoinMusicLinkService.AppleMusic) }).take(3)
    Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp), modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // The held Share button.
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                Box(
                    Modifier
                        .size(64.dp)
                        .graphicsLayer {
                            scaleX = 0.7f + 0.3f * ring
                            scaleY = 0.7f + 0.3f * ring
                            alpha = 1f - ring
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

/** The picture and its one line, under the chips once something is picked. */
@Composable
internal fun FriendsFeatureNote(apps: List<YoinMusicLinkService>, modifier: Modifier = Modifier, animate: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HoldShareIllustration(apps, animate = animate)
        Text(
            text = stringResource(R.string.friends_apps_explain),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/**
 * The question as a page of its own: after the update, once, for listeners who went through the landing before
 * it asked (docs/share-elsewhere.md). 完成 saves the picks; 跳过 / back leaves them empty. Either way it doesn't
 * come back; Settings › Smart assist › Magic links & sharing keeps the same choice.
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
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.friends_apps_new),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 24.dp),
                )
                Text(
                    text = stringResource(R.string.friends_apps_question),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.friends_apps_prompt_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FriendsAppsChips(
                    selected = picked,
                    onToggle = { service -> picked = if (service in picked) picked - service else picked + service },
                    modifier = Modifier.padding(top = 8.dp),
                )
                FriendsFeatureNote(picked, Modifier.padding(top = 8.dp), animate = animate)
            }
            Row(
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onSkip, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.friends_apps_skip))
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { onDone(picked) },
                    enabled = picked.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(),
                    modifier = Modifier.height(48.dp).handPointer(),
                ) {
                    Text(stringResource(R.string.friends_apps_done))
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
    androidx.compose.runtime.LaunchedEffect(landingShowing) {
        if (showing == null) showing = shouldAskFriendsAppsNow(landing.isDone(), landingShowing, store)
    }
    AnimatedVisibility(
        visible = showing == true,
        enter = YoinMotion.fadeIn(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) +
            YoinMotion.slideInVertically(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) { it / 8 },
        exit = YoinMotion.fadeOut(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) +
            YoinMotion.slideOutVertically(com.gpo.yoin.ui.theme.YoinMotionRole.Standard) { it / 8 },
    ) {
        FriendsAppsPromptPage(
            initial = store.friendsApps.value,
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
