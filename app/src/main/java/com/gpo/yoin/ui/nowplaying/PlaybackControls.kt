package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.ui.component.handPointer
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.media3.common.Player
import com.gpo.yoin.R
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.symbols.SymbolPlayMode
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberPlayModeSymbolPainter
import com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter
import com.gpo.yoin.ui.component.WaveProgressBar
import com.gpo.yoin.ui.component.formatTrackDurationMs
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.ui.tips.LocalTipReadStore
import com.gpo.yoin.ui.tips.SharedPrefsTipReadStore
import com.gpo.yoin.ui.tips.demoTarget
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlaybackControls(
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    positionMs: Long,
    durationMs: Long,
    progress: Float,
    buffered: Float,
    onSeek: (Float) -> Unit,
    playInteractionSource: MutableInteractionSource,
    nextInteractionSource: MutableInteractionSource,
    playPressed: Boolean,
    playMode: PlayMode = PlayMode.RepeatAll,
    onSetPlayMode: (PlayMode) -> Unit = {},
    controlSize: Dp = 56.dp,
    noteAnchorsMs: List<Long> = emptyList(),
    modifier: Modifier = Modifier,
    // False while the row is hidden (see WaveProgressBar's `animating`).
    live: Boolean = true,
    // The tip page's demo: holds the play-mode button's split state to split
    // it on cue, and finds the button by its modifier. Null / empty in the app.
    playModeSplitState: MutableState<Boolean>? = null,
    playModeModifier: Modifier = Modifier,
    // The tip page's demo: a scrub of the progress bar it acts out (WaveProgressBar).
    actedScrub: (() -> Float?)? = null,
    // Short-window focus, 0 → 1 on its spring: PREVIOUS glides up into the top
    // row (PLAY and NEXT make room) and the progress bar takes the second row
    // alone, growing to the full width as PREVIOUS leaves it.
    prevToTopRow: Float = 0f,
    // Focus at ease, 0..1: both rows and the progress bar fade together, in
    // place (layout v4); nothing around them moves.
    atEase: Float = 0f,
    // The two-column forms (DualPane, landscape, tabletop): the times on the
    // wave's two sides. The single column: under it.
    labelsBesideWave: Boolean = false,
    // The dense two-column form (with [prevToTopRow] = 1): the progress row
    // ABOVE the row of keys, right under the title.
    progressFirst: Boolean = false,
) {
    val away = atEase.coerceIn(0f, 1f)
    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        val haptics = rememberYoinHaptics()
        // Publish the PLAY/PAUSE press to the reactive background so it can gather
        // light while the finger is held (the release burst fires off pulseTrigger).
        val transportSignal = LocalNowPlayingTransportSignal.current
        LaunchedEffect(transportSignal, playPressed) {
            transportSignal?.playHeld = playPressed
        }
        // Each transport button records its own centre, and every tap is stamped
        // with its time and kind, so the background's release burst radiates from
        // the button you actually tapped — and only for the change that tap caused
        // (see resolveTransportPulse).
        var playCenter by remember { mutableStateOf(Offset.Unspecified) }
        var nextCenter by remember { mutableStateOf(Offset.Unspecified) }
        var prevCenter by remember { mutableStateOf(Offset.Unspecified) }
        // Each key's outline (root px), for its ring of tap dots: plain slots,
        // written on layout, read on tap — never composed.
        val keyBounds = remember { arrayOf(Rect.Zero, Rect.Zero, Rect.Zero) }
        // The wave bar's light: follows a scrub, flashes where the playhead lands.
        val waveGlow = remember(transportSignal) { WaveGlow(transportSignal) }
        DisposableEffect(waveGlow) { onDispose { waveGlow.scrub(null) } }
        // PREVIOUS is stamped with the playhead it was tapped at, and every tick
        // reports the playhead back: a PREVIOUS the player answered with a
        // restart (no song change) is spent the moment the playhead lands back
        // on this song, so it neither eats the next headset play/pause breath
        // nor lends its button to a later untapped change.
        val latestPositionMs by rememberUpdatedState(positionMs)
        SideEffect { transportSignal?.observePlayhead(positionMs) }
        // Only English spells the word; every other language (including one
        // added later) shows the symbol. Read from the locale, not a values-en
        // resource: a values-en folder makes Lint treat English as a translation.
        val wordLabel = LocalConfiguration.current.locales[0].language == "en"
        val wordMeasurer = rememberTextMeasurer()
        val word = stringResource(
            if (isPlaying) R.string.np_transport_pause_word else R.string.np_transport_play_word
        )
        val wordStyle = MaterialTheme.typography.titleLarge.let { base ->
            base.copy(
                fontSize = base.fontSize * 0.9f,
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = if (isPlaying) 0.5.sp else 0.sp,
            )
        }
        val wordTargetWidth = with(LocalDensity.current) {
            wordMeasurer.measure(word, wordStyle, maxLines = 1, softWrap = false).size.width.toDp()
        }
        // PLAY ⇄ PAUSE reshapes the pill with ONE spring: the word's box and the
        // side padding share it, and it is the Standard fast spatial spring the
        // play/pause symbol morphs with (SymbolMotion.control), so pill and glyph
        // land together. TransportKeyGroup sizes each key from its max intrinsic
        // width, and animateContentSize passes intrinsics straight through to the
        // un-animated target (ticket 4: a one-frame 20dp jump that threw NEXT
        // sideways), so the animated width has to live on the content. Presses
        // belong to the group alone (the pressed key grows, its neighbour
        // yields); Yoin adds no press widths of its own on top.
        val pillSpatialSpec = YoinMotion.fastSpatialSpec<Dp>()
        val wordWidth by animateDpAsState(
            targetValue = wordTargetWidth,
            animationSpec = pillSpatialSpec,
            label = "playWordWidth",
        )
        // Controls always fit (断点交接 §3.3): on a narrow column the PLAY pill
        // first gives up its side padding, then every control steps 56 → 48.
        // The play-mode button is measured before the transport group, so it is
        // never the one that gets cut.
        // In Focus the keys are the pool's ink: one hue, the strongest the darkest (or, on dark paper, the lightest)
        val scheme = MaterialTheme.colorScheme
        val playInk = rememberFocusKeyColors(KeyColors(scheme.primary, scheme.onPrimary)) { it.strong }
        val nextInk = rememberFocusKeyColors(KeyColors(scheme.primary, scheme.onPrimary)) { it.middle }
        val previousInk = rememberFocusKeyColors(KeyColors(scheme.secondary, scheme.onSecondary)) { it.middle }
        val trackInk = rememberFocusTextColor(scheme.surfaceContainerHighest, dim = false)
        val bubbleInk = rememberFocusKeyColors(KeyColors(scheme.secondaryContainer, scheme.onSecondaryContainer)) { it.middle }
        BoxWithConstraints(modifier = modifier.fillMaxWidth().graphicsLayer { alpha = focusKeysAlpha(away) }) {
            val fit = rememberPlaybackControlsFit(
                maxWidth = maxWidth,
                controlSize = controlSize,
                prevInTopRow = prevToTopRow,
            )
            val controlSize = fit.controlSize
            val controlButtonSize = controlSize
            // Glyphs scale with the button so a bigger control (tabletop) gets a bigger
            // icon, not a small icon lost in a large circle. 56dp → 28dp (unchanged).
            val controlIconSize = controlSize * 0.5f
            val textStretchSpec = if (playPressed) {
                YoinMotion.fastSpatialSpec<Float>()
            } else {
                YoinMotion.defaultSpatialSpec<Float>()
            }
            val playHorizontalPadding by animateDpAsState(
                targetValue = (if (isPlaying) 24.dp else 16.dp) * fit.playPaddingScale,
                animationSpec = pillSpatialSpec,
                label = "playHorizontalPadding",
            )
            val textStretchScale by animateFloatAsState(
                targetValue = when {
                    playPressed -> 1.10f
                    isPlaying -> 1.06f
                    else -> 0.97f
                },
                animationSpec = textStretchSpec,
                label = "textStretch",
            )

            val prevButton: @Composable () -> Unit = {
                FilledIconButton(
                    onClick = {
                        if (prevCenter.isSpecified) {
                            transportSignal?.recordTap(
                                prevCenter,
                                TransportTapKind.SkipPrevious,
                                positionMs = latestPositionMs,
                            )
                        }
                        transportSignal?.recordTapDots(keyBounds[KeyPrevious], lean = -1)
                        haptics.performTick()
                        onSkipPrevious()
                    },
                    modifier = Modifier
                        .size(controlSize)
                        .onGloballyPositioned {
                            val bounds = it.boundsInRoot()
                            prevCenter = bounds.center
                            keyBounds[KeyPrevious] = bounds
                        }.handPointer(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = previousInk.fill,
                        contentColor = previousInk.glyph,
                    ),
                ) {
                    Icon(
                        imageVector = YoinSymbols.SkipPreviousFilled,
                        contentDescription = stringResource(R.string.np_cd_skip_previous),
                        modifier = Modifier.size(controlIconSize),
                    )
                }
            }
            val transportGroup: @Composable RowScope.() -> Unit = {
                TransportKeyGroup(
                    interactions = listOf(playInteractionSource, nextInteractionSource),
                    // Weighted, not filling: measured AFTER the fixed trailing
                    // controls, so the group gets what they leave.
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .height(controlButtonSize),
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (playCenter.isSpecified) {
                                transportSignal?.recordTap(playCenter, TransportTapKind.PlayPause)
                            }
                            transportSignal?.recordTapDots(keyBounds[KeyPlay], lean = 0)
                            haptics.performClick()
                            onTogglePlayPause()
                        },
                        modifier = Modifier
                            .fillMaxHeight()
                            .testTag(TransportPlayTag)
                            .onGloballyPositioned {
                                val bounds = it.boundsInRoot()
                                playCenter = bounds.center
                                keyBounds[KeyPlay] = bounds
                                transportSignal?.gatherAnchorRoot = playCenter
                            }.handPointer(),
                        shape = MaterialTheme.shapes.extraLarge,
                        interactionSource = playInteractionSource,
                        contentPadding = PaddingValues(horizontal = playHorizontalPadding),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = playInk.fill,
                            contentColor = playInk.glyph,
                        ),
                        elevation = null,
                    ) {
                        // The word's box carries the pill's width (see
                        // pillSpatialSpec); the English word lays out at its
                        // own width inside it, so it never re-sizes the pill.
                        // Every other language shows the symbol in the same
                        // box, swelling with the word's stretch.
                        Box(
                            modifier = Modifier.width(wordWidth),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (wordLabel) {
                                Text(
                                    text = word,
                                    style = wordStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .setWithinWidth()
                                        .graphicsLayer {
                                            scaleX = textStretchScale
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        },
                                )
                            } else {
                                Icon(
                                    painter = rememberPlayPauseSymbolPainter(playing = isPlaying),
                                    contentDescription = if (isPlaying) {
                                        stringResource(R.string.np_cd_transport_pause)
                                    } else {
                                        stringResource(R.string.np_cd_transport_play)
                                    },
                                    modifier = Modifier
                                        .size(controlIconSize)
                                        .graphicsLayer {
                                            scaleX = textStretchScale
                                            scaleY = textStretchScale
                                        },
                                )
                            }
                        }
                    }

                    FilledIconButton(
                        onClick = {
                            if (nextCenter.isSpecified) {
                                transportSignal?.recordTap(nextCenter, TransportTapKind.SkipNext)
                            }
                            transportSignal?.recordTapDots(keyBounds[KeyNext], lean = 1)
                            haptics.performTick()
                            onSkipNext()
                        },
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(controlButtonSize)
                            .onGloballyPositioned {
                                val bounds = it.boundsInRoot()
                                nextCenter = bounds.center
                                keyBounds[KeyNext] = bounds
                            }.handPointer(),
                        interactionSource = nextInteractionSource,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = nextInk.fill,
                            contentColor = nextInk.glyph,
                        ),
                    ) {
                        Icon(
                            imageVector = YoinSymbols.SkipNextFilled,
                            contentDescription = stringResource(R.string.np_cd_skip_next),
                            modifier = Modifier.size(controlIconSize),
                        )
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                val keysRow: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            // (the gap [fitPlaybackControls] counts before the play mode, kept where nothing fits)
                            modifier = Modifier.weight(1f, fill = false).padding(end = TransportGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // PREVIOUS's place in this row, opening as it arrives.
                            Spacer(modifier = Modifier.width((controlSize + 8.dp) * prevToTopRow))
                            transportGroup()
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (playModeSplitState == null) {
                                // Until the Play modes tip is read, a run round the whole cycle
                                // splits the button once to show it, and that reads the tip.
                                val context = LocalContext.current
                                val tips = LocalTipReadStore.current
                                    ?: remember(context) { SharedPrefsTipReadStore.get(context) }
                                val readTips by tips.read.collectAsState()
                                PlayModeButton(
                                    playMode = playMode,
                                    onSetPlayMode = onSetPlayMode,
                                    height = controlSize,
                                    splitWidth = fit.playModeWidth,
                                    iconSize = controlIconSize,
                                    modifier = playModeModifier,
                                    showSplitOnFullCycle = HomeBubbleTip.PlayModes !in readTips,
                                    onShowedSplit = { tips.setRead(HomeBubbleTip.PlayModes, true) },
                                )
                            } else {
                                PlayModeButton(
                                    playMode = playMode,
                                    onSetPlayMode = onSetPlayMode,
                                    height = controlSize,
                                    splitWidth = fit.playModeWidth,
                                    iconSize = controlIconSize,
                                    modifier = playModeModifier,
                                    splitState = playModeSplitState,
                                )
                            }
                        }
                    }

                }
                val inkHost = LocalFocusInkHost.current
                // Both times are one row over the room: they keep one colour.
                val timesSpot = rememberInkSpot()
                val timesInk = rememberRestingInk(timesSpot, MaterialTheme.colorScheme.onSurfaceVariant)
                val restingInk = LocalRestingInk.current
                val progressRow: @Composable () -> Unit = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            // Focus: the times get the title's ground where the cover's foot is dark
                            .onGloballyPositioned { c -> inkHost?.timesRect = c.boundsInRoot() },
                    ) {
                        // Where the times sit is the layout's call, never a width threshold
                        // (owner 2026-11-27: a 393 and a 412 phone looked like two players):
                        // the single column puts them under the wave, the two-column forms
                        // ([labelsBesideWave]) on its two sides. Short focus keeps them beside:
                        // the bar has the whole row there. The prev button + bar live in one
                        // Row in both cases — only the labels move.
                        val labelsInline = labelsBesideWave || prevToTopRow >= 0.5f
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (labelsInline) Modifier.inkSpot(timesSpot, restingInk) else Modifier)
                                    // Short focus: the row shrinks to the progress bar's own height.
                                    .height(lerp(controlSize, ShortFocusProgressRowHeight, prevToTopRow)),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // PREVIOUS's slot (button + gap) narrows to nothing as the
                                // button rises into the top row (drawn over both rows, below):
                                // the bar then runs the whole width.
                                Spacer(modifier = Modifier.width((controlSize + 8.dp) * (1f - prevToTopRow)))

                                if (labelsInline) {
                                    PlaybackTimeLabel(
                                        text = formatTrackDurationMs(positionMs),
                                        ink = timesInk,
                                        modifier = Modifier
                                            // minWidth (not fixed width): fontScale>1 grows
                                            // instead of clipping; tabular figures keep the
                                            // fontScale-1 footprint identical.
                                            .defaultMinSize(minWidth = 44.dp)
                                            .offset(y = 6.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                WaveProgressBar(
                                    progress = progress,
                                    buffered = buffered,
                                    durationMs = durationMs,
                                    onSeek = { fraction ->
                                        waveGlow.release(fraction)
                                        // YOI-70: the lyrics hold the seek's time until the player gets there
                                        transportSignal?.scrubReleased((fraction * durationMs).toLong())
                                        onSeek(fraction)
                                    },
                                    isPlaying = isPlaying,
                                    trackColor = trackInk,
                                    progressColor = playInk.fill,
                                    bubbleColors = bubbleInk.fill to bubbleInk.glyph,
                                    noteColors = playInk.fill to playInk.glyph,
                                    noteAnchorsMs = noteAnchorsMs,
                                    animating = live,
                                    actedScrub = actedScrub ?: transportSignal?.readActedScrub,
                                    onScrubPreview = { fraction ->
                                        waveGlow.scrub(fraction)
                                        // YOI-70: the lyrics and times follow the finger (null: lifted, or on the ×)
                                        transportSignal?.scrubPreview(fraction?.let { (it * durationMs).toLong() })
                                    },
                                    onCancelMark = { center, hot ->
                                        transportSignal?.scrubMark = center?.let { ScrubMark(it, hot) }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .demoTarget("wave")
                                        .trackGlowBounds(waveGlow.bounds),
                                )
                                if (labelsInline) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    PlaybackTimeLabel(
                                        text = "-${formatTrackDurationMs((durationMs - positionMs).coerceAtLeast(0L))}",
                                        ink = timesInk,
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 52.dp)
                                            .offset(y = 6.dp),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                    )
                                }
                            }
                            if (!labelsInline) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .inkSpot(timesSpot, restingInk)
                                        .padding(start = (controlSize + 8.dp) * (1f - prevToTopRow)),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    PlaybackTimeLabel(text = formatTrackDurationMs(positionMs), ink = timesInk)
                                    PlaybackTimeLabel(
                                        text = "-${formatTrackDurationMs((durationMs - positionMs).coerceAtLeast(0L))}",
                                        ink = timesInk,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                    )
                                }
                            }
                        }
                    }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (progressFirst) {
                        progressRow()
                        Spacer(modifier = Modifier.height(TransportRowGap))
                        keysRow()
                    } else {
                        keysRow()
                        Spacer(modifier = Modifier.height(TransportRowGap))
                        progressRow()
                    }
                }
                // PREVIOUS: at the start of the progress row at rest, gliding up to the
                // start of the top row in short focus (one button, so one press state).
                // Offset first, then the fade's layer: a layer outside the offset
                // keeps the button's un-moved bounds and cut it off at the PAUSE
                // row's bottom as it slid down, popping back once settled.
                Box(
                    modifier = Modifier.offset {
                        val progressHeight = lerp(controlSize, ShortFocusProgressRowHeight, prevToTopRow).toPx()
                        val gap = TransportRowGap.toPx()
                        // The keys' row and the progress row, in the order they stack.
                        val keysTop = if (progressFirst) progressHeight + gap else 0f
                        val progressTop = if (progressFirst) 0f else controlSize.toPx() + gap
                        val restTop = progressTop + (progressHeight - controlSize.toPx()) / 2f
                        IntOffset(0, (restTop + (keysTop - restTop) * prevToTopRow).roundToInt())
                    },
                ) {
                    prevButton()
                }
            }
        }
    }
}

@Composable
private fun PlaybackTimeLabel(
    text: String,
    ink: Color,
    modifier: Modifier = Modifier,
    textAlign: androidx.compose.ui.text.style.TextAlign = androidx.compose.ui.text.style.TextAlign.Start,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.withTabularFigures(),
        color = rememberFocusTextColor(ink, dim = true),
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

/** TalkBack reads the button as "Play mode, <state>, button". */
@Composable
private fun PlayMode.stateDescription(): String = when (this) {
    PlayMode.RepeatAll -> stringResource(R.string.np_transport_repeat_all)
    PlayMode.Shuffle -> stringResource(R.string.np_transport_shuffle)
    PlayMode.ShuffleRepeatOne -> stringResource(R.string.np_transport_shuffle_repeat_one)
    PlayMode.RepeatOne -> stringResource(R.string.np_transport_repeat_one)
    PlayMode.RepeatOff -> stringResource(R.string.np_transport_repeat_off)
    PlayMode.ShuffleRepeatOff -> stringResource(R.string.np_transport_shuffle_repeat_off)
}

/** The repeat axis alone, as the split pill's repeat segment reads it. */
@Composable
private fun PlayMode.repeatDescription(): String = when {
    repeatOne -> stringResource(R.string.np_transport_repeat_one)
    repeatOff -> stringResource(R.string.np_transport_repeat_off)
    else -> stringResource(R.string.np_transport_repeat_all)
}

/**
 * The play-mode button (owner 2026-10-17): a round button by default, its symbol showing the
 * mode ([PlayMode.toSymbol]); a tap steps [PlayMode.next]. A long-press splits it into a pill of
 * two segments — shuffle on the left, repeat on the right — each tap on a segment switching only
 * its own axis; left alone for [PlayModeSplitHoldMs] (or long-pressed again) it merges back into
 * the circle. Splitting, the circle's symbol becomes two copies that move apart into the segments
 * while they morph — the left into the crossing strands, the right into the loop (with its 1 for
 * repeat one); merging runs the same morph back into one symbol. Width, gap, inner corners and the
 * symbols' travel share one spatial spring; colours ride the effects spring. A segment lights up
 * (`primary`) when its axis leaves the default; the circle lights up for any mode but repeat all.
 * The repeat segment steps all → one → off ([PlayMode.nextRepeat]); repeat off draws its symbol
 * struck through, split or not (owner 2026-10-21). The desktop playback bar has two keys of its
 * own instead (YOI-153, DesktopPlayerBar).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlayModeButton(
    playMode: PlayMode,
    onSetPlayMode: (PlayMode) -> Unit,
    height: Dp,
    splitWidth: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    // Whether it is split; the tip page's demo holds this to split it on cue.
    splitState: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    // Taps all the way round the cycle split it once, to show it can (PlayModeCycle).
    showSplitOnFullCycle: Boolean = false,
    onShowedSplit: () -> Unit = {},
) {
    val haptics = rememberYoinHaptics()
    val cycle = remember { PlayModeCycle() }
    // Action lights (ActionGlow.kt): shuffle and repeat changes light from the key.
    val glowSignal = LocalNowPlayingTransportSignal.current
    val glowBounds = remember { GlowBounds() }
    val glowRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun glowFor(to: PlayMode, half: Int) {
        val kind = playModeGlowKind(playMode, to) ?: return
        val b = glowBounds.rootBounds
        // half: 0 the whole key, −1 the shuffle segment, +1 the repeat segment.
        val anchor = when {
            half == 0 -> b
            (half < 0) != glowRtl -> Rect(b.left, b.top, b.center.x, b.bottom)
            else -> Rect(b.center.x, b.top, b.right, b.bottom)
        }
        glowSignal?.glow(kind, anchor)
    }
    var split by splitState
    // One more on every tap while split: the merge waits for a quiet spell.
    var splitTouches by remember { mutableIntStateOf(0) }
    LaunchedEffect(split, splitTouches) {
        if (split) {
            delay(PlayModeSplitHoldMs)
            split = false
        }
    }
    val f by animateFloatAsState(
        targetValue = if (split) 1f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "playModeSplit",
    )
    val width = lerp(height, splitWidth, f)
    val gap = PlayModeSegmentGap * f
    val segment = (width - gap) / 2
    val glyphSplit = minOf(iconSize, (splitWidth - PlayModeSegmentGap) / 2 - PlayModeGlyphInset)
    val glyph = lerp(iconSize, glyphSplit, f)

    val merged = playMode.toSymbol()
    val leftLit = if (split) playMode.shuffle else playMode != PlayMode.RepeatAll
    val rightLit = if (split) playMode != playMode.withRepeatAll() else playMode != PlayMode.RepeatAll
    val leftPainter = rememberPlayModeSymbolPainter(if (split) SymbolPlayMode.Shuffle else merged)
    val rightPainter = rememberPlayModeSymbolPainter(
        when {
            !split -> merged
            playMode.repeatOne -> SymbolPlayMode.RepeatOne
            else -> SymbolPlayMode.RepeatAll
        },
    )
    val leftColors = playModeColors(leftLit)
    val rightColors = playModeColors(rightLit)

    val label = stringResource(R.string.np_cd_play_mode)
    val state = playMode.stateDescription()
    val splitLabel = stringResource(R.string.np_cd_play_mode_split)
    val shuffleLabel = stringResource(R.string.np_transport_shuffle)
    val repeatLabel = stringResource(R.string.np_transport_repeat)
    val repeatState = playMode.repeatDescription()
    // Repeat off strikes the symbol through; it draws in and out on the effects spring.
    val slash by animateFloatAsState(
        targetValue = if (playMode.repeatOff) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "playModeRepeatOff",
    )
    // In one piece, the button's own clip rounds the ends.
    val leftShape = PlayModePartShape(height, f, outerStart = split, outerEnd = false)
    val rightShape = PlayModePartShape(height, f, outerStart = false, outerEnd = split)
    val merge = {
        haptics.performLongPress()
        split = false
    }

    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .trackGlowBounds(glowBounds)
            .then(
                if (split) {
                    Modifier
                } else {
                    Modifier
                        // The circle; merging, the pill's own ends on their way back to it.
                        .clip(PlayModePartShape(height, f, outerStart = true, outerEnd = true))
                        .handPointer()
                        .combinedClickable(
                            role = Role.Button,
                            onClickLabel = null,
                            onLongClickLabel = splitLabel,
                            onLongClick = {
                                haptics.performLongPress()
                                split = true
                                splitTouches = 0
                            },
                            onClick = {
                                haptics.performTick()
                                val next = playMode.next()
                                glowFor(next, half = 0)
                                onSetPlayMode(next)
                                val roundTheCycle = cycle.onTap(playMode, next, SystemClock.uptimeMillis())
                                if (showSplitOnFullCycle && roundTheCycle) {
                                    split = true
                                    splitTouches = 0
                                    onShowedSplit()
                                }
                            },
                        )
                        .semantics {
                            contentDescription = label
                            stateDescription = state
                        }
                },
            ),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap), modifier = Modifier.fillMaxHeight()) {
            // Closing, the halves share out the whole width: each rounded on its own, they left the end cut flat.
            val halfWidth = if (split) Modifier.width(segment) else Modifier.weight(1f)
            PlayModeHalf(
                color = leftColors.first,
                shape = leftShape,
                modifier = halfWidth,
                split = split,
                label = shuffleLabel,
                on = playMode.shuffle,
                onToggle = {
                    haptics.performTick()
                    splitTouches += 1
                    val next = playMode.withShuffle(!playMode.shuffle)
                    glowFor(next, half = -1)
                    onSetPlayMode(next)
                },
                onMerge = merge,
            )
            PlayModeHalf(
                color = rightColors.first,
                shape = rightShape,
                modifier = halfWidth,
                split = split,
                label = repeatLabel,
                on = !playMode.repeatOff,
                state = repeatState,
                onToggle = {
                    haptics.performTick()
                    splitTouches += 1
                    val next = playMode.nextRepeat()
                    glowFor(next, half = 1)
                    onSetPlayMode(next)
                },
                onMerge = merge,
            )
        }
        // The symbols: one in the middle of the circle; split, two copies travel out to their
        // segments' middles (and back) while they morph.
        val density = LocalDensity.current
        val centre = width / 2
        val leftCentre = lerp(centre, segment / 2, f)
        val rightCentre = lerp(centre, width - segment / 2, f)
        Icon(
            painter = leftPainter,
            contentDescription = null,
            tint = leftColors.second,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(with(density) { (leftCentre - glyph / 2).roundToPx() }, 0) }
                .size(glyph)
                // Merged, the one symbol carries repeat off; split, the repeat segment's does.
                .repeatOffSlash(slash * (1f - f), leftColors.second),
        )
        if (f > PlayModeSplitShownFrom || split) {
            Icon(
                painter = rightPainter,
                contentDescription = null,
                tint = rightColors.second,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(with(density) { (rightCentre - glyph / 2).roundToPx() }, 0) }
                    .size(glyph)
                    .repeatOffSlash(slash * f, rightColors.second),
            )
        }
    }
}

/**
 * A diagonal stroke across a play-mode symbol for repeat off, [progress] of it drawn from the
 * top-left. It cuts a gap in the symbol, not in what is behind, so it reads over the strands it
 * crosses on any container ([YoinTokens.RepeatOffSlash]).
 */
internal fun Modifier.repeatOffSlash(progress: Float, color: Color): Modifier = drawWithContent {
    if (progress <= 0f) {
        drawContent()
        return@drawWithContent
    }
    val side = size.minDimension
    val inset = side * YoinTokens.RepeatOffSlash.INSET.toFloat()
    val start = Offset(inset, inset)
    val end = Offset(size.width - inset, size.height - inset)
    val tip = start + (end - start) * progress.coerceAtMost(1f)
    val stroke = side * YoinTokens.RepeatOffSlash.STROKE.toFloat()
    val halo = stroke * YoinTokens.RepeatOffSlash.HALO.toFloat()
    drawContext.canvas.saveLayer(size.toRect().inflate(halo), Paint())
    drawContent()
    drawLine(Color.Black, start, tip, strokeWidth = halo, cap = StrokeCap.Round, blendMode = BlendMode.Clear)
    drawContext.canvas.restore()
    drawLine(color, start, tip, strokeWidth = stroke, cap = StrokeCap.Round)
}

/**
 * The outline of the play-mode button, [height] tall, [split] of the way from the circle to the pill: the ends
 * ([outerStart], [outerEnd]) go from the circle's arc to the split segments' own corners, the inner edges from
 * straight, so the two halves close into one circle, to a small corner. RoundedCornerShape can't draw it: it caps a
 * corner at half the shorter side, which squares off a half circle.
 */
internal data class PlayModePartShape(
    val height: Dp,
    val split: Float,
    val outerStart: Boolean,
    val outerEnd: Boolean,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val f = split.coerceIn(0f, 1f)
        // The whole button, or one of its two segments: a segment at rest is narrower than it is tall.
        val segment = if (outerStart && outerEnd) size.width / 2 else size.width
        val full = with(density) { height.toPx() }
        val outer = lerp(size.height / 2, minOf(segment, size.height, full) / 2, f)
        val inner = full * PlayModeInnerCornerRatio * f
        val start = CornerRadius(if (outerStart) outer else inner)
        val end = CornerRadius(if (outerEnd) outer else inner)
        val (left, right) = if (layoutDirection == LayoutDirection.Ltr) start to end else end to start
        return Outline.Rounded(
            RoundRect(size.toRect(), topLeft = left, bottomLeft = left, topRight = right, bottomRight = right),
        )
    }
}

/**
 * One half of the play-mode button; split, it is its own control (a tap steps it, a long-press
 * merges). Shuffle is a switch; repeat, three states, is a button that reads its [state].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayModeHalf(
    color: Color,
    shape: Shape,
    split: Boolean,
    label: String,
    on: Boolean,
    onToggle: () -> Unit,
    onMerge: () -> Unit,
    modifier: Modifier = Modifier,
    state: String? = null,
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(color, shape)
            .then(
                if (split) {
                    Modifier
                        .clip(shape)
                        .handPointer()
                        .combinedClickable(onLongClick = onMerge, onClick = onToggle)
                        .semantics {
                            contentDescription = label
                            if (state == null) {
                                role = Role.Switch
                                toggleableState = ToggleableState(on)
                            } else {
                                role = Role.Button
                                stateDescription = state
                            }
                        }
                } else {
                    Modifier
                },
            ),
    )
}

/** A key's container and the symbol on it. */
internal class KeyColors(val fill: Color, val glyph: Color)

/**
 * Container and symbol colours for a lit (`primary`) or resting (`tertiaryContainer`) part; in Focus the pool's ink at
 * its strongest and at a mere tint.
 */
@Composable
private fun playModeColors(lit: Boolean): Pair<Color, Color> {
    val container by animateColorAsState(
        targetValue = if (lit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiaryContainer,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "playModeContainer",
    )
    val content by animateColorAsState(
        targetValue = if (lit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onTertiaryContainer,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "playModeContent",
    )
    val ink = rememberFocusKeyColors(KeyColors(container, content)) { if (lit) it.strong else it.quiet }
    return ink.fill to ink.glyph
}

private fun PlayMode.toSymbol(): SymbolPlayMode = when (this) {
    PlayMode.RepeatAll -> SymbolPlayMode.RepeatAll
    PlayMode.Shuffle -> SymbolPlayMode.Shuffle
    PlayMode.ShuffleRepeatOne -> SymbolPlayMode.ShuffleRepeatOne
    PlayMode.RepeatOne -> SymbolPlayMode.RepeatOne
    // Struck through by repeatOffSlash.
    PlayMode.RepeatOff -> SymbolPlayMode.RepeatAll
    PlayMode.ShuffleRepeatOff -> SymbolPlayMode.Shuffle
}

/** This mode with the repeat axis at its default, all: what the repeat segment is lit against. */
private fun PlayMode.withRepeatAll(): PlayMode = PlayMode.of(Player.REPEAT_MODE_ALL, shuffle)

/** Split, the pill merges back into the circle after this long without a tap. */
internal const val PlayModeSplitHoldMs = 3_000L

/** Below this much split the second symbol sits exactly under the first: one is drawn. */
private const val PlayModeSplitShownFrom = 0.02f

/** How the transport rows fit a column; see [rememberPlaybackControlsFit]. */
internal data class PlaybackControlsFit(
    val controlSize: Dp,
    val playPaddingScale: Float,
    val playModeWidth: Dp = playModeNaturalWidth(controlSize),
)

/** The play-mode pill when split: two segments of 0.8 × the control size. */
internal fun playModeNaturalWidth(controlSize: Dp): Dp = controlSize * 1.6f + PlayModeSegmentGap

/** Its content at its own width, centred; smaller, whole, where the key has less for it (a large system type). */
private fun Modifier.setWithinWidth(): Modifier = layout { measurable, constraints ->
    val content = measurable.measure(Constraints())
    val scale = wordFitScale(content.width, constraints.maxWidth)
    val width = content.width.coerceIn(constraints.minWidth, constraints.maxWidth)
    val height = content.height.coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(width, height) {
        val x = (width - content.width) / 2
        val y = (height - content.height) / 2
        if (scale == 1f) {
            content.place(x, y)
        } else {
            content.placeWithLayer(x, y) {
                scaleX = scale
                scaleY = scale
            }
        }
    }
}

/** How much smaller a key's word is set so that all of it is within the key's [room]; 1 where it fits. */
internal fun wordFitScale(word: Int, room: Int): Float =
    if (room == Constraints.Infinity || word <= room || word <= 0) 1f else room.coerceAtLeast(0) / word.toFloat()

/** The narrowest the play-mode pill may get before it would stop reading as two segments. */
internal fun playModeMinWidth(controlSize: Dp): Dp = controlSize * 1.1f

/**
 * Pure fit rule (unit-tested): the natural row is
 * [PLAY/PAUSE + padding][Next] … [expand?][Play mode]. Too wide → halve PLAY's
 * padding; still too wide → 48dp controls. Play mode is never shrunk away.
 */
internal fun fitPlaybackControls(
    maxWidth: Dp,
    controlSize: Dp,
    playTextWidth: Dp,
    // How far PREVIOUS has joined the keys' row (prevToTopRow): its key and gap count there.
    prevInTopRow: Float = 0f,
): PlaybackControlsFit {
    // Everything but the play-mode pill.
    fun rest(size: Dp, paddingScale: Float): Dp {
        val play = playTextWidth * PlayTextStretchMax + PlayRestPadding * 2 * paddingScale
        val prev = (size + TransportGap) * prevInTopRow
        return prev + play + TransportGap + size + TransportGap
    }
    fun fits(size: Dp, paddingScale: Float) = rest(size, paddingScale) + playModeNaturalWidth(size) <= maxWidth
    return when {
        fits(controlSize, 1f) -> PlaybackControlsFit(controlSize, 1f)
        fits(controlSize, 0.5f) -> PlaybackControlsFit(controlSize, 0.5f)
        else -> {
            // Last step: 48dp controls, and the pill narrows into what is left —
            // never below playModeMinWidth, so it stays a whole control.
            val size = minOf(controlSize, CompactControlSize)
            val left = maxWidth - rest(size, 0.5f)
            PlaybackControlsFit(
                controlSize = size,
                playPaddingScale = 0.5f,
                playModeWidth = left.coerceIn(playModeMinWidth(size), playModeNaturalWidth(size)),
            )
        }
    }
}

@Composable
internal fun rememberPlaybackControlsFit(
    maxWidth: Dp,
    controlSize: Dp,
    prevInTopRow: Float = 0f,
): PlaybackControlsFit {
    val textMeasurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleLarge.let { base ->
        base.copy(
            fontSize = base.fontSize * 0.9f,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
        )
    }
    val pauseWord = stringResource(R.string.np_transport_pause_word)
    val density = LocalDensity.current
    return remember(maxWidth, controlSize, prevInTopRow, style, density, pauseWord) {
        val playTextWidth = with(density) {
            textMeasurer.measure(pauseWord, style, maxLines = 1, softWrap = false).size.width.toDp()
        }
        fitPlaybackControls(maxWidth, controlSize, playTextWidth, prevInTopRow)
    }
}

/**
 * The transport's height: two control rows, the gap, and — where the time
 * labels sit under the wave (the single column, [labelsBeside] false) — their
 * [labelLine] (height budgets size their slot from this, never from a guess).
 */
internal fun playbackControlsHeight(controlSize: Dp, labelsBeside: Boolean, labelLine: Dp = 0.dp): Dp =
    controlSize * 2 + TransportRowGap + if (labelsBeside) 0.dp else labelLine

/** The progress bar's own row in short focus (prevToTopRow = 1). */
internal val ShortFocusProgressRowHeight = 36.dp

/** The controls' height in short focus: one transport row, then the progress bar's row. */
internal fun shortFocusControlsHeight(controlSize: Dp): Dp = controlSize + TransportRowGap + ShortFocusProgressRowHeight
private val TransportRowGap = 4.dp

private val PlayRestPadding = 24.dp
private val TransportGap = 8.dp

/** M3 `ButtonGroupDefaults.ExpandedRatio`: how much of its width a pressed key gains. */
private const val TransportKeyExpandedRatio = 0.15f

/**
 * PLAY and NEXT as one connected group, TransportGap apart, the pressed key
 * widening into its neighbour (M3 Expressive's ButtonGroup press, same
 * expanded ratio). Hand-rolled on a plain [Layout] with fixed slot math, as
 * LyricsKeyRow does: the transport lives inside the shell's
 * SharedTransitionLayout, and M3 ButtonGroup's measure policy built negative
 * constraints in that lookahead pass when the window rotated (Play vitals,
 * Pixel 11 Pro XL, versionCode 12, 2026-10-21). Widths here never go below
 * zero, whatever the pass.
 */
@Composable
private fun TransportKeyGroup(
    interactions: List<InteractionSource>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val pressSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val press = interactions.mapIndexed { index, interaction ->
        val pressed by interaction.collectIsPressedAsState()
        animateFloatAsState(
            targetValue = if (pressed) 1f else 0f,
            animationSpec = pressSpec,
            label = "transportKeyPress$index",
        )
    }
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gapPx = TransportGap.roundToPx()
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
        val widths = transportKeyWidths(
            natural = IntArray(measurables.size) { measurables[it].maxIntrinsicWidth(height) },
            gapPx = gapPx,
            maxWidth = constraints.maxWidth,
            press = { index -> press.getOrNull(index)?.value ?: 0f },
        )
        val placeables = measurables.mapIndexed { index, measurable ->
            measurable.measure(Constraints.fixed(widths[index], height))
        }
        val total = widths.sum() + gapPx * (measurables.size - 1).coerceAtLeast(0)
        layout(constraints.constrainWidth(total), height) {
            var x = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(x, 0)
                x += placeable.width + gapPx
            }
        }
    }
}

/**
 * Each key's width: its [natural] width with [press] (0 = at rest, 1 = held,
 * overshoot allowed) applied. The pressed key gains
 * [TransportKeyExpandedRatio] of its width, taken from its neighbours (both
 * halves for a middle key, all of it from the one beside an end key), so the
 * group's total stays put. If the keys still overrun [maxWidth], the first
 * key (the PLAY pill) gives way first. No width goes below zero.
 */
internal fun transportKeyWidths(
    natural: IntArray,
    gapPx: Int,
    maxWidth: Int,
    press: (Int) -> Float,
): IntArray {
    val count = natural.size
    val widths = FloatArray(count) { natural[it].coerceAtLeast(0).toFloat() }
    if (count > 1) {
        for (index in 0 until count) {
            val growth = press(index) * TransportKeyExpandedRatio * natural[index].coerceAtLeast(0)
            if (growth == 0f) continue
            widths[index] += growth
            when (index) {
                0 -> widths[1] -= growth
                count - 1 -> widths[index - 1] -= growth
                else -> {
                    widths[index - 1] -= growth / 2f
                    widths[index + 1] -= growth / 2f
                }
            }
        }
    }
    val result = IntArray(count) { widths[it].roundToInt().coerceAtLeast(0) }
    if (maxWidth != Constraints.Infinity) {
        var overrun = result.sum() + gapPx * (count - 1).coerceAtLeast(0) - maxWidth.coerceAtLeast(0)
        for (index in 0 until count) {
            if (overrun <= 0) break
            val cut = minOf(overrun, result[index])
            result[index] -= cut
            overrun -= cut
        }
    }
    return result
}
private val CompactControlSize = 48.dp

// English only (see wordLabel); other languages show the symbol in a
// pill measured from np_transport_pause_word, so the shape never changes
// with the language.

/** PLAY's text stretch peaks at 1.10 while pressed. */
private const val PlayTextStretchMax = 1.1f

/** The play-mode pill's split, its inner corners at rest, and the glyph's breathing room. */
private val PlayModeSegmentGap = 2.dp
private const val PlayModeInnerCornerRatio = 0.18f
private val PlayModeGlyphInset = 10.dp

// ── Previews: one per play mode ─────────────────────────────────────────

@Composable
private fun PlayModePreviewControls(playMode: PlayMode) {
    YoinTheme {
        PlaybackControls(
            isPlaying = true,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            positionMs = 96_000L,
            durationMs = 240_000L,
            progress = 0.4f,
            buffered = 0.7f,
            onSeek = {},
            playInteractionSource = remember { MutableInteractionSource() },
            nextInteractionSource = remember { MutableInteractionSource() },
            playPressed = false,
            playMode = playMode,
        )
    }
}

@Preview(name = "Play mode · repeat all", showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlaybackControlsRepeatAllPreview() {
    PlayModePreviewControls(PlayMode.RepeatAll)
}

@Preview(name = "Play mode · shuffle", showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlaybackControlsShufflePreview() {
    PlayModePreviewControls(PlayMode.Shuffle)
}

@Preview(name = "Play mode · shuffle + repeat one", showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlaybackControlsShuffleRepeatOnePreview() {
    PlayModePreviewControls(PlayMode.ShuffleRepeatOne)
}

@Preview(name = "Play mode · repeat one", showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlaybackControlsRepeatOnePreview() {
    PlayModePreviewControls(PlayMode.RepeatOne)
}

// Slots of PlaybackControls' key outlines (tap dots).
private const val KeyPrevious = 0
private const val KeyPlay = 1
private const val KeyNext = 2

/** The PLAY / PAUSE key (tests measure the one-line lyric against its top). */
internal const val TransportPlayTag = "np_transport_play"
