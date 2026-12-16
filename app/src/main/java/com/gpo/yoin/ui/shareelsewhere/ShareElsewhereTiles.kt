package com.gpo.yoin.ui.shareelsewhere

import com.gpo.yoin.ui.component.YoinRetrySymbol
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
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
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.ui.tips.demoTarget

/*
 * App tiles (owner 2026-12-02: direction C, the compact round-1 tiles). song.link's banner across the top, then a
 * grid of small tiles, one per service, in the listener's fixed order (their friends' apps first).
 *
 * A tile: its mark top-left with its two icon buttons top-right (搜索 outlined: re-pick; 分享 filled: sends what
 * the tile shows), its name, then the match (a small cover beside its title and length) at the bottom, and
 * "其余 N 条" under it. One inset ([TileInset]) for everything; the mark, the name, the cover and "其余 N 条" share
 * one left edge; the buttons sit on the mark's centre line. [LocalTileKeylines] draws those lines for review.
 *
 * Steady while it fills (owner 2026-12-16, YOI-99): every tile is there from the first frame, in its place and at
 * its final size, its skeleton holding the room of the tallest match ([TileSizer]). An answer cross-fades into
 * the tile in place ([YoinMotion.fillInPlace]; a plain swap with reduced motion); nothing moves, nothing grows, no
 * tile overtakes another. A service with nothing keeps its tile, quietly. The services Yoin can't search are not
 * tiles: full-width "去平台里搜" rows under the grid ([WebSearchRows]), there from the first frame, and never moving
 * ("用不了就放到最底下，而且改成那种长条的", owner 2026-12-16).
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
    val reduced = rememberShareReducedMotion()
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
            // song.link's place is held while its page is read, so the grid doesn't drop when it lands.
            val bannerHeld = !state.queryEdited && state.aggregate != AggregateState.Unavailable
            val bannerOrder = if (bannerHeld) order++ else 0
            AnimatedVisibility(
                visible = bannerHeld,
                enter = EnterTransition.None,
                exit = if (reduced) ExitTransition.None else YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
            ) {
                AggregateBanner(state.aggregateCard, actions, reduced, Modifier.staggerIn(bannerOrder).padding(bottom = 4.dp))
            }
            state.tiles.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
                    row.forEach { slot ->
                        key(slot.service) {
                            ServiceTile(
                                slot,
                                state,
                                actions,
                                reduced,
                                // The Tips demo's touch finds a tile by its service.
                                Modifier.weight(1f).staggerIn(order++).demoTarget("shareTile-${slot.service.name}"),
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            // Under the grid, already final: nothing above them changes height, so they never move.
            if (state.rows.isNotEmpty()) WebSearchRows(state.rows, actions, Modifier.staggerIn(order++))
            // What can only come at the end goes last, under everything that was already there.
            if (state.nothingFound) NothingFound(state, actions)
            if (state.phase == SharePhase.Done && state.tiles.any { it.result is ServiceResult.Found }) HoldHint()
        }
    }
}

// ── song.link's banner ─────────────────────────────────────────────────────────────────────────────────

/**
 * song.link's page for every app, across the top: the pick for a group chat. 查看 (outlined) and 分享 (filled).
 * [card] null: the page is still being read; the banner stands at its size with its link line as a skeleton and
 * no buttons, and the link and buttons fade in when it lands.
 */
@Composable
private fun AggregateBanner(card: AggregateState.Ready?, actions: ShareElsewhereActions, reduced: Boolean, modifier: Modifier = Modifier) {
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
                    .then(if (card != null) Modifier.shareTarget(card.url, actions, onShare = { actions.onShareAggregate(card.url) }, menu = menu) else Modifier)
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
                    // The link line's room, whatever fills it.
                    Box(Modifier.padding(top = 2.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = "",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            modifier = Modifier.invisible(),
                        )
                        AnimatedContent(
                            targetState = card,
                            transitionSpec = { YoinMotion.fillInPlace(reduced) },
                            contentAlignment = Alignment.CenterStart,
                            contentKey = { it != null },
                            label = "shareBannerLink",
                            modifier = Modifier.matchParentSize(),
                        ) { ready ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                if (ready == null) {
                                    SkeletonBlock(width = 96.dp, height = 10.dp, alpha = skeletonAlpha())
                                } else {
                                    MetaLine(
                                        groups = listOfNotNull(
                                            MetaGroup.Plain(ready.url.removePrefix("https://").substringBefore('/'), muted = true),
                                            ready.serviceCount?.let { MetaGroup.Stat(it.toString(), stringResource(R.string.share_elsewhere_aggregate_unit)) },
                                        ),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                // The buttons' room is kept while there is nothing to press yet.
                AnimatedContent(
                    targetState = card,
                    transitionSpec = { YoinMotion.fillInPlace(reduced) },
                    contentAlignment = Alignment.CenterEnd,
                    contentKey = { it != null },
                    label = "shareBannerButtons",
                    modifier = Modifier.size(width = ButtonSize * 2 + ButtonGap, height = ButtonSize),
                ) { ready ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                        if (ready != null) {
                            IconPair(
                            secondary = YoinSymbols.Launch to stringResource(R.string.share_elsewhere_view),
                            onSecondary = { actions.onOpen(ready.url) },
                            primary = YoinSymbols.Share to stringResource(R.string.share_elsewhere_share_on, "song.link"), // i18n-allow: the service's own name
                                onPrimary = { actions.onShareAggregate(ready.url) },
                            )
                        }
                    }
                }
            }
        }
        card?.let { ShareTargetMenu(it.url, actions, menu) }
    }
}

// ── Tiles ──────────────────────────────────────────────────────────────────────────────────────────────

/** What a tile shows. The tile stays; its face cross-fades from one to the next. */
private sealed interface TileFace {
    /** Still searching: the skeleton. */
    data object Searching : TileFace

    /** The match it shares (the listener's pick, else the best) and how many others there are. */
    data class Match(val candidate: ShareCandidate, val more: Int) : TileFace

    data class Failed(val reason: ShareFailure) : TileFace

    /** Searched, nothing came back. */
    data object NotFound : TileFace

    /** Yoin can't search it: the tile opens the service's own search. */
    data class OnWeb(val url: String) : TileFace
}

private fun faceOf(slot: ServiceSlot, state: ShareElsewhereState): TileFace = when (val result = slot.result) {
    ServiceResult.Loading -> TileFace.Searching
    is ServiceResult.Found -> state.shown(slot.service)?.let { TileFace.Match(it, result.candidates.size - 1) } ?: TileFace.Searching
    is ServiceResult.Failed -> TileFace.Failed(result.reason)
    ServiceResult.Empty -> TileFace.NotFound
    is ServiceResult.SearchOnWeb -> TileFace.OnWeb(result.url)
}

@Composable
private fun ServiceTile(slot: ServiceSlot, state: ShareElsewhereState, actions: ShareElsewhereActions, reduced: Boolean, modifier: Modifier) {
    val face = faceOf(slot, state)
    val transition = updateTransition(face, label = "shareTile-${slot.service.name}")
    val name = serviceName(slot.service)
    val menu = rememberMenuState()
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    // A faint wash of the service's colour once it has a match, fading with the content.
    val fill by animateColorAsState(
        targetValue = if (face is TileFace.Match) serviceWash(slot.service, surface, 0.10f) else surface,
        animationSpec = YoinMotion.fillInPlaceSpec(reduced),
        label = "shareTileWash",
    )
    val press = when (face) {
        is TileFace.Match -> Modifier.shareTarget(face.candidate.url, actions, onShare = { actions.onShare(face.candidate) }, menu = menu)
        is TileFace.OnWeb -> Modifier.handPointer().clickable(onClickLabel = stringResource(R.string.share_elsewhere_search_on, name)) { actions.onOpen(face.url) }
        else -> Modifier
    }
    Box(modifier) {
        TileFrame(fill = fill, modifier = Modifier.fillMaxWidth().then(press)) {
            TileTop(slot.service) {
                transition.AnimatedContent(
                    transitionSpec = { YoinMotion.fillInPlace(reduced) },
                    contentAlignment = Alignment.CenterEnd,
                    // A new pick changes what 分享 sends, not the buttons: no fade.
                    contentKey = { it::class },
                ) { shown -> TileButtons(shown, slot.service, name, actions) }
            }
            TileName(name)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                TileSizer()
                transition.AnimatedContent(
                    transitionSpec = { YoinMotion.fillInPlace(reduced) },
                    contentAlignment = Alignment.BottomStart,
                    modifier = Modifier.matchParentSize(),
                ) { shown -> TileBody(shown, slot.service, state, actions) }
            }
        }
        (face as? TileFace.Match)?.let { ShareTargetMenu(it.candidate.url, actions, menu) }
    }
}

@Composable
private fun TileButtons(face: TileFace, service: YoinMusicLinkService, name: String, actions: ShareElsewhereActions) {
    val search = YoinSymbols.Search to stringResource(R.string.share_elsewhere_search)
    when (face) {
        TileFace.Searching -> Unit
        is TileFace.Match -> IconPair(
            secondary = search,
            onSecondary = { actions.onRepick(service) },
            primary = YoinSymbols.Share to stringResource(R.string.share_elsewhere_share_on, name),
            onPrimary = { actions.onShare(face.candidate) },
        )
        is TileFace.Failed -> IconPair(
            secondary = search,
            onSecondary = { actions.onRepick(service) },
            primary = YoinRetrySymbol to stringResource(R.string.share_elsewhere_retry),
            onPrimary = { actions.onRetry(service) },
            primaryTonal = true,
        )
        TileFace.NotFound -> IconPair(secondary = search, onSecondary = { actions.onRepick(service) }, primary = null, onPrimary = {})
        is TileFace.OnWeb -> IconPair(
            secondary = YoinSymbols.Launch to stringResource(R.string.share_elsewhere_search_on, name),
            onSecondary = { actions.onOpen(face.url) },
            primary = null,
            onPrimary = {},
        )
    }
}

/** The tile's lower part, laid out from its bottom edge in the room [TileSizer] holds. */
@Composable
private fun TileBody(face: TileFace, service: YoinMusicLinkService, state: ShareElsewhereState, actions: ShareElsewhereActions) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) { TileBodyContent(face, service, state, actions) }
}

@Composable
private fun TileBodyContent(face: TileFace, service: YoinMusicLinkService, state: ShareElsewhereState, actions: ShareElsewhereActions) {
    when (face) {
        TileFace.Searching -> Column {
            val alpha = skeletonAlpha()
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(width = CoverSize, height = CoverSize, alpha = alpha, shape = YoinArtworkShapes.Thumb)
                Spacer(Modifier.width(CoverGap))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkeletonBlock(width = 84.dp, height = 12.dp, alpha = alpha)
                    SkeletonBlock(width = 48.dp, height = 10.dp, alpha = alpha)
                }
            }
            // "其余 N 条"'s line, so the bars sit where the match will.
            Spacer(Modifier.height(MoreGap + MoreHeight))
        }
        is TileFace.Match -> Column {
            TileMatch(face.candidate, state)
            Box(Modifier.padding(top = MoreGap).height(MoreHeight), contentAlignment = Alignment.CenterStart) {
                if (face.more > 0) {
                    Text(
                        text = pluralStringResource(R.plurals.share_elsewhere_more, face.more, face.more),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.handPointer().clickable { actions.onRepick(service) },
                    )
                }
            }
        }
        is TileFace.Failed -> TileNote(
            stringResource(if (face.reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed),
        )
        TileFace.NotFound -> TileNote(stringResource(R.string.share_elsewhere_no_results))
        is TileFace.OnWeb -> TileNote(stringResource(R.string.share_elsewhere_search_in_apps))
    }
}

/**
 * The room of the tallest lower part a tile can show (a two-line title over a meta line with its badge, and
 * "其余 N 条" under them), measured in the tile's own type and never drawn: every face lays out inside it, so a
 * tile is one height from its skeleton to its answer, at any font size.
 */
@Composable
private fun TileSizer() {
    Column(Modifier.invisible()) {
        Row(verticalAlignment = Alignment.Top) {
            Spacer(Modifier.size(CoverSize))
            Spacer(Modifier.width(CoverGap))
            Column {
                Text(text = "", style = MatchTitleStyle(), minLines = 2, maxLines = 2)
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "", style = MaterialTheme.typography.bodySmall.withTabularFigures(), maxLines = 1)
                    SameRecordingBadge(withIcon = false)
                }
            }
        }
        Spacer(Modifier.padding(top = MoreGap).height(MoreHeight))
    }
}

/** Laid out, never drawn nor read out: room held for what may come. */
private fun Modifier.invisible(): Modifier = clearAndSetSemantics {}.drawWithContent {}

@Composable
private fun MatchTitleStyle() = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)

/** The tile's surface ([fill]: a faint wash of the service's colour once it has a match) and its one inset. */
@Composable
private fun TileFrame(fill: Color, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = fill,
        shape = RoundedCornerShape(TileRadius),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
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
                style = MatchTitleStyle(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // One line, so the tile holds its height: what doesn't fit on it is left off.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                maxLines = 1,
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
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap), verticalAlignment = Alignment.CenterVertically) {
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
private val ButtonGap = 6.dp
private val CoverSize = 40.dp
private val CoverGap = 10.dp
private val MoreHeight = 18.dp
private val MoreGap = 8.dp
