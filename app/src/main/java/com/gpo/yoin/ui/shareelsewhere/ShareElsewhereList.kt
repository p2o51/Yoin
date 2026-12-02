package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.SharePhase
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/*
 * Direction A, "service list": each service is a section (badge + name), its best match a hero row with the one
 * Share disc; more versions fold under "N more"; song.link's card leads; services Yoin can't search and services
 * with nothing sit quietly at the bottom.
 */

@Composable
internal fun ShareListLayout(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    initiallyExpanded: Set<YoinMusicLinkService> = emptySet(),
) {
    val listState = rememberLazyListState()
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().sheetScrollEdge(listState),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp + bottomPadding),
        verticalArrangement = Arrangement.spacedBy(SectionGap),
    ) {
        var order = 0
        state.aggregateCard?.let { card ->
            val at = order++
            item(key = "aggregate") {
                AggregateCard(card.url, card.serviceCount, actions, Modifier.animateItem().staggerIn(at))
            }
        }
        state.sections.forEach { slot ->
            val at = order++
            item(key = slot.service.name) {
                ServiceSection(
                    slot = slot,
                    state = state,
                    actions = actions,
                    expanded = slot.service in expanded,
                    onToggle = { expanded = if (slot.service in expanded) expanded - slot.service else expanded + slot.service },
                    modifier = Modifier.animateItem().staggerIn(at),
                )
            }
        }
        if (state.nothingFound) {
            val at = order++
            item(key = "nothing") { NothingFound(state, actions, Modifier.animateItem().staggerIn(at)) }
        }
        if (state.webOnly.isNotEmpty()) {
            val at = order++
            item(key = "web") { WebSearchGroup(state.webOnly, actions, Modifier.animateItem().staggerIn(at)) }
        }
        if (state.empty.isNotEmpty() && !state.nothingFound) {
            val at = order++
            item(key = "empty") { NoResultsLine(state.empty, Modifier.animateItem().staggerIn(at)) }
        }
        if (state.phase == SharePhase.Done && state.sections.any { it.result is ServiceResult.Found }) {
            item(key = "hint") { HoldHint(Modifier.animateItem()) }
        }
    }
}

@Composable
private fun ServiceSection(
    slot: ServiceSlot,
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val result = slot.result
    Column(modifier.fillMaxWidth()) {
        ServiceHeader(
            service = slot.service,
            trailing = (result as? ServiceResult.Found)?.candidates?.size?.takeIf { it > 1 }?.let { count ->
                { MoreToggle(count - 1, expanded, onToggle) }
            },
            modifier = Modifier.heightIn(min = 32.dp),
        )
        Spacer(Modifier.size(4.dp))
        val spatial = YoinMotion.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
        AnimatedContent(
            targetState = result,
            contentKey = { it::class },
            transitionSpec = {
                YoinMotion.fadeIn(YoinMotionRole.Expressive) togetherWith YoinMotion.fadeOut(YoinMotionRole.Expressive) using SizeTransform(clip = false) { _, _ -> spatial }
            },
            label = "shareSection",
        ) { shown ->
            when (shown) {
                ServiceResult.Loading -> SkeletonHero(slot.service)
                is ServiceResult.Failed -> FailedRow(slot.service, shown.reason, actions)
                is ServiceResult.Found -> FoundGroup(shown.candidates, state, actions, expanded)
                else -> Spacer(Modifier.size(0.dp))
            }
        }
    }
}

@Composable
private fun MoreToggle(more: Int, expanded: Boolean, onToggle: () -> Unit) {
    TextButton(onClick = onToggle, modifier = Modifier.handPointer()) {
        Text(
            text = if (expanded) stringResource(R.string.share_elsewhere_less) else pluralStringResource(R.plurals.share_elsewhere_more, more, more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            if (expanded) YoinSymbols.ChevronUp else YoinSymbols.ChevronDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun FoundGroup(
    candidates: List<ShareCandidate>,
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    expanded: Boolean,
) {
    val rest = candidates.drop(1)
    val count = 1 + if (expanded) rest.size else 0
    Column(verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
        CandidateRow(candidates.first(), state, actions, hero = true, shape = settingsSegmentShape(0, count))
        AnimatedVisibility(
            visible = expanded,
            enter = YoinMotion.expandVertically(YoinMotionRole.Expressive) + YoinMotion.fadeIn(YoinMotionRole.Expressive),
            exit = YoinMotion.shrinkVertically(YoinMotionRole.Expressive) + YoinMotion.fadeOut(YoinMotionRole.Expressive),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
                rest.forEachIndexed { i, candidate ->
                    CandidateRow(candidate, state, actions, hero = false, shape = settingsSegmentShape(i + 1, 1 + rest.size))
                }
            }
        }
    }
}

/**
 * One candidate. The hero (a service's best) reads first: a larger cover, the full title large, the artist,
 * then one quiet line of album / length with the "same recording" badge. The whole row shares; the disc says so.
 */
@Composable
internal fun CandidateRow(
    candidate: ShareCandidate,
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    hero: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val menu = rememberMenuState()
    Box(modifier) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = shape, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shareTarget(candidate.url, actions, onShare = { actions.onShare(candidate) }, menu = menu)
                    .padding(start = 12.dp, end = 12.dp, top = if (hero) 12.dp else 10.dp, bottom = if (hero) 12.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CandidateArt(candidate, if (hero) HeroArt else AltArt)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = candidate.title,
                        style = if (hero) {
                            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hero && candidate.kind != ShareKind.Artist) {
                        candidate.artist?.takeIf(String::isNotBlank)?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    CandidateMeta(
                        candidate = candidate,
                        subject = state.subject,
                        withArtist = !hero && candidate.kind != ShareKind.Artist,
                        modifier = Modifier.padding(top = if (hero) 4.dp else 2.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                ShareDisc(
                    onClick = { actions.onShare(candidate) },
                    contentDescription = stringResource(R.string.share_elsewhere_share_on, serviceName(candidate.service)),
                    size = if (hero) 44.dp else 36.dp,
                )
            }
        }
        ShareTargetMenu(candidate.url, actions, menu)
    }
}

@Composable
private fun SkeletonHero(service: YoinMusicLinkService) {
    val alpha = skeletonAlpha()
    val label = stringResource(R.string.share_elsewhere_searching, serviceName(service))
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = settingsSegmentShape(0, 1),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SkeletonBlock(width = HeroArt, height = HeroArt, alpha = alpha, shape = com.gpo.yoin.ui.theme.YoinArtworkShapes.Thumb)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBlock(width = 150.dp, height = 14.dp, alpha = alpha)
                SkeletonBlock(width = 96.dp, height = 12.dp, alpha = alpha)
                SkeletonBlock(width = 120.dp, height = 10.dp, alpha = alpha)
            }
        }
    }
}

@Composable
internal fun FailedRow(service: YoinMusicLinkService, reason: ShareFailure, actions: ShareElsewhereActions) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = settingsSegmentShape(0, 1), modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    if (reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { actions.onRetry(service) }, modifier = Modifier.handPointer()) {
                Icon(YoinSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.share_elsewhere_retry))
            }
        }
    }
}

/** Services Yoin can't search: one quiet group of "Search on …" rows that open the service's own search. */
@Composable
internal fun WebSearchGroup(slots: List<ServiceSlot>, actions: ShareElsewhereActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.share_elsewhere_search_in_apps),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() },
        )
        Column(verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
            slots.forEachIndexed { i, slot ->
                val url = (slot.result as? ServiceResult.SearchOnWeb)?.url ?: return@forEachIndexed
                Surface(
                    onClick = { actions.onOpen(url) },
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = settingsSegmentShape(i, slots.size),
                    modifier = Modifier.fillMaxWidth().handPointer(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ServiceBadge(slot.service, size = 26.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.share_elsewhere_search_on, serviceName(slot.service)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            YoinSymbols.Launch,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/** "No results  Qobuz  LINE MUSIC": the services that found nothing, on one quiet line. */
@Composable
internal fun NoResultsLine(services: List<YoinMusicLinkService>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.share_elsewhere_no_results),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        MetaLine(
            groups = services.map { MetaGroup.Plain(serviceName(it), muted = true) },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
    }
}

@Composable
internal fun HoldHint(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.share_elsewhere_hold_hint),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

/** Nothing anywhere: a short line, the text-only share, and where to change the words. */
@Composable
internal fun NothingFound(state: ShareElsewhereState, actions: ShareElsewhereActions, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(
                when (state.subject.kind) {
                    ShareKind.Track -> R.string.share_elsewhere_nothing_track
                    ShareKind.Album -> R.string.share_elsewhere_nothing_album
                    ShareKind.Artist -> R.string.share_elsewhere_nothing_artist
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        FilledTonalButton(onClick = actions.onShareTextOnly, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.share_elsewhere_share_text))
        }
        Text(
            text = stringResource(R.string.share_elsewhere_edit_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.empty.isNotEmpty()) {
            NoResultsLine(state.empty, Modifier.padding(top = 8.dp).fillMaxWidth(0.9f))
        }
    }
}

private val SectionGap = 16.dp
internal val SegmentGap = 2.dp
private val HeroArt = 56.dp
private val AltArt = 44.dp
