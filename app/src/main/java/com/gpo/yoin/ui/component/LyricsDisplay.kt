package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.lerp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.EmptyDoodleColumn
import com.gpo.yoin.ui.experience.LocalWindowCovered
import com.gpo.yoin.ui.nowplaying.HeldLineMotion
import com.gpo.yoin.ui.nowplaying.LocalNowPlayingTransportSignal
import com.gpo.yoin.ui.nowplaying.LyricDotsBreakMs
import com.gpo.yoin.ui.nowplaying.LyricDotsDevelopFrom
import com.gpo.yoin.ui.nowplaying.LyricDotsDevelopMs
import com.gpo.yoin.ui.nowplaying.LyricDotsLoose
import com.gpo.yoin.ui.nowplaying.LyricDotsSolid
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.LyricsListAnchorFraction
import com.gpo.yoin.ui.nowplaying.LyricsWindowReshape
import com.gpo.yoin.ui.nowplaying.UpNextHandoffTickSlackMs
import com.gpo.yoin.ui.nowplaying.UpNextLyrics
import com.gpo.yoin.ui.nowplaying.isReadableLyricLine
import com.gpo.yoin.ui.nowplaying.lastLineOutroFor
import com.gpo.yoin.ui.nowplaying.lastLineStretchScale
import com.gpo.yoin.ui.nowplaying.lyricDotRadius
import com.gpo.yoin.ui.nowplaying.lyricDotsRest
import com.gpo.yoin.ui.nowplaying.lyricHalftone
import com.gpo.yoin.ui.nowplaying.lyricsReshapeShiftPx
import com.gpo.yoin.ui.nowplaying.outroProgress
import com.gpo.yoin.ui.nowplaying.upNextHandedOver
import com.gpo.yoin.ui.nowplaying.upNextTimingFor
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.GoogleSansFlexRounding
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext

/**
 * Synced lyrics display — a compact, fixed-height window onto the full lyric list
 * that keeps the current line anchored near the top (one "past" line above it,
 * upcoming lines below) and smoothly auto-scrolls as playback advances.
 *
 * The list data NEVER mutates — only the scroll position and per-line active state
 * change — so the top line LEAVING and the bottom line ENTERING are the *same*
 * continuous scroll at both edges (dissolved by the [edgeFade] masks), with no
 * lazy-insertion animation to misfire. End-of-song falls out naturally: the scroll
 * just stops once the last lines are all in view.
 *
 * @param lyrics list of lyric lines (may be synced or unsynced)
 * @param positionMs reader for the current playback position in milliseconds.
 *  A lambda (not a value) so the 4Hz tick is consumed inside a
 *  [derivedStateOf] here — callers don't recompose per tick, and this
 *  composable only recomposes when the ACTIVE LINE actually advances
 * @param loading true while the ViewModel's fetch is in flight; renders the
 *  expressive [YoinLoadingIndicator] instead of the "No lyrics available" text
 * @param visibleLines retained for source compatibility; the visible line count is
 *  now driven by the container height (the modifier), not this value
 * @param fixedHeight retained for source compatibility; unused
 * @param fontScale multiplies BOTH the font size and the line height, so growing
 *  the text never cramps the line spacing
 */
@Composable
internal fun LyricsDisplay(
    lyrics: List<LyricLine>,
    positionMs: () -> Long,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    visibleLines: Int = 5,
    fixedHeight: Dp = 160.dp,
    fontScale: Float = 1f,
    trackKey: Any = Unit,
    queueIndex: Int = 0,
    // Focus (tap the cover), 0..1, read in draw: the lines print through
    // fine dots and the song's last line is held wide over the outro
    // (owner 2026-11-03). 0 = the resting page, solid.
    focus: () -> Float = { 0f },
    // The song's length, for the outro (last-line hold, up next). 0 = none.
    durationMs: Long = 0L,
    // Focus only: the next song's first line rises under the last line and
    // takes its place at the hand-over (UpNextTiming), so the song change
    // swaps in place.
    upNext: UpNextLyrics? = null,
    // Extra room past the end edge the held last line may draw into (the
    // caller widened this box by as much); the lines still wrap without it.
    endOverflow: Dp = 0.dp,
    // How far the current line's anchor has moved to the top (0 = the
    // resting 22%, 1 = pinned). Follows [focus] unless the caller pins it: a
    // list that only shows in focus opens pinned, with no line above it.
    anchorFocus: () -> Float = focus,
    // The list's bottom [coveredPx] sits under the transport (short-window
    // focus run-on), which shows by [coveredShown] 0..1: the lines there
    // print through looser dots while it shows (owner 2026-11-05), and
    // turn readable once it steps away at ease.
    coveredPx: () -> Int = { 0 },
    coveredShown: () -> Float = { 0f },
    // Focus: how many sung lines show above the current one (landscape
    // focus keeps two, owner 2026-11-06 「高亮歌词要往下一点」).
    focusLinesAbove: Int = 1,
    // The stage reshape this window grows and shrinks with. Null: the window changes on its own.
    reshape: LyricsWindowReshape? = null,
) {
    val liveTrackKey by rememberUpdatedState(trackKey)
    // Song change = the stream carries on (see LyricsTrackTransition);
    // loading → loaded dissolves instead of popping.
    LyricsTrackTransition(
        trackKey = trackKey,
        data = CompactLyricsFrame(trackKey, lyrics, loading, upNext, durationMs),
        queueIndex = queueIndex,
        positionMs = positionMs,
        modifier = modifier,
        continuesInto = { from, fromPositionMs, toKey -> from.handedOverTo(toKey, fromPositionMs) },
    ) { frame, songPositionMs ->
        AnimatedContent(
            targetState = frame,
            // In-place swap: the outgoing list already shows what the incoming
            // one opens with; it steps out at once instead of doubling up.
            modifier = Modifier.graphicsLayer {
                alpha = if (frame.trackKey != liveTrackKey && frame.handedOverTo(liveTrackKey, songPositionMs())) {
                    0f
                } else {
                    1f
                }
            },
            contentKey = { it.lyrics.isEmpty() },
            transitionSpec = {
                (
                    YoinMotion.slideInVertically(role = YoinMotionRole.Expressive) { it / 12 } +
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                    ) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
            },
            label = "compactLyricsLoaded",
        ) { shown ->
            LyricsDisplayContent(
                trackKey = shown.trackKey,
                lyrics = shown.lyrics,
                positionMs = songPositionMs,
                loading = shown.loading,
                fontScale = fontScale,
                focus = focus,
                anchorFocus = anchorFocus,
                coveredPx = coveredPx,
                coveredShown = coveredShown,
                focusLinesAbove = focusLinesAbove,
                reshape = reshape,
                durationMs = shown.durationMs,
                upNext = shown.upNext,
                endOverflow = endOverflow,
            )
        }
    }
}

private data class CompactLyricsFrame(
    val trackKey: Any,
    val lyrics: List<LyricLine>,
    val loading: Boolean,
    val upNext: UpNextLyrics?,
    val durationMs: Long,
)

private fun CompactLyricsFrame.handedOverTo(toKey: Any, atPositionMs: Long): Boolean =
    upNextHandedOver(lyrics, upNext, durationMs, followedPlayhead = true, toKey = toKey, atPositionMs = atPositionMs)

@Composable
private fun LyricsDisplayContent(
    trackKey: Any,
    lyrics: List<LyricLine>,
    positionMs: () -> Long,
    loading: Boolean,
    fontScale: Float,
    focus: () -> Float,
    anchorFocus: () -> Float,
    durationMs: Long,
    upNext: UpNextLyrics?,
    endOverflow: Dp,
    coveredPx: () -> Int,
    coveredShown: () -> Float,
    focusLinesAbove: Int = 1,
    reshape: LyricsWindowReshape? = null,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    // The caller's lambdas capture per-frame values: read the latest.
    val coveredPxNow by rememberUpdatedState(coveredPx)
    val coveredShownNow by rememberUpdatedState(coveredShown)
    val loosenCovered: () -> Float = remember { { coveredShownNow() } }
    if (lyrics.isEmpty()) {
        val box = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(end = endOverflow)
        if (loading) {
            Box(modifier = box, contentAlignment = Alignment.CenterStart) { YoinLoadingIndicator(size = 32.dp) }
        } else {
            // No lyrics: the blank sheet and its pencil over the line, where the page has room for it.
            EmptyDoodleColumn(
                doodle = EmptyDoodle.LyricsMissing,
                reserve = 48.dp,
                widest = LyricsDoodleWidth,
                spacing = 12.dp,
                modifier = box,
                contentAlignment = Alignment.CenterStart,
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = stringResource(R.string.cmp_lyrics_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    // derivedStateOf absorbs the 4Hz position tick: the index recomputes per
    // tick, but readers (the LaunchedEffect key, per-line isActive) only
    // recompose when the resolved line actually changes.
    val currentPositionMs by rememberUpdatedState(positionMs)
    val currentIndex by remember(lyrics) {
        derivedStateOf { findCurrentLyricIndex(lyrics, currentPositionMs()) }
    }
    // Unsynced lyrics have no timestamps to anchor to (currentIndex stays -1
    // and the auto-scroll effect never engages) — hand the scroll to the user
    // instead of freezing the list. The LazyColumn consumes these vertical
    // drags, which is exactly what keeps them out of the NP host's
    // drag-to-dismiss draggable.
    val isUnsynced = remember(lyrics) { lyrics.none { it.startMs != null } }
    val listState = rememberLazyListState()
    // First centring is INSTANT (no animated jump) the moment the list has a real
    // viewport; resets per song so a new track re-anchors immediately.
    var hasCentered by remember(lyrics) { mutableStateOf(false) }

    // The outro (focus): the last line held wide (I-2) and, with a next song
    // known, its first line rising under it with a small label, taking the
    // stage at the hand-over (UpNextTiming).
    val lastLineOutro = remember(lyrics, durationMs) { lastLineOutroFor(lyrics, durationMs) }
    val lastLineIndex = remember(lyrics) { lyrics.indexOfLast { it.startMs != null } }
    val lastLineStretch by remember(lastLineOutro) {
        derivedStateOf { lastLineOutro?.outroProgress(currentPositionMs()) ?: 0f }
    }
    val upNextTiming = remember(lyrics, upNext, durationMs) { upNextTimingFor(lyrics, upNext, durationMs) }
    val upNextLine = upNext?.lines?.firstOrNull { it.startMs != null }
    val shownUpNext = upNext.takeIf { upNextTiming != null && upNextLine != null }
    val upNextLabelIndex = if (shownUpNext != null) lyrics.size else -1
    val upNextLineIndex = if (shownUpNext != null) lyrics.size + 1 else -1
    val upNextReveal by remember(upNextTiming) {
        derivedStateOf { upNextTiming?.outroProgress(currentPositionMs()) ?: 0f }
    }
    val handingOver by remember(upNextTiming) {
        derivedStateOf { upNextTiming != null && currentPositionMs() >= upNextTiming.handoffAtMs }
    }
    // No background flow on top of a song change already staged in place.
    val transportSignal = LocalNowPlayingTransportSignal.current
    val handoverStaged by remember(upNextTiming) {
        derivedStateOf {
            upNextTiming != null && currentPositionMs() >= upNextTiming.handoffAtMs - UpNextHandoffTickSlackMs
        }
    }
    val stagedNow = handoverStaged && shownUpNext != null
    val stagedSongId = shownUpNext?.songId
    // Only this window's own word: the expanded page (composed alongside it)
    // speaks for itself, so an unstaged window never clears its hand-over.
    val publishedStaged = remember { booleanArrayOf(false) }
    SideEffect {
        if (stagedNow || publishedStaged[0]) {
            transportSignal?.publishLyricsHandover(fromSongId = trackKey, toSongId = stagedSongId, staged = stagedNow)
            publishedStaged[0] = stagedNow
        }
    }
    // The next line waits out the first half of the outro (the last line is
    // held alone), then surfaces faintly; at the hand-over it settles to how
    // the next song's own list opens (an inactive line at the top).
    val revealEase = FastOutSlowInEasing.transform(((upNextReveal - 0.5f) / 0.5f).coerceIn(0f, 1f))
    val upNextAlpha by animateFloatAsState(
        targetValue = when {
            shownUpNext == null -> 0f
            handingOver -> 1f
            else -> UpNextRevealAlpha * revealEase
        },
        animationSpec = YoinMotion.slowEffectsSpec(),
        label = "compactUpNextAlpha",
    )
    val upNextRisePx by animateFloatAsState(
        targetValue = if (handingOver) 0f else (1f - revealEase) * with(LocalDensity.current) { UpNextRise.toPx() },
        animationSpec = YoinMotion.slowSpatialSpec(),
        label = "compactUpNextRise",
    )
    // This song (and the label) step back as the next one takes the stage.
    val currentBlockAlpha by animateFloatAsState(
        targetValue = if (handingOver && shownUpNext != null) 0f else 1f,
        animationSpec = YoinMotion.slowEffectsSpec(),
        label = "compactCurrentLyricsAlpha",
    )

    // ONE settle driver owns the scroll. Anchor the active line ~22% from the top
    // so there is roughly one past line above it and the upcoming lines below.
    //
    // Re-anchor on EVERY viewport-size change, not just when the line advances:
    // this compact window is resized IN PLACE as the NP stage reshapes (Compact
    // <-> Expanded, and the hinge lyricsEmphasis lerp). The stored scroll offset is
    // in PIXELS, derived as a fraction of the viewport at anchor time — so if the
    // last anchor happened while the box was tall (expanded), that pixel offset is
    // far too large once the box shrinks back to the collapsed height and the active
    // line lands well below centre. Collecting the viewport height (as
    // LyricsFullscreenPane does) re-derives the offset for each new height, so the
    // line snaps back to the intended 22% whenever the box grows or shrinks.
    //
    // `lyrics` MUST be a key: hasCentered is remember(lyrics)-scoped, so on a
    // track change where the derived index happens to keep the same value
    // (e.g. both songs sitting on line 0) an index-only key would leave the
    // old coroutine running with the OLD list and OLD hasCentered captured —
    // the new song then never gets its instant first centring and the next
    // line advance snaps instead of gliding.
    //
    // The hand-over glides the next song's line to the very top, where the
    // next song's own list opens (scroll 0), so the swap is in place.
    val windowCovered = LocalWindowCovered.current
    val handOverTarget = handingOver && upNextLineIndex >= 0
    // Focus: one row of the line just sung above the current one (owner
    // 2026-11-05 「歌词应该上面也漏出来一行」), so the current line always
    // sits at the second row (「第二行这个位置就出现就行了」); a wrapped sung
    // line shows its last row.
    val density = LocalDensity.current
    val inactiveStyle = MaterialTheme.typography.bodyMedium
    val lineAbovePxEstimate = with(density) {
        (inactiveStyle.lineHeight * fontScale).toPx() + LyricItemPadV.toPx() * 2 + LyricItemGap.toPx()
    }
    val activeLinePxEstimate = with(density) {
        (MaterialTheme.typography.bodyLarge.lineHeight * fontScale).toPx() + LyricItemPadV.toPx() * 2
    }
    val listTopPadPx = with(density) { LyricListPadV.toPx() }
    LaunchedEffect(lyrics, currentIndex, listState, handOverTarget, focusLinesAbove) {
        if (currentIndex < 0 && !handOverTarget) return@LaunchedEffect
        val target = if (handOverTarget) upNextLineIndex else currentIndex.coerceIn(0, lyrics.lastIndex)
        var firstAnchor = true
        // filter { it > 0 }: during an expand the height is ~0 for a frame, and a 0
        // offset would slip the anchoring by a line.
        // Focus pins the current line right under the line just sung (the
        // budget's FocusLyricsAnchorFraction = 0, FocusLinesAbove = 1): no
        // half-cut line above it (owner 2026-11-04 / 11-05).
        snapshotFlow {
            val shown = listState.layoutInfo.visibleItemsInfo
            LyricAnchorInputs(
                viewportPx = listState.layoutInfo.viewportSize.height,
                focus = anchorFocus().coerceIn(0f, 1f),
                currentPx = shown.firstOrNull { it.index == target }?.size ?: -1,
                // Only while the transport shows does it hide the bottom.
                coveredPx = (coveredPxNow() * coveredShownNow().coerceIn(0f, 1f)).toInt(),
            )
        }
            .filter { it.viewportPx > 0 }
            .collect { (viewportPx, focusNow, currentPx, coveredPx) ->
                val anchor = LyricsListAnchorFraction * (1f - focusNow)
                // On the shortest windows the whole current line still clears
                // the shown transport first: the sung row gives way.
                val shownPx = (viewportPx - coveredPx).coerceAtLeast(0)
                val current = if (currentPx > 0) currentPx.toFloat() else activeLinePxEstimate
                val roomAbove = (shownPx - listTopPadPx - current).coerceAtLeast(0f)
                val linesAbove = minOf(target, focusLinesAbove.coerceAtLeast(1))
                val lineAbovePx = if (target <= 0) 0f else (lineAbovePxEstimate * linesAbove).coerceAtMost(roomAbove)
                val offsetPx = if (handOverTarget) {
                    0
                } else {
                    -(viewportPx * anchor + lineAbovePx * focusNow).toInt()
                }
                when {
                    // Very first centre of the song: instant, no animation.
                    !hasCentered -> {
                        listState.scrollToItem(index = target, scrollOffset = offsetPx)
                        hasCentered = true
                    }
                    // First reaction to this line advance: glide.
                    // (Covered by a Yoin window, its clock frozen: land it at once instead.)
                    firstAnchor && !windowCovered.value ->
                        listState.animateScrollToItem(index = target, scrollOffset = offsetPx)
                    // Later frames while the box is mid-resize: snap so the active
                    // line tracks the changing viewport instead of lagging behind.
                    else -> listState.scrollToItem(index = target, scrollOffset = offsetPx)
                }
                firstAnchor = false
            }
    }

    // The stage reshape: from its first frame until it is back at rest the list keeps the expanded height.
    var laidExpanded by remember { mutableStateOf(false) }
    // The stage reshape keeps a line's change of style at once: it lays nothing out along the way.
    val latestReshape by rememberUpdatedState(reshape)
    val restyleAtOnce: () -> Boolean = remember { { latestReshape?.active() == true } }
    val turn = remember(lyrics) { LyricTurn() }
    if (!isUnsynced) WarmLyricCuts()
    val windowPx = remember { intArrayOf(0) }
    val expandedPx = remember { intArrayOf(0) }
    val anchoredItem by rememberUpdatedState(if (currentIndex >= 0) currentIndex.coerceIn(0, lyrics.lastIndex) else -1)
    LaunchedEffect(reshape, listState, isUnsynced) {
        // By hand (untimed lyrics) the list has no anchor to move by.
        if (reshape == null || isUnsynced) {
            laidExpanded = false
            return@LaunchedEffect
        }
        snapshotFlow { reshape.active() && (laidExpanded || !listState.isScrollInProgress) }.collect { active ->
            if (active == laidExpanded) return@collect
            // In one frame, before its layout: the new height and the anchor for it. A frame apart, the line
            // would jump by the difference.
            withFrameNanos {
                val laidPx = if (active) expandedPx[0] else windowPx[0]
                if (hasCentered && anchoredItem >= 0) {
                    listState.requestScrollToItem(anchoredItem, -(laidPx * LyricsListAnchorFraction).toInt())
                }
                laidExpanded = active
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // Both edges dissolve: the leaving line fades out at the top, the
            // entering line fades in at the bottom — symmetric by construction.
            // Kept modest so a short (3-line) collapsed box isn't eaten by the fade.
            .edgeFade(top = 16.dp, bottom = 24.dp),
    ) {
        // On a node of its own: the window's changing height never reaches the list. What reaches past the window
        // is cut by the fade's offscreen layer.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    if (reshape == null || !constraints.hasFixedHeight) {
                        val placeable = measurable.measure(constraints)
                        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                    val window = constraints.maxHeight
                    windowPx[0] = window
                    // Held from the last layout at rest: read live, a pass can pair the new growth with the old
                    // window, and one layout at a wrong height is enough to slip a list that sits at its end.
                    val laid = if (laidExpanded) {
                        expandedPx[0].coerceAtLeast(window)
                    } else {
                        expandedPx[0] = (window + reshape.growthPx()).coerceAtLeast(window)
                        window
                    }
                    val placeable = measurable.measure(constraints.copy(minHeight = laid, maxHeight = laid))
                    layout(placeable.width, window) {
                        placeable.placeWithLayer(0, listState.layoutInfo.lyricsReshapeShiftPx(anchoredItem, window, laid))
                    }
                },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // Synced lyrics are playhead-driven (ONE scroll owner: the anchor
                // effect above); untimed lyrics scroll by hand.
                userScrollEnabled = isUnsynced,
                verticalArrangement = Arrangement.spacedBy(LyricItemGap),
                contentPadding = PaddingValues(top = LyricListPadV, bottom = LyricListPadV, end = endOverflow),
            ) {
                itemsIndexed(lyrics, key = { i, _ -> i }) { index, line ->
                    val active = index == currentIndex && currentIndex >= 0 && !handingOver
                    // Under the transport: the line's middle lies in the covered run-on.
                    val covered by remember(index) {
                        derivedStateOf {
                            val px = coveredPxNow()
                            if (px <= 0) return@derivedStateOf false
                            val info = listState.layoutInfo
                            val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                                ?: return@derivedStateOf false
                            item.offset + item.size / 2 > info.viewportEndOffset - px
                        }
                    }
                    LyricLineItem(
                        text = line.text,
                        isActive = active,
                        distance = if (currentIndex >= 0) abs(index - currentIndex) else 99,
                        readable = isReadableLyricLine(index, currentIndex),
                        fontScale = fontScale,
                        focus = focus,
                        // Held while it is the current line; the hand-over lets go.
                        stretch = if (index == lastLineIndex && active) lastLineStretch else 0f,
                        blockAlpha = { currentBlockAlpha },
                        loosen = if (covered && !active) loosenCovered else NoLoosen,
                        index = index,
                        turn = turn,
                        restyleAtOnce = restyleAtOnce,
                    )
                }
                if (shownUpNext != null && upNextLine != null) {
                    val rise: () -> Float = { upNextRisePx }
                    item(key = "upNextLabel") {
                        // The label quiet, the song's title stronger: space between, no glyph.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = UpNextLabelGap, bottom = 2.dp)
                                .graphicsLayer {
                                    alpha = upNextAlpha * currentBlockAlpha
                                    translationY = rise()
                                },
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.np_lyric_up_next),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Text(
                                text = shownUpNext.title,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                    item(key = "upNextLine") {
                        // As the next song's own list shows it before its first
                        // line: inactive, far from any current line.
                        LyricLineItem(
                            text = upNextLine.text,
                            isActive = false,
                            distance = 99,
                            fontScale = fontScale,
                            focus = focus,
                            stretch = 0f,
                            blockAlpha = { upNextAlpha },
                            blockOffsetY = rise,
                        )
                    }
                    // Long enough that the hand-over can park the next line at the top.
                    item(key = "upNextTail") {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillParentMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricLineItem(
    text: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    distance: Int = 0,
    // One of the next LyricDotsReadableLines, or the line just sung: in focus
    // its dots stay full enough to read (owner 2026-11-05, 2026-11-14).
    readable: Boolean = false,
    fontScale: Float = 1f,
    focus: () -> Float = { 0f },
    stretch: Float = 0f,
    blockAlpha: () -> Float = { 1f },
    blockOffsetY: () -> Float = { 0f },
    // 0..1 toward [LyricDotsLoose], read in draw (the line sits under the
    // shown transport).
    loosen: () -> Float = NoLoosen,
    // Its place in the list and what the list's last change of line did to the rows' heights.
    index: Int = 0,
    turn: LyricTurn? = null,
    // Whether a change of line now takes its new style in one step.
    restyleAtOnce: () -> Boolean = { true },
) {
    // Distance-based falloff (not just active/inactive): lines dim the further they
    // are from the current one, for the smooth Apple-style gradient.
    val targetAlpha = when {
        isActive -> 1f
        distance <= 1 -> 0.55f
        distance == 2 -> 0.40f
        else -> 0.28f
    }
    val textColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "lyricColor",
    )
    val alpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = YoinMotion.effectsSpring(),
        label = "lyricAlpha",
    )
    // The active line springs up to full size (anchored at its left edge) while neighbours sit a touch
    // smaller: it "lands" as it becomes current. What springs is the letters' size on screen; the type style
    // (weight, roundness, width) follows it in a few steps, and the draw scale makes up the difference to the
    // size laid out.
    val activeSize = MaterialTheme.typography.bodyLarge.fontSize.value
    val restingSize = MaterialTheme.typography.bodyMedium.fontSize.value
    val letterSize by animateFloatAsState(
        targetValue = if (isActive) activeSize else restingSize * InactiveLyricScale,
        animationSpec = YoinMotion.spatialSpring(),
        label = "lyricLetterSize",
    )
    // Focus's halftone: the line's own dot radius. The current line develops
    // from dots to solid, a sung line breaks back into dots, the rest stay
    // fine dots. Lines that are current when they first show start solid.
    val restDots = lyricDotsRest(readable)
    val dots = remember { Animatable(if (isActive) LyricDotsSolid else restDots) }
    val shownBefore = remember { booleanArrayOf(false) }
    LaunchedEffect(isActive, restDots) {
        if (!shownBefore[0]) {
            shownBefore[0] = true
            return@LaunchedEffect
        }
        if (isActive) {
            dots.snapTo(minOf(dots.value, LyricDotsDevelopFrom))
            dots.animateTo(LyricDotsSolid, tween(LyricDotsDevelopMs, easing = EaseOutCubic))
        } else if (dots.value != restDots) {
            dots.animateTo(restDots, tween(LyricDotsBreakMs, easing = EaseOutCubic))
        }
    }
    // I-2 in focus: the song's last line held wide from its left edge. A
    // draw-time scaleX of the whole line: it never re-wraps, and past the
    // row's end it simply runs on toward (and off) the screen edge.
    val held = remember { HeldLineMotion() }
    val widen = YoinMotion.slowSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val release = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    LaunchedEffect(held, stretch) {
        held.follow(stretch, widen, release)
    }

    // Active line: SemiBold (down from the old Bold — the preview sizes don't
    // need that much ink) in the rounded variable cut; color + scale carry
    // the rest of the emphasis.
    val restingStyle = MaterialTheme.typography.bodyMedium
    val activeStyle = MaterialTheme.typography.bodyLarge
    val styles = remember(restingStyle, activeStyle, fontScale) { lyricLineStyles(restingStyle, activeStyle, fontScale) }
    // 0 the resting line's letters, 1 the current line's.
    val grown = {
        ((letterSize - restingSize * InactiveLyricScale) / (activeSize - restingSize * InactiveLyricScale)).coerceIn(0f, 1f)
    }
    val last = if (isActive) styles.lastIndex else 0
    val laid = remember { arrayOfNulls<TextLayoutResult>(1) }
    val rowPx = remember { intArrayOf(0) }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    // The row takes its new height in one step, so the list moves on as it always did; the words glide the
    // difference. Null: the style too changes in one step (first shown, the stage reshaping, or the line breaks
    // elsewhere in the new style, where steps would only move the jump).
    val change = remember(isActive) {
        val before = laid[0]
        if (before == null || Snapshot.withoutReadObservation(restyleAtOnce)) {
            null
        } else {
            val after = measurer.measure(text = text, style = styles[last], constraints = before.layoutInput.constraints)
            turn?.record(index, comes = isActive, grows = after.size.height - rowPx[0])
            LyricRestyle(text, styles[last], before, after, leaves = !isActive).takeIf { before.breaksLike(after) }
        }
    }
    val step by remember(change, last, styles) {
        derivedStateOf { if (change == null) last else (grown() * styles.lastIndex).roundToInt() }
    }
    val style = styles[step]
    val laidOutSize = restingSize + (activeSize - restingSize) * step / styles.lastIndex
    Text(
        text = text,
        style = style,
        color = textColor,
        onTextLayout = { laid[0] = it },
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha * blockAlpha()
                val left = if (change == null) 0f else abs(grown() - (if (isActive) 1f else 0f))
                translationY = blockOffsetY() - (turn?.shiftPx(index, isActive) ?: 0f) * left
                val scale = letterSize / laidOutSize
                scaleX = scale * lastLineStretchScale(held.progress.value * focus().coerceIn(0f, 1f))
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .lyricHalftone {
                val f = focus().coerceIn(0f, 1f)
                val r = lyricDotRadius(dots.value, f)
                r + (LyricDotsLoose - r) * (loosen().coerceIn(0f, 1f) * f)
            }
            .padding(vertical = LyricItemPadV)
            .layout { measurable, constraints ->
                val words = measurable.measure(constraints)
                val restyle = change?.takeIf { it.isOf(text, styles[last], words.width) && words.height > 0 }
                val height = restyle?.heightPx ?: words.height
                rowPx[0] = height
                // In the middle of the row. Each cut rounds its baseline to a pixel of its own: on the way the words
                // take the place between the two ends' instead, or they would step up and down.
                val down = if (restyle == null || step == last) {
                    0f
                } else {
                    height / 2f + restyle.baseline(step / styles.lastIndex.toFloat()) - words[FirstBaseline]
                }
                layout(words.width, height) {
                    if (down == 0f) words.place(0, 0) else words.placeWithLayer(0, 0) { translationY = down }
                }
            },
    )
}

/** A line's change of [text] to [style] that goes in steps, from [before] to [after]: the current line's [leaves]. */
private class LyricRestyle(
    private val text: String,
    private val style: TextStyle,
    before: TextLayoutResult,
    after: TextLayoutResult,
    leaves: Boolean,
) {
    private val widthPx = before.size.width
    private val restingBaseline = (if (leaves) after else before).baselineFromMiddle()
    private val activeBaseline = (if (leaves) before else after).baselineFromMiddle()

    /** The height its words end at. */
    val heightPx = after.size.height

    /** The first baseline under the middle of the words, [grown] of the way from the resting style to the current one. */
    fun baseline(grown: Float): Float = lerp(restingBaseline, activeBaseline, grown)

    private fun TextLayoutResult.baselineFromMiddle(): Float = firstBaseline - size.height / 2f

    /** False once the words, their final style or their room are others: the height no longer holds. */
    fun isOf(text: String, style: TextStyle, widthPx: Int): Boolean =
        this.widthPx == widthPx && this.text == text && this.style == style
}

/** Whether [other] breaks the same words into the same lines. */
private fun TextLayoutResult.breaksLike(other: TextLayoutResult): Boolean =
    lineCount == other.lineCount && (0 until lineCount).all { getLineEnd(it) == other.getLineEnd(it) }

/**
 * What the last change of the current line did to the rows' heights: the line sung gives some up, the new one takes
 * some, and the rows under either move by as much at once. [shiftPx] is how far that put a line's words off where
 * they were, which they then glide.
 */
private class LyricTurn {
    private var leftIndex by mutableIntStateOf(-1)
    private var leftGrows by mutableIntStateOf(0)
    private var cameIndex by mutableIntStateOf(-1)
    private var cameGrows by mutableIntStateOf(0)

    fun record(index: Int, comes: Boolean, grows: Int) {
        if (comes) {
            cameIndex = index
            cameGrows = grows
        } else {
            leftIndex = index
            leftGrows = grows
        }
    }

    /** Its words sit in the middle of their row: half its own change, and all of the other's when that is above. */
    fun shiftPx(index: Int, came: Boolean): Float {
        val own = if (came) cameGrows else leftGrows
        val otherIndex = if (came) leftIndex else cameIndex
        val other = if (came) leftGrows else cameGrows
        return own / 2f + if (otherIndex in 0 until index) other.toFloat() else 0f
    }
}

/** From the resting line's style to the current line's, both ends exactly theirs. */
private fun lyricLineStyles(resting: TextStyle, active: TextStyle, fontScale: Float): List<TextStyle> {
    val current = active.copy(fontFamily = GoogleSansFlexRounded, fontWeight = FontWeight.SemiBold)
    return List(LyricStyleSteps + 1) { step ->
        val style = when (step) {
            0 -> resting
            LyricStyleSteps -> current
            else -> lerp(resting, current, step / LyricStyleSteps.toFloat()).copy(
                fontFamily = GoogleSansFlexRounding,
                fontWeight = LyricStepWeights[step - 1],
            )
        }
        // Scale fontSize AND lineHeight by the same factor — scaling only the font
        // grows glyphs into a fixed line box and cramps the spacing.
        style.copy(fontSize = style.fontSize * fontScale, lineHeight = style.lineHeight * fontScale)
    }
}

/** The cuts a line goes through are read from the font once, off the main thread, before the first line needs them. */
@Composable
private fun WarmLyricCuts() {
    val fonts = LocalFontFamilyResolver.current
    LaunchedEffect(fonts) {
        withContext(Dispatchers.Default) {
            LyricStepWeights.forEach { fonts.resolve(GoogleSansFlexRounding, it) }
        }
    }
}

/**
 * Find the index of the lyric line active at [positionMs] — the LAST
 * timestamped line whose startMs is at or before the playhead. Untimed
 * lines (null startMs) are skipped; an all-untimed list yields -1. Runs
 * once per 250ms tick, so break as soon as a timestamped line passes the
 * playhead (provider lines arrive in ascending startMs order) instead of
 * scanning the whole list every call.
 */
private fun findCurrentLyricIndex(lyrics: List<LyricLine>, positionMs: Long): Int {
    var result = -1
    for (i in lyrics.indices) {
        val start = lyrics[i].startMs ?: continue
        if (start > positionMs) break
        result = i
    }
    return result
}

// ── Previews ────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LyricsDisplaySyncedPreview() {
    YoinTheme {
        LyricsDisplay(
            lyrics = listOf(
                LyricLine(startMs = 0, text = "First line of the song"),
                LyricLine(startMs = 5000, text = "Second line of the song"),
                LyricLine(startMs = 10000, text = "Third line — currently playing"),
                LyricLine(startMs = 15000, text = "Fourth line upcoming"),
                LyricLine(startMs = 20000, text = "Fifth line upcoming"),
                LyricLine(startMs = 25000, text = "Sixth line upcoming"),
            ),
            positionMs = { 12000L },
            modifier = Modifier.height(180.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LyricsDisplayEndOfSongPreview() {
    YoinTheme {
        LyricsDisplay(
            lyrics = listOf(
                LyricLine(startMs = 0, text = "First line"),
                LyricLine(startMs = 5000, text = "Second line"),
                LyricLine(startMs = 10000, text = "Third line"),
                LyricLine(startMs = 15000, text = "Last line of the song"),
            ),
            positionMs = { 16000L },
            modifier = Modifier.height(180.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LyricsDisplayEmptyPreview() {
    YoinTheme {
        LyricsDisplay(
            lyrics = emptyList(),
            positionMs = { 0L },
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun LyricsDisplayLoadingPreview() {
    YoinTheme {
        LyricsDisplay(
            lyrics = emptyList(),
            positionMs = { 0L },
            loading = true,
        )
    }
}

/** How large a line that is not being sung is drawn, against its own type style. */
private const val InactiveLyricScale = 0.94f

/** A line's change of style, in steps along the growth of its letters; between the two ends one cut each. */
private const val LyricStyleSteps = 4
private val LyricStepWeights = listOf(FontWeight(450), FontWeight(500), FontWeight(550))

/** The next line surfaces to this strength during the outro (full at the hand-over). */
private const val UpNextRevealAlpha = 0.4f

/** The next line rises this far into place. */
private val UpNextRise = 24.dp

/** Air between the song's last line and the up-next label. */
private val UpNextLabelGap = 20.dp

/** Gap between lyric lines (NowPlayingBudget's LyricsListLineGap). */
private val LyricItemGap = 2.dp

/** Each line's own vertical pad (NowPlayingBudget's LyricLinePads, halved). */
private val LyricItemPadV = 4.dp

/** The list's own top and bottom content padding. */
private val LyricListPadV = 12.dp

private data class LyricAnchorInputs(
    val viewportPx: Int,
    val focus: Float,
    val currentPx: Int,
    val coveredPx: Int,
)

private val NoLoosen: () -> Float = { 0f }

/** The no-lyrics doodle: a little smaller than a page's, the lyrics page sits beside the cover. */
private val LyricsDoodleWidth = 180.dp
