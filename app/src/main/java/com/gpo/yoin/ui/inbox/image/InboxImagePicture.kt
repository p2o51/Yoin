@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Dimension
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.ui.component.pagePieceFace
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxImageUi
import com.gpo.yoin.ui.inbox.imageName
import com.gpo.yoin.ui.inbox.printMemoryKey
import com.gpo.yoin.ui.inbox.rememberInboxColor
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A song's name on the picture: [boxes] of the marker's strokes, the picture's px. */
@Immutable
internal class NameMark(val key: String, val boxes: List<Rect>)

@Composable
internal fun rememberMarks(state: InboxImageScreenState): List<NameMark> = remember(state.lines, state.songs) {
    state.songs.mapNotNull { song ->
        val spans = nameSpans(state.lines, song.lines, song.readTitle, song.readArtist)
        NameMark(song.key, spans.map { markBox(state.lines[it.line], it) }).takeIf { spans.isNotEmpty() }
    }
}

/**
 * The picture in its window: dragged up and down, its songs' names marked in their covers' colours. A tap on a name is
 * 换一首; elsewhere it gives the picture all the room ([onBig], where it was tapped as a share of its height). While
 * words are picked they are what is tapped, or slid across.
 */
@Composable
internal fun BoxScope.ImagePicture(
    state: InboxImageScreenState,
    plan: ImagePlan,
    live: LivePlan,
    marks: List<NameMark>,
    spots: List<WordSpot>,
    big: Boolean,
    onSwap: (String) -> Unit,
    onBig: (Float) -> Unit,
    onPick: (Set<Int>, Boolean) -> Unit,
) {
    val path = state.filePath ?: return
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val springs = rememberInboxSprings()
    val density = LocalDensity.current
    val decay = rememberSplineBasedDecay<Float>()
    val planNow by rememberUpdatedState(plan)
    val stateNow by rememberUpdatedState(state)
    val marksNow by rememberUpdatedState(marks)
    val spotsNow by rememberUpdatedState(spots)
    val image = stateNow.run { InboxImageUi(path, width, height, screenshot, appName, reading) }
    val name = imageName(image)
    val said = statusOf(state)?.let { stringResource(it) }
    val grow = stringResource(if (big) R.string.inbox_image_shrink else R.string.inbox_image_enlarge)
    val scrolls = plan.imageHeight > plan.pictureHeight + 1f
    // Where the finger has it, before it holds back past an end.
    var held by remember { mutableFloatStateOf(0f) }

    /** Under ([x], [y]) of the picture, its own px. */
    fun onImage(at: Offset): Offset {
        val scale = planNow.pictureWidth * density.density / stateNow.width.coerceAtLeast(1)
        return at / scale
    }
    val reach = with(density) { 10.dp.toPx() } / (plan.pictureWidth * density.density / state.width.coerceAtLeast(1))
    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.left.value }, { live.top.value }, { live.width.value }, { live.height.value })
            .clip(PictureShape)
            .background(scheme.surfaceContainerHigh)
            .semantics {
                contentDescription = name
                if (said != null) stateDescription = said
                liveRegion = LiveRegionMode.Polite
                if (plan.grows && state.mode == ImageMode.Songs && !state.busy) {
                    onClick(grow) {
                        onBig(.5f)
                        true
                    }
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll) continue
                        val by = event.changes.first().scrollDelta.y * WheelStep
                        val least = minOf(0f, planNow.pictureHeight - planNow.imageHeight)
                        scope.launch { live.pan.snapTo((live.pan.value - by).coerceIn(least, 0f)) }
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .draggable(
                orientation = Orientation.Vertical,
                enabled = scrolls,
                state = rememberDraggableState { delta ->
                    held += delta / density.density
                    val least = planNow.pictureHeight - planNow.imageHeight
                    val to = when {
                        held > 0f -> held * HoldBack
                        held < least -> least + (held - least) * HoldBack
                        else -> held
                    }
                    scope.launch { live.pan.snapTo(to) }
                },
                onDragStarted = { held = live.pan.value },
                onDragStopped = { velocity ->
                    scope.launch { live.pan.letGo(velocity / density.density, planNow.pictureHeight - planNow.imageHeight, decay, springs.place) }
                },
            ),
    ) {
        Box(
            Modifier
                .layout { measurable, window ->
                    val w = live.width.value
                    val placeable = measurable.measure(
                        Constraints.fixed(w.dp.roundToPx().coerceAtLeast(1), (w * plan.imageHeight / plan.pictureWidth.coerceAtLeast(1f)).dp.roundToPx().coerceAtLeast(1)),
                    )
                    // No larger than its window, or it would be put over the middle of it.
                    layout(window.constrainWidth(placeable.width), window.constrainHeight(placeable.height)) {
                        placeable.place(0, live.pan.value.dp.roundToPx())
                    }
                }
                .pagePieceFace(PictureCorner)
                .pointerInput(Unit) {
                    detectTapGestures { at ->
                        val now = stateNow
                        val on = onImage(at)
                        when {
                            now.busy -> Unit
                            now.mode == ImageMode.Words -> wordAt(spotsNow, on.x, on.y, reach)?.let { word ->
                                haptics.performTick()
                                onPick(setOf(word.index), word.index !in now.words?.picked.orEmpty())
                            }
                            now.mode == ImageMode.Songs -> {
                                val name = marksNow.firstOrNull { mark -> mark.boxes.any { distance(it, on.x, on.y) <= reach / 2 } }
                                if (name != null) {
                                    haptics.performClick()
                                    onSwap(name.key)
                                } else if (planNow.grows) {
                                    haptics.performClick()
                                    onBig(at.y / size.height)
                                }
                            }
                        }
                    }
                }
                .pointerInput(state.mode) {
                    if (state.mode != ImageMode.Words) return@pointerInput
                    detectTileSlide(
                        tileAt = { at -> onImage(at).let { wordAt(spotsNow, it.x, it.y, reach)?.index } },
                        isPicked = { it in stateNow.words?.picked.orEmpty() },
                        onRange = { from, to, adding ->
                            haptics.performTick()
                            onPick(WordTiles.range(from, to), adding)
                        },
                    )
                },
        ) {
            val context = LocalPlatformContext.current
            val px = with(density) { plan.pictureWidth.dp.roundToPx() }
            // Read once as large as it is first shown, and again only if it is shown larger.
            val most = remember { intArrayOf(0) }
            if (px > most[0]) most[0] = px
            val request = remember(path, most[0]) {
                // Opened, the page grows out of its print: until the picture is read the wall's smaller one stands here,
                // not an empty box for the print to fade into.
                ImageRequest.Builder(context)
                    .data(File(path))
                    .size(coil3.size.Size(Dimension(most[0].coerceAtLeast(1)), Dimension.Undefined))
                    .placeholderMemoryCacheKey(printMemoryKey(path))
                    .build()
            }
            AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.matchParentSize())
            if (state.width > 0) {
                if (state.busy) ReadingLight(state, live)
                val marked = remember { mutableStateMapOf<String, Boolean>() }
                state.songs.filter { it.playable }.forEachIndexed { i, song ->
                    val mark = marks.firstOrNull { it.key == song.key } ?: return@forEachIndexed
                    key(song.key) {
                        SongMark(
                            song = song,
                            mark = mark,
                            width = state.width,
                            shown = state.mode != ImageMode.Words || state.words?.target == song.key,
                            playing = state.nowKey == song.key && state.mode == ImageMode.Songs,
                            // One after the other, as the page opens; one marked since comes at once.
                            wait = if (marked[song.key] == true) 0L else FirstMarkMs + i * NextMarkMs,
                            onMarked = { marked[song.key] = true },
                        )
                    }
                }
                WordsOn(state, spots, onPick)
            }
        }
    }
}

/** Let go: it runs on and stops at an end; past one it comes back. */
private suspend fun Animatable<Float, *>.letGo(velocity: Float, least: Float, decay: DecayAnimationSpec<Float>, back: FiniteAnimationSpec<Float>) {
    if (value > 0f || value < least) {
        animateTo(value.coerceIn(minOf(least, 0f), 0f), back)
        return
    }
    updateBounds(least, 0f)
    try {
        @Suppress("UNCHECKED_CAST")
        (this as Animatable<Float, androidx.compose.animation.core.AnimationVector1D>).animateDecay(velocity, decay)
    } finally {
        updateBounds(null, null)
    }
}

/** What there is to know of a picture no song was found in, for whoever can't see it. */
private fun statusOf(state: InboxImageScreenState): Int? = when (state.reading) {
    InboxImageReading.Reading -> R.string.inbox_image_reading
    InboxImageReading.Looking -> R.string.inbox_image_looking
    InboxImageReading.Downloading -> R.string.inbox_image_downloading
    InboxImageReading.NoText -> R.string.inbox_image_no_text_body
    InboxImageReading.NotRead -> R.string.inbox_image_not_read
    InboxImageReading.Unreached -> R.string.inbox_image_unlooked
    InboxImageReading.Done -> R.string.inbox_image_none_body
}.takeIf { state.songs.none { it.playable } }

/** A song's name, as if a marker in its cover's colour had gone over it; fuller while it plays, a line under it while it is to be checked. */
@Composable
private fun BoxScope.SongMark(song: ImageSongUi, mark: NameMark, width: Int, shown: Boolean, playing: Boolean, wait: Long, onMarked: () -> Unit) {
    val springs = rememberInboxSprings()
    val color = rememberInboxColor(song.coverUrl, InboxKind.Song, song.title)
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(shown) {
        if (shown && wait > 0L && !springs.reduced) delay(wait)
        drawn.animateTo(if (shown) 1f else 0f, if (shown) springs.place else springs.close)
        onMarked()
    }
    val full = animateFloatAsState(if (playing) 1f else 0f, springs.fade, label = "inboxImageMark")
    val sure = animateFloatAsState(if (song.state == ImageSongState.Found) 1f else 0f, springs.close, label = "inboxImageSure")
    Spacer(
        Modifier.matchParentSize().drawBehind {
            val v = drawn.value
            if (v <= 0f) return@drawBehind
            val scale = size.width / width
            val on = sure.value.coerceIn(0f, 1f)
            val there = step(0f, .1f, v)
            val now = full.value.coerceIn(0f, 1f)
            for (box in mark.boxes) {
                val whole = box.height * scale
                val line = LineUnder.toPx()
                val high = line + (whole - line) * on
                fun stroke(color: Color, alpha: Float, blend: BlendMode) = drawRoundRect(
                    color = color,
                    topLeft = Offset(box.left * scale, box.bottom * scale - high),
                    size = Size(box.width * scale * v, high),
                    cornerRadius = CornerRadius(minOf(high / 2, whole * .27f)),
                    alpha = alpha * there,
                    blendMode = blend,
                )
                stroke(color, Underlined * (1f - on), BlendMode.SrcOver)
                // Ink on paper: the words stay as dark as they are; on a dark screenshot it is light that is added.
                stroke(color, lerp(Marked, MarkedPlaying, now) * on, BlendMode.Multiply)
                stroke(color, lerp(Lit, LitPlaying, now) * on, BlendMode.Screen)
            }
        },
    )
}

/** The words, to be picked: each a place of its own for TalkBack, drawn together. */
@Composable
private fun BoxScope.WordsOn(state: InboxImageScreenState, spots: List<WordSpot>, onPick: (Set<Int>, Boolean) -> Unit) {
    val springs = rememberInboxSprings()
    val there = remember { Animatable(0f) }
    LaunchedEffect(spots.isEmpty()) { there.animateTo(if (spots.isEmpty()) 0f else 1f, springs.close) }
    if (spots.isEmpty()) return
    val picked = state.words?.picked.orEmpty()
    val glow = remember(spots) { mutableStateMapOf<Int, Animatable<Float, *>>() }
    LaunchedEffect(spots, picked) {
        for (i in picked + glow.keys) {
            val on = if (i in picked) 1f else 0f
            val value = glow.getOrPut(i) { Animatable(0f) }
            if (value.targetValue != on) launch { value.animateTo(on, springs.close) }
        }
    }
    val color = MaterialTheme.colorScheme.onPicture
    Canvas(Modifier.matchParentSize()) {
        val scale = size.width / state.width
        for (spot in spots) {
            val on = glow[spot.index]?.value?.coerceIn(0f, 1f) ?: 0f
            chip(spot, scale, color, (WordAlpha + (PickedAlpha - WordAlpha) * on) * there.value.coerceIn(0f, 1f))
        }
    }
    Layout(
        modifier = Modifier.matchParentSize(),
        content = {
            spots.forEach { spot ->
                val on = spot.index in picked
                Spacer(
                    Modifier.semantics {
                        contentDescription = spot.text
                        role = Role.Checkbox
                        toggleableState = ToggleableState(on)
                        onClick {
                            onPick(setOf(spot.index), !on)
                            true
                        }
                    },
                )
            }
        },
    ) { measurables, constraints ->
        val scale = constraints.maxWidth.toFloat() / state.width
        val places = measurables.mapIndexed { i, m ->
            val box = spots[i].box
            m.measure(Constraints.fixed((box.width * scale).roundToInt().coerceAtLeast(0), (box.height * scale).roundToInt().coerceAtLeast(0)))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            places.forEachIndexed { i, p -> p.place((spots[i].box.left * scale).roundToInt(), (spots[i].box.top * scale).roundToInt()) }
        }
    }
}

private fun DrawScope.chip(spot: WordSpot, scale: Float, color: Color, alpha: Float) {
    if (alpha <= .004f) return
    // As the marker's: ink on a light picture, light on a dark one.
    for (blend in arrayOf(BlendMode.Multiply, BlendMode.Screen)) {
        drawRoundRect(
            color = color,
            topLeft = Offset(spot.box.left * scale, spot.box.top * scale),
            size = Size(spot.box.width * scale, spot.box.height * scale),
            cornerRadius = CornerRadius(spot.corner * scale),
            alpha = if (blend == BlendMode.Screen) alpha * ChipLit else alpha,
            blendMode = blend,
        )
    }
}

/** The primary as it is on a light page: a picture is as light or dark as it is, whatever the theme. */
private val ColorScheme.onPicture: Color
    get() = if (surface.luminance() < .5f) inversePrimary else primary

/** While it is read a light goes down over it; the words, once they are known, light up as it passes. */
@Composable
private fun BoxScope.ReadingLight(state: InboxImageScreenState, live: LivePlan) {
    val springs = rememberInboxSprings()
    if (springs.reduced) return
    val color = MaterialTheme.colorScheme.onPicture
    var at by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withInfiniteAnimationFrameNanos { it }
        while (true) withInfiniteAnimationFrameNanos { at = ((it - start) / 1e9f * LightSpeed) % LightRound }
    }
    val words = remember(state.lines) {
        if (state.lines.isEmpty()) emptyList() else wordSpots(state.lines, WordTiles.words(state.text.orEmpty()))
    }
    Canvas(Modifier.matchParentSize()) {
        val y = (at * (live.height.value + 60f) - live.pan.value - 30f).dp.toPx()
        val reach = LightReach.dp.toPx()
        if (words.isEmpty()) {
            drawRect(
                brush = Brush.verticalGradient(listOf(color.copy(alpha = 0f), color.copy(alpha = .26f), color.copy(alpha = 0f)), y - reach, y + reach),
                topLeft = Offset(0f, y - reach),
                size = Size(size.width, 2 * reach),
            )
            return@Canvas
        }
        val scale = size.width / state.width
        for (spot in words) chip(spot, scale, color, PickedAlpha * (1f - abs(spot.box.center.y * scale - y) / reach).coerceAtLeast(0f))
    }
}

private val PictureCorner = 32.dp
private val PictureShape = RoundedCornerShape(PictureCorner)
private const val HoldBack = .2f
private const val WheelStep = 48f
private const val Marked = .42f
private const val MarkedPlaying = .85f
private const val Lit = .26f
private const val LitPlaying = .32f
private const val Underlined = .9f
private val LineUnder = 3.dp
private const val WordAlpha = .16f
private const val PickedAlpha = .5f
private const val ChipLit = .6f
private const val FirstMarkMs = 300L
private const val NextMarkMs = 60L

/** The light's way down in a second, a round being a little more than one way. */
private const val LightSpeed = 1.05f
private const val LightRound = 1.3f
private const val LightReach = 46f
