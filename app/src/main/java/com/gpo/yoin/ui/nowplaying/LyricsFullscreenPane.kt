package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.EmptyDoodleColumn
import com.gpo.yoin.ui.component.LyricsTrackTransition
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.ignoreParentHorizontalPadding
import com.gpo.yoin.ui.component.verticalEdgeFadeOnScroll
import com.gpo.yoin.ui.experience.LocalWindowCovered
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Fullscreen Lyrics viewer. Unlike the compact [com.gpo.yoin.ui.component.LyricsDisplay]
 * window, this one renders every line, supports tap-to-seek, and lets the
 * parent action bar suspend / resume auto-centering.
 */
@Composable
fun LyricsFullscreenPane(
    lyrics: List<LyricLine>,
    positionMs: () -> Long,
    loading: Boolean,
    showTranslation: Boolean,
    autoScrollEnabled: Boolean,
    recenterRequestKey: Int,
    onUserScroll: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    // Read at layout: it changes on every frame of the reshape.
    viewportGrowthPx: () -> Int = { 0 },
    // How much of [viewportGrowthPx] the window still grows UPWARD (the slots
    // above it releasing); the rest it grows downward. Defaults to all of it.
    viewportGrowthAbovePx: () -> Int = viewportGrowthPx,
    trackKey: Any = Unit,
    queueIndex: Int = 0,
    songTitle: String? = null,
    artist: String? = null,
    upNext: UpNextLyrics? = null,
    durationMs: Long = 0L,
    // Select mode (the ✓ lyric tool): taps pick lines instead of seeking and
    // the page stops following the playhead.
    selecting: Boolean = false,
    selectedLines: Set<Int> = emptySet(),
    onToggleLine: (Int) -> Unit = {},
    // The caller's end padding up to the screen edge: the held last line may
    // run on into it (and off the screen) instead of being cut at the page
    // edge (owner 2026-11-03). The lines still wrap at the page edge.
    endOverflow: Dp = 0.dp,
    // Two-column focus (0..1, read in the draw phase): the lines print
    // through the focus halftone, as the single column's focus list does.
    focus: () -> Float = { 0f },
    // YOI-65: false while the list is hidden under Focus's ink (no drag may scroll it).
    scrollEnabled: Boolean = true,
    // The two-column player's lyrics, at rest beside the cover: in a pale room the lines take an ink that reads
    // there (RestingInk.kt).
    overRestingRoom: Boolean = false,
) {
    val followsPlayhead = autoScrollEnabled && !selecting
    val liveTrackKey by rememberUpdatedState(trackKey)
    val listSpot = rememberInkSpot()
    val restingInk = LocalRestingInk.current.takeIf { overRestingRoom }
    val lyricRoom = rememberLyricRoom(listSpot, MaterialTheme.colorScheme.onSurfaceVariant).takeIf { restingInk != null }
    CompositionLocalProvider(LocalLyricRoom provides lyricRoom) {
        LyricsTrackTransition(
            trackKey = trackKey,
            data = FullscreenLyricsFrame(
                trackKey, lyrics, loading, showTranslation, songTitle, artist, upNext, durationMs, followsPlayhead,
            ),
            queueIndex = queueIndex,
            positionMs = positionMs,
            // Rows carry their own inset so a selected line's container can reach
            // past the text into the page margin; the pane escapes that much of the
            // caller's padding, so the text itself stays on the page's edge line.
            modifier = modifier.ignoreParentHorizontalPadding(
                start = { LyricsRowInset },
                end = { LyricsRowInset + endOverflow },
            ).inkSpot(listSpot, restingInk),
            continuesInto = { from, fromPositionMs, toKey -> from.handedOverTo(toKey, fromPositionMs) },
        ) { frame, songPositionMs ->
            // Loading → lyrics arriving: the lines rise into place (a short
            // continuation of the song-change drift) while the spinner dissolves.
            // Each side keeps its own snapshot; keyed on emptiness only, so a
            // translation or lyrics swap on a loaded song stays in place. A list
            // with a title card runs that arrival itself, under the card, so the
            // card never moves (YOI-48): one side, always.
            AnimatedContent(
                targetState = frame,
                // In-place swap: the outgoing list already shows exactly what the
                // incoming one opens with. Drawn together on the swap frame, every
                // half-transparent line doubled up (a one-frame darkening), so the
                // outgoing side steps out at once. The live side only reads the key.
                modifier = Modifier.graphicsLayer {
                    alpha = if (frame.trackKey != liveTrackKey && frame.handedOverTo(liveTrackKey, songPositionMs())) {
                        0f
                    } else {
                        1f
                    }
                },
                contentKey = { it.songTitle == null && it.lyrics.isEmpty() },
                transitionSpec = {
                    (
                        YoinMotion.slideInVertically(role = YoinMotionRole.Expressive) { it / 12 } +
                            YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                        ) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                label = "lyricsLoaded",
            ) { shown ->
                LyricsFullscreenList(
                    trackKey = shown.trackKey,
                    lyrics = shown.lyrics,
                    positionMs = songPositionMs,
                    loading = shown.loading,
                    showTranslation = shown.showTranslation,
                    autoScrollEnabled = followsPlayhead,
                    recenterRequestKey = recenterRequestKey,
                    // Browsing for lines in select mode isn't "stop following":
                    // leaving the mode glides back to the playhead.
                    onUserScroll = if (selecting) ({}) else onUserScroll,
                    onSeekToMs = onSeekToMs,
                    viewportGrowthPx = viewportGrowthPx,
                    viewportGrowthAbovePx = viewportGrowthAbovePx,
                    songTitle = shown.songTitle,
                    artist = shown.artist,
                    upNext = shown.upNext,
                    durationMs = shown.durationMs,
                    selecting = selecting,
                    selectedLines = selectedLines,
                    onToggleLine = onToggleLine,
                    endOverflow = endOverflow,
                    halftoneFocus = focus,
                    scrollEnabled = scrollEnabled,
                )
            }
        }
    }
}

private data class FullscreenLyricsFrame(
    val trackKey: Any,
    val lyrics: List<LyricLine>,
    val loading: Boolean,
    val showTranslation: Boolean,
    val songTitle: String?,
    val artist: String?,
    val upNext: UpNextLyrics?,
    val durationMs: Long,
    val autoScroll: Boolean,
)

private fun FullscreenLyricsFrame.handedOverTo(toKey: Any, atPositionMs: Long): Boolean =
    upNextHandedOver(lyrics, upNext, durationMs, autoScroll, toKey, atPositionMs)

/**
 * Whether a list that stopped at [atPositionMs] had already staged [toKey] —
 * its up-next block handed over at the top — so the song change swaps in
 * place. Only while the list followed the playhead (the outro is
 * playhead-driven); otherwise the change is the plain slide.
 */
internal fun upNextHandedOver(
    lyrics: List<LyricLine>,
    upNext: UpNextLyrics?,
    durationMs: Long,
    followedPlayhead: Boolean,
    toKey: Any,
    atPositionMs: Long,
): Boolean {
    if (!followedPlayhead || upNext?.songId != toKey) return false
    val handoffAt = upNextTimingFor(lyrics, upNext, durationMs)?.handoffAtMs ?: return false
    return atPositionMs >= handoffAt - UpNextHandoffTickSlackMs
}

@Composable
private fun LyricsFullscreenList(
    trackKey: Any,
    lyrics: List<LyricLine>,
    positionMs: () -> Long,
    loading: Boolean,
    showTranslation: Boolean,
    autoScrollEnabled: Boolean,
    recenterRequestKey: Int,
    onUserScroll: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    viewportGrowthPx: () -> Int,
    viewportGrowthAbovePx: () -> Int,
    songTitle: String?,
    artist: String?,
    upNext: UpNextLyrics?,
    durationMs: Long,
    selecting: Boolean,
    selectedLines: Set<Int>,
    onToggleLine: (Int) -> Unit,
    modifier: Modifier = Modifier,
    endOverflow: Dp = 0.dp,
    halftoneFocus: () -> Float = { 0f },
    scrollEnabled: Boolean = true,
) {
    // The song's title card is list item 0, always (YOI-48): before its lyrics
    // arrive, while they load, and through the intro. It is faint and never
    // lit (the lines are what is sung); during the intro it holds the focus
    // seat, so a new song opens on its name instead of an empty gap. Lyric
    // line i lives at item i + 1.
    val hasHeader = songTitle != null
    val headerOffset = if (hasHeader) 1 else 0
    if (lyrics.isEmpty() && !hasHeader) {
        val box = modifier
            .fillMaxSize()
            .padding(end = endOverflow)
        if (loading) {
            Box(modifier = box, contentAlignment = Alignment.Center) { YoinLoadingIndicator(size = 36.dp) }
        } else {
            // No lyrics: the blank sheet and its pencil over the line, where the page has room for it.
            EmptyDoodleColumn(doodle = EmptyDoodle.LyricsMissing, reserve = 64.dp, modifier = box) {
                Text(
                    text = stringResource(R.string.np_lyrics_none),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    // derivedStateOf absorbs the 4Hz position tick: the index recomputes per
    // tick, but readers (the LaunchedEffect key, per-row isActive) only
    // recompose when the resolved line actually advances.
    val currentPositionMs by rememberUpdatedState(positionMs)
    val currentIndex by remember(lyrics) {
        derivedStateOf { findCurrentLyricIndex(lyrics, currentPositionMs()) }
    }
    val isSynced = remember(lyrics) { lyrics.any { it.startMs != null } }
    // Up-next block (outro only): a spacer, the next song's title card, then
    // its lines, appended after this song's last line.
    // The outro is a playhead-following choreography: when the page isn't
    // following (the user scrolled away to read, or is picking lines in
    // select mode) the hand-over would only fade this song's lines out from
    // under them with no glide to show the next title — so it stays out, and
    // the song change falls back to the plain slide.
    val upNextTiming = remember(lyrics, upNext, durationMs, autoScrollEnabled) {
        if (!autoScrollEnabled) null else upNextTimingFor(lyrics, upNext, durationMs)
    }
    val shownUpNext = upNext.takeIf { upNextTiming != null }
    val upNextHeaderIndex = if (shownUpNext != null) headerOffset + lyrics.size + 1 else -1
    val lastIndex = if (shownUpNext != null) upNextHeaderIndex + shownUpNext.lines.size else lyrics.lastIndex + headerOffset
    // Quantized so the 4Hz tick recomposes this scope only when the reveal
    // visibly advances; the springs below smooth the steps.
    val upNextReveal by remember(upNextTiming) {
        derivedStateOf { upNextTiming?.outroProgress(currentPositionMs()) ?: 0f }
    }
    val handingOver by remember(upNextTiming) {
        derivedStateOf { upNextTiming != null && currentPositionMs() >= upNextTiming.handoffAtMs }
    }
    // I-2: the last line stretches over the same outro window the next song
    // rises in (one progress, so the two read as one gesture). Computed with
    // or without a next song staged — the held note doesn't need one — and
    // whether or not the page follows the playhead.
    val lastLineOutro = remember(lyrics, durationMs) { lastLineOutroFor(lyrics, durationMs) }
    val lastLineItem = remember(lyrics, headerOffset) {
        lyrics.indexOfLast { it.startMs != null }.let { if (it < 0) -1 else it + headerOffset }
    }
    val lastLineStretch by remember(lastLineOutro) {
        derivedStateOf { lastLineOutro?.outroProgress(currentPositionMs()) ?: 0f }
    }
    // Tell the Now Playing background when this page has staged the next song
    // in place (the same rule LyricsTrackTransition swaps on): that song change
    // is already its own transition, so no pulse rides on top of it.
    val transportSignal = LocalNowPlayingTransportSignal.current
    val handoverStaged by remember(upNextTiming) {
        derivedStateOf {
            upNextTiming != null && currentPositionMs() >= upNextTiming.handoffAtMs - UpNextHandoffTickSlackMs
        }
    }
    val stagedNow = handoverStaged
    val stagedSongId = shownUpNext?.songId
    SideEffect {
        transportSignal?.publishLyricsHandover(fromSongId = trackKey, toSongId = stagedSongId, staged = stagedNow)
    }
    val focusItem by remember(lyrics, hasHeader, upNextHeaderIndex) {
        derivedStateOf {
            when {
                handingOver && upNextHeaderIndex >= 0 -> upNextHeaderIndex
                currentIndex >= 0 -> currentIndex + headerOffset
                isSynced && hasHeader -> 0
                else -> -1
            }
        }
    }
    // The next title waits out the first half of the outro (the last line
    // stretches alone), then surfaces faintly; its lines stay hidden until the
    // hand-over — a quiet "what's next", not a second lyric sheet.
    val revealEase = FastOutSlowInEasing.transform(
        ((upNextReveal - UpNextRevealLateStart) / (1f - UpNextRevealLateStart)).coerceIn(0f, 1f),
    )
    val upNextLinesAlpha by animateFloatAsState(
        targetValue = if (shownUpNext != null && handingOver) 1f else 0f,
        animationSpec = YoinMotion.slowEffectsSpec(),
        label = "upNextLinesAlpha",
    )
    val upNextAlpha by animateFloatAsState(
        targetValue = when {
            shownUpNext == null -> 0f
            handingOver -> 1f
            else -> UpNextRevealAlpha * revealEase
        },
        animationSpec = YoinMotion.slowEffectsSpec(),
        label = "upNextAlpha",
    )
    val upNextRisePx by animateFloatAsState(
        targetValue = if (handingOver) 0f else (1f - revealEase) * with(LocalDensity.current) { UpNextRise.toPx() },
        animationSpec = YoinMotion.slowSpatialSpec(),
        label = "upNextRise",
    )
    // This song steps back as the next one takes the stage.
    val currentBlockAlpha by animateFloatAsState(
        targetValue = if (handingOver) 0f else 1f,
        animationSpec = YoinMotion.slowEffectsSpec(),
        label = "currentLyricsAlpha",
    )
    // The next song's own list opens with no top fade (nothing above its
    // title); lift this list's fade out of the way during the hand-over so the
    // title reads identically on both sides of the swap.
    val topEdgeFade by animateDpAsState(
        targetValue = if (handingOver) 0.dp else LyricsEdgeFade,
        animationSpec = YoinMotion.slowEffectsSpec(),
        label = "lyricsTopFade",
    )
    val listState = rememberLazyListState()
    // What the list holds, row by row. The keys depend only on what is there
    // (title card, lines, the staged next song), never on the playhead, so
    // neither the lyrics arriving nor the first line lighting up reflows it.
    val rows = remember(hasHeader, lyrics.size, shownUpNext?.lines?.size) {
        lyricsListRows(hasHeader = hasHeader, lineCount = lyrics.size, upNextLineCount = shownUpNext?.lines?.size)
    }
    // Loading → lyrics arriving under the title card: the lines rise into
    // place (a short continuation of the song-change drift) while the spinner
    // dissolves — the arrival the AnimatedContent above plays for a list
    // without a card, with the card holding still.
    val linesArrivalAlpha = remember(trackKey) { Animatable(if (lyrics.isEmpty()) 0f else 1f) }
    val linesArrivalRisePx = remember(trackKey) { Animatable(0f) }
    val arrivalFadeSpec = YoinMotion.defaultEffectsSpec<Float>(role = YoinMotionRole.Standard)
    val arrivalRiseSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    LaunchedEffect(trackKey, lyrics.isEmpty()) {
        if (lyrics.isEmpty()) {
            linesArrivalAlpha.snapTo(0f)
            linesArrivalRisePx.snapTo(0f)
            return@LaunchedEffect
        }
        if (linesArrivalAlpha.value >= 1f) return@LaunchedEffect
        linesArrivalRisePx.snapTo(listState.layoutInfo.viewportSize.height / LyricsArrivalRiseDivisor)
        launch { linesArrivalRisePx.animateTo(0f, arrivalRiseSpec) }
        linesArrivalAlpha.animateTo(1f, arrivalFadeSpec)
    }
    // The up-next block as laid out (next title's top → its last line's
    // bottom); 0 until both ends are on screen, which errs toward a longer
    // tail. Read only by the tail's layout, so it never recomposes the list.
    val upNextBlockPx by remember(listState, upNextHeaderIndex, lastIndex) {
        derivedStateOf {
            if (upNextHeaderIndex < 0) return@derivedStateOf 0
            val items = listState.layoutInfo.visibleItemsInfo
            val header = items.firstOrNull { it.index == upNextHeaderIndex }
            val last = items.firstOrNull { it.index == lastIndex }
            if (header == null || last == null) 0 else last.offset + last.size - header.offset
        }
    }
    // Select mode's caption gets its own band: the list's window (and its top
    // fade) opens below the caption instead of lines sliding under it. The
    // list itself keeps its size and place, so no line moves.
    var selectCaptionHeightPx by remember { mutableIntStateOf(0) }
    val selectCaptionBandPx by animateFloatAsState(
        targetValue = if (selecting) selectCaptionHeightPx.toFloat() else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "selectCaptionBand",
    )
    val captionBand: () -> Int = { selectCaptionBandPx.roundToInt() }
    val captionSizeSpec = YoinMotion.fastSpatialSpec<IntSize>(role = YoinMotionRole.Standard)
    // Select mode picks any lines, up to the cap (nextLyricSelection). A tap
    // that would add to a full pick is refused here — a reject haptic and the
    // caption names the cap for a moment — so the pick never silently stays put.
    val selectHaptics = rememberYoinHaptics()
    var limitNudgeTick by remember { mutableIntStateOf(0) }
    var limitNudge by remember { mutableStateOf(false) }
    LaunchedEffect(limitNudgeTick) {
        if (limitNudgeTick == 0) return@LaunchedEffect
        limitNudge = true
        delay(SelectLimitNudgeMs)
        limitNudge = false
    }
    // Any accepted tap (or leaving the mode) retires the nudge at once.
    LaunchedEffect(selectedLines, selecting) { limitNudge = false }
    val latestOnToggleLine by rememberUpdatedState(onToggleLine)
    val tapInSelectMode: (Int) -> Unit = remember(selectedLines) {
        { index ->
            if (nextLyricSelection(selectedLines, index).hitLimit) {
                selectHaptics.performReject()
                limitNudgeTick += 1
            } else {
                latestOnToggleLine(index)
            }
        }
    }
    // First centring is INSTANT (no animated jump) and happens the moment the
    // pane has a real viewport — so when the stage finishes expanding the active
    // line is already centred, instead of the "page expands, then lyrics jump"
    // beat. Resets per song so a new track re-centres instantly.
    var hasCentered by remember(lyrics) { mutableStateOf(false) }

    // The active row's centre sits in the middle of the window's clean band
    // (between the edge fades), by its laid-out size and below the list's top
    // content padding — lyricsFocusScrollOffsetPx. (Until 2026-10 the row's TOP
    // went to 48dp + 38% of the window whatever its height: about the middle of
    // a ~600dp portrait page, but 59% down a landscape phone's ~227dp one, where
    // a wrapped line and its translation ran into the bottom fade.)
    // KEYED on currentIndex / showTranslation
    // so the effect RESTARTS and re-reads them when the line advances or the
    // translation layer toggles — a captured `val` read inside snapshotFlow never
    // re-emits (records no snapshot state), which is why the expanded pane stopped
    // following. The compact LyricsDisplay keys on currentIndex for the same reason.
    // The compact stage measures this list at its final viewport size during
    // expansion. This flow therefore reacts only to genuine viewport changes
    // (e.g. a window resize), not every stage animation frame.
    // `lyrics` MUST be a key (same rule as LyricsDisplay): hasCentered is
    // remember(lyrics)-scoped, so a track change that leaves the derived index
    // numerically equal would otherwise keep the old coroutine alive with the
    // OLD list and OLD hasCentered captured, skipping the per-song instant
    // recentre and turning the next advance into a snap instead of a glide.
    // Covered by a Yoin window (its clock frozen): land the line at once, so the
    // frame kept for the reveal is current and nothing glides once it is seen.
    val windowCovered = LocalWindowCovered.current
    val edgeFadePx = with(LocalDensity.current) { LyricsEdgeFade.roundToPx() }
    // Where this song's lines end, and how far above the window's bottom its
    // last row rests when nothing follows (bottom padding + gap + tail) — the
    // staged up-next block below must not let the sung line hold its raised
    // seat over an empty screen at the end of the song.
    val songEndItem = headerOffset + lyrics.lastIndex
    val songEndTailPx = with(LocalDensity.current) {
        (LyricsListBottomPadding + LyricsItemSpacing + LyricsListTail).roundToPx()
    }
    val seatSettleSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    // The seat is set by the SCREEN, not by this window: the row's centre at
    // LyricsScreenSeat of the window's height (owner 2026-11-08), whichever
    // layout holds the page — the tablet's tall right column (more so in
    // focus, where the tools step away) put it well below the middle.
    // Read from the window as laid out once it holds still: a stage morph, a
    // dismiss drag or the back preview moves it every frame, and the line
    // must not chase that.
    var windowGeometry by remember { mutableStateOf(LyricsWindowGeometry.Unknown) }
    // The hidden list is still laid out. Read the current row only during a committed
    // return, so a wrapped line, a translation or the end of a song has a real target.
    val inkHost = LocalFocusInkHost.current
    if (inkHost != null && inkHost.twoColumn && isSynced) {
        DisposableEffect(inkHost, listState, lyrics, headerOffset) {
            val center = { relative: Int ->
                val info = listState.layoutInfo
                val target = focusItem + relative
                val row = info.visibleItemsInfo.firstOrNull { it.index == target }
                if (row == null || windowGeometry == LyricsWindowGeometry.Unknown) {
                    Float.NaN
                } else {
                    windowGeometry.topPx + row.offset - info.viewportStartOffset + row.size / 2f
                }
            }
            inkHost.listLineCenterPx = center
            onDispose {
                if (inkHost.listLineCenterPx === center) inkHost.listLineCenterPx = null
            }
        }
    }

    var seatFraction by remember { mutableFloatStateOf(Float.NaN) }
    val seatSlopPx = with(LocalDensity.current) { LyricsSeatSlop.toPx() }
    LaunchedEffect(edgeFadePx) {
        snapshotFlow { windowGeometry }
            .filter { it != LyricsWindowGeometry.Unknown }
            .collectLatest { geometry ->
                // The first report seats at once; later ones wait to settle.
                if (!seatFraction.isNaN()) delay(LyricsSeatSettleMs)
                val next = lyricsScreenSeatFraction(
                    windowTopPx = geometry.topPx,
                    windowPx = geometry.heightPx,
                    screenPx = geometry.screenPx,
                    fadePx = edgeFadePx,
                    stepped = false,
                )
                // Where the sung row actually sits in this window, as a share
                // of the clean band: when it is already within a few dp of
                // the new seat (the expand's estimate, a tool row tucking
                // away below), the seat takes the row's place instead of
                // gliding it there — and later lines keep that same place.
                val info = listState.layoutInfo
                val row = info.visibleItemsInfo.firstOrNull { it.index == focusItem }
                val fade = lyricsEdgeFadePx(info.viewportSize.height, edgeFadePx)
                val band = info.viewportSize.height - fade * 2
                val actual = if (row != null && band > 0 && autoScrollEnabled && !seatFraction.isNaN()) {
                    // Item offsets start below the list's top content padding.
                    (row.offset - info.viewportStartOffset + row.size / 2f - fade) / band
                } else {
                    null
                }
                seatFraction = lyricsSettledSeat(
                    actual = actual,
                    next = next,
                    bandPx = band,
                    slopPx = seatSlopPx,
                )
            }
    }
    val seat = if (seatFraction.isNaN()) LyricsFocusFraction else seatFraction
    var translationWaveActive by remember(trackKey) { mutableStateOf(false) }
    var lineGlideActive by remember(trackKey) { mutableStateOf(false) }
    LaunchedEffect(lyrics, listState, autoScrollEnabled, recenterRequestKey, focusItem, seatFraction) {
        if (!autoScrollEnabled || focusItem < 0) return@LaunchedEffect
        // Wait for the first read of the screen (the first layout) so the
        // song's instant first centring lands on the seat, not on the middle.
        if (seatFraction.isNaN()) return@LaunchedEffect
        val target = focusItem.coerceIn(0, lastIndex)
        // The next song's title goes where its own list will open it (item 0,
        // at rest), not to the focus seat.
        val handOver = target == upNextHeaderIndex
        var liveSeat = seat
        val offsetPx = {
            if (handOver) {
                0
            } else {
                listState.layoutInfo.lyricsFocusScrollOffsetPx(target, edgeFadePx, liveSeat, songEndItem, songEndTailPx)
            }
        }

        // scrollToItem remeasures the list at once, so a row first laid out by
        // the jump (opened mid-song, its size only estimated) is seated on its
        // real size before the frame draws.
        suspend fun seatNow() {
            val estimated = offsetPx()
            listState.scrollToItem(target, estimated)
            val measured = offsetPx()
            if (measured != estimated) listState.scrollToItem(target, measured)
        }

        // Smoothly glide a visible row by anchoring every frame directly to
        // `target` (requestScrollToItem). Unlike LazyColumn's pixel-delta
        // animateScrollToItem — which gets pushed downward when rows above
        // `target` expand during a translation wave and then teleports with
        // snapToItem at the end — anchoring on `target` keeps the glide immune
        // to height changes in rows above it.
        suspend fun glideToTarget() {
            lineGlideActive = true
            try {
                val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
                if (visible != null) {
                    val startOffset = -visible.offset
                    val endOffset = offsetPx()
                    if (abs(endOffset - startOffset) > 1) {
                        val anim = Animatable(startOffset.toFloat())
                        anim.animateTo(
                            targetValue = endOffset.toFloat(),
                            animationSpec = seatSettleSpec,
                        ) {
                            if (listState.isScrollInProgress) return@animateTo
                            listState.requestScrollToItem(target, value.roundToInt())
                        }
                    }
                } else {
                    listState.animateScrollToItem(target, offsetPx())
                }
            } finally {
                lineGlideActive = false
            }
            // If a translation wave is still changing row heights, let the wave
            // loop hold this row steady until sizes settle before fine-seating.
            if (translationWaveActive) {
                snapshotFlow { translationWaveActive }.first { !it }
            }
            val rest = if (handOver) {
                null
            } else {
                listState.layoutInfo.lyricsFocusSeatRemainderPx(target, edgeFadePx, liveSeat, songEndItem, songEndTailPx)
            }
            if (rest != null && rest != 0 &&
                (if (rest > 0) listState.canScrollForward else listState.canScrollBackward)
            ) {
                lineGlideActive = true
                try {
                    val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
                    if (row != null) {
                        val startOffset = -row.offset
                        val endOffset = startOffset + rest
                        val anim = Animatable(startOffset.toFloat())
                        anim.animateTo(
                            targetValue = endOffset.toFloat(),
                            animationSpec = seatSettleSpec,
                        ) {
                            if (listState.isScrollInProgress) return@animateTo
                            listState.requestScrollToItem(target, value.roundToInt())
                        }
                    } else {
                        listState.animateScrollBy(rest.toFloat(), seatSettleSpec)
                    }
                } finally {
                    lineGlideActive = false
                }
            }
        }

        var firstAnchor = true
        // The window's top when the line was last seated: a resize that keeps
        // it (the window only grew or shrank below) leaves the row where it is.
        var seatTop = Float.NaN
        snapshotFlow { listState.layoutInfo.viewportSize.height }
            .filter { it > 0 }
            .collect {
                when {
                    // Very first centre of the song: instant, no animation.
                    !hasCentered -> {
                        seatNow()
                        hasCentered = true
                        seatTop = windowGeometry.topPx
                    }
                    // First reaction to this advance / translation toggle / recenter: glide.
                    firstAnchor && !windowCovered.value -> {
                        // One frame first: the row's size is the seat's input,
                        // and it is laid out in its active style only now.
                        withFrameNanos { }
                        glideToTarget()
                        seatTop = windowGeometry.topPx
                    }
                    // Actual window/keyboard resizes still keep the line
                    // anchored — on the SCREEN: the seat is re-read from the
                    // window as it is now, so a window that grows at one end
                    // (the lyric tools tucking away below) leaves the line
                    // where it is instead of carrying it along and gliding it
                    // back once the settle delay re-reads the seat.
                    else -> {
                        val geometry = windowGeometry
                        val info = listState.layoutInfo
                        val row = info.visibleItemsInfo.firstOrNull { it.index == target }
                        val fade = lyricsEdgeFadePx(info.viewportSize.height, edgeFadePx)
                        val rowStillClear = row != null &&
                            row.offset - info.viewportStartOffset >= fade &&
                            row.offset - info.viewportStartOffset + row.size <= info.viewportSize.height - fade
                        if (!firstAnchor && !handOver && rowStillClear && kotlin.math.abs(geometry.topPx - seatTop) < 1f) {
                            // Same top: the list kept the row's place on its own.
                            return@collect
                        }
                        if (!handOver && geometry != LyricsWindowGeometry.Unknown) {
                            // Unstepped: a 2% step is ~30px on a tall
                            // window, which made the line zigzag as the
                            // window grew frame by frame.
                            liveSeat = lyricsScreenSeatFraction(
                                windowTopPx = geometry.topPx,
                                windowPx = geometry.heightPx,
                                screenPx = geometry.screenPx,
                                fadePx = edgeFadePx,
                                stepped = false,
                            )
                        }
                        seatNow()
                        seatTop = geometry.topPx
                    }
                }
                firstAnchor = false
            }
    }

    // Where the translation wave starts: the focus line while the page
    // follows the playhead, else the top of what is on screen. Taken once
    // per toggle, before the rows read it (no scroll-position reads here).
    val translationWaveOrigin = remember(trackKey) { intArrayOf(-1) }
    val waveToggleSeen = remember(trackKey) { booleanArrayOf(showTranslation) }
    if (waveToggleSeen[0] != showTranslation) {
        waveToggleSeen[0] = showTranslation
        translationWaveOrigin[0] = if (autoScrollEnabled && focusItem >= 0) {
            focusItem
        } else {
            Snapshot.withoutReadObservation { listState.firstVisibleItemIndex }
        }
    }

    // Translation toggle: every row grows (or shrinks) by its translation
    // line on the spatial spring. Re-pin the focus line every frame while the
    // rows are still changing size, so the lines open outward around it
    // instead of the active line being shoved down by the rows above it.
    // requestScrollToItem lands in THIS frame's remeasure (frame callbacks
    // run before layout), so the pin never trails the growth by a frame.
    // The pin is the focus row's seat as it was before the toggle (its own
    // translation opens below it, the line itself stays put); the next line
    // advance seats rows by their new size.
    val latestAutoScroll by rememberUpdatedState(autoScrollEnabled)
    val latestFocusItem by rememberUpdatedState(focusItem)
    val latestSeat by rememberUpdatedState(seat)
    val latestEdgeFadePx by rememberUpdatedState(edgeFadePx)
    val latestUpNextHeaderIndex by rememberUpdatedState(upNextHeaderIndex)
    val latestSongEndItem by rememberUpdatedState(songEndItem)
    val latestSongEndTailPx by rememberUpdatedState(songEndTailPx)
    val hasAnyTranslation = remember(lyrics) { lyrics.any { !it.translation.isNullOrBlank() } }
    val lastShowTranslation = remember(trackKey) { booleanArrayOf(showTranslation) }
    LaunchedEffect(trackKey, showTranslation) {
        if (lastShowTranslation[0] == showTranslation) return@LaunchedEffect
        lastShowTranslation[0] = showTranslation
        if (!latestAutoScroll || latestFocusItem < 0 || !hasAnyTranslation) return@LaunchedEffect
        var lastSignature = -1L
        var stableFrames = 0
        var pinnedItem = -1
        var pinnedOffset = 0
        // The wave starts its far rows late: keep pinning until the last of
        // them has had time to begin, or a quiet stretch between two rows
        // would read as settled. Driven by frameNanos so Compose's test clock works.
        var waveStartNanos = -1L
        val waveSpanNanos = (TranslationWaveMaxRows * TranslationWaveStepMs + TranslationWaveSettleSlackMs) * 1_000_000L
        val maxWaveNanos = 2_500_000_000L
        translationWaveActive = true
        try {
            while (true) {
                var abortWave = false
                var waveElapsedNanos = 0L
                val signature = withFrameNanos { frameNanos ->
                    if (!latestAutoScroll || latestFocusItem < 0) {
                        abortWave = true
                        return@withFrameNanos 0L
                    }
                    if (waveStartNanos < 0L) waveStartNanos = frameNanos
                    waveElapsedNanos = frameNanos - waveStartNanos
                    val info = listState.layoutInfo
                    if (info.viewportSize.height > 0) {
                        val focus = latestFocusItem
                        // Never cancel an active glide or user drag with requestScrollToItem;
                        // wait for it to finish, then re-pin at its actual settled offset for
                        // any remaining wave frames.
                        if (listState.isScrollInProgress || lineGlideActive) {
                            pinnedItem = -1
                        } else {
                            val currentRow = info.visibleItemsInfo.firstOrNull { it.index == focus }
                            if (pinnedItem != focus) {
                                pinnedItem = focus
                                // Pin the focus row at its ACTUAL current screen position
                                // (-row.offset) rather than recomputing the centered seat
                                // from stale pre-toggle heights or end-clamp geometry.
                                pinnedOffset = if (currentRow != null) {
                                    -currentRow.offset
                                } else if (focus == latestUpNextHeaderIndex) {
                                    0
                                } else {
                                    info.lyricsFocusScrollOffsetPx(
                                        focus,
                                        latestEdgeFadePx,
                                        latestSeat,
                                        latestSongEndItem,
                                        latestSongEndTailPx,
                                    )
                                }
                            } else if (currentRow != null) {
                                val actualOffset = -currentRow.offset
                                // If the previous frame hit the list's scroll bounds (e.g.
                                // collapsing translations near the song's end), adopt the
                                // clamped offset smoothly instead of snapping back later.
                                if ((pinnedOffset > actualOffset && !listState.canScrollForward) ||
                                    (pinnedOffset < actualOffset && !listState.canScrollBackward)
                                ) {
                                    pinnedOffset = actualOffset
                                }
                            }
                            listState.requestScrollToItem(pinnedItem, pinnedOffset)
                        }
                    }
                    info.visibleItemsInfo.fold(0L) { acc, item -> acc * 31 + item.size }
                }
                if (abortWave) break
                stableFrames = if (signature == lastSignature) stableFrames + 1 else 0
                lastSignature = signature
                if (waveElapsedNanos >= maxWaveNanos) break
                if (stableFrames >= TranslationSettleFrames && waveElapsedNanos >= waveSpanNanos) break
            }
        } finally {
            translationWaveActive = false
        }
    }

    val latestOnUserScroll by rememberUpdatedState(onUserScroll)
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                latestOnUserScroll()
            }
        }
    }

    // Scroll-aware: the fades release at the list's ends, so the first and
    // last lyric lines read crisp instead of sitting permanently half-faded
    // above the tab group / Ask Gemini bar.
    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                // Mid-reshape the list is already measured at its expanded
                // height (viewportGrowthPx) and the window grows into it —
                // up by the slots above releasing, down by the ones below:
                // read the seat for the window it is becoming, so opening the
                // page lands on the seat at once instead of in the middle
                // and gliding up half a second later (2026-11-17 tablet log:
                // 820px of growth, 545 up / 275 down).
                val growth = viewportGrowthPx().coerceAtLeast(0)
                val growthAbove = viewportGrowthAbovePx().coerceIn(0, growth)
                windowGeometry = LyricsWindowGeometry(
                    topPx = coordinates.positionInRoot().y - growthAbove,
                    heightPx = coordinates.size.height + growth,
                    screenPx = coordinates.findRootCoordinates().size.height,
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .lyricsWindowBelowBand(captionBand)
                .verticalEdgeFadeOnScroll(
                    listState,
                    top = topEdgeFade,
                    bottom = LyricsEdgeFade,
                    maxFraction = LyricsEdgeFadeMaxFraction
                )
                .clipToBounds()
                .lyricsWindowContentAboveBand(captionBand),
        ) {
            // Keep the changing layout modifier on a separate node: attaching it
            // directly to LazyColumn invalidates the list's own measurement too.
            Box(
                Modifier.fillMaxSize().lyricsViewport(
                    growthPx = viewportGrowthPx,
                    // Untimed lyrics / user-scrolled content keep their top anchor.
                    focusFraction = if (autoScrollEnabled && currentIndex >= 0) seat else 0f,
                ),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = scrollEnabled,
                    verticalArrangement = Arrangement.spacedBy(LyricsItemSpacing),
                    contentPadding = PaddingValues(top = 48.dp, bottom = LyricsListBottomPadding, end = endOverflow),
                ) {
                    val currentBlock: () -> Float = { currentBlockAlpha }
                    // The lines arriving under a title card that stays put.
                    val linesBlock: () -> Float = { currentBlockAlpha * linesArrivalAlpha.value }
                    val linesRise: () -> Float = { linesArrivalRisePx.value }
                    val upNextBlock: () -> Float = { upNextAlpha }
                    val upNextLinesBlock: () -> Float = { upNextLinesAlpha }
                    val upNextRise: () -> Float = { upNextRisePx }
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            LyricsListRow.Header -> LyricRow(
                                focus = halftoneFocus,
                                text = songTitle.orEmpty(),
                                secondary = artist,
                                showSecondary = !artist.isNullOrBlank(),
                                isActive = false,
                                titleCard = true,
                                distance = 0,
                                onTap = if (isSynced && !selecting) {
                                    {
                                        selectHaptics.performContextClick()
                                        onSeekToMs(0L)
                                    }
                                } else {
                                    null
                                },
                                blockAlpha = currentBlock,
                                selectMode = selecting,
                            )
                            LyricsListRow.Status -> Box(
                                modifier = Modifier
                                    .fillParentMaxWidth()
                                    .fillParentMaxHeight(LyricsStatusRowFraction)
                                    .animateItem(
                                        fadeInSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
                                        placementSpec = null,
                                        fadeOutSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (loading) {
                                    YoinLoadingIndicator(size = 36.dp)
                                } else {
                                    // No lyrics: the blank sheet and its pencil over the line, where the page has room for it.
                                    EmptyDoodleColumn(
                                        doodle = EmptyDoodle.LyricsMissing,
                                        reserve = 64.dp,
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.np_lyrics_none),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            is LyricsListRow.Line -> {
                                val index = row.index
                                val line = lyrics[index]
                                val item = index + headerOffset
                                val waveOrigin = translationWaveOrigin[0]
                                val active = !selecting && item == focusItem
                                val selectRole = lyricSelectionRole(index, selectedLines)
                                LyricRow(
                                    focus = halftoneFocus,
                                    text = line.text,
                                    secondary = line.translation,
                                    showSecondary = showTranslation && !line.translation.isNullOrBlank(),
                                    isActive = active,
                                    // Held while it is the current line; the hand-over
                                    // (focus → next title) lets it go.
                                    lastLineStretch = if (item == lastLineItem) {
                                        if (active) lastLineStretch else 0f
                                    } else {
                                        null
                                    },
                                    distance = if (focusItem >= 0) abs(item - focusItem) else 0,
                                    readable = isReadableLyricLine(item, focusItem),
                                    onTap = if (selecting) {
                                        { tapInSelectMode(index) }
                                    } else {
                                        line.startMs?.let { ms ->
                                            {
                                                selectHaptics.performContextClick()
                                                onSeekToMs(ms)
                                            }
                                        }
                                    },
                                    blockAlpha = linesBlock,
                                    blockOffsetY = linesRise,
                                    selectMode = selecting,
                                    selectRole = if (selecting) selectRole else LyricSelectionRole.Idle,
                                    runTop = index - 1 !in selectedLines,
                                    runBottom = index + 1 !in selectedLines,
                                    // spotoolfy keeps the line being sung lit while you pick.
                                    playingInSelectMode = selecting && item == focusItem,
                                    secondaryDelayMs = translationWaveDelayMs(item, waveOrigin),
                                )
                            }
                            // Rendered exactly as the next song's own list renders its
                            // title card and lines (same row, same distance falloff,
                            // translations off as they are after a song change), so
                            // the hand-over swap is invisible below the title.
                            LyricsListRow.UpNextGap -> Spacer(modifier = Modifier.height(UpNextGap))
                            LyricsListRow.UpNextHeader -> {
                                val next = shownUpNext ?: return@items
                                LyricRow(
                                    focus = halftoneFocus,
                                    text = next.title,
                                    secondary = next.artist,
                                    showSecondary = next.artist.isNotBlank(),
                                    // The next song's own title card: faint and
                                    // never lit, even as it takes the stage.
                                    isActive = false,
                                    titleCard = true,
                                    distance = 0,
                                    onTap = null,
                                    blockAlpha = upNextBlock,
                                    blockOffsetY = upNextRise,
                                )
                            }
                            is LyricsListRow.UpNextLine -> {
                                val line = shownUpNext?.lines?.getOrNull(row.index) ?: return@items
                                val item = upNextHeaderIndex + 1 + row.index
                                LyricRow(
                                    focus = halftoneFocus,
                                    text = line.text,
                                    secondary = line.translation,
                                    showSecondary = false,
                                    isActive = item == focusItem,
                                    distance = if (focusItem >= 0) abs(item - focusItem) else 0,
                                    onTap = null,
                                    blockAlpha = upNextLinesBlock,
                                    blockOffsetY = upNextRise,
                                )
                            }
                            // Long enough that the hand-over can park the next
                            // title at the top, exactly where its own list opens.
                            LyricsListRow.UpNextTail -> Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .upNextTail(blockPx = { upNextBlockPx })
                                    .fillParentMaxHeight(),
                            )
                            LyricsListRow.Tail -> Spacer(modifier = Modifier.height(LyricsListTail))
                        }
                    }
                }
            }
        }
        // Select mode's caption sits in its own band above the list's window
        // (see selectCaptionBandPx), outside the fade layer so it stays crisp.
        AnimatedVisibility(
            visible = selecting,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            modifier = Modifier
                .align(Alignment.TopStart)
                .onSizeChanged { if (it.height > 0) selectCaptionHeightPx = it.height }
                .padding(horizontal = LyricsRowInset, vertical = 8.dp),
        ) {
            AnimatedContent(
                // Each side keeps its own text AND tone (the nudge reads in primary).
                targetState = lyricsSelectionLabel(
                    selectedLines.size,
                    limitNudge = limitNudge,
                    resources = LocalContext.current.resources,
                ) to limitNudge,
                transitionSpec = {
                    (
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                        ) using SizeTransform(clip = false) { _, _ -> captionSizeSpec }
                },
                contentAlignment = Alignment.CenterStart,
                label = "selectCaption",
            ) { (label, nudging) ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (nudging) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun LyricRow(
    text: String,
    secondary: String?,
    showSecondary: Boolean,
    isActive: Boolean,
    distance: Int,
    onTap: (() -> Unit)?,
    modifier: Modifier = Modifier,
    blockAlpha: () -> Float = { 1f },
    blockOffsetY: () -> Float = { 0f },
    // Select mode: no playhead emphasis; each run of adjacent picked lines
    // sits on one connected filled container (spotoolfy's grouped corners);
    // once the pick is full, the lines it can't take step back.
    selectMode: Boolean = false,
    selectRole: LyricSelectionRole = LyricSelectionRole.Idle,
    // Picked rows only: this row opens / closes its run (full corner there,
    // a tight one where it meets a picked neighbour).
    runTop: Boolean = true,
    runBottom: Boolean = true,
    // The line being sung, while picking: lit in primary, nothing more.
    playingInSelectMode: Boolean = false,
    // The song's last timed line only (null on every other row): its I-2
    // stretch, the quantized outro progress (0 = at rest).
    lastLineStretch: Float? = null,
    // Focus (two columns): 0..1, read in the draw phase.
    focus: () -> Float = { 0f },
    // A song's title card (its own, or the next song's): one faint strength
    // wherever the focus is, and never lit.
    titleCard: Boolean = false,
    // One of the next lines, or the line just sung: its focus dots stay
    // readable (LyricDotsReadable, see isReadableLyricLine).
    readable: Boolean = false,
    // How long this row waits before its translation follows a toggle: the
    // rows open one after another outward from the focus line, so the change
    // travels down the page (see translationWaveDelayMs).
    secondaryDelayMs: Int = 0,
) {
    // The shown state trails showSecondary by this row's place in the wave.
    // A row composed fresh (scrolled in) starts settled, with no wave.
    var secondaryShown by remember { mutableStateOf(showSecondary) }
    val latestSecondaryDelayMs by rememberUpdatedState(secondaryDelayMs)
    LaunchedEffect(showSecondary) {
        if (secondaryShown == showSecondary) return@LaunchedEffect
        val wait = latestSecondaryDelayMs
        if (wait > 0) delay(wait.toLong())
        secondaryShown = showSecondary
    }
    val selected = selectMode && selectRole == LyricSelectionRole.Picked
    // Focus's halftone (see LyricHalftone.kt): the current line develops
    // from dots to solid, a sung line breaks back into dots, the rest stay
    // fine dots. A line that is current when it first shows starts solid.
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
    val emphasized = isActive || selected
    // Gentle distance falloff (same idea as the compact window, lighter so
    // the full view stays readable ahead): the eye lands on the active line
    // and the page thins out around it.
    val fade = when {
        titleCard -> TitleCardAlpha
        emphasized -> 1f
        selectMode -> if (selectRole == LyricSelectionRole.Outside) OutsideLineAlpha else SelectModeLineAlpha
        distance <= 1 -> 0.62f
        distance == 2 -> 0.5f
        else -> 0.4f
    }
    // In a pale room the line keeps its place in that fade, in an ink that reads there.
    val spot = rememberInkSpot()
    val faded = rememberFadedLine(spot, MaterialTheme.colorScheme.onSurfaceVariant, fade)
    val current = rememberCurrentLine(spot, MaterialTheme.colorScheme.primary)
    val textColor by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.onPrimaryContainer
            isActive || playingInSelectMode -> current
            else -> faded?.color ?: MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "lyricColor",
    )
    val selectionContainer by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0f)
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "lyricSelection",
    )
    // The run reads as one block: where two picked rows meet, their corners
    // tighten (a spatial change — the container's outline moves).
    val topCorner by animateDpAsState(
        targetValue = if (selected && !runTop) SelectedRunInnerCorner else SelectedLineCorner,
        animationSpec = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Standard),
        label = "lyricSelectionTopCorner",
    )
    val bottomCorner by animateDpAsState(
        targetValue = if (selected && !runBottom) SelectedRunInnerCorner else SelectedLineCorner,
        animationSpec = YoinMotion.fastSpatialSpec(role = YoinMotionRole.Standard),
        label = "lyricSelectionBottomCorner",
    )
    val alpha by animateFloatAsState(
        targetValue = if (emphasized || playingInSelectMode) fade else faded?.alpha ?: fade,
        animationSpec = YoinMotion.effectsSpring(),
        label = "lyricAlpha",
    )
    val scale by animateFloatAsState(
        targetValue = if (emphasized) 1f else 0.96f,
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "lyricScale",
    )
    val clickableModifier = if (onTap != null) {
        Modifier.tapWithoutConsumingDrag(onTap = onTap)
    } else {
        Modifier
    }
    // Reused by the run's mixed-corner container (draw phase only).
    val selectionPath = remember { Path() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(clickableModifier)
            .drawBehind {
                if (selectionContainer.alpha > 0f) {
                    val top = topCorner.toPx().coerceAtLeast(0f)
                    val bottom = bottomCorner.toPx().coerceAtLeast(0f)
                    if (top == bottom) {
                        drawRoundRect(color = selectionContainer, cornerRadius = CornerRadius(top))
                    } else {
                        selectionPath.reset()
                        selectionPath.addRoundRect(
                            RoundRect(
                                rect = size.toRect(),
                                topLeft = CornerRadius(top),
                                topRight = CornerRadius(top),
                                bottomRight = CornerRadius(bottom),
                                bottomLeft = CornerRadius(bottom),
                            ),
                        )
                        drawPath(selectionPath, color = selectionContainer)
                    }
                }
            }
            .padding(horizontal = LyricsRowInset, vertical = 6.dp)
            .graphicsLayer {
                this.alpha = alpha * blockAlpha()
                translationY = blockOffsetY()
                scaleX = scale
                scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            }
            .lyricHalftone { lyricDotRadius(dots.value, focus()) },
    ) {
        // Current line = the OLD non-current weight (SemiBold) in the rounded
        // variable cut (ROND 100); non-current drops one more step to Medium.
        // The previous ExtraBold had no real 800 file anyway — it faux-bolded
        // off the 700.
        val lineType = if (LocalLyricsLargeType.current) {
            MaterialTheme.typography.headlineMedium
        } else {
            MaterialTheme.typography.headlineSmall
        }
        val lineStyle = if (emphasized) {
            lineType.copy(
                fontFamily = GoogleSansFlexRounded,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            // The static text cut, not the role's display cut (D2 is for titles): the line keeps its
            // width when it becomes current, as the rounded cut above isn't at the display optical size.
            lineType.copy(
                fontFamily = GoogleSansFlex,
                fontWeight = FontWeight.Medium,
            )
        }
        val inkPlace = Modifier.inkSpot(spot, LocalRestingInk.current.takeIf { LocalLyricRoom.current != null })
        if (lastLineStretch != null) {
            // Held last line (I-2): the whole line widens at draw time on the
            // slow spatial spring and lets go on the default one — no relayout,
            // so it never judders; a full row runs on past the page edge.
            HeldLastLineText(
                text = text,
                style = lineStyle,
                color = textColor,
                stretch = lastLineStretch,
                modifier = inkPlace,
            )
        } else {
            Text(
                text = text,
                style = lineStyle,
                color = textColor,
                modifier = inkPlace,
            )
        }
        // Translation (or the artist, on the title card). The row's height
        // grows on the spatial spring from the top edge, so the line box
        // opens under the lyric instead of the text popping in and pushing
        // everything below by a full line in one frame. The gap lives INSIDE
        // the animated block, so a collapsed row is exactly one line tall.
        //
        // The translation unrolls softly (owner 2026-11-16): a slow, nearly
        // bounce-free spring, the text easing down out of its line as the
        // row opens, and each row starting a beat after the one nearer the
        // focus line, so the opening travels all the way down the page.
        AnimatedVisibility(
            visible = secondaryShown,
            enter = YoinMotion.translationEnter(),
            exit = YoinMotion.translationExit(),
        ) {
            Text(
                text = secondary.orEmpty(),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (emphasized) FontWeight.Medium else FontWeight.Normal,
                ),
                color = textColor.copy(alpha = if (emphasized) 0.82f else 0.7f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** The lines a type step up: the wide window's broad lyrics column (layout v4). */
internal val LocalLyricsLargeType = staticCompositionLocalOf { false }

private fun Modifier.tapWithoutConsumingDrag(onTap: () -> Unit): Modifier =
    pointerInput(onTap) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val up = waitForUpOrCancellation()
            if (up != null) {
                onTap()
            }
        }
    }

/**
 * Each lyric row's own horizontal inset. The pane escapes the same amount of
 * its caller's page padding, so text stays on the page's edge line while a
 * selected line's container reaches this far past it.
 */
internal val LyricsRowInset = 12.dp

/** Corner of a selected line's container (the run's outer corners). */
private val SelectedLineCorner = 16.dp

/**
 * Where two picked rows meet: spotoolfy's grouped-corner ratio (12 outer / 4
 * inner), so the run reads as one block split by the list's row gap.
 */
private val SelectedRunInnerCorner = 4.dp

/** Unpicked lines in select mode while the pick has room: one even strength, no playhead falloff. */
private const val SelectModeLineAlpha = 0.7f

/** Lines a tap can't add (the pick is full; the title card): stepped back, still legible. */
private const val OutsideLineAlpha = 0.42f

/** How long the caption names the cap after a refused tap. */
private const val SelectLimitNudgeMs = 1_800L

/**
 * A title card's strength (the song's own, and the next song's once it takes
 * the stage): faint, about a line two away from the focus, so it labels the
 * page without reading as a lyric.
 */
private const val TitleCardAlpha = 0.5f

/** Share of the list's content area the loading / no-lyrics row fills under the title card. */
private const val LyricsStatusRowFraction = 0.75f

/** Arriving lines rise from this fraction of the window's height below their place. */
private const val LyricsArrivalRiseDivisor = 12f

/**
 * One row of the lyrics list. [key] is its LazyColumn key and depends only on
 * what the row is, so a row keeps its key (and its place) for the song's
 * whole life: through loading, the lyrics arriving and the playhead moving.
 */
internal sealed interface LyricsListRow {
    val key: Any

    /** The song's title card (title + artist), always item 0 when present. */
    data object Header : LyricsListRow {
        override val key: Any get() = "header"
    }

    /** Loading spinner, or the no-lyrics sheet, under the title card. */
    data object Status : LyricsListRow {
        override val key: Any get() = "status"
    }

    data class Line(val index: Int) : LyricsListRow {
        override val key: Any get() = index
    }

    data object UpNextGap : LyricsListRow {
        override val key: Any get() = "upNextGap"
    }

    data object UpNextHeader : LyricsListRow {
        override val key: Any get() = "upNextHeader"
    }

    data class UpNextLine(val index: Int) : LyricsListRow {
        override val key: Any get() = "upNext$index"
    }

    data object UpNextTail : LyricsListRow {
        override val key: Any get() = "upNextTail"
    }

    data object Tail : LyricsListRow {
        override val key: Any get() = "tail"
    }
}

/**
 * The list's rows in order: the title card (when the page has one), then the
 * lines — or, until there are any, the status row — then the staged next
 * song (when [upNextLineCount] is not null) or the closing tail.
 */
internal fun lyricsListRows(hasHeader: Boolean, lineCount: Int, upNextLineCount: Int?): List<LyricsListRow> =
    buildList {
        if (hasHeader) add(LyricsListRow.Header)
        if (lineCount == 0 && hasHeader) add(LyricsListRow.Status)
        repeat(lineCount) { add(LyricsListRow.Line(it)) }
        if (upNextLineCount != null) {
            add(LyricsListRow.UpNextGap)
            add(LyricsListRow.UpNextHeader)
            repeat(upNextLineCount) { add(LyricsListRow.UpNextLine(it)) }
            add(LyricsListRow.UpNextTail)
        } else {
            add(LyricsListRow.Tail)
        }
    }

/** Reveal is a faint preview of the title only; the hand-over brings it to full. */
private const val UpNextRevealAlpha = 0.4f

/** Share of the outro window that passes before the next title starts to surface. */
private const val UpNextRevealLateStart = 0.5f

/** Distance the next song's lines rise while being revealed. */
private val UpNextRise = 28.dp

/** Breathing room between this song's last line and the next title. */
private val UpNextGap = 56.dp

/** Gap between list rows. */
private val LyricsItemSpacing = 4.dp

/** Closing space under the last row, so the last line can leave the bottom fade. */
private val LyricsListTail = 96.dp

/** The list's bottom content padding. */
private val LyricsListBottomPadding = 48.dp

/**
 * Closing space under the up-next block (pure geometry, px).
 *
 * The hand-over scrolls the next title to offset 0 — the top of the list's
 * content area, which is exactly where the next song's own list opens it at
 * rest. A LazyColumn can only park an item there when at least a content
 * area's worth of list follows that item's top. With next lyrics shorter than
 * the window, the scroll clamped early, the title stopped low, and the "in
 * place" swap jumped up by the shortfall (2026-10-05 QA: ~105dp on the
 * tablet). The tail makes up exactly that shortfall, and never closes the
 * list shorter than [minTailPx].
 *
 * @param contentAreaPx the list's viewport minus its vertical content padding
 *   (what `fillParentMaxHeight()` gives an item).
 * @param upNextBlockPx next title's top → its last line's bottom, spacing
 *   included; 0 when unknown, which only makes the tail longer.
 * @param itemSpacingPx the list's gap between rows (one sits before the tail).
 */
internal fun upNextTailPx(
    contentAreaPx: Int,
    upNextBlockPx: Int,
    itemSpacingPx: Int,
    minTailPx: Int,
): Int = maxOf(minTailPx, contentAreaPx - upNextBlockPx - itemSpacingPx)

/**
 * Sizes the tail by [upNextTailPx]. Chain BEFORE `fillParentMaxHeight()`,
 * whose measured height is the content area. [blockPx] is read in layout, so
 * a newly measured block only re-lays the tail out.
 */
private fun Modifier.upNextTail(blockPx: () -> Int): Modifier = layout { measurable, constraints ->
    val area = measurable.measure(constraints)
    val tail = upNextTailPx(
        contentAreaPx = area.height,
        upNextBlockPx = blockPx(),
        itemSpacingPx = LyricsItemSpacing.roundToPx(),
        minTailPx = LyricsListTail.roundToPx(),
    )
    layout(area.width, tail) { area.place(0, 0) }
}

/** Frames of unchanged row sizes before the translation re-pin stops. */
private const val TranslationSettleFrames = 3

/** The translation wave: each row starts this long after its neighbour nearer the origin. */
private const val TranslationWaveStepMs = 32

/** Rows past this distance from the origin all start together (the wave has left the screen). */
private const val TranslationWaveMaxRows = 18

/** Pinning keeps going this long after the farthest row has started. */
private const val TranslationWaveSettleSlackMs = 60

/** This row's start delay in the translation wave; 0 when no wave has run yet. */
internal fun translationWaveDelayMs(item: Int, origin: Int): Int =
    if (origin < 0) 0 else minOf(abs(item - origin), TranslationWaveMaxRows) * TranslationWaveStepMs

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

/** The lyric window as laid out: its top and height, and the screen's height (px). */
private data class LyricsWindowGeometry(val topPx: Float, val heightPx: Int, val screenPx: Int) {
    companion object {
        val Unknown = LyricsWindowGeometry(0f, 0, 0)
    }
}

/** How long the lyric window must hold still before the screen seat is re-read. */
private const val LyricsSeatSettleMs = 250L

/** A settled window whose seat is within this of where the row already sits keeps the row's place. */
private val LyricsSeatSlop = 16.dp
