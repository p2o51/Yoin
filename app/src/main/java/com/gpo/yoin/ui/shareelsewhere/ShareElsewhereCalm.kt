package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.AggregateState
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereMatcher
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareMatch
import com.gpo.yoin.data.shareelsewhere.SharePhase
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.brand.ServiceLogo
import com.gpo.yoin.ui.component.YoinRetrySymbol
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.ui.tips.demoTarget

/** Which look the panel wears while the owner picks one (2026-12-24). */
internal enum class ShareLook {
    Now,

    /** The app's logo leads each tile. */
    Logos,

    /** The match's cover leads each tile, the app's logo on its corner. */
    Covers,
}

internal val LocalShareLook = compositionLocalOf { ShareLook.Now }

/*
 * The calmer panel (owner 2026-12-24: the panel "has no beauty, rework it"). The song leads; one filled bar, the
 * universal link, is the only strong colour; every app's tile wears the same quiet surface, so the logos (or the
 * covers) carry the colour. A tile's tap shares; its two actions are a plain 搜索 and a tonal 分享, in one column.
 */
@Composable
internal fun ShareCalmLayout(look: ShareLook, state: ShareElsewhereState, actions: ShareElsewhereActions, bottomPadding: Dp, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val reduced = rememberShareReducedMotion()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = ((maxWidth - 32.dp + Gap) / (MinTile + Gap)).toInt().coerceIn(2, 4)
        Column(
            Modifier
                .fillMaxSize()
                .sheetScrollEdge(scroll)
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 24.dp + bottomPadding),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            AnimatedVisibility(
                visible = !state.queryEdited && state.aggregate != AggregateState.Unavailable,
                enter = EnterTransition.None,
                exit = if (reduced) ExitTransition.None else YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
            ) {
                UniversalLink(state.aggregateCard, actions, reduced, Modifier.padding(bottom = 8.dp))
            }
            state.tiles.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    row.forEach { slot ->
                        key(slot.service) {
                            CalmTile(look, slot, state, actions, reduced, Modifier.weight(1f).demoTarget("shareTile-${slot.service.name}"))
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (state.rows.isNotEmpty()) InTheirApps(state.rows, actions)
            if (state.nothingFound) NothingFound(state, actions)
            if (state.phase == SharePhase.Done && state.tiles.any { it.result is ServiceResult.Found }) HoldHint()
        }
    }
}

/** song.link's page, for every friend at once: the panel's one filled bar. */
@Composable
private fun UniversalLink(card: AggregateState.Ready?, actions: ShareElsewhereActions, reduced: Boolean, modifier: Modifier) {
    val menu = rememberMenuState()
    val ink = MaterialTheme.colorScheme.onPrimary
    Box(modifier) {
        Surface(color = MaterialTheme.colorScheme.primary, contentColor = ink, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .then(if (card != null) Modifier.shareTarget(card.url, actions, onShare = { actions.onShareAggregate(card.url) }, menu = menu) else Modifier)
                    .height(76.dp)
                    .padding(start = 28.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.share_elsewhere_aggregate_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                    Text(
                        stringResource(R.string.share_elsewhere_aggregate_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                YoinFill(card, reduced, Modifier.size(width = Button * 2, height = Button)) { ready ->
                    if (ready != null) {
                        Row {
                            PlainIcon(YoinSymbols.Launch, stringResource(R.string.share_elsewhere_view), ink.copy(alpha = 0.8f)) { actions.onOpen(ready.url) }
                            PlainIcon(YoinSymbols.Share, stringResource(R.string.share_elsewhere_share_on, "song.link"), ink) { actions.onShareAggregate(ready.url) } // i18n-allow: the service's own name
                        }
                    }
                }
            }
        }
        card?.let { ShareTargetMenu(it.url, actions, menu) }
    }
}

@Composable
private fun <T> YoinFill(value: T, reduced: Boolean, modifier: Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = value,
        transitionSpec = { YoinMotion.fillInPlace(reduced) },
        contentKey = { it != null },
        label = "shareCalmFill",
        modifier = modifier,
    ) { content(it) }
}

@Composable
private fun CalmTile(look: ShareLook, slot: ServiceSlot, state: ShareElsewhereState, actions: ShareElsewhereActions, reduced: Boolean, modifier: Modifier) {
    val result = slot.result
    val match = (result as? ServiceResult.Found)?.let { state.shown(slot.service) }
    val name = serviceName(slot.service)
    val menu = rememberMenuState()
    val transition: Transition<ServiceResult> = updateTransition(result, label = "shareCalmTile-${slot.service.name}")
    val press = when {
        match != null -> Modifier.shareTarget(match.url, actions, onShare = { actions.onShare(match) }, menu = menu)
        result is ServiceResult.SearchOnWeb -> Modifier.handPointer().clickable { actions.onOpen(result.url) }
        else -> Modifier
    }
    Box(modifier) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.then(press).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).height(if (look == ShareLook.Covers) 148.dp else 124.dp)) {
                Column(Modifier.weight(1f).padding(top = 8.dp, bottom = 6.dp)) {
                    if (look == ShareLook.Covers) {
                        Box(Modifier.size(width = CoverSize + 12.dp, height = CoverSize)) {
                            if (match != null) {
                                CandidateArt(match, CoverSize)
                            } else {
                                Box(Modifier.size(CoverSize).clip(YoinArtworkShapes.Thumb).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                            }
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .offset(y = 6.dp)
                                    .size(30.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { ServiceLogo(slot.service, size = 20.dp) }
                        }
                    } else {
                        Box(Modifier.height(32.dp), contentAlignment = Alignment.CenterStart) { ServiceLogo(slot.service, size = 32.dp) }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    transition.AnimatedFace(reduced, Modifier.fillMaxWidth().height(36.dp)) { shown ->
                        TileLines(shown, (shown as? ServiceResult.Found)?.let { state.shown(slot.service) }, state)
                    }
                }
                transition.AnimatedFace(reduced, Modifier.width(Button).height(if (look == ShareLook.Covers) 148.dp else 124.dp)) { shown ->
                    Column(verticalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize()) {
                        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                        if (shown != ServiceResult.Loading && shown !is ServiceResult.SearchOnWeb) {
                            PlainIcon(YoinSymbols.Search, stringResource(R.string.share_elsewhere_search), quiet) { actions.onRepick(slot.service) }
                        } else {
                            Spacer(Modifier.size(Button))
                        }
                        when (shown) {
                            is ServiceResult.Found -> TonalIcon(YoinSymbols.Share, stringResource(R.string.share_elsewhere_share_on, name)) { match?.let(actions.onShare) }
                            is ServiceResult.Failed -> TonalIcon(YoinRetrySymbol, stringResource(R.string.share_elsewhere_retry)) { actions.onRetry(slot.service) }
                            is ServiceResult.SearchOnWeb -> PlainIcon(YoinSymbols.Launch, stringResource(R.string.share_elsewhere_search_on, name), quiet) { actions.onOpen(shown.url) }
                            else -> Unit
                        }
                    }
                }
            }
        }
        match?.let { ShareTargetMenu(it.url, actions, menu) }
    }
}

@Composable
private fun Transition<ServiceResult>.AnimatedFace(reduced: Boolean, modifier: Modifier, content: @Composable (ServiceResult) -> Unit) {
    AnimatedContent(transitionSpec = { YoinMotion.fillInPlace(reduced) }, contentKey = { it::class }, modifier = modifier) { content(it) }
}

/** What the tile would send: its title, then its length and how sure Yoin is. */
@Composable
private fun TileLines(result: ServiceResult, match: ShareCandidate?, state: ShareElsewhereState) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall
    when {
        match != null -> Column {
            Text(match.title, style = style, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val off = match.otherVersion || ShareElsewhereMatcher.durationOff(state.subject, match)
                val fact = when (match.kind) {
                    ShareKind.Track -> match.durationSec?.takeIf { it > 0 }?.let(::formatDuration)
                    ShareKind.Album -> match.year?.toString() ?: match.trackCount?.let { pluralStringResource(R.plurals.share_elsewhere_tracks, it, it) }
                    ShareKind.Artist -> null
                }
                fact?.let { Text(it, style = style.withTabularFigures(), color = if (off) MaterialTheme.colorScheme.tertiary else quiet, maxLines = 1) }
                val strong = style.copy(fontWeight = FontWeight.SemiBold)
                if (match.match == ShareMatch.SameRecording) {
                    Text(stringResource(R.string.share_elsewhere_same_recording), style = strong, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                } else if (match.otherVersion) {
                    Text(stringResource(R.string.share_elsewhere_other_version), style = strong, color = MaterialTheme.colorScheme.tertiary, maxLines = 1)
                }
            }
        }
        result == ServiceResult.Loading -> {
            val alpha = skeletonAlpha()
            Column(Modifier.padding(top = 5.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBlock(width = 84.dp, height = 8.dp, alpha = alpha)
                SkeletonBlock(width = 48.dp, height = 8.dp, alpha = alpha)
            }
        }
        else -> Text(
            stringResource(
                when (result) {
                    is ServiceResult.Failed -> if (result.reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed
                    is ServiceResult.SearchOnWeb -> R.string.share_elsewhere_search_in_apps
                    else -> R.string.share_elsewhere_no_results
                },
            ),
            style = style,
            color = quiet,
            maxLines = 2,
        )
    }
}

/** The services Yoin can't search: one long bar at the bottom, said once, each logo opening that app's own search. */
@Composable
private fun InTheirApps(slots: List<ServiceSlot>, actions: ShareElsewhereActions) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(
            stringResource(R.string.share_elsewhere_search_in_apps),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
        )
        // One row for up to five; more wrap at four.
        val perRow = if (slots.size <= 5) slots.size.coerceAtLeast(4) else 4
        slots.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { slot ->
                    val url = (slot.result as? ServiceResult.SearchOnWeb)?.url
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .handPointer()
                            .clickable(enabled = url != null) { url?.let(actions.onOpen) }
                            .demoTarget("shareRow-${slot.service.name}")
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.height(28.dp), contentAlignment = Alignment.Center) { ServiceLogo(slot.service, size = 28.dp) }
                        Text(
                            serviceName(slot.service),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PlainIcon(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(Modifier.size(Button).clip(CircleShape).handPointer().clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun TonalIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(Button).padding(2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).handPointer().clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
}

private val Gap = 8.dp
private val MinTile = 168.dp
private val Button = 44.dp
private val CoverSize = 64.dp
