package com.gpo.yoin.ui.shareelsewhere

import com.gpo.yoin.ui.component.YoinRetrySymbol
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereMatcher
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareMatch
import com.gpo.yoin.data.shareelsewhere.SharePhase
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.ui.tips.demoTarget

/*
 * App tiles (owner 2026-12-02: direction C, the compact round-1 tiles). song.link's banner across the top, then a
 * grid of small tiles, one per service: the services that found something, the ones still searching, the failed
 * and the empty. Services Yoin can't search are rows below.
 *
 * A tile: its mark top-left with its two icon buttons top-right (搜索 outlined: re-pick; 分享 filled: sends what
 * the tile shows), its name, then the match (a small cover beside its title and length) at the bottom, and
 * "其余 N 条" under it (its line kept even when empty). One inset ([TileInset]) for everything; the mark, the name, the cover and "其余 N 条" share
 * one left edge; the buttons sit on the mark's centre line. Tiles in a row take the taller one's height, the slack
 * between the name and the match, so the matches line up along the bottom. [LocalTileKeylines] draws those lines
 * for review.
 */

/** Draws each tile's keylines (inset, the mark's centre line, the cover's edge) in the review renders. */
internal val LocalTileKeylines = compositionLocalOf { false }

@Composable
internal fun ShareTilesLayout(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    // Nothing anywhere: no grid of empty tiles, one nothing-found line instead.
    val slots = if (state.nothingFound) emptyList() else state.cards
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = ((maxWidth - 32.dp + TileGap) / (TileMinWidth + TileGap)).toInt().coerceAtLeast(2)
        Column(
            Modifier
                .fillMaxSize()
                .sheetScrollEdge(scroll)
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp + bottomPadding),
            verticalArrangement = Arrangement.spacedBy(TileGap),
        ) {
            var order = 0
            state.aggregateCard?.let { card ->
                AggregateBanner(card.url, card.serviceCount, actions, Modifier.staggerIn(order++).padding(bottom = 4.dp))
            }
            slots.chunked(columns).forEach { row ->
                // Every tile in a row takes the tallest one's height.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
                    row.forEach { slot ->
                        ServiceTile(
                            slot,
                            state,
                            actions,
                            // The Tips demo's touch finds a tile by its service.
                            Modifier.weight(1f).fillMaxHeight().staggerIn(order++).demoTarget("shareTile-${slot.service.name}"),
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (state.nothingFound) NothingFound(state, actions)
            if (state.webOnly.isNotEmpty()) WebSearchGroup(state.webOnly, actions, Modifier.padding(top = 8.dp))
            if (state.phase == SharePhase.Done && state.cards.any { it.result is ServiceResult.Found }) HoldHint()
        }
    }
}

// ── song.link's banner ─────────────────────────────────────────────────────────────────────────────────

/** song.link's page for every app, across the top: the pick for a group chat. 查看 (outlined) and 分享 (filled). */
@Composable
private fun AggregateBanner(url: String, serviceCount: Int?, actions: ShareElsewhereActions, modifier: Modifier = Modifier) {
    val menu = rememberMenuState()
    Box(modifier) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = RoundedCornerShape(TileRadius),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .shareTarget(url, actions, onShare = { actions.onShareAggregate(url) }, menu = menu)
                    .padding(TileInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(BadgeSize).background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.10f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(YoinSymbols.Link, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    // Never cut: two lines if it needs them.
                    Text(
                        text = stringResource(R.string.share_elsewhere_aggregate_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                    )
                    Text(
                        text = stringResource(R.string.share_elsewhere_aggregate_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        maxLines = 2,
                    )
                    MetaLine(
                        groups = listOfNotNull(
                            MetaGroup.Plain(url.removePrefix("https://").substringBefore('/'), muted = true),
                            serviceCount?.let { MetaGroup.Stat(it.toString(), stringResource(R.string.share_elsewhere_aggregate_unit)) },
                        ),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                IconPair(
                    secondary = YoinSymbols.Launch to stringResource(R.string.share_elsewhere_view),
                    onSecondary = { actions.onOpen(url) },
                    primary = YoinSymbols.Share to stringResource(R.string.share_elsewhere_share_on, "song.link"), // i18n-allow: the service's own name
                    onPrimary = { actions.onShareAggregate(url) },
                )
            }
        }
        ShareTargetMenu(url, actions, menu)
    }
}

// ── Tiles ──────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun ServiceTile(slot: ServiceSlot, state: ShareElsewhereState, actions: ShareElsewhereActions, modifier: Modifier) {
    val shown = state.shown(slot.service)
    val result = slot.result
    val name = serviceName(slot.service)
    when {
        result is ServiceResult.Found && shown != null -> {
            val menu = rememberMenuState()
            Box(modifier) {
                TileFrame(
                    wash = true,
                    service = slot.service,
                    modifier = Modifier.fillMaxSize().shareTarget(shown.url, actions, onShare = { actions.onShare(shown) }, menu = menu),
                ) {
                    TileTop(slot.service) {
                        IconPair(
                            secondary = YoinSymbols.Search to stringResource(R.string.share_elsewhere_search),
                            onSecondary = { actions.onRepick(slot.service) },
                            primary = YoinSymbols.Share to stringResource(R.string.share_elsewhere_share_on, name),
                            onPrimary = { actions.onShare(shown) },
                        )
                    }
                    TileName(name)
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.height(12.dp))
                    TileMatch(shown, state)
                    // Always this one line's room, so the matches of a row sit at one height.
                    val more = result.candidates.size - 1
                    Box(Modifier.padding(top = 8.dp).height(MoreHeight), contentAlignment = Alignment.CenterStart) {
                        if (more > 0) {
                            Text(
                                text = pluralStringResource(R.plurals.share_elsewhere_more, more, more),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                modifier = Modifier.handPointer().clickable { actions.onRepick(slot.service) },
                            )
                        }
                    }
                }
                ShareTargetMenu(shown.url, actions, menu)
            }
        }
        result is ServiceResult.Failed -> TileFrame(wash = false, service = slot.service, modifier = modifier) {
            TileTop(slot.service) {
                IconPair(
                    secondary = YoinSymbols.Search to stringResource(R.string.share_elsewhere_search),
                    onSecondary = { actions.onRepick(slot.service) },
                    primary = YoinRetrySymbol to stringResource(R.string.share_elsewhere_retry),
                    onPrimary = { actions.onRetry(slot.service) },
                    primaryTonal = true,
                )
            }
            TileName(name)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(12.dp))
            TileNote(
                stringResource(if (result.reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed),
            )
        }
        result == ServiceResult.Empty -> TileFrame(wash = false, service = slot.service, modifier = modifier) {
            TileTop(slot.service) {
                IconPair(
                    secondary = YoinSymbols.Search to stringResource(R.string.share_elsewhere_search),
                    onSecondary = { actions.onRepick(slot.service) },
                    primary = null,
                    onPrimary = {},
                )
            }
            TileName(name)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(12.dp))
            TileNote(stringResource(R.string.share_elsewhere_no_results))
        }
        else -> TileFrame(wash = false, service = slot.service, modifier = modifier) {
            val alpha = skeletonAlpha()
            TileTop(slot.service) {}
            TileName(name)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(width = CoverSize, height = CoverSize, alpha = alpha, shape = YoinArtworkShapes.Thumb)
                Spacer(Modifier.width(CoverGap))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkeletonBlock(width = 84.dp, height = 12.dp, alpha = alpha)
                    SkeletonBlock(width = 48.dp, height = 10.dp, alpha = alpha)
                }
            }
        }
    }
}

/** The tile's surface (a faint wash of the service's colour once it has a match) and its one inset. */
@Composable
private fun TileFrame(wash: Boolean, service: YoinMusicLinkService, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    Surface(
        color = if (wash) serviceWash(service, surface, 0.10f) else surface,
        shape = RoundedCornerShape(TileRadius),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .then(if (LocalTileKeylines.current) Modifier.tileKeylines() else Modifier)
                .padding(TileInset),
            content = content,
        )
    }
}

/** The review overlay: the inset on every side, the mark's centre line, the cover's right edge. */
private fun Modifier.tileKeylines(): Modifier = drawWithContent {
    drawContent()
    val line = Color(0xFFFF2D95)
    val inset = TileInset.toPx()
    val stroke = 1.dp.toPx()
    drawLine(line, Offset(inset, 0f), Offset(inset, size.height), stroke)
    drawLine(line, Offset(size.width - inset, 0f), Offset(size.width - inset, size.height), stroke)
    drawLine(line, Offset(0f, inset), Offset(size.width, inset), stroke)
    drawLine(line, Offset(0f, size.height - inset), Offset(size.width, size.height - inset), stroke)
    val centre = inset + ButtonSize.toPx() / 2f
    drawLine(line.copy(alpha = 0.6f), Offset(0f, centre), Offset(size.width, centre), stroke)
    drawLine(line.copy(alpha = 0.6f), Offset(inset + CoverSize.toPx(), size.height * 0.5f), Offset(inset + CoverSize.toPx(), size.height), stroke)
}

/** Row 1: the service's mark, and the tile's icon buttons on its centre line. */
@Composable
private fun TileTop(service: YoinMusicLinkService, buttons: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(ButtonSize), verticalAlignment = Alignment.CenterVertically) {
        ServiceBadge(service, size = BadgeSize)
        Spacer(Modifier.weight(1f))
        buttons()
    }
}

@Composable
private fun TileName(name: String) {
    Text(
        text = name,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** The match: a small cover beside its title (up to two lines) and its meta line (length, 同版 / 不同版本). */
@Composable
private fun TileMatch(candidate: ShareCandidate, state: ShareElsewhereState) {
    Row(verticalAlignment = Alignment.Top) {
        CandidateArt(candidate, CoverSize)
        Spacer(Modifier.width(CoverGap))
        Column(Modifier.weight(1f)) {
            Text(
                text = candidate.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 2.dp),
            ) {
                when (candidate.kind) {
                    ShareKind.Track -> candidate.durationSec?.takeIf { it > 0 }?.let {
                        Text(
                            text = formatDuration(it),
                            style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                            color = if (candidate.otherVersion || ShareElsewhereMatcher.durationOff(state.subject, candidate)) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                    ShareKind.Album -> listOfNotNull(
                        candidate.year?.toString(),
                        candidate.trackCount?.let { pluralStringResource(R.plurals.share_elsewhere_tracks, it, it) },
                    ).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    ShareKind.Artist -> candidate.artist?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                when {
                    candidate.match == ShareMatch.SameRecording -> SameRecordingBadge(withIcon = false)
                    candidate.otherVersion -> OtherVersionLabel()
                }
            }
        }
    }
}

@Composable
private fun TileNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
    )
}

/**
 * The tile's two icon buttons: the secondary (outlined: 搜索, or 查看) and the primary (filled: 分享; tonal 重试 on
 * a failed tile). [ButtonSize] each, touch target included, so the right one's edge is the inset.
 */
@Composable
private fun IconPair(
    secondary: Pair<ImageVector, String>?,
    onSecondary: () -> Unit,
    primary: Pair<ImageVector, String>?,
    onPrimary: () -> Unit,
    primaryTonal: Boolean = false,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides ButtonSize) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            secondary?.let { (icon, label) ->
                OutlinedIconButton(
                    onClick = onSecondary,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.size(ButtonSize).handPointer(),
                ) { Icon(icon, contentDescription = label, modifier = Modifier.size(19.dp)) }
            }
            primary?.let { (icon, label) ->
                if (primaryTonal) {
                    FilledTonalIconButton(onClick = onPrimary, modifier = Modifier.size(ButtonSize).handPointer()) {
                        Icon(icon, contentDescription = label, modifier = Modifier.size(19.dp))
                    }
                } else {
                    FilledIconButton(
                        onClick = onPrimary,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(ButtonSize).handPointer(),
                    ) { Icon(icon, contentDescription = label, modifier = Modifier.size(19.dp)) }
                }
            }
        }
    }
}

internal val TileInset = 16.dp
private val TileGap = 10.dp
private val TileRadius = 24.dp
private val TileMinWidth = 168.dp
private val BadgeSize = 40.dp
private val ButtonSize = 44.dp
private val CoverSize = 40.dp
private val CoverGap = 10.dp
private val MoreHeight = 18.dp
