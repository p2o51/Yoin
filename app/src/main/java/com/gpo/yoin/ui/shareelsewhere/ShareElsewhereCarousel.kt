package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/*
 * Direction B, "service cards": song.link's card, then one tall card per service in a row that swipes and snaps;
 * each card is the service's best match at cover size with a full-width Share button. The card at the start of
 * the row lists its other versions underneath.
 */

@Composable
internal fun ShareCarouselLayout(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val rowState = rememberLazyListState()
    val cards = state.sections
    val focused by remember(cards) {
        derivedStateOf {
            val info = rowState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()
            val index = if (first != null && first.offset < -first.size / 2) first.index + 1 else rowState.firstVisibleItemIndex
            cards.getOrNull(index)
        }
    }
    Column(
        modifier
            .fillMaxSize()
            .sheetScrollEdge(scroll)
            .verticalScroll(scroll)
            .padding(top = 12.dp, bottom = 24.dp + bottomPadding),
    ) {
        state.aggregateCard?.let { card ->
            AggregateCard(card.url, card.serviceCount, actions, Modifier.padding(horizontal = 16.dp).staggerIn(0))
            Spacer(Modifier.height(16.dp))
        }
        if (cards.isNotEmpty()) {
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                flingBehavior = rememberSnapFlingBehavior(rowState, SnapPosition.Start),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(cards, key = { _, slot -> slot.service.name }) { i, slot ->
                    ServiceCard(slot, state, actions, Modifier.animateItem().staggerIn(i + 1))
                }
            }
        }
        val others = (focused?.result as? ServiceResult.Found)?.candidates?.drop(1).orEmpty()
        val spatial = YoinMotion.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
        AnimatedContent(
            targetState = focused?.service to others,
            contentKey = { it.first },
            transitionSpec = {
                YoinMotion.fadeIn(YoinMotionRole.Expressive) togetherWith YoinMotion.fadeOut(YoinMotionRole.Expressive) using
                    SizeTransform(clip = false) { _, _ -> spatial }
            },
            label = "carouselOthers",
        ) { (service, rest) ->
            if (service != null && rest.isNotEmpty()) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) {
                        ServiceBadge(service, size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.share_elsewhere_other_versions),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
                        rest.forEachIndexed { i, candidate ->
                            CandidateRow(candidate, state, actions, hero = false, shape = settingsSegmentShape(i, rest.size))
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(0.dp))
            }
        }
        if (state.nothingFound) NothingFound(state, actions, Modifier.padding(horizontal = 16.dp))
        if (state.webOnly.isNotEmpty()) {
            WebSearchGroup(state.webOnly, actions, Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp))
        }
        if (state.empty.isNotEmpty() && !state.nothingFound) {
            NoResultsLine(state.empty, Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp))
        }
        if (state.phase == SharePhase.Done && cards.any { it.result is ServiceResult.Found }) {
            HoldHint(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
        }
    }
}

@Composable
private fun ServiceCard(slot: ServiceSlot, state: ShareElsewhereState, actions: ShareElsewhereActions, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.width(CardWidth).height(CardHeight),
    ) {
        val spatial = YoinMotion.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
        AnimatedContent(
            targetState = slot.result,
            contentKey = { it::class },
            transitionSpec = {
                YoinMotion.fadeIn(YoinMotionRole.Expressive) togetherWith YoinMotion.fadeOut(YoinMotionRole.Expressive) using
                    SizeTransform(clip = false) { _, _ -> spatial }
            },
            label = "carouselCard",
        ) { result ->
            when (result) {
                is ServiceResult.Found -> FoundCard(slot, result.candidates.first(), state, actions)
                is ServiceResult.Failed -> FailedCard(slot, result.reason, actions)
                else -> LoadingCard(slot)
            }
        }
    }
}

@Composable
private fun FoundCard(slot: ServiceSlot, best: ShareCandidate, state: ShareElsewhereState, actions: ShareElsewhereActions) {
    val menu = rememberMenuState()
    Box {
        Column(
            Modifier
                .fillMaxSize()
                .shareTarget(best.url, actions, onShare = { actions.onShare(best) }, menu = menu)
                .padding(CardPadding),
        ) {
            ServiceHeader(slot.service)
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                com.gpo.yoin.ui.component.ExpressiveMediaArtwork(
                    model = best.artworkUrl,
                    contentDescription = null,
                    modifier = Modifier.size(ArtSize),
                    shape = if (best.kind == ShareKind.Artist) androidx.compose.foundation.shape.CircleShape else YoinArtworkShapes.Cover,
                    fallbackIcon = when (best.kind) {
                        ShareKind.Track -> YoinSymbols.MusicNote
                        ShareKind.Album -> YoinSymbols.Album
                        ShareKind.Artist -> YoinSymbols.Artist
                    },
                    tonalElevation = 0.dp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = best.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                minLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            best.artist?.takeIf { it.isNotBlank() && best.kind != ShareKind.Artist }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CandidateMeta(best, state.subject, withArtist = false, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { actions.onShare(best) },
                modifier = Modifier.fillMaxWidth().height(48.dp).handPointer(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(YoinSymbols.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.share_elsewhere_share), style = MaterialTheme.typography.labelLarge)
            }
        }
        ShareTargetMenu(best.url, actions, menu)
    }
}

@Composable
private fun LoadingCard(slot: ServiceSlot) {
    val alpha = skeletonAlpha()
    Column(Modifier.fillMaxSize().padding(CardPadding)) {
        ServiceHeader(slot.service)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SkeletonBlock(width = ArtSize, height = ArtSize, alpha = alpha, shape = YoinArtworkShapes.Cover)
        }
        Spacer(Modifier.height(14.dp))
        SkeletonBlock(width = 150.dp, height = 16.dp, alpha = alpha)
        Spacer(Modifier.height(8.dp))
        SkeletonBlock(width = 96.dp, height = 12.dp, alpha = alpha)
        Spacer(Modifier.weight(1f))
        SkeletonBlock(width = null, height = 48.dp, alpha = alpha, shape = RoundedCornerShape(24.dp))
    }
}

@Composable
private fun FailedCard(slot: ServiceSlot, reason: ShareFailure, actions: ShareElsewhereActions) {
    Column(Modifier.fillMaxSize().padding(CardPadding)) {
        ServiceHeader(slot.service)
        Spacer(Modifier.weight(1f))
        Text(
            text = stringResource(
                if (reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed,
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            onClick = { actions.onRetry(slot.service) },
            modifier = Modifier.align(Alignment.CenterHorizontally).handPointer(),
        ) {
            Icon(YoinSymbols.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.share_elsewhere_retry))
        }
        Spacer(Modifier.weight(1f))
    }
}

private val CardWidth = 228.dp
private val CardHeight = 424.dp
private val CardPadding = 14.dp
private val ArtSize = 200.dp
