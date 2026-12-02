package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlinx.coroutines.launch

/*
 * App tiles (owner 2026-12-02: direction C). A grid of tiles, one per service, song.link's first; then the services
 * that found something, the ones still searching, the failed and the empty. Services Yoin can't search are rows
 * below the grid. Every tile with a match has two buttons, 搜索 (outlined: re-pick for that service) and 分享
 * (filled: sends what the tile shows).
 *
 * A strict inner grid (owner: "title, image etc. weren't aligned"): one inset ([TileInset]) on every side and for
 * every element; the badge + name row; a fixed-size cover; a fixed-height text block (title 2 lines, a second line,
 * the meta line, the "N more" line), so every tile in a row is the same height and its buttons sit on the same
 * line as its neighbours'. [LocalTileKeylines] draws those lines for review.
 */

/** Draws each tile's keylines (inset, cover edge, text block, button line) in the review renders. */
internal val LocalTileKeylines = compositionLocalOf { false }

/** One tile in the grid: song.link's, or a service's. */
private sealed interface Tile {
    val key: String

    data class Aggregate(val url: String, val serviceCount: Int?) : Tile {
        override val key = "aggregate"
    }

    data class Service(val slot: ServiceSlot) : Tile {
        override val key = slot.service.name
    }
}

@Composable
internal fun ShareTilesLayout(
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val tiles = buildList {
        state.aggregateCard?.let { add(Tile.Aggregate(it.url, it.serviceCount)) }
        // Nothing anywhere: no grid of empty tiles, one nothing-found line instead.
        if (!state.nothingFound) state.cards.forEach { add(Tile.Service(it)) }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The chips only earn their row when the grid runs past the screen (a phone with more than two rows).
        val columns = ((maxWidth - 32.dp + TileGap) / (TileMinWidth + TileGap)).toInt().coerceAtLeast(1)
        val rows = (tiles.size + columns - 1) / columns
        val showChips = rows > 2
        Column(Modifier.fillMaxSize()) {
            if (showChips) {
                ServiceChips(
                    state = state,
                    focused = null,
                    aggregateFocused = false,
                    onChip = { service ->
                        val index = tiles.indexOfFirst { it is Tile.Service && it.slot.service == service }
                        if (index >= 0) {
                            scope.launch { gridState.animateScrollToItem(index) }
                        } else {
                            (state.slots.firstOrNull { it.service == service }?.result as? ServiceResult.SearchOnWeb)
                                ?.let { actions.onOpen(it.url) }
                        }
                    },
                    onAggregate = { scope.launch { gridState.animateScrollToItem(0) } },
                )
                Spacer(Modifier.height(4.dp))
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize().sheetScrollEdge(gridState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp + bottomPadding),
                horizontalArrangement = Arrangement.spacedBy(TileGap),
                verticalArrangement = Arrangement.spacedBy(TileGap),
            ) {
                itemsIndexed(tiles, key = { _, tile -> tile.key }) { i, tile ->
                    val tileModifier = Modifier.animateItem().staggerIn(i)
                    when (tile) {
                        is Tile.Aggregate -> AggregateTile(tile, state, actions, tileModifier)
                        is Tile.Service -> ServiceTile(tile.slot, state, actions, tileModifier)
                    }
                }
                if (state.nothingFound) {
                    item(key = "nothing", span = { GridItemSpan(maxLineSpan) }) { NothingFound(state, actions, Modifier.animateItem()) }
                }
                if (state.webOnly.isNotEmpty()) {
                    item(key = "web", span = { GridItemSpan(maxLineSpan) }) {
                        WebSearchGroup(state.webOnly, actions, Modifier.animateItem().padding(top = 8.dp))
                    }
                }
                if (state.phase == SharePhase.Done && state.cards.any { it.result is ServiceResult.Found }) {
                    item(key = "hint", span = { GridItemSpan(maxLineSpan) }) { HoldHint(Modifier.animateItem()) }
                }
            }
        }
    }
}

// ── The tile and its grid ──────────────────────────────────────────────────────────────────────────────

/** Every tile's frame: one surface, one inset, one height. */
@Composable
private fun TileFrame(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val keylines = LocalTileKeylines.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.fillMaxWidth().height(TileHeight),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .then(if (keylines) Modifier.tileKeylines() else Modifier)
                .padding(TileInset),
            content = content,
        )
    }
}

/** The review overlay: the inset, the cover's right edge, the text block's top, the button line. */
private fun Modifier.tileKeylines(): Modifier = drawWithContent {
    drawContent()
    val line = Color(0xFFFF2D95)
    val inset = TileInset.toPx()
    val stroke = 1.dp.toPx()
    val textTop = inset + HeaderHeight.toPx() + HeaderGap.toPx() + CoverSize.toPx() + CoverGap.toPx()
    val buttonsTop = size.height - inset - ButtonHeight.toPx()
    // The inset on all four sides.
    drawLine(line, Offset(inset, 0f), Offset(inset, size.height), stroke)
    drawLine(line, Offset(size.width - inset, 0f), Offset(size.width - inset, size.height), stroke)
    drawLine(line, Offset(0f, inset), Offset(size.width, inset), stroke)
    drawLine(line, Offset(0f, size.height - inset), Offset(size.width, size.height - inset), stroke)
    // The cover's right edge, the text block's top, the buttons' top.
    drawLine(line.copy(alpha = 0.6f), Offset(inset + CoverSize.toPx(), 0f), Offset(inset + CoverSize.toPx(), textTop), stroke)
    drawLine(line.copy(alpha = 0.6f), Offset(0f, textTop), Offset(size.width, textTop), stroke)
    drawLine(line.copy(alpha = 0.6f), Offset(0f, buttonsTop), Offset(size.width, buttonsTop), stroke)
}

/** Row 1: the service's badge and name (song.link: its link glyph and "通用链接"). */
@Composable
private fun TileHeader(badge: @Composable () -> Unit, name: String) {
    Row(Modifier.fillMaxWidth().height(HeaderHeight), verticalAlignment = Alignment.CenterVertically) {
        badge()
        Spacer(Modifier.width(8.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(HeaderGap))
}

@Composable
private fun TileCover(url: String?, kind: ShareKind) {
    ExpressiveMediaArtwork(
        model = url,
        contentDescription = null,
        modifier = Modifier.size(CoverSize),
        // An artist's photo is round; a song's or an album's cover is the app's cover shape.
        shape = if (kind == ShareKind.Artist) CircleShape else YoinArtworkShapes.Thumb,
        fallbackIcon = when (kind) {
            ShareKind.Track -> YoinSymbols.MusicNote
            ShareKind.Album -> YoinSymbols.Album
            ShareKind.Artist -> YoinSymbols.Artist
        },
        tonalElevation = 0.dp,
    )
    Spacer(Modifier.height(CoverGap))
}

/**
 * The text block, always the same height: the title (two lines' room), a second line (artist), the meta line, and
 * the "N more" line. A slot with nothing to say keeps its height, so the buttons below never move.
 */
@Composable
private fun TileText(
    title: String,
    second: String?,
    meta: @Composable () -> Unit,
    more: (@Composable () -> Unit)?,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface,
        minLines = 2,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        text = second.orEmpty(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp),
    )
    Box(Modifier.fillMaxWidth().height(MetaHeight), contentAlignment = Alignment.CenterStart) { meta() }
    Box(Modifier.fillMaxWidth().height(MoreHeight), contentAlignment = Alignment.CenterStart) { more?.invoke() }
}

/** The meta line of a candidate: the 同版 / 不同版本 mark, then its facts (length; an album's year and tracks). */
@Composable
private fun CandidateMetaLine(candidate: ShareCandidate, state: ShareElsewhereState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            candidate.match == ShareMatch.SameRecording -> {
                SameRecordingBadge(withIcon = false)
                Spacer(Modifier.width(8.dp))
            }
            candidate.otherVersion -> {
                OtherVersionLabel()
                Spacer(Modifier.width(8.dp))
            }
        }
        when (candidate.kind) {
            ShareKind.Track -> candidate.durationSec?.takeIf { it > 0 }?.let {
                Text(
                    text = formatDuration(it),
                    style = MaterialTheme.typography.bodySmall.withTabularFigures().copy(fontWeight = FontWeight.Medium),
                    color = if (candidate.otherVersion || ShareElsewhereMatcher.durationOff(state.subject, candidate)) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            ShareKind.Album -> MetaLine(
                groups = listOfNotNull(
                    candidate.year?.let { MetaGroup.Plain(it.toString(), muted = true) },
                    candidate.trackCount?.let {
                        MetaGroup.Plain(pluralStringResource(R.plurals.share_elsewhere_tracks, it, it), muted = true)
                    },
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ShareKind.Artist -> Unit
        }
    }
}

/** Row last: 搜索 (outlined) and 分享 (filled), the same width, on every tile's same line. */
@Composable
private fun TileButtons(
    secondary: String?,
    onSecondary: () -> Unit,
    primary: String?,
    onPrimary: () -> Unit,
    primaryTonal: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().height(ButtonHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (secondary != null) {
            OutlinedButton(
                onClick = onSecondary,
                contentPadding = PaddingValues(horizontal = 4.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f).height(ButtonHeight).handPointer(),
            ) { Text(secondary, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
        if (primary != null) {
            Button(
                onClick = onPrimary,
                contentPadding = PaddingValues(horizontal = 4.dp),
                colors = if (primaryTonal) {
                    ButtonDefaults.filledTonalButtonColors()
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                },
                modifier = Modifier.weight(1f).height(ButtonHeight).handPointer(),
            ) { Text(primary, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

// ── Tiles ──────────────────────────────────────────────────────────────────────────────────────────────

/** song.link's tile: the subject itself, sent as one page every friend opens in their own app. */
@Composable
private fun AggregateTile(tile: Tile.Aggregate, state: ShareElsewhereState, actions: ShareElsewhereActions, modifier: Modifier) {
    val menu = rememberMenuState()
    val subject = state.subject
    Box(modifier) {
        TileFrame(Modifier.shareTarget(tile.url, actions, onShare = { actions.onShareAggregate(tile.url) }, menu = menu)) {
            TileHeader(
                badge = {
                    Box(
                        Modifier.size(BadgeSize).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(YoinSymbols.Link, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(14.dp))
                    }
                },
                name = stringResource(R.string.share_elsewhere_aggregate_title),
            )
            TileCover(subject.coverUrl, subject.kind)
            TileText(
                title = subject.title,
                second = subject.artist,
                meta = {
                    MetaLine(
                        groups = listOfNotNull(
                            MetaGroup.Plain(tile.url.removePrefix("https://").substringBefore('/'), muted = true),
                            tile.serviceCount?.let { MetaGroup.Stat(it.toString(), stringResource(R.string.share_elsewhere_aggregate_unit)) },
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                more = {
                    Text(
                        text = stringResource(R.string.share_elsewhere_aggregate_short),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
            Spacer(Modifier.weight(1f))
            TileButtons(
                secondary = stringResource(R.string.share_elsewhere_view),
                onSecondary = { actions.onOpen(tile.url) },
                primary = stringResource(R.string.share_elsewhere_share),
                onPrimary = { actions.onShareAggregate(tile.url) },
            )
        }
        ShareTargetMenu(tile.url, actions, menu)
    }
}

@Composable
private fun ServiceTile(slot: ServiceSlot, state: ShareElsewhereState, actions: ShareElsewhereActions, modifier: Modifier) {
    val shown = state.shown(slot.service)
    AnimatedContent(
        targetState = slot.result to shown,
        contentKey = { (result, candidate) -> result::class to candidate?.url },
        transitionSpec = { YoinMotion.fadeIn(YoinMotionRole.Expressive) togetherWith YoinMotion.fadeOut(YoinMotionRole.Expressive) },
        label = "shareTile",
        modifier = modifier,
    ) { (result, candidate) ->
        when {
            result is ServiceResult.Found && candidate != null -> FoundTile(slot.service, candidate, result.candidates.size, state, actions)
            result is ServiceResult.Failed -> FailedTile(slot.service, result.reason, actions)
            result == ServiceResult.Empty -> EmptyTile(slot.service, actions)
            else -> LoadingTile(slot.service)
        }
    }
}

@Composable
private fun FoundTile(
    service: YoinMusicLinkService,
    shown: ShareCandidate,
    count: Int,
    state: ShareElsewhereState,
    actions: ShareElsewhereActions,
) {
    val menu = rememberMenuState()
    Box {
        TileFrame(Modifier.shareTarget(shown.url, actions, onShare = { actions.onShare(shown) }, menu = menu)) {
            TileHeader(badge = { ServiceBadge(service, size = BadgeSize) }, name = serviceName(service))
            TileCover(shown.artworkUrl, shown.kind)
            TileText(
                title = shown.title,
                second = shown.artist.takeIf { shown.kind != ShareKind.Artist },
                meta = { CandidateMetaLine(shown, state) },
                more = (count - 1).takeIf { it > 0 }?.let { more ->
                    {
                        // The other versions: the re-pick lists them all.
                        Text(
                            text = pluralStringResource(R.plurals.share_elsewhere_more, more, more),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier.handPointer().clickable { actions.onRepick(service) },
                        )
                    }
                },
            )
            Spacer(Modifier.weight(1f))
            TileButtons(
                secondary = stringResource(R.string.share_elsewhere_search),
                onSecondary = { actions.onRepick(service) },
                primary = stringResource(R.string.share_elsewhere_share),
                onPrimary = { actions.onShare(shown) },
            )
        }
        ShareTargetMenu(shown.url, actions, menu)
    }
}

@Composable
private fun LoadingTile(service: YoinMusicLinkService) {
    val alpha = skeletonAlpha()
    TileFrame(Modifier) {
        TileHeader(badge = { ServiceBadge(service, size = BadgeSize) }, name = serviceName(service))
        SkeletonBlock(width = CoverSize, height = CoverSize, alpha = alpha, shape = YoinArtworkShapes.Thumb)
        Spacer(Modifier.height(CoverGap))
        SkeletonBlock(width = 110.dp, height = 14.dp, alpha = alpha)
        Spacer(Modifier.height(8.dp))
        SkeletonBlock(width = 72.dp, height = 12.dp, alpha = alpha)
        Spacer(Modifier.weight(1f))
        SkeletonBlock(width = null, height = ButtonHeight, alpha = alpha, shape = RoundedCornerShape(20.dp))
    }
}

@Composable
private fun FailedTile(service: YoinMusicLinkService, reason: ShareFailure, actions: ShareElsewhereActions) {
    TileFrame(Modifier) {
        TileHeader(badge = { ServiceBadge(service, size = BadgeSize) }, name = serviceName(service))
        Box(Modifier.size(CoverSize).background(MaterialTheme.colorScheme.surfaceContainerHighest, YoinArtworkShapes.Thumb), contentAlignment = Alignment.Center) {
            Icon(YoinSymbols.Error, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(CoverGap))
        Text(
            text = stringResource(if (reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
        Spacer(Modifier.weight(1f))
        TileButtons(
            secondary = stringResource(R.string.share_elsewhere_search),
            onSecondary = { actions.onRepick(service) },
            primary = stringResource(R.string.share_elsewhere_retry),
            onPrimary = { actions.onRetry(service) },
            primaryTonal = true,
        )
    }
}

@Composable
private fun EmptyTile(service: YoinMusicLinkService, actions: ShareElsewhereActions) {
    TileFrame(Modifier) {
        TileHeader(badge = { ServiceBadge(service, size = BadgeSize) }, name = serviceName(service))
        Box(Modifier.size(CoverSize).background(MaterialTheme.colorScheme.surfaceContainerHighest, YoinArtworkShapes.Thumb))
        Spacer(Modifier.height(CoverGap))
        Text(
            text = stringResource(R.string.share_elsewhere_no_results),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = stringResource(R.string.share_elsewhere_try_other_words),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.weight(1f))
        TileButtons(
            secondary = stringResource(R.string.share_elsewhere_search),
            onSecondary = { actions.onRepick(service) },
            primary = null,
            onPrimary = {},
        )
    }
}

// The inner grid. Height = inset + header + gap + cover + gap + text block (title 2 lines 40, second 18, meta 22,
// more 20) + flexible gap (≥ 12) + buttons + inset.
internal val TileInset = 16.dp
private val TileGap = 10.dp
private val TileMinWidth = 168.dp
private val BadgeSize = 24.dp
private val HeaderHeight = 24.dp
private val HeaderGap = 12.dp
private val CoverSize = 72.dp
private val CoverGap = 10.dp
private val MetaHeight = 22.dp
private val MoreHeight = 20.dp
private val ButtonHeight = 40.dp
private val TileHeight = 304.dp
