package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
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
import com.gpo.yoin.ui.brand.ServiceLogo
import com.gpo.yoin.ui.component.YoinRetrySymbol
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.ui.tips.demoTarget
import kotlin.math.roundToInt

/*
 * The app tiles (owner 2026-12-24, over the 2026-12-02 ones: "没有美感"). The song leads the panel; under it one filled
 * bar, song.link's page for everyone, is the only strong colour; then a grid of quiet tiles, one per service, in the
 * listener's fixed order (their friends' apps first).
 *
 * A tile leads with its match's cover, the service's logo on the cover's corner. Until there is a cover to show (still
 * searching, nothing found, a slow image server) the logo stands there alone, large; when the cover has loaded, the
 * logo shrinks down to its corner and the cover comes out from behind it ([TileArt], owner 2026-12-24). Beside it, one
 * under the other: 搜索 (re-pick) and 分享 (sends what the tile shows; so does a tap on the tile).
 *
 * Steady while it fills (owner 2026-12-16, YOI-99): every tile is there from the first frame, in its place and at its
 * final size. An answer cross-fades into the tile in place ([YoinMotion.fillInPlace]; a plain swap with reduced
 * motion). The services Yoin can't search go under the grid, one long row of logos, there from the first frame too.
 */

@Composable
internal fun ShareTilesLayout(state: ShareElsewhereState, actions: ShareElsewhereActions, bottomPadding: Dp, modifier: Modifier = Modifier) {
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
        ) {
            // Its way out is its own ([UniversalLink]): it stays in here until that has ended.
            AnimatedVisibility(
                visible = !state.queryEdited && state.aggregate != AggregateState.Unavailable,
                enter = EnterTransition.None,
                exit = ExitTransition.None,
            ) {
                val spring = YoinMotion.spatialSpring(visibilityThreshold = 0.002f, role = YoinMotionRole.Standard)
                val room = transition.animateFloat({ if (reduced) snap() else spring }, label = "shareLinkRoom") { if (it == EnterExitState.PostExit) 0f else 1f }
                val gone = transition.targetState == EnterExitState.PostExit
                // On its way out it keeps the buttons it had.
                val card = remember { arrayOf(state.aggregateCard) }
                if (!gone) card[0] = state.aggregateCard
                UniversalLink(card[0], actions, reduced, { room.value.coerceIn(0f, 1f) }, Modifier.leaving(gone))
            }
            Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
                state.tiles.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                        row.forEach { slot ->
                            key(slot.service) {
                                ServiceTile(slot, state, actions, reduced, Modifier.weight(1f).demoTarget("shareTile-${slot.service.name}"))
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (state.rows.isNotEmpty()) InTheirApps(state.rows, actions)
                if (state.nothingFound) NothingFound(state, actions)
                AnimatedVisibility(
                    visible = state.phase == SharePhase.Done && state.tiles.any { it.result is ServiceResult.Found },
                    enter = if (reduced) EnterTransition.None else YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                    exit = ExitTransition.None,
                ) { HoldHint() }
            }
        }
    }
}

/**
 * song.link's page, for every friend at once, its place held while the page is read: the panel's one filled bar.
 * Copy and share, nothing else (owner 2026-12-24).
 *
 * [room] (1 at rest, read while laying out and drawing only) closes it when there is no such page: the bar gets flatter
 * with its own round ends and takes the gap under it along, and its words are gone before its edges reach them.
 */
@Composable
private fun UniversalLink(card: AggregateState.Ready?, actions: ShareElsewhereActions, reduced: Boolean, room: () -> Float, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onPrimary
    val haptics = rememberYoinHaptics()
    val shareLabel = stringResource(R.string.share_elsewhere_share_on, "song.link") // i18n-allow: the service's own name
    Box(
        modifier.layout { measurable, constraints ->
            val bar = measurable.measure(constraints)
            val gap = LinkGap.roundToPx() + Gap.roundToPx()
            layout(bar.width, bar.height + (gap * room()).roundToInt()) { bar.place(0, 0) }
        },
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = ink,
            shape = RoundedCornerShape(38.dp),
            // Only the last of it, already flat, fades.
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = (room() * 4f).coerceAtMost(1f) },
        ) {
            Row(
                Modifier
                    .layout { measurable, constraints ->
                        val whole = measurable.measure(constraints)
                        val height = (whole.height * room()).roundToInt()
                        layout(whole.width, height) {
                            whole.placeWithLayer(0, (height - whole.height) / 2) {
                                alpha = (1f - (whole.height - height) / (LinkPadding * 2).toPx()).coerceIn(0f, 1f)
                            }
                        }
                    }
                    .then(if (card != null) Modifier.handPointer().clickable(onClickLabel = shareLabel) {
                        haptics.performContextClick()
                        actions.onShareAggregate(card.url)
                    } else Modifier)
                    .heightIn(min = 76.dp)
                    .padding(start = 28.dp, end = 16.dp, top = LinkPadding, bottom = LinkPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.share_elsewhere_aggregate_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                    )
                    Text(
                        stringResource(R.string.share_elsewhere_aggregate_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.copy(alpha = 0.8f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FillInPlace(card, reduced, Modifier.size(width = Button * 2, height = Button)) { ready ->
                    if (ready != null) {
                        Row {
                            PlainIcon(YoinSymbols.Copy, stringResource(R.string.share_elsewhere_copy_link), ink) { actions.onCopy(ready.url) }
                            PlainIcon(YoinSymbols.Share, shareLabel, ink) { actions.onShareAggregate(ready.url) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> FillInPlace(value: T, reduced: Boolean, modifier: Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = value,
        transitionSpec = { YoinMotion.fillInPlace(reduced) },
        contentKey = { it != null },
        label = "shareLinkButtons",
        modifier = modifier,
    ) { content(it) }
}

@Composable
private fun ServiceTile(slot: ServiceSlot, state: ShareElsewhereState, actions: ShareElsewhereActions, reduced: Boolean, modifier: Modifier) {
    val result = slot.result
    val match = (result as? ServiceResult.Found)?.let { state.shown(slot.service) }
    val name = serviceName(slot.service)
    val menu = rememberMenuState()
    val transition: Transition<ServiceResult> = updateTransition(result, label = "shareTile-${slot.service.name}")
    val nameStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    // Its size is its words' at the reader's font size, whatever fills it.
    val linesHeight = lineHeight(MaterialTheme.typography.bodySmall) * 2 + 4.dp
    val height = CoverSize + TileArtGap + lineHeight(nameStyle) + linesHeight + 14.dp
    val press = when {
        match != null -> Modifier.shareTarget(match.url, actions, onShare = { actions.onShare(match) }, menu = menu)
        result is ServiceResult.SearchOnWeb -> Modifier.handPointer().clickable(onClickLabel = stringResource(R.string.share_elsewhere_search_on, name)) { actions.onOpen(result.url) }
        else -> Modifier
    }
    Box(modifier) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.then(press).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).height(height)) {
                Column(Modifier.weight(1f).padding(top = 8.dp, bottom = 6.dp)) {
                    TileArt(slot.service, match, reduced)
                    Spacer(Modifier.weight(1f))
                    Text(
                        name,
                        style = nameStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    transition.AnimatedFace(reduced, Modifier.fillMaxWidth().height(linesHeight)) { shown ->
                        TileLines(shown, (shown as? ServiceResult.Found)?.let { match ?: it.candidates.firstOrNull() }, state)
                    }
                }
                transition.AnimatedFace(reduced, Modifier.width(Button).height(height)) { shown ->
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

@Composable
private fun lineHeight(style: TextStyle): Dp = with(LocalDensity.current) { style.lineHeight.toDp() }

/**
 * The tile's picture. The logo alone, large, until [match]'s cover has loaded; then it shrinks to the cover's corner
 * and the cover comes out from behind it. A cover that goes (a new search, another result picked, one
 * that can't load) is the same way back. A tile that opens with its cover already in memory shows it at rest.
 */
@Composable
private fun TileArt(service: YoinMusicLinkService, match: ShareCandidate?, reduced: Boolean) {
    val withCover = match?.takeIf { !it.artworkUrl.isNullOrBlank() }
    var loaded by remember { mutableStateOf<String?>(null) }
    val covered = withCover != null && loaded == withCover.artworkUrl
    val opening = remember { booleanArrayOf(true) }
    // 0: the logo alone; 1: the cover, the logo on its corner.
    val progress = remember { Animatable(0f) }
    val spec = YoinMotion.spatialSpring<Float>()
    LaunchedEffect(covered) {
        val target = if (covered) 1f else 0f
        if (reduced || (covered && opening[0])) progress.snapTo(target) else progress.animateTo(target, spec)
    }
    LaunchedEffect(Unit) {
        repeat(OpeningFrames) { withFrameNanos {} }
        opening[0] = false
    }
    // The leaving cover is still drawn on its way out.
    var shown by remember { mutableStateOf(withCover) }
    if (withCover != null && shown != withCover) shown = withCover
    val coverThere by remember { derivedStateOf { progress.value > 0f } }
    val atRest by remember { derivedStateOf { progress.value == 1f } }

    Box(Modifier.size(width = CoverSize + BadgeOut, height = CoverSize), contentAlignment = AbsoluteAlignment.TopLeft) {
        shown?.takeIf { withCover != null || coverThere }?.let { cover ->
            DisposableEffect(Unit) { onDispose { loaded = null } }
            CandidateArt(
                cover,
                CoverSize,
                Modifier.graphicsLayer {
                    val p = progress.value
                    alpha = (p * 2f).coerceIn(0f, 1f)
                    val scale = lerp(CoverFrom, 1f, p)
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.35f, 0.35f)
                },
                onArtworkShown = { there -> loaded = cover.artworkUrl.takeIf { there } },
            )
        }
        // The logo on a disc of the tile's own colour, which cuts it out of the cover by the same ring all the way.
        val disc = MaterialTheme.colorScheme.surfaceContainerHigh
        Box(
            Modifier.matchParentSize().drawBehind {
                val p = progress.value
                drawCircle(disc, radius = logoWidth(p) / 2 + BadgeRing.toPx(), center = logoCentre(p))
            },
        )
        // Laid out at the size it rests at, so both are sharp.
        val logo = if (atRest) BadgeLogo else LargeLogo
        Box(
            Modifier
                .size(logo)
                .graphicsLayer {
                    val p = progress.value
                    val scale = logoWidth(p) / size.width
                    scaleX = scale
                    scaleY = scale
                    val centre = logoCentre(p)
                    translationX = centre.x - size.width / 2
                    translationY = centre.y - size.height / 2
                },
            contentAlignment = Alignment.Center,
        ) { ServiceLogo(service, size = logo) }
    }
}

/** The logo's size at [p] of the way from standing alone to the cover's corner. */
private fun Density.logoWidth(p: Float): Float = lerp(LargeLogo.toPx(), BadgeLogo.toPx(), p)

/** The logo's centre: from its place at the tile's top-left to the disc that stands out of the cover's bottom-right. */
private fun Density.logoCentre(p: Float): Offset {
    val start = LargeLogo.toPx() / 2
    val inside = BadgeRing.toPx() + BadgeLogo.toPx() / 2
    return Offset(lerp(start, (CoverSize + BadgeOut).toPx() - inside, p), lerp(start, (CoverSize + BadgeDrop).toPx() - inside, p))
}

/** What the tile would send: its title, then its length and how sure Yoin is. */
@Composable
private fun TileLines(result: ServiceResult, match: ShareCandidate?, state: ShareElsewhereState) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall
    when {
        match != null -> Column {
            Text(match.title, style = style, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FactAndVerdict {
                val off = match.otherVersion || ShareElsewhereMatcher.durationOff(state.subject, match)
                val fact = when (match.kind) {
                    ShareKind.Track -> match.durationSec?.takeIf { it > 0 }?.let(::formatDuration)
                    ShareKind.Album -> match.year?.toString() ?: match.trackCount?.let { pluralStringResource(R.plurals.share_elsewhere_tracks, it, it) }
                    ShareKind.Artist -> null
                }
                fact?.let { Text(it, style = style.withTabularFigures(), color = if (off) MaterialTheme.colorScheme.tertiary else quiet, maxLines = 1) }
                val strong = style.copy(fontWeight = FontWeight.SemiBold)
                if (match.match == ShareMatch.SameRecording) {
                    Text(stringResource(R.string.share_elsewhere_same_recording), style = strong, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else if (match.otherVersion) {
                    Text(stringResource(R.string.share_elsewhere_other_version), style = strong, color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** The length beside how sure Yoin is of it. With no room for both, the last one stays: it says more. */
@Composable
private fun FactAndVerdict(content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val gap = 6.dp.roundToPx()
        val wide = measurables.sumOf { it.maxIntrinsicWidth(constraints.maxHeight) } + gap * (measurables.size - 1).coerceAtLeast(0)
        val shown = (if (wide <= constraints.maxWidth) measurables else measurables.takeLast(1))
            .map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        layout(shown.sumOf { it.width } + gap * (shown.size - 1).coerceAtLeast(0), shown.maxOfOrNull { it.height } ?: 0) {
            var x = 0
            shown.forEach {
                it.placeRelative(x, 0)
                x += it.width + gap
            }
        }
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
                            .clickable(enabled = url != null, onClickLabel = stringResource(R.string.share_elsewhere_search_on, serviceName(slot.service))) { url?.let(actions.onOpen) }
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
    Box(Modifier.size(Button).clip(CircleShape).handPointer().clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun TonalIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(Button).padding(2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).handPointer().clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
}

private val Gap = 8.dp

/** Under the link's bar, on top of the tiles' own gap. */
private val LinkGap = 8.dp
private val LinkPadding = 12.dp
private val MinTile = 168.dp
private val Button = 44.dp
private val CoverSize = 64.dp
private val TileArtGap = 14.dp
private val LargeLogo = 48.dp
private val BadgeLogo = 20.dp
private val BadgeRing = 5.dp

/** How far the logo's disc stands out of the cover, to the right and below. */
private val BadgeOut = 12.dp
private val BadgeDrop = 6.dp

private const val CoverFrom = 0.7f

/** A cover that shows within this many frames of its tile was in memory: it is just there. */
private const val OpeningFrames = 3
