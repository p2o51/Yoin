package com.gpo.yoin.ui.detail

import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonShapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.integration.neodb.ElsewhereLinks
import com.gpo.yoin.data.integration.neodb.ElsewhereLinksParsing
import com.gpo.yoin.data.integration.neodb.ElsewhereSite
import com.gpo.yoin.data.integration.neodb.ElsewhereTargets
import com.gpo.yoin.data.integration.neodb.NeoDbAlbumVoices
import com.gpo.yoin.data.integration.neodb.NeoDbReferenceScore
import com.gpo.yoin.data.integration.neodb.NeoDbVoice
import com.gpo.yoin.data.integration.neodb.NeoDbVoicesParsing
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberExpandSymbolPainter
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.expressivePageSeamBackground
import com.gpo.yoin.ui.component.pressSqueeze
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.rememberCoverColorScheme
import java.util.Locale

@Composable
internal fun NeoDbVoicesRoute(
    viewModel: NeoDbVoicesViewModel,
    coverArtUrl: String?,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val elsewhere by viewModel.elsewhere.collectAsStateWithLifecycle()
    val leadSite by viewModel.leadSite.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The page wears the album's colours, like the album page.
    MaterialTheme(colorScheme = rememberCoverColorScheme(coverArtUrl) ?: MaterialTheme.colorScheme) {
        NeoDbVoicesScreen(
            uiState = uiState,
            albumName = viewModel.albumName,
            artistName = viewModel.artistName,
            onBackClick = onBackClick,
            onRetry = viewModel::load,
            onLoadMore = viewModel::loadMore,
            onOpenUrl = { url -> context.openExternal(url) },
            modifier = modifier,
            elsewhere = elsewhere,
            leadSite = leadSite,
            onChooseSite = viewModel::chooseSite,
        )
    }
}

/**
 * Top to bottom: the score spread (five columns, NeoDB's moons), a small line with the average and how many
 * rated, other catalogues' scores, then what people wrote (long words across the width, short ones two by two),
 * and at the bottom the ways out: NeoDB, then one split button for the other places (owner, 2026-12-16): its main
 * part opens [leadSite], its ▾ lists RYM, AOTY, Discogs, AllMusic and Wikipedia, and a site picked there is opened
 * and leads from then on ([onChooseSite]). Each opens the album's page there when [elsewhere] found it, else a
 * search. Nothing of what those places say comes into the page, and nothing here compares anyone with the user.
 */
@Composable
internal fun NeoDbVoicesScreen(
    uiState: NeoDbVoicesUiState,
    albumName: String,
    artistName: String?,
    onBackClick: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    elsewhere: ElsewhereLinks = ElsewhereLinks.None,
    leadSite: ElsewhereSite = ElsewhereSite.Default,
    onChooseSite: (ElsewhereSite) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val wikiLanguage = ElsewhereLinksParsing.wikiLanguage(LocalConfiguration.current.locales[0])
    val content = uiState as? NeoDbVoicesUiState.Content
    // The searches stand in until the pages are found: the button's words stay the same, only where it leads.
    val targets = ElsewhereLinksParsing.targets(
        elsewhere,
        content?.album?.discogsUrl,
        albumName,
        artistName,
        wikiLanguage,
    )
    val statusTop = WindowInsets.topBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        modifier = modifier
            .background(scheme.surface)
            // A landscape handset: the camera cutout and a side navigation bar stay clear of the page.
            .windowInsetsPadding(
                WindowInsets.displayCutout
                    .union(WindowInsets.navigationBars)
                    .only(WindowInsetsSides.Horizontal),
            ),
    ) {
        VoicesTopBar(
            albumName = albumName,
            onBackClick = onBackClick,
            modifier = Modifier.padding(top = statusTop),
        )
        AnimatedContent(
            targetState = uiState,
            contentKey = { it::class },
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
            },
            label = "neoDbVoices",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { state ->
            when (state) {
                NeoDbVoicesUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    YoinLoadingIndicator()
                }
                NeoDbVoicesUiState.Failed -> VoicesMessage(
                    text = stringResource(R.string.neodb_voices_failed),
                    action = stringResource(R.string.detail_retry),
                    onAction = onRetry,
                )
                is NeoDbVoicesUiState.NotFound -> VoicesMessage(
                    text = stringResource(R.string.neodb_voices_not_found),
                    action = stringResource(R.string.neodb_voices_search),
                    onAction = { onOpenUrl(state.searchUrl) },
                )
                is NeoDbVoicesUiState.Content -> VoicesContent(
                    state = state,
                    onLoadMore = onLoadMore,
                    onOpenUrl = onOpenUrl,
                )
            }
        }
        WaysOut(
            neoDbUrl = content?.album?.itemUrl,
            leadSite = leadSite,
            targets = targets,
            onOpenUrl = onOpenUrl,
            onChooseSite = onChooseSite,
            modifier = Modifier
                .yoinPageContentWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp + navBottom),
        )
    }
}

@Composable
private fun VoicesTopBar(albumName: String, onBackClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DetailBackButton(onClick = onBackClick)
        Column(modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            Text(
                text = stringResource(R.string.neodb_voices_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // The album scrolls rather than ending in "…" (YOI-71).
            MarqueeText(
                text = albumName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
            )
        }
    }
}

@Composable
private fun VoicesMessage(text: String, action: String, onAction: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onAction, modifier = Modifier.handPointer()) { Text(action) }
    }
}

@Composable
private fun VoicesContent(
    state: NeoDbVoicesUiState.Content,
    onLoadMore: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val gridState = rememberLazyStaggeredGridState()
    // Near the end, the next page.
    LaunchedEffect(gridState, state.voices.size) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            // Not before the grid is laid out: with nothing measured, 0 >= 0 - 4 fetched page 2 on every open.
            info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_MORE_AHEAD
        }.collect { nearEnd -> if (nearEnd) onLoadMore() }
    }
    var unfolded by remember { mutableStateOf(emptySet<String>()) }
    // Kept above the list: the spread leaves it when scrolled away, and its bars grow once per opening of the page.
    var spreadGrown by rememberSaveable { mutableStateOf(false) }
    // The other catalogues' scores and the next pages arrive after the first words: what comes in fades in, and
    // the cards under it move over on a spring instead of jumping while they are being read.
    val itemFade = YoinMotion.effectsSpring<Float>()
    val itemPlacement = YoinMotion.spatialSpring<IntOffset>()
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = gridState,
        modifier = Modifier
            // A tablet doesn't stretch the cards across the window: the page's column, centred (AdaptiveWidth).
            .yoinPageContentWidth()
            .fillMaxSize()
            .seamDissolveViewport(background = expressivePageSeamBackground()) { gridState.seamScrolledPx() },
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalItemSpacing = 8.dp,
    ) {
        item(key = "spread", span = StaggeredGridItemSpan.FullLine) {
            Spread(state.album, grown = spreadGrown, onShown = { spreadGrown = true })
        }
        if (state.references.isNotEmpty()) {
            item(key = "references", span = StaggeredGridItemSpan.FullLine) {
                References(
                    references = state.references,
                    onOpenUrl = onOpenUrl,
                    modifier = Modifier.animateItem(itemFade, itemPlacement, itemFade),
                )
            }
        }
        if (state.voices.isEmpty()) {
            item(key = "empty", span = StaggeredGridItemSpan.FullLine) {
                Text(
                    text = stringResource(R.string.neodb_voices_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .animateItem(itemFade, itemPlacement, itemFade)
                        .padding(vertical = 24.dp),
                )
            }
        }
        itemsIndexed(
            items = state.voices,
            // Prefixed: a post's id can never meet the fixed keys above and below ("spread", "tail").
            key = { _, voice -> "voice:${voice.id}" },
            span = { _, voice ->
                if (voice.isLong()) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane
            },
        ) { index, voice ->
            VoiceCard(
                voice = voice,
                lifted = index % 3 == 0,
                unfolded = voice.id in unfolded,
                onUnfold = { unfolded = unfolded + voice.id },
                onOpen = { voice.url?.let(onOpenUrl) },
                modifier = Modifier.animateItem(itemFade, itemPlacement, itemFade),
            )
        }
        item(key = "tail", span = StaggeredGridItemSpan.FullLine) {
            Column(
                modifier = Modifier
                    .animateItem(itemFade, itemPlacement, itemFade)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    state.loadingMore -> YoinLoadingIndicator(size = 32.dp)
                    state.moreFailed -> TextButton(onClick = onLoadMore, modifier = Modifier.handPointer()) {
                        Text(stringResource(R.string.detail_retry))
                    }
                    state.voices.isNotEmpty() -> Text(
                        text = pluralStringResource(R.plurals.neodb_voices_count, state.count, state.count),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun LazyStaggeredGridState.seamScrolledPx(): Float =
    if (firstVisibleItemIndex > 0) Float.POSITIVE_INFINITY else firstVisibleItemScrollOffset.toFloat()

/** Long words, a review, or folded words take the whole width; short ones sit two by two. */
private fun NeoDbVoice.isLong(): Boolean = reviewTitle != null || text.length > LONG_VOICE_CHARS

/**
 * Five columns, one per moon count; the tallest in the accent. Then the average, small. The bars grow from nothing
 * until [grown], which the page sets once they have been shown.
 */
@Composable
private fun Spread(album: NeoDbAlbumVoices, grown: Boolean, onShown: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { onShown() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (album.distribution.isNotEmpty()) {
            val top = album.distribution.max().coerceAtLeast(1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                album.distribution.forEachIndexed { i, percent ->
                    val spreadDescription = stringResource(R.string.neodb_voices_spread_cd)
                    val fraction by animateFloatAsState(
                        targetValue = if (grown) percent / top.toFloat() else 0f,
                        animationSpec = YoinMotion.slowSpatialSpring(),
                        label = "spread$i",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .semantics(mergeDescendants = true) {
                                contentDescription = String.format(spreadDescription, i + 1, percent)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // The bar stands in a slot of its own height, so the labels under it sit on one line in
                        // every column at any font size. In a row of fixed height the tallest bar took the room
                        // of its own labels: they sat lower than their neighbours and were cut at large text.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SpreadBarMax),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("$SpreadBarTag${i + 1}")
                                    .height((SpreadBarMax.value * fraction).coerceAtLeast(3f).dp)
                                    .clip(SpreadBarShape)
                                    .background(if (percent == top) scheme.primary else scheme.secondaryContainer),
                            )
                        }
                        Grade(rating = (i + 1) * 2, color = scheme.tertiary, size = 10.dp)
                        Text(
                            text = stringResource(R.string.neodb_voices_percent, percent),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            album.rating?.let { rating ->
                Text(
                    text = String.format(Locale.ROOT, "%.1f", rating),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                )
            }
            Text(
                text = pluralStringResource(R.plurals.neodb_voices_rated, album.ratingCount, album.ratingCount),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
    }
}

@Composable
private fun References(
    references: List<NeoDbReferenceScore>,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        references.forEach { ref ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = { onOpenUrl(ref.url) },
                modifier = Modifier.handPointer(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp).widthIn(min = 72.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = String.format(Locale.ROOT, "%.2f", ref.value),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = stringResource(R.string.neodb_voices_scale, ref.scale),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Text(
                        text = ref.source,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceCard(
    voice: NeoDbVoice,
    lifted: Boolean,
    unfolded: Boolean,
    onUnfold: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val folded = voice.folded && !unfolded
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(if (lifted) scheme.surfaceContainerHigh else scheme.surfaceContainer)
            .handPointer()
            .clickable {
                haptics.performClick()
                if (folded) onUnfold() else onOpen()
            }
            .animateContentSize(YoinMotion.spatialSpring())
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            folded -> Text(
                text = voice.foldNote ?: stringResource(R.string.neodb_voices_folded),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            else -> {
                voice.reviewTitle?.let { title ->
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                    )
                }
                if (voice.text.isNotEmpty()) {
                    Text(
                        text = voice.text,
                        style = if (voice.isLong()) {
                            MaterialTheme.typography.bodyLarge
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        color = scheme.onSurface,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AsyncImage(
                model = voice.avatarUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer),
            )
            // The name and, apart from it by space and tone, the instance: no glyph between them.
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = voice.author,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                voice.otherInstance()?.let { host ->
                    Text(
                        text = host,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            if (voice.reviewTitle != null) {
                Text(
                    text = stringResource(R.string.neodb_voices_review),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            voice.rating?.let { Grade(rating = it, color = scheme.tertiary, size = 10.dp) }
        }
    }
}

/** The writer's instance, only when it isn't the one the page reads (NeoDB is federated). */
private fun NeoDbVoice.otherInstance(): String? {
    val host = handle.substringAfter('@', "")
    return host.takeUnless { it.isEmpty() || it == "neodb.social" }
}

/** A NeoDB grade (1–10) as stars out of five, a filled star from Yoin Symbols beside the number. */
@Composable
private fun Grade(rating: Int, color: Color, size: Dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(
            imageVector = YoinSymbols.StarFilled,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size),
        )
        Text(
            text = if (rating % 2 == 0) "${rating / 2}" else String.format(Locale.ROOT, "%.1f", rating / 2f),
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

/**
 * One row, centred: NeoDB filled (the one final action), then the other places as a tonal split button, each as
 * wide as its words (owner, 2026-12-16: two full-width bars stacked were too heavy). NeoDB's link comes with the
 * item, after the page is up: its button opens sideways on a spring and the row re-centres with it. Without an
 * item (loading, not found, NeoDB unreachable) the split button sits alone in the middle.
 */
@Composable
private fun WaysOut(
    neoDbUrl: String?,
    leadSite: ElsewhereSite,
    targets: ElsewhereTargets,
    onOpenUrl: (String) -> Unit,
    onChooseSite: (ElsewhereSite) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = neoDbUrl != null,
            enter = YoinMotion.expandHorizontally(YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.shrinkHorizontally(YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                YoinMotion.fadeOut(YoinMotionRole.Standard),
            // On a narrow window or at large text NeoDB's words give way before the split button does.
            modifier = Modifier.weight(1f, fill = false),
        ) {
            YoinButton(
                onClick = {
                    haptics.performClick()
                    neoDbUrl?.let(onOpenUrl)
                },
                contentPadding = WaysOutPadding,
                // The gap to the split button is this one's own, so it opens and closes with it.
                modifier = Modifier.padding(end = WaysOutGap).height(WaysOutHeight).handPointer(),
            ) {
                Text(
                    stringResource(R.string.neodb_voices_open_neodb),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ElsewhereSplitButton(
            lead = leadSite,
            targets = targets,
            onOpenUrl = onOpenUrl,
            onChooseSite = onChooseSite,
        )
    }
}

/**
 * M3 Expressive's split button, tonal, as wide as its words, drawn as 51's sketch (2026-12-16): the main part a
 * pill that opens [lead] and reads only its name, then a round ^ of the same height that lists every site, [lead]
 * ticked (the menu opens upwards from the page's foot, so the chevron points there until it is open). A site
 * picked there is opened and leads from then on.
 *
 * The two halves sit in a plain Row rather than SplitButtonLayout, like [com.gpo.yoin.ui.component.PlaySplitButton]
 * (a custom measure policy under the detail pages' shared-element lookahead hangs). No shadow; a press squeezes
 * each half a little on top of its corner morph (YoinButtons.kt).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ElsewhereSplitButton(
    lead: ElsewhereSite,
    targets: ElsewhereTargets,
    onOpenUrl: (String) -> Unit,
    onChooseSite: (ElsewhereSite) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    var menuOpen by remember { mutableStateOf(false) }
    val colors = ButtonDefaults.filledTonalButtonColors()
    val leadInteraction = remember { MutableInteractionSource() }
    val menuInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(SplitGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SplitButtonDefaults.LeadingButton(
            onClick = {
                haptics.performClick()
                onOpenUrl(targets.url(lead))
            },
            colors = colors,
            elevation = null,
            interactionSource = leadInteraction,
            shapes = SplitButtonShapes(shape = CircleShape, pressedShape = PressedPill, checkedShape = null),
            contentPadding = WaysOutPadding,
            modifier = Modifier
                .height(WaysOutHeight)
                .handPointer()
                .pressSqueeze(leadInteraction),
        ) {
            Text(lead.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            SplitButtonDefaults.TrailingButton(
                checked = menuOpen,
                onCheckedChange = {
                    haptics.performContextClick()
                    menuOpen = it
                },
                colors = colors,
                elevation = null,
                interactionSource = menuInteraction,
                shapes = SplitButtonShapes(shape = CircleShape, pressedShape = CircleShape, checkedShape = CircleShape),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .size(WaysOutHeight)
                    .handPointer()
                    .pressSqueeze(menuInteraction),
            ) {
                Icon(
                    painter = rememberExpandSymbolPainter(!menuOpen),
                    contentDescription = stringResource(R.string.neodb_voices_more_sites),
                    modifier = Modifier.size(SplitButtonDefaults.TrailingIconSize),
                )
            }
            YoinDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shadowElevation = 0.dp,
            ) {
                ElsewhereSite.entries.forEach { site ->
                    YoinDropdownMenuItem(
                        text = site.label,
                        onClick = {
                            menuOpen = false
                            haptics.performClick()
                            onChooseSite(site)
                            onOpenUrl(targets.url(site))
                        },
                        trailingIcon = if (site == lead) {
                            { Icon(YoinSymbols.Check, contentDescription = null, modifier = Modifier.size(20.dp)) }
                        } else {
                            null
                        },
                        modifier = Modifier.semantics { selected = site == lead },
                    )
                }
            }
        }
    }
}

private fun Context.openExternal(url: String) {
    if (!NeoDbVoicesParsing.isWebLink(url)) {
        Log.w("NeoDbVoices", "not a web link, left unopened: $url")
        return
    }
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("NeoDbVoices", "no app opens $url", e)
    } catch (e: SecurityException) {
        Log.w("NeoDbVoices", "may not open $url", e)
    }
}

private const val LOAD_MORE_AHEAD = 4
private const val LONG_VOICE_CHARS = 40
private val SpreadBarMax = 92.dp

/** Then the bar's moon count, 1 to 5. */
internal const val SpreadBarTag = "neoDbSpreadBar"
private val SpreadBarShape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
private val WaysOutGap = 8.dp

/** Both ways out are M3's small buttons, one height. */
private val WaysOutHeight = 40.dp

/** The split button's two parts: a pill and a circle, a little apart. */
private val SplitGap = 4.dp

/** A pill's corners while pressed, as YoinButtonDefaults.shapes. */
private val PressedPill = RoundedCornerShape(12.dp)

/** Room either side of a way out's words. */
private val WaysOutPadding = PaddingValues(horizontal = 20.dp)
