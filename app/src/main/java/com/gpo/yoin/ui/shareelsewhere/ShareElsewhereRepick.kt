package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.runtime.key
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.tips.demoTarget

/** What stands under the search field. The song on the card is part of it: results on their way out keep their check. */
private data class RepickBody(val result: ServiceResult, val shownUrl: String?) {
    /** Rows of plates: the skeleton's, or the results in their place. */
    val plates: Boolean get() = result.plateCount > 0
}

/** How many plates a result shows: the skeleton's, one for each candidate, or none. */
private val ServiceResult.plateCount: Int
    get() = when (this) {
        ServiceResult.Loading -> SkeletonRows
        is ServiceResult.Found -> candidates.size
        else -> 0
    }

private const val SkeletonRows = 3

/**
 * A card's 搜索: re-pick that service's link. The search field holds the words the service was searched with (the
 * title and artist to begin with); a search runs on that service alone; a tap on a result puts it on the card.
 * The card's 分享 then sends it.
 */
@Composable
internal fun RepickContent(
    service: YoinMusicLinkService,
    state: ShareElsewhereState,
    onSearch: (String) -> Unit,
    onPick: (ShareCandidate) -> Unit,
    onRetry: () -> Unit,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    sheetMoving: () -> Boolean = { false },
) {
    val slot = state.slots.firstOrNull { it.service == service } ?: return
    var query by remember(service) { mutableStateOf(state.queryFor(service)) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServiceBadge(service, size = 28.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.share_elsewhere_repick_title, serviceName(service)),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
        }
        RepickField(query = query, onQueryChange = { query = it }, onSearch = { onSearch(query) }, modifier = Modifier.padding(horizontal = 16.dp))
        val listState = rememberLazyListState()
        val reduced = rememberShareReducedMotion()
        // Another service's results are another sheet's: only this one's own answers move.
        key(service) {
            // The last answer's height, kept while the next one is searched: the sheet stands still over the keyboard
            // instead of sinking behind it and coming back. Every answer counts, a line of text too: after "nothing
            // found" the skeleton has only its own height, not that of a longer list before it.
            val answerHeight = remember { intArrayOf(0) }
            val answer = remember { Modifier.onSizeChanged { answerHeight[0] = it.height } }
            val swap = remember { YoinMotion.plateContentSwap() }
            AnimatedContent(
                targetState = RepickBody(slot.result, state.shown(service)?.url),
                transitionSpec = {
                    if (reduced) {
                        YoinMotion.fillInPlace(reduced = true)
                    } else {
                        YoinMotion.stateSwap(heightAtOnce = sheetMoving(), samePlates = initialState.plates && targetState.plates)
                    }
                },
                // Nothing found and "search on the web" read the same.
                contentKey = { if (it.result is ServiceResult.SearchOnWeb) ServiceResult.Empty::class else it.result::class },
                label = "shareRepickBody",
                modifier = Modifier.fillMaxWidth(),
            ) { body ->
                val result = body.result
                val gone = Modifier.leaving(transition.targetState == EnterExitState.PostExit)
                // From plates to plates, what is on them goes first and the next comes after; a row the next state has
                // no plate for goes with it.
                val next = slot.result.plateCount
                val platesStay = !reduced && next > 0
                val onPlate = Modifier.animateEnterExit(
                    enter = if (platesStay) swap.targetContentEnter else EnterTransition.None,
                    exit = if (platesStay) swap.initialContentExit else ExitTransition.None,
                )
                val uncovered = Modifier.animateEnterExit(
                    enter = EnterTransition.None,
                    exit = if (platesStay) swap.initialContentExit else ExitTransition.None,
                )
                when (result) {
                    ServiceResult.Loading -> Column(
                        gone.heightIn(min = with(LocalDensity.current) { answerHeight[0].toDp() }).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentGap),
                    ) {
                        val alpha = skeletonAlpha()
                        repeat(SkeletonRows) { i ->
                            Box(
                                (if (i >= next) uncovered else Modifier)
                                    .fillMaxWidth()
                                    .clip(settingsSegmentShape(i, SkeletonRows))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(12.dp),
                            ) {
                                Row(onPlate, verticalAlignment = Alignment.CenterVertically) {
                                    SkeletonBlock(width = 44.dp, height = 44.dp, alpha = alpha, shape = com.gpo.yoin.ui.theme.YoinArtworkShapes.Thumb)
                                    Spacer(Modifier.width(14.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        SkeletonBlock(width = 140.dp, height = 14.dp, alpha = alpha)
                                        SkeletonBlock(width = 96.dp, height = 10.dp, alpha = alpha)
                                    }
                                }
                            }
                        }
                    }
                    is ServiceResult.Found -> LazyColumn(
                        state = listState,
                        modifier = gone.then(answer).heightIn(max = 560.dp).sheetScrollEdge(listState),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(SegmentGap),
                    ) {
                        itemsIndexed(result.candidates, key = { _, c -> c.url }) { i, candidate ->
                            PickRow(
                                candidate = candidate,
                                subject = state.subject,
                                shape = settingsSegmentShape(i, result.candidates.size),
                                selected = candidate.url == body.shownUrl,
                                onClick = { onPick(candidate) },
                                // The Tips demo's touch finds a result by its place.
                                modifier = (if (i >= next) uncovered else Modifier).demoTarget("repickRow$i"),
                                contentModifier = onPlate,
                            )
                        }
                    }
                    is ServiceResult.Failed -> Row(
                        gone.then(answer).padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 24.dp + bottomPadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (result.reason == ShareFailure.RateLimited) R.string.share_elsewhere_rate_limited else R.string.share_elsewhere_failed,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRetry, modifier = Modifier.handPointer()) { Text(stringResource(R.string.share_elsewhere_retry)) }
                    }
                    else -> Text(
                        text = stringResource(R.string.share_elsewhere_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = gone.then(answer).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 24.dp + bottomPadding),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun RepickField(query: String, onQueryChange: (String) -> Unit, onSearch: () -> Unit, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(stringResource(R.string.share_elsewhere_search_hint), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    field()
                }
                androidx.compose.material3.FilledTonalIconButton(onClick = onSearch, modifier = Modifier.size(40.dp).handPointer()) {
                    Icon(YoinSymbols.Search, contentDescription = stringResource(R.string.share_elsewhere_search), modifier = Modifier.size(20.dp))
                }
            }
        },
    )
}

/** A candidate in the re-pick list: its cover, title, artist and facts. */
@Composable
internal fun PickRow(
    candidate: ShareCandidate,
    subject: ShareSubject,
    shape: androidx.compose.ui.graphics.Shape,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = shape,
        modifier = modifier.fillMaxWidth().handPointer(),
    ) {
        Row(contentModifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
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

