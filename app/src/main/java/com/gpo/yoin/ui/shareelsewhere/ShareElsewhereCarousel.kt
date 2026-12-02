package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.launch

/*
 * Service cards (owner 2026-12-02: direction B). A row of service chips (each service's state; a tap brings its
 * card to the front), then one tall card per service in a row that swipes and snaps: song.link's card first, then
 * the services that found something, then the ones still searching, then the failed and the empty. Every card
 * with a match has two buttons, 分享 (filled: sends what the card shows) and 搜索 (outlined: re-pick for that
 * service). The card at the front lists its other versions underneath; a tap there puts one on the card.
 */

/** One card in the row: song.link's, or a service's. */
private sealed interface CarouselCard {
    val key: String

    data class Aggregate(val url: String, val serviceCount: Int?) : CarouselCard {
        override val key = "aggregate"
    }

    data class Service(val slot: ServiceSlot) : CarouselCard {
        override val key = slot.service.name
    }
}

@Composable
internal fun ShareCarouselLayout(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val rowState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val cards = buildList {
        state.aggregateCard?.let { add(CarouselCard.Aggregate(it.url, it.serviceCount)) }
        // Nothing anywhere: no row of empty cards, just the one nothing-found line (the chips still say who).
        if (!state.nothingFound) state.cards.forEach { add(CarouselCard.Service(it)) }
    }
    val focusedIndex by remember(cards.size) {
        derivedStateOf {
            val first = rowState.layoutInfo.visibleItemsInfo.firstOrNull()
            if (first != null && first.offset < -first.size / 2) first.index + 1 else rowState.firstVisibleItemIndex
        }
    }
    val focused = cards.getOrNull(focusedIndex)
    Column(
        modifier
            .fillMaxSize()
            .sheetScrollEdge(scroll)
            .verticalScroll(scroll)
            .padding(top = 12.dp, bottom = 24.dp + bottomPadding),
    ) {
        ServiceChips(
            state = state,
            focused = (focused as? CarouselCard.Service)?.slot?.service,
            aggregateFocused = focused is CarouselCard.Aggregate,
            onChip = { service ->
                val index = cards.indexOfFirst { it is CarouselCard.Service && it.slot.service == service }
                if (index >= 0) {
                    scope.launch { rowState.animateScrollToItem(index) }
                } else {
                    // A service Yoin can't search has no card: its chip opens its own search.
                    (state.slots.firstOrNull { it.service == service }?.result as? ServiceResult.SearchOnWeb)
                        ?.let { actions.onOpen(it.url) }
                }
            },
            onAggregate = { scope.launch { rowState.animateScrollToItem(0) } },
        )
        Spacer(Modifier.height(12.dp))
        if (cards.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cardWidth = if (maxWidth >= 600.dp) WideCardWidth else CardWidth
                LazyRow(
                    state = rowState,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    flingBehavior = rememberSnapFlingBehavior(rowState, SnapPosition.Start),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(cards, key = { _, card -> card.key }) { i, card ->
                        val cardModifier = Modifier.animateItem().staggerIn(i).width(cardWidth).height(CardHeight)
                        when (card) {
                            is CarouselCard.Aggregate -> AggregateServiceCard(card, state.subject, actions, cardModifier)
                            is CarouselCard.Service -> ServiceCard(card.slot, state, actions, cardModifier)
                        }
                    }
                }
            }
        }
        OtherVersions(focused, state, actions)
        if (state.nothingFound) NothingFound(state, actions, Modifier.padding(horizontal = 16.dp))
        if (state.webOnly.isNotEmpty()) {
            WebSearchGroup(state.webOnly, actions, Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp))
        }
        if (state.phase == SharePhase.Done && state.cards.any { it.result is ServiceResult.Found }) {
            HoldHint(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
        }
    }
}

// ── Chips ──────────────────────────────────────────────────────────────────────────────────────────────

/** Where every service stands, in one glance: searching, found, not found, failed, or search-in-app. */
@Composable
private fun ServiceChips(
    state: ShareElsewhereState,
    focused: YoinMusicLinkService?,
    aggregateFocused: Boolean,
    onChip: (YoinMusicLinkService) -> Unit,
    onAggregate: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.aggregateCard != null) {
            item(key = "aggregate") {
                Chip(
                    label = stringResource(R.string.share_elsewhere_aggregate_chip),
                    selected = aggregateFocused,
                    leading = { Icon(YoinSymbols.Link, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    trailing = null,
                    dim = false,
                    onClick = onAggregate,
                )
            }
        }
        // Chips keep the panel's service order (the cards reorder; the chips don't move under the finger).
        items(state.slots, key = { it.service.name }) { slot ->
            val result = slot.result
            Chip(
                label = serviceName(slot.service),
                selected = slot.service == focused,
                leading = { ServiceBadge(slot.service, size = 18.dp) },
                trailing = when (result) {
                    ServiceResult.Loading -> {
                        { CircularProgressIndicator(strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp)) }
                    }
                    is ServiceResult.Failed -> chipGlyph(YoinSymbols.Error, MaterialTheme.colorScheme.tertiary)
                    is ServiceResult.SearchOnWeb -> chipGlyph(YoinSymbols.Launch, MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> null
                },
                dim = result == ServiceResult.Empty,
                stateDescription = when (result) {
                    ServiceResult.Loading -> stringResource(R.string.share_elsewhere_searching, serviceName(slot.service))
                    ServiceResult.Empty -> stringResource(R.string.share_elsewhere_no_results)
                    is ServiceResult.Failed -> stringResource(R.string.share_elsewhere_failed)
                    is ServiceResult.SearchOnWeb -> stringResource(R.string.share_elsewhere_search_on, serviceName(slot.service))
                    is ServiceResult.Found -> null
                },
                onClick = { onChip(slot.service) },
            )
        }
    }
}

private fun chipGlyph(icon: ImageVector, tint: androidx.compose.ui.graphics.Color): @Composable () -> Unit = {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
}

@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    leading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)?,
    dim: Boolean,
    onClick: () -> Unit,
    stateDescription: String? = null,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .handPointer()
            .semantics { stateDescription?.let { description -> this.stateDescription = description } },
    ) {
        Row(
            Modifier
                .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                .alpha(if (dim) 0.5f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            leading()
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            trailing?.invoke()
        }
    }
}

// ── Cards ──────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun CardFrame(modifier: Modifier, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier,
    ) { content() }
}

/** song.link's card: the subject itself, sent as one page every friend opens in their own app. */
@Composable
private fun AggregateServiceCard(card: CarouselCard.Aggregate, subject: ShareSubject, actions: ShareElsewhereActions, modifier: Modifier) {
    val menu = rememberMenuState()
    CardFrame(modifier) {
        Box {
            Column(
                Modifier
                    .fillMaxSize()
                    .shareTarget(card.url, actions, onShare = { actions.onShareAggregate(card.url) }, menu = menu)
                    .padding(CardPadding),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            YoinSymbols.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.share_elsewhere_aggregate_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(12.dp))
                CardArt(subject.coverUrl, subject.kind)
                Spacer(Modifier.height(12.dp))
                CardTitle(subject.title)
                subject.artist?.takeIf { it.isNotBlank() }?.let { CardArtist(it) }
                Text(
                    text = stringResource(R.string.share_elsewhere_aggregate_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                MetaLine(
                    groups = listOfNotNull(
                        MetaGroup.Plain(card.url.removePrefix("https://").substringBefore('/'), muted = true),
                        card.serviceCount?.let { MetaGroup.Stat(it.toString(), stringResource(R.string.share_elsewhere_aggregate_unit)) },
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                CardButtons(
                    secondaryLabel = stringResource(R.string.share_elsewhere_view),
                    secondaryIcon = YoinSymbols.Launch,
                    onSecondary = { actions.onOpen(card.url) },
                    onShare = { actions.onShareAggregate(card.url) },
                )
            }
            ShareTargetMenu(card.url, actions, menu)
        }
    }
}

@Composable
private fun ServiceCard(slot: ServiceSlot, state: ShareElsewhereState, actions: ShareElsewhereActions, modifier: Modifier) {
    CardFrame(modifier) {
        val spatial = YoinMotion.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
        AnimatedContent(
            targetState = slot.result to state.shown(slot.service),
            contentKey = { (result, shown) -> result::class to shown?.url },
            transitionSpec = {
                YoinMotion.fadeIn(YoinMotionRole.Expressive) togetherWith YoinMotion.fadeOut(YoinMotionRole.Expressive) using
                    SizeTransform(clip = false) { _, _ -> spatial }
            },
            label = "shareCard",
        ) { (result, shown) ->
            when {
                result is ServiceResult.Found && shown != null -> FoundCard(slot.service, shown, state, actions)
                result is ServiceResult.Failed -> FailedCard(slot.service, result.reason, actions)
                result == ServiceResult.Empty -> EmptyCard(slot.service, actions)
                else -> LoadingCard(slot.service)
            }
        }
    }
}

@Composable
private fun FoundCard(service: YoinMusicLinkService, shown: ShareCandidate, state: ShareElsewhereState, actions: ShareElsewhereActions) {
    val menu = rememberMenuState()
    Box {
        Column(
            Modifier
                .fillMaxSize()
                .shareTarget(shown.url, actions, onShare = { actions.onShare(shown) }, menu = menu)
                .padding(CardPadding),
        ) {
            ServiceHeader(service)
            Spacer(Modifier.height(12.dp))
            CardArt(shown.artworkUrl, shown.kind)
            Spacer(Modifier.height(12.dp))
            CardTitle(shown.title)
            if (shown.kind != ShareKind.Artist) shown.artist?.takeIf { it.isNotBlank() }?.let { CardArtist(it) }
            CandidateMeta(shown, state.subject, withArtist = false, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.weight(1f))
            CardButtons(
                secondaryLabel = stringResource(R.string.share_elsewhere_search),
                secondaryIcon = YoinSymbols.Search,
                onSecondary = { actions.onRepick(service) },
                onShare = { actions.onShare(shown) },
            )
        }
        ShareTargetMenu(shown.url, actions, menu)
    }
}

@Composable
private fun LoadingCard(service: YoinMusicLinkService) {
    val alpha = skeletonAlpha()
    Column(Modifier.fillMaxSize().padding(CardPadding)) {
        ServiceHeader(service)
        Spacer(Modifier.height(12.dp))
        SkeletonBlock(width = null, height = ArtHeight, alpha = alpha, shape = YoinArtworkShapes.Cover)
        Spacer(Modifier.height(14.dp))
        SkeletonBlock(width = 150.dp, height = 16.dp, alpha = alpha)
        Spacer(Modifier.height(8.dp))
        SkeletonBlock(width = 96.dp, height = 12.dp, alpha = alpha)
        Spacer(Modifier.weight(1f))
        SkeletonBlock(width = null, height = ButtonHeight, alpha = alpha, shape = RoundedCornerShape(24.dp))
    }
}

@Composable
private fun FailedCard(service: YoinMusicLinkService, reason: ShareFailure, actions: ShareElsewhereActions) {
    Column(Modifier.fillMaxSize().padding(CardPadding)) {
        ServiceHeader(service)
        Spacer(Modifier.weight(1f))
        Icon(
            YoinSymbols.Error,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.align(Alignment.CenterHorizontally).size(28.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(
                if (reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed,
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.weight(1f))
        CardButtons(
            secondaryLabel = stringResource(R.string.share_elsewhere_search),
            secondaryIcon = YoinSymbols.Search,
            onSecondary = { actions.onRepick(service) },
            primaryLabel = stringResource(R.string.share_elsewhere_retry),
            primaryIcon = YoinSymbols.Refresh,
            onShare = { actions.onRetry(service) },
            primaryTonal = true,
        )
    }
}

@Composable
private fun EmptyCard(service: YoinMusicLinkService, actions: ShareElsewhereActions) {
    Column(Modifier.fillMaxSize().padding(CardPadding)) {
        ServiceHeader(service)
        Spacer(Modifier.weight(1f))
        Text(
            text = stringResource(R.string.share_elsewhere_no_results),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            text = stringResource(R.string.share_elsewhere_try_other_words),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        OutlinedButton(
            onClick = { actions.onRepick(service) },
            modifier = Modifier.fillMaxWidth().height(ButtonHeight).handPointer(),
        ) {
            Icon(YoinSymbols.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.share_elsewhere_search))
        }
    }
}

@Composable
private fun CardArt(url: String?, kind: ShareKind) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        ExpressiveMediaArtwork(
            model = url,
            contentDescription = null,
            modifier = Modifier.size(ArtHeight),
            // An artist's photo is round; a song's or an album's cover is the app's cover shape.
            shape = if (kind == ShareKind.Artist) CircleShape else YoinArtworkShapes.Cover,
            fallbackIcon = when (kind) {
                ShareKind.Track -> YoinSymbols.MusicNote
                ShareKind.Album -> YoinSymbols.Album
                ShareKind.Artist -> YoinSymbols.Artist
            },
            tonalElevation = 0.dp,
        )
    }
}

@Composable
private fun CardTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CardArtist(artist: String) {
    Text(
        text = artist,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Every card's two buttons: the secondary (outlined: 搜索, or 查看 on song.link's card) and the primary (filled:
 * 分享), a little wider and on the side the thumb rests; the fill, not the size, says which one is primary.
 */
@Composable
private fun CardButtons(
    secondaryLabel: String,
    secondaryIcon: ImageVector,
    onSecondary: () -> Unit,
    onShare: () -> Unit,
    primaryLabel: String = stringResource(R.string.share_elsewhere_share),
    primaryIcon: ImageVector = YoinSymbols.Share,
    primaryTonal: Boolean = false,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = onSecondary,
            contentPadding = PaddingValues(horizontal = 8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.weight(1f).height(ButtonHeight).handPointer(),
        ) {
            ButtonLabel(secondaryIcon, secondaryLabel)
        }
        Button(
            onClick = onShare,
            contentPadding = PaddingValues(horizontal = 8.dp),
            colors = if (primaryTonal) {
                ButtonDefaults.filledTonalButtonColors()
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            },
            modifier = Modifier.weight(1.1f).height(ButtonHeight).handPointer(),
        ) {
            ButtonLabel(primaryIcon, primaryLabel)
        }
    }
}

@Composable
private fun RowScope.ButtonLabel(icon: ImageVector, label: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(4.dp))
    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

// ── Other versions ─────────────────────────────────────────────────────────────────────────────────────

/** The front card's other candidates; a tap puts one on the card (its 分享 then sends that one). */
@Composable
private fun OtherVersions(focused: CarouselCard?, state: ShareElsewhereState, actions: ShareElsewhereActions) {
    val service = (focused as? CarouselCard.Service)?.slot?.service
    val shown = service?.let(state::shown)
    val others = (focused as? CarouselCard.Service)?.slot?.result?.let { it as? ServiceResult.Found }
        ?.candidates?.filter { it.url != shown?.url }.orEmpty()
    val spatial = YoinMotion.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
    AnimatedContent(
        targetState = Triple(service, others, shown?.url),
        contentKey = { it.first to it.third },
        transitionSpec = {
            YoinMotion.fadeIn(YoinMotionRole.Expressive) togetherWith YoinMotion.fadeOut(YoinMotionRole.Expressive) using
                SizeTransform(clip = false) { _, _ -> spatial }
        },
        label = "otherVersions",
    ) { (current, rest, _) ->
        if (current != null && rest.isNotEmpty()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) {
                    ServiceBadge(current, size = 20.dp)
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
                        PickRow(
                            candidate = candidate,
                            subject = state.subject,
                            shape = settingsSegmentShape(i, rest.size),
                            selected = false,
                            onClick = { actions.onPick(current, candidate) },
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(0.dp))
        }
    }
}

/** A candidate to put on a card (other versions, the re-pick list): its cover, title, artist and facts. */
@Composable
internal fun PickRow(
    candidate: ShareCandidate,
    subject: ShareSubject,
    shape: androidx.compose.ui.graphics.Shape,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = shape,
        modifier = Modifier.fillMaxWidth().handPointer(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CandidateArt(candidate, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = candidate.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                CandidateMeta(candidate, subject, withArtist = candidate.kind != ShareKind.Artist, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(8.dp))
            if (selected) {
                Icon(YoinSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            } else {
                TextButton(onClick = onClick, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.share_elsewhere_use), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private val CardWidth = 232.dp
private val WideCardWidth = 252.dp
private val CardHeight = 452.dp
private val CardPadding = 14.dp
private val ArtHeight = 196.dp
private val ButtonHeight = 44.dp
