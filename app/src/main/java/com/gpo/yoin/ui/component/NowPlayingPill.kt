package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.LocalWindowCovered
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.navigation.NowPlayingHeroTextResize
import com.gpo.yoin.ui.navigation.PillTextHandOver
import com.gpo.yoin.ui.navigation.nowPlayingCoverSharedKey
import com.gpo.yoin.ui.navigation.rememberActiveOnlySharedContentConfig
import com.gpo.yoin.ui.navigation.rememberPillBoundsTransform
import com.gpo.yoin.ui.navigation.rememberPillFlight
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.sin

/**
 * The now-playing pill: mini artwork + marquee title/artist over a sine-edged
 * playback-progress wash. Extracted from the shell Button Group so the detail
 * pages' bottom bar renders the EXACT same pill — the two windows' bars must
 * be pixel twins for the shell⇄detail hand-off to read as one persistent bar.
 *
 * The shared-element hooks (cover / np_title / np_artist) only engage when the
 * caller passes both scopes — the shell's bar and the detail windows' bars
 * do, wherever their Now Playing takes the morph.
 *
 * [enabled] false (the pill fading out of the bar's Home edit pose) takes no
 * press, click or haptic, and looks exactly the same.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingPill(
    currentTrackId: String?,
    currentTrackTitle: String?,
    currentTrackArtist: String?,
    currentTrackCoverArtUrl: String?,
    connectionErrorMessage: String?,
    playbackProgress: Float,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    // False where the player has no title to meet (PillMorph.Cover): only the
    // cover travels, so the text keeps no shared element without a peer.
    shareText: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    // The centred bar's playback keys at the pill's end, as much as [transportReveal] shows
    // (barTransportReveal); the progress wash gives way to them (YOI-52: no line, no times).
    transport: BarTransport? = null,
    transportReveal: BarTransportReveal = BarTransportReveal.None,
) {
    val haptics = rememberYoinHaptics()
    val keys = if (transport != null && enabled && currentTrackTitle != null) transportReveal.keys else 0f
    val keysSlot = BarKeysWidth * keys
    val playbackUnavailable = stringResource(R.string.cmp_pill_playback_unavailable)
    val nothingPlaying = stringResource(R.string.cmp_pill_nothing_playing)
    val openPlayer = stringResource(R.string.cmp_pill_tap_open)
    val songOptions = stringResource(R.string.np_cd_cover_menu)
    val longPress = onLongClick?.takeIf { enabled && currentTrackId != null }
    val latestLongPress by rememberUpdatedState(longPress)
    // Theme tokens already share one app-wide wash. Only animate the local
    // empty/playing state; a second color spring would lag behind a new window.
    val trackPresence by animateFloatAsState(
        targetValue = if (currentTrackTitle != null) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "nowPlayingPillTrackPresence",
    )
    val colors = MaterialTheme.colorScheme
    val containerColor = lerp(colors.surfaceContainerHighest, colors.primaryContainer, trackPresence)
    val contentColor = lerp(colors.onSurfaceVariant, colors.onPrimaryContainer, trackPresence)
    val progressFillColor = colors.primary.copy(alpha = 0.25f)
    val wave = rememberPlaybackWave(isPlaying)
    val waveHold = rememberCoveredWaveHold(wave)
    val windowCovered = LocalWindowCovered.current
    val progressSmoother = LocalPlaybackProgressSmoother.current
    val sharedBounds = rememberPillBoundsTransform()
    val clampedProgress = playbackProgress.coerceIn(0f, 1f)

    // Track-change PUSH: every hand-off — manual skip, auto-advance, or a
    // remote device switching songs — pushes the next track's content in
    // from the RIGHT while the old one slides out left (fast linear exit,
    // Expressive spring landing). The pill renders [shown], a held copy of
    // the track props, so the old song stays visible through its exit frame.
    // Plain graphicsLayer motion, NOT AnimatedContent: this bar lives under
    // the shell's shared-transition lookahead, which chokes on
    // size-transforming containers (class KDoc of YoinButtonGroup). The
    // idle→first-track transition skips the push — the idle→pill width
    // morph is already the entrance.
    val push = remember { Animatable(0f) }
    val pushInSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    var shown by remember {
        mutableStateOf(
            PillTrack(currentTrackId, currentTrackTitle, currentTrackArtist, currentTrackCoverArtUrl),
        )
    }
    LaunchedEffect(currentTrackId, currentTrackTitle, currentTrackArtist, currentTrackCoverArtUrl) {
        val next =
            PillTrack(currentTrackId, currentTrackTitle, currentTrackArtist, currentTrackCoverArtUrl)
        val previous = shown
        if (previous.id != null && next.id != null && previous.id != next.id) {
            // A restart mid-push (rapid skips) lands the interrupted frame
            // first so the two pushes never compound.
            if (push.value != 0f) push.snapTo(0f)
            push.animateTo(1f, tween(durationMillis = 90, easing = LinearEasing))
            shown = next
            push.snapTo(-1f)
            push.animateTo(0f, pushInSpec)
        } else {
            // Same track (metadata/cover refresh) or idle transitions: sync
            // silently.
            shown = next
        }
    }

    FilledTonalButton(
        onClick = {
            haptics.performContextClick()
            onClick()
        },
        modifier = modifier
            .pillLongPress(enabled = longPress != null, label = songOptions) {
                haptics.performLongPress()
                latestLongPress?.invoke()
            }
            .semantics {
                onClick(label = openPlayer) {
                    onClick()
                    true
                }
            }.handPointer(enabled = enabled),
        enabled = enabled,
        interactionSource = interactionSource,
        shape = MaterialTheme.shapes.extraLarge,
        contentPadding = PaddingValues(0.dp),
        colors = pillButtonColors(containerColor, contentColor),
        elevation = null,
    ) {
        // Fill the whole button, not just the content: the bar forces a 48dp
        // height while the content row is ~42dp — a wrap-content Box here lets
        // the wave wash (matchParentSize below) shrink to the content and leave
        // a container-colored seam above/below it.
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (currentTrackTitle != null && clampedProgress > 0f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(MaterialTheme.shapes.extraLarge)
                        // Its own layer: the wave's per-frame redraw re-records only this path, not the pill's
                        // cover and text.
                        .graphicsLayer()
                        .drawWithContent {
                            drawContent()
                            val width = size.width
                            val height = size.height
                            val front = progressSmoother.frontAt(windowCovered.value, clampedProgress, isPlaying)
                            val progressX = width * front
                            val phase = waveHold.phase()
                            val amplitude = 4.dp.toPx() * waveHold.amplitude()
                            val waveSteps = 20

                            val path = Path().apply {
                                moveTo(0f, 0f)
                                lineTo(progressX, 0f)
                                for (index in 0..waveSteps) {
                                    val fraction = index.toFloat() / waveSteps
                                    val y = fraction * height
                                    val dx = sin(
                                        phase +
                                            fraction * 2f * Math.PI.toFloat(),
                                    ) * amplitude
                                    lineTo(progressX + dx, y)
                                }
                                lineTo(0f, height)
                                close()
                            }
                            drawPath(path, progressFillColor.copy(alpha = progressFillColor.alpha * (1f - keys)))
                        },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // No vertical padding: the row is centred in the pill and
                    // the 44dp centred bar has no height to spare for the two
                    // text lines at a large font scale. The keys keep their
                    // slot at the end, and the text runs right up to it: the
                    // keys' own inset is the only gap.
                    .padding(start = 10.dp, end = lerp(PillTextEnd, BarKeysEnd, keys) + keysSlot)
                    .graphicsLayer {
                        // push 0→1 carries the OLD track out left; after the
                        // swap it runs -1→0, the NEW track riding in from
                        // the right.
                        val p = push.value
                        translationX = -PillPushTravel.toPx() * p
                        alpha = 1f - 0.9f * kotlin.math.abs(p)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NowPlayingPillArtwork(
                    currentTrackId = shown.id,
                    currentTrackCoverArtUrl = shown.cover,
                    currentTrackTitle = shown.title,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f).wrapContentHeight(unbounded = true)) {
                    val titleText = shown.title ?: when {
                        connectionErrorMessage != null -> playbackUnavailable
                        else -> nothingPlaying
                    }
                    val artistText = shown.artist ?: connectionErrorMessage

                    val titleModifier = if (
                        shareText &&
                        sharedTransitionScope != null &&
                        animatedVisibilityScope != null &&
                        shown.title != null
                    ) {
                        val sharedContentConfig =
                            rememberActiveOnlySharedContentConfig(
                                animatedVisibilityScope = animatedVisibilityScope,
                            )
                        with(sharedTransitionScope) {
                            Modifier.sharedBounds(
                                sharedContentState = rememberSharedContentState(
                                    key = "np_title",
                                    config = sharedContentConfig,
                                ),
                                animatedVisibilityScope = rememberPillFlight(animatedVisibilityScope),
                                enter = PillTextHandOver.targetContentEnter,
                                exit = PillTextHandOver.initialContentExit,
                                boundsTransform = sharedBounds,
                                // The hero's twin: both scale, neither reflows (NowPlayingHeroTextResize).
                                resizeMode = NowPlayingHeroTextResize,
                            )
                        }
                    } else {
                        Modifier
                    }
                    val marqueeTitleModifier = if (shown.title != null) {
                        titleModifier.fadingMarquee(
                            iterations = Int.MAX_VALUE,
                            repeatDelayMillis = 2000,
                            initialDelayMillis = 1500,
                        )
                    } else {
                        titleModifier
                    }
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                        // A track title marquees; the idle / error status, which
                        // doesn't, ends in an ellipsis instead of a hard cut (a
                        // 369dp fold cover screen clipped "Nothing playir").
                        overflow = if (shown.title != null) TextOverflow.Clip else TextOverflow.Ellipsis,
                        modifier = marqueeTitleModifier,
                    )

                    val artistModifier = if (
                        shareText &&
                        sharedTransitionScope != null &&
                        animatedVisibilityScope != null &&
                        shown.artist != null
                    ) {
                        val sharedContentConfig =
                            rememberActiveOnlySharedContentConfig(
                                animatedVisibilityScope = animatedVisibilityScope,
                            )
                        with(sharedTransitionScope) {
                            Modifier.sharedBounds(
                                sharedContentState = rememberSharedContentState(
                                    key = "np_artist",
                                    config = sharedContentConfig,
                                ),
                                animatedVisibilityScope = rememberPillFlight(animatedVisibilityScope),
                                enter = PillTextHandOver.targetContentEnter,
                                exit = PillTextHandOver.initialContentExit,
                                boundsTransform = sharedBounds,
                                // The hero's twin: both scale, neither reflows (NowPlayingHeroTextResize).
                                resizeMode = NowPlayingHeroTextResize,
                            )
                        }
                    } else {
                        Modifier
                    }
                    val marqueeArtistModifier = if (shown.artist != null) {
                        artistModifier.fadingMarquee(
                            iterations = Int.MAX_VALUE,
                            repeatDelayMillis = 2000,
                            initialDelayMillis = 2500,
                        )
                    } else {
                        artistModifier
                    }
                    if (!artistText.isNullOrBlank()) {
                        Text(
                            text = artistText,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.72f),
                            maxLines = 1,
                            softWrap = false,
                            overflow = if (shown.artist != null) TextOverflow.Clip else TextOverflow.Ellipsis,
                            modifier = marqueeArtistModifier,
                        )
                    }
                }
            }
            if (keys > 0f && transport != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = BarKeysEnd)
                        .width(keysSlot)
                        .fillMaxHeight()
                        .clipToBounds()
                        .graphicsLayer { alpha = keys },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    BarTransportKeys(
                        transport = transport,
                        isPlaying = isPlaying,
                        contentColor = contentColor,
                        modifier = Modifier
                            .wrapContentWidth(Alignment.End, unbounded = true)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

/** The keys' end air inside the pill, and the text's when no keys show. */
internal val BarKeysEnd = 4.dp
private val PillTextEnd = 10.dp

/**
 * The same pill turned upright for the edge-split capsule
 * (ShellChromeForm.EdgeSplit, 断点交接 §2.2): 52 × (capsule − 12), 26dp
 * corners. The progress wash rises from the bottom behind the same sine edge
 * (turned 90°), the 34dp cover sits at the bottom (9dp inset) and title /
 * artist read bottom-to-top above it, ellipsized when they don't fit.
 *
 * Only the cover keeps its shared element: sideways text has no bounds worth
 * morphing, and the cover is the anchor Now Playing rises from and settles to.
 * [enabled] as on [NowPlayingPill].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingPillVertical(
    currentTrackId: String?,
    currentTrackTitle: String?,
    currentTrackArtist: String?,
    currentTrackCoverArtUrl: String?,
    connectionErrorMessage: String?,
    playbackProgress: Float,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    val haptics = rememberYoinHaptics()
    val playbackUnavailable = stringResource(R.string.cmp_pill_vertical_playback_unavailable)
    val nothingPlaying = stringResource(R.string.cmp_pill_vertical_nothing_playing)
    val openPlayer = stringResource(R.string.cmp_pill_tap_open)
    val songOptions = stringResource(R.string.np_cd_cover_menu)
    val longPress = onLongClick?.takeIf { enabled && currentTrackId != null }
    val latestLongPress by rememberUpdatedState(longPress)
    val trackPresence by animateFloatAsState(
        targetValue = if (currentTrackTitle != null) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "verticalPillTrackPresence",
    )
    val colors = MaterialTheme.colorScheme
    val containerColor = lerp(colors.surfaceContainerHighest, colors.primaryContainer, trackPresence)
    val contentColor = lerp(colors.onSurfaceVariant, colors.onPrimaryContainer, trackPresence)
    val progressFillColor = colors.primary.copy(alpha = 0.25f)
    val wave = rememberPlaybackWave(isPlaying)
    val waveHold = rememberCoveredWaveHold(wave)
    val windowCovered = LocalWindowCovered.current
    val progressSmoother = LocalPlaybackProgressSmoother.current
    val clampedProgress = playbackProgress.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(VerticalPillCornerRadius)

    // Track-change push, upright: the old song leaves upward, the next rides
    // in from below — the same held-copy scheme as the horizontal pill.
    val push = remember { Animatable(0f) }
    val pushInSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    var shown by remember {
        mutableStateOf(
            PillTrack(currentTrackId, currentTrackTitle, currentTrackArtist, currentTrackCoverArtUrl),
        )
    }
    LaunchedEffect(currentTrackId, currentTrackTitle, currentTrackArtist, currentTrackCoverArtUrl) {
        val next =
            PillTrack(currentTrackId, currentTrackTitle, currentTrackArtist, currentTrackCoverArtUrl)
        val previous = shown
        if (previous.id != null && next.id != null && previous.id != next.id) {
            if (push.value != 0f) push.snapTo(0f)
            push.animateTo(1f, tween(durationMillis = 90, easing = LinearEasing))
            shown = next
            push.snapTo(-1f)
            push.animateTo(0f, pushInSpec)
        } else {
            shown = next
        }
    }

    // No hover shadow; nothing around it answers a press, so it squeezes (YoinButtons.kt).
    val pressInteraction = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = {
            haptics.performContextClick()
            onClick()
        },
        modifier = modifier
            .pillLongPress(enabled = longPress != null, label = songOptions) {
                haptics.performLongPress()
                latestLongPress?.invoke()
            }
            .semantics {
                onClick(label = openPlayer) {
                    onClick()
                    true
                }
            }.handPointer(enabled = enabled)
            .pressSqueeze(pressInteraction),
        enabled = enabled,
        shape = shape,
        contentPadding = PaddingValues(0.dp),
        colors = pillButtonColors(containerColor, contentColor),
        elevation = null,
        interactionSource = pressInteraction,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (currentTrackTitle != null && clampedProgress > 0f) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(shape)
                        .graphicsLayer()
                        .drawWithContent {
                            drawContent()
                            val width = size.width
                            val height = size.height
                            val front = progressSmoother.frontAt(windowCovered.value, clampedProgress, isPlaying)
                            val progressY = height * (1f - front)
                            val phase = waveHold.phase()
                            val amplitude = 4.dp.toPx() * waveHold.amplitude()
                            val waveSteps = 12
                            val path = Path().apply {
                                moveTo(0f, height)
                                for (index in 0..waveSteps) {
                                    val fraction = index.toFloat() / waveSteps
                                    val dy = sin(
                                        phase + fraction * 2f * Math.PI.toFloat(),
                                    ) * amplitude
                                    lineTo(fraction * width, progressY + dy)
                                }
                                lineTo(width, height)
                                close()
                            }
                            drawPath(path, progressFillColor)
                        },
                )
            }

            val pushModifier = Modifier.graphicsLayer {
                val p = push.value
                translationY = -PillPushTravel.toPx() * p
                alpha = 1f - 0.9f * kotlin.math.abs(p)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 10.dp, bottom = VerticalPillTextBottom)
                    .then(pushModifier),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(modifier = Modifier.rotateBottomToTop()) {
                    Text(
                        text = shown.title ?: when {
                            connectionErrorMessage != null -> playbackUnavailable
                            else -> nothingPlaying
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                        // As the bar's pill: a track title scrolls (YOI-71); the idle / error status ends in "…".
                        overflow = if (shown.title != null) TextOverflow.Clip else TextOverflow.Ellipsis,
                        modifier = if (shown.title != null) {
                            Modifier.fadingMarquee(
                                iterations = Int.MAX_VALUE,
                                repeatDelayMillis = 2000,
                                initialDelayMillis = 1500,
                            )
                        } else {
                            Modifier
                        },
                    )
                    Text(
                        text = shown.artist ?: connectionErrorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        ),
                        color = contentColor.copy(alpha = 0.8f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = if (shown.artist != null) TextOverflow.Clip else TextOverflow.Ellipsis,
                        modifier = if (shown.artist != null) {
                            Modifier.fadingMarquee(
                                iterations = Int.MAX_VALUE,
                                repeatDelayMillis = 2000,
                                initialDelayMillis = 2500,
                            )
                        } else {
                            Modifier
                        },
                    )
                }
            }
            NowPlayingPillArtwork(
                currentTrackId = shown.id,
                currentTrackCoverArtUrl = shown.cover,
                currentTrackTitle = shown.title,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 9.dp)
                    .then(pushModifier),
            )
        }
    }
}

/** Both pills' colours, the same when disabled: a disabled pill is only fading out. */
@Composable
private fun pillButtonColors(container: Color, content: Color): ButtonColors =
    ButtonDefaults.filledTonalButtonColors(
        containerColor = container,
        contentColor = content,
        disabledContainerColor = container,
        disabledContentColor = content,
    )

/**
 * Lays its content out sideways, reading bottom-to-top: measured against the
 * parent's HEIGHT, placed rotated −90° about its centre.
 */
private fun Modifier.rotateBottomToTop(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints(
            minWidth = 0,
            maxWidth = constraints.maxHeight,
            minHeight = 0,
            maxHeight = constraints.maxWidth,
        ),
    )
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(
            x = (placeable.height - placeable.width) / 2,
            y = (placeable.width - placeable.height) / 2,
        ) {
            rotationZ = -90f
        }
    }
}

private val VerticalPillCornerRadius = 26.dp

/** Text stops above the cover: 9 inset + 34 cover + 10 air. */
private val VerticalPillTextBottom = 53.dp

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NowPlayingPillArtwork(
    currentTrackId: String?,
    currentTrackCoverArtUrl: String?,
    currentTrackTitle: String?,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
) {
    val baseModifier = modifier.size(34.dp)
    val sharedBounds = rememberPillBoundsTransform()
    val finalModifier = if (
        sharedTransitionScope != null &&
        animatedVisibilityScope != null &&
        currentTrackCoverArtUrl != null
    ) {
        val sharedContentConfig =
            rememberActiveOnlySharedContentConfig(animatedVisibilityScope = animatedVisibilityScope)
        with(sharedTransitionScope) {
            baseModifier.sharedBounds(
                sharedContentState = rememberSharedContentState(
                    key = nowPlayingCoverSharedKey(currentTrackId),
                    config = sharedContentConfig,
                ),
                animatedVisibilityScope = rememberPillFlight(animatedVisibilityScope),
                boundsTransform = sharedBounds,
            )
        }
    } else {
        baseModifier
    }

    // Fixed request size: Coil then answers a memory hit synchronously, so a
    // detail window's twin pill (same URL, same size → same cache key) paints
    // its cover on the first frame of the hand-off instead of blanking until a
    // layout-sized load returns. Larger than the 34dp slot because the pill
    // art is scaled up by the Now Playing shared-bounds rise.
    val requestSizePx = with(LocalDensity.current) { PillArtworkRequestSize.roundToPx() }
    val currentTrackDescription = stringResource(R.string.cmp_pill_cd_current_track)
    ExpressiveMediaArtwork(
        model = currentTrackCoverArtUrl,
        contentDescription = currentTrackTitle ?: currentTrackDescription,
        modifier = finalModifier,
        shape = YoinArtworkShapes.ThumbAnimated,
        fallbackIcon = YoinSymbols.MusicNote,
        tonalElevation = 1.dp,
        shadowElevation = 0.dp,
        requestSizePx = requestSizePx,
    )
}

/** The pill's held copy of the track props — swapped mid-push. */
private data class PillTrack(
    val id: String?,
    val title: String?,
    val artist: String?,
    val cover: String?,
)

/** Decode size of the pill cover; shared by the shell and detail twins. */
private val PillArtworkRequestSize = 96.dp

/** Horizontal travel of the track-change push. */
private val PillPushTravel = 30.dp

@androidx.compose.ui.tooling.preview.Preview(name = "Upright pill", widthDp = 64, heightDp = 160, showBackground = true)
@Composable
private fun NowPlayingPillVerticalPreview() {
    com.gpo.yoin.ui.theme.YoinTheme {
        NowPlayingPillVertical(
            currentTrackId = "1",
            currentTrackTitle = "RUNNING TO YOU",
            currentTrackArtist = "Blusher",
            currentTrackCoverArtUrl = null,
            connectionErrorMessage = null,
            playbackProgress = 0.4f,
            isPlaying = true,
            onClick = {},
            modifier = Modifier
                .padding(6.dp)
                .size(width = 52.dp, height = 142.dp),
        )
    }
}

/**
 * The pill's long-press (owner 2026-11-03: the playing song's menu, as Apple
 * Music's mini player). The pill is a Button, which takes no long click, so
 * this watches the press on the Initial pass, ahead of the button: held past
 * the long-press timeout without moving, [action] runs and the rest of
 * the gesture is consumed, so the button cancels its press and never clicks.
 * A tap or a drag is left alone. Null: no long-press, nothing added.
 */
private fun Modifier.pillLongPress(enabled: Boolean, label: String, action: () -> Unit): Modifier {
    if (!enabled) return this
    return this
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                        if (!change.pressed || change.isConsumed) return@withTimeoutOrNull true
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            return@withTimeoutOrNull true
                        }
                    }
                }
                if (released != null) return@awaitEachGesture
                action()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
        .semantics {
            onLongClick(label = label) {
                action()
                true
            }
        }
}

/**
 * The front to draw this frame: between ticks it keeps moving at the song's rate (see
 * [PlaybackProgressSmoother]). Read in draw only; the wave already redraws while playing.
 * A covered window draws its held tick and must not re-anchor the shared front.
 */
private fun PlaybackProgressSmoother?.frontAt(covered: Boolean, progress: Float, isPlaying: Boolean): Float =
    if (this == null || covered) progress else displayed(progress, isPlaying, System.nanoTime())
