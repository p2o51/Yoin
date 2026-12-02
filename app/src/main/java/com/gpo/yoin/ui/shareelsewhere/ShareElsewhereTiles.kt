package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.data.shareelsewhere.ShareMatch
import com.gpo.yoin.data.shareelsewhere.SharePhase
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.withTabularFigures

/*
 * Direction C, "pick an app": a grid of large service tiles, each wearing its mark and its best match; a tap on
 * a tile shares that match, a hold opens the service's other versions in place (with Copy / Open there).
 */

@Composable
internal fun ShareTilesLayout(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    initiallyOpen: YoinMusicLinkService? = null,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    AnimatedContent(
        targetState = open?.takeIf { service -> state.slots.any { it.service == service && it.result is ServiceResult.Found } },
        transitionSpec = {
            YoinMotion.fadeIn(YoinMotionRole.Expressive) togetherWith YoinMotion.fadeOut(YoinMotionRole.Expressive)
        },
        label = "tilesDetail",
        modifier = modifier.fillMaxSize(),
    ) { service ->
        if (service == null) {
            TileGrid(state, actions, bottomPadding, onOpen = { open = it })
        } else {
            TileDetail(service, state, actions, bottomPadding, onBack = { open = null })
        }
    }
}

@Composable
private fun TileGrid(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    onOpen: (YoinMusicLinkService) -> Unit,
) {
    val gridState = rememberLazyGridState()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(TileMinWidth),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp + bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        state.aggregateCard?.let { card ->
            item(key = "aggregate", span = { GridItemSpan(maxLineSpan) }) {
                AggregateCard(card.url, card.serviceCount, actions, Modifier.animateItem().staggerIn(0).padding(bottom = 6.dp))
            }
        }
        itemsIndexed(state.sections, key = { _, slot -> slot.service.name }) { i, slot ->
            ServiceTile(slot, state, actions, onOpen, Modifier.animateItem().staggerIn(i + 1))
        }
        itemsIndexed(state.webOnly, key = { _, slot -> "web:" + slot.service.name }) { i, slot ->
            WebTile(slot, actions, Modifier.animateItem().staggerIn(state.sections.size + i + 1))
        }
        if (state.nothingFound) {
            item(key = "nothing", span = { GridItemSpan(maxLineSpan) }) { NothingFound(state, actions, Modifier.animateItem()) }
        }
        if (state.empty.isNotEmpty() && !state.nothingFound) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                NoResultsLine(state.empty, Modifier.animateItem().padding(top = 8.dp))
            }
        }
        if (state.phase == SharePhase.Done && state.sections.any { it.result is ServiceResult.Found }) {
            item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(R.string.share_elsewhere_tiles_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.animateItem().fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServiceTile(
    slot: ServiceSlot,
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    onOpen: (YoinMusicLinkService) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val result = slot.result
    val found = result as? ServiceResult.Found
    val best = found?.candidates?.firstOrNull()
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val shareLabel = stringResource(R.string.share_elsewhere_share_on, serviceName(slot.service))
    val othersLabel = stringResource(R.string.share_elsewhere_other_versions)
    Surface(
        color = if (best != null) serviceWash(slot.service, surface, 0.10f) else surface,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.fillMaxWidth().height(TileHeight),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .then(
                    if (best != null) {
                        Modifier
                            .handPointer()
                            .combinedClickable(
                                onClickLabel = shareLabel,
                                onClick = {
                                    haptics.performContextClick()
                                    actions.onShare(best)
                                },
                                onLongClickLabel = othersLabel,
                                onLongClick = {
                                    haptics.performLongPress()
                                    onOpen(slot.service)
                                },
                            )
                    } else {
                        Modifier
                    },
                )
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                ServiceBadge(slot.service, size = 40.dp)
                Spacer(Modifier.weight(1f))
                if (best != null) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(YoinSymbols.Share, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(17.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = serviceName(slot.service),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            when {
                best != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CandidateArt(best, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            // Two lines: the edition ("- 2022 Mix", "(Live)") is what tells versions apart.
                            Text(
                                text = best.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // Length first, the badge after it; a long badge ("Same recording") wraps under.
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                best.durationSec?.takeIf { it > 0 }?.let {
                                    Text(
                                        text = formatDuration(it),
                                        style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                                        color = if (best.otherVersion || com.gpo.yoin.data.shareelsewhere.ShareElsewhereMatcher.durationOff(state.subject, best)) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                    )
                                } ?: best.artist?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (best.match == ShareMatch.SameRecording) SameRecordingBadge(withIcon = false)
                                if (best.otherVersion) OtherVersionLabel()
                            }
                        }
                    }
                    // Always the line's height, so every tile's match sits at the same place.
                    val more = found.candidates.size - 1
                    Text(
                        text = if (more > 0) androidx.compose.ui.res.pluralStringResource(R.plurals.share_elsewhere_more, more, more) else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                result is ServiceResult.Failed -> {
                    Text(
                        text = stringResource(
                            if (result.reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { actions.onRetry(slot.service) },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                        modifier = Modifier.handPointer(),
                    ) {
                        Icon(YoinSymbols.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.share_elsewhere_retry))
                    }
                }
                else -> {
                    val alpha = skeletonAlpha()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SkeletonBlock(width = 36.dp, height = 36.dp, alpha = alpha, shape = com.gpo.yoin.ui.theme.YoinArtworkShapes.Thumb)
                        Spacer(Modifier.width(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SkeletonBlock(width = 84.dp, height = 12.dp, alpha = alpha)
                            SkeletonBlock(width = 48.dp, height = 10.dp, alpha = alpha)
                        }
                    }
                }
            }
        }
    }
}

/** A service Yoin can't search: an outlined tile (quieter than the filled ones) that opens its search. */
@Composable
private fun WebTile(slot: ServiceSlot, actions: ShareElsewhereActions, modifier: Modifier = Modifier) {
    val url = (slot.result as? ServiceResult.SearchOnWeb)?.url ?: return
    Surface(
        onClick = { actions.onOpen(url) },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.fillMaxWidth().height(TileHeight).handPointer(),
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                ServiceBadge(slot.service, size = 40.dp)
                Spacer(Modifier.weight(1f))
                Icon(YoinSymbols.Launch, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = serviceName(slot.service),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.share_elsewhere_search_on, serviceName(slot.service)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A held tile's other versions: the list rows (each with its Share disc and long-press Copy / Open). */
@Composable
private fun TileDetail(
    service: YoinMusicLinkService,
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    val candidates = (state.slots.firstOrNull { it.service == service }?.result as? ServiceResult.Found)?.candidates.orEmpty()
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().sheetScrollEdge(listState),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + bottomPadding),
        verticalArrangement = Arrangement.spacedBy(SegmentGap),
    ) {
        item(key = "back") {
            Column {
                TextButton(onClick = onBack, modifier = Modifier.handPointer(), contentPadding = PaddingValues(start = 4.dp, end = 12.dp)) {
                    Icon(YoinSymbols.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.share_elsewhere_back_to_apps))
                }
                ServiceHeader(service, Modifier.padding(top = 4.dp, bottom = 8.dp))
            }
        }
        candidates.forEachIndexed { i, candidate ->
            item(key = candidate.url) {
                CandidateRow(
                    candidate,
                    state,
                    actions,
                    hero = i == 0,
                    shape = settingsSegmentShape(i, candidates.size),
                    modifier = Modifier.staggerIn(i),
                )
            }
        }
    }
}

private val TileMinWidth = 160.dp
private val TileHeight = 196.dp
