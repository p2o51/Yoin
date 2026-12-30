@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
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
import coil3.PlatformContext
import coil3.SingletonImageLoader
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
import com.gpo.yoin.ui.theme.YoinMotion
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A song's name on the picture: [boxes] of the marker's strokes, the picture's px. */
@Immutable
internal class NameMark(val key: String, val boxes: List<TiltedBox>)

@Composable
private fun rememberMarks(picture: ImagePictureUi, songs: List<ImageSongUi>): List<NameMark> = remember(picture.lines, songs) {
    songs.mapNotNull { song ->
        val spans = song.places[picture.id]?.let { spansOf(picture.lines, it) }.orEmpty()
        NameMark(song.key, spans.map { TiltedBox(markBox(picture.lines[it.line], it), tiltOf(picture.lines[it.line])) }).takeIf { spans.isNotEmpty() }
    }
}

/** How much larger than its window two fingers can make it. */
private const val ZoomMost = 5f

/** Where two fingers have the picture, before it holds back past an end. */
private class Pinch(var zoom: Float, var x: Float, var y: Float)

/**
 * A picture in its window: dragged up and down, two fingers make it larger, its songs' names marked in their covers'
 * colours. A tap on a name puts that song right; elsewhere it gives the picture all the room ([onBig], where it was tapped
 * as a share of its height). While words are chosen they are what is tapped, or slid across. [turned]: how far it is from
 * being the one in view, in pictures; [current]: it is.
 */
@Composable
internal fun BoxScope.ImagePicture(
    state: InboxImageScreenState,
    slot: ImagePictureSlot,
    current: Boolean,
    face: Boolean,
    plan: ImagePlan,
    live: LivePlan,
    space: ImageSpace,
    turned: () -> Float,
    fades: Boolean,
    ringed: Boolean,
    big: Boolean,
    looked: Float,
    onTurn: (Int) -> Unit,
    onSwap: (String) -> Unit,
    onBig: (Float) -> Unit,
    onPick: (Set<Int>, Boolean) -> Unit,
) {
    val picture = state.pictures.firstOrNull { it.id == slot.picture.id } ?: slot.picture
    val path = picture.filePath
    val own = slot.live
    val frame = remember(plan, picture.ratio) { plan.frame(picture.ratio) }
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val springs = rememberInboxSprings()
    val density = LocalDensity.current
    val decay = rememberSplineBasedDecay<Float>()
    val words = state.words?.let { if (current) ImagePicks(it.tiles, it.picked) else it.beside[picture.id] ?: ImagePicks() }
    val marks = rememberMarks(picture, state.songs)
    val spots = remember(picture.lines, words?.tiles) { words?.let { wordSpots(picture.lines, it.tiles) }.orEmpty() }
    // One that comes in from the side is as it was left: its marks don't draw themselves anew.
    val asLeft = remember { slot.seen.also { slot.seen = true } }
    FrameWay(state, picture, own, frame, space, marks, looked.takeIf { big && current && it >= 0f }, current)
    val frameNow by rememberUpdatedState(frame)
    val pictureNow by rememberUpdatedState(picture)
    val stateNow by rememberUpdatedState(state)
    val marksNow by rememberUpdatedState(marks)
    val spotsNow by rememberUpdatedState(spots)
    val pickedNow by rememberUpdatedState(words?.picked.orEmpty())
    val grows = plan.grows(picture.ratio)
    val growsNow by rememberUpdatedState(grows)
    val name = imageName(picture.run { InboxImageUi(path, width, height, screenshot, appName, reading) })
    val place = if (state.pictures.size > 1) stringResource(R.string.inbox_image_place, state.at + 1, state.pictures.size) else null
    val said = listOfNotNull(place, statusOf(state, picture)?.let { stringResource(it) }).joinToString(", ")
    val grow = stringResource(if (big) R.string.inbox_image_shrink else R.string.inbox_image_enlarge)
    val next = stringResource(R.string.inbox_image_next)
    val previous = stringResource(R.string.inbox_image_previous)
    val zoomed by remember { derivedStateOf { own.zoom.value > 1.01f } }
    val scrolls = zoomed || frame.imageHeight > frame.height + 1f
    // Where the finger has it, before it holds back past an end.
    var held by remember { mutableFloatStateOf(0f) }

    /** Under ([x], [y]) of the picture, its own px. */
    fun onImage(at: Offset): Offset {
        val scale = frameNow.width * density.density / pictureNow.width.coerceAtLeast(1)
        return at / scale
    }
    val reach = with(density) { 10.dp.toPx() } / (frame.width * density.density / picture.width.coerceAtLeast(1))
    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.middle.value - own.width.value / 2 }, { (live.height.value - own.height.value) / 2 }, { own.width.value }, { own.height.value })
            .graphicsLayer {
                val v = slot.shown.value
                val away = turned()
                translationX = (away * plan.step).dp.toPx()
                val s = lerp(.86f, 1f, v)
                scaleX = s
                scaleY = s
                // Where the page is wider than the picture, the one beside it is let go rather than cut off.
                alpha = step(0f, .8f, v) * if (fades) 1f - step(.2f, 1f, abs(away)) else 1f
            }
            .clip(PictureShape)
            .background(scheme.surfaceContainerHigh)
            .then(if (ringed) Modifier.border(FocusRing, scheme.primary, PictureShape) else Modifier)
            .then(
                if (!current) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    Modifier.semantics {
                        contentDescription = name
                        if (said.isNotEmpty()) stateDescription = said
                        liveRegion = LiveRegionMode.Polite
                        if (place != null) {
                            customActions = listOfNotNull(
                                CustomAccessibilityAction(next) { onTurn(state.at + 1).let { true } }.takeIf { state.at < state.pictures.lastIndex },
                                CustomAccessibilityAction(previous) { onTurn(state.at - 1).let { true } }.takeIf { state.at > 0 },
                            )
                        }
                        if (grows && state.mode == ImageMode.Songs && !state.busy) {
                            onClick(grow) {
                                onBig(.5f)
                                true
                            }
                        }
                    }
                },
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll) continue
                        val delta = event.changes.first().scrollDelta
                        if (abs(delta.x) > abs(delta.y)) continue
                        val by = delta.y * WheelStep
                        val least = minOf(0f, own.leastPan(frameNow))
                        scope.launch { own.pan.snapTo((own.pan.value - by).coerceIn(least, 0f)) }
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .pointerInput(Unit) {
                var pinch: Pinch? = null
                detectPinch(
                    onPinch = { at, moved, by ->
                        val d = density.density
                        val now = pinch ?: Pinch(own.zoom.value, own.shift.value, own.pan.value).also { pinch = it }
                        val zoom = (now.zoom * by).coerceIn(1f, ZoomMost)
                        // What is between the fingers stays there.
                        now.x = at.x / d - (at.x / d - now.x) * zoom / now.zoom + moved.x / d
                        now.y = at.y / d - (at.y / d - now.y) * zoom / now.zoom + moved.y / d
                        now.zoom = zoom
                        val x = now.x.coerceIn(minOf(0f, frameNow.width * (1f - zoom)), 0f)
                        val y = now.y.coerceIn(minOf(0f, frameNow.height - frameNow.imageHeight * zoom), 0f)
                        scope.launch {
                            own.zoom.snapTo(zoom)
                            own.shift.snapTo(x)
                            own.pan.snapTo(y)
                        }
                    },
                    onEnd = { pinch = null },
                )
            }
            .draggable(
                orientation = Orientation.Vertical,
                enabled = scrolls,
                state = rememberDraggableState { delta ->
                    held += delta / density.density
                    val least = own.leastPan(frameNow)
                    val to = when {
                        held > 0f -> held * HoldBack
                        held < least -> least + (held - least) * HoldBack
                        else -> held
                    }
                    scope.launch { own.pan.snapTo(to) }
                },
                onDragStarted = { held = own.pan.value },
                onDragStopped = { velocity ->
                    scope.launch { own.pan.letGo(velocity / density.density, own.leastPan(frameNow), decay, springs.place) }
                },
            ),
    ) {
        Box(
            Modifier
                .layout { measurable, window ->
                    val w = own.width.value
                    val placeable = measurable.measure(
                        Constraints.fixed(w.dp.roundToPx().coerceAtLeast(1), (w * frame.imageHeight / frame.width.coerceAtLeast(1f)).dp.roundToPx().coerceAtLeast(1)),
                    )
                    // No larger than its window, or it would be put over the middle of it.
                    layout(window.constrainWidth(placeable.width), window.constrainHeight(placeable.height)) {
                        placeable.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = own.zoom.value
                            scaleY = scaleX
                            translationX = own.shift.value.dp.toPx()
                            translationY = own.pan.value.dp.roundToPx().toFloat()
                        }
                    }
                }
                .then(if (face) Modifier.pagePieceFace(PictureCorner) else Modifier)
                .pointerInput(Unit) {
                    detectTapGestures { at ->
                        val now = stateNow
                        val on = onImage(at)
                        when {
                            now.busy -> Unit
                            now.words != null -> wordAt(spotsNow, on.x, on.y, reach)?.let { word ->
                                haptics.performTick()
                                onPick(setOf(word.index), word.index !in pickedNow)
                            }
                            now.mode == ImageMode.Songs -> {
                                val name = marksNow.firstOrNull { mark -> mark.boxes.any { distance(it, on.x, on.y) <= reach / 2 } }
                                if (name != null) {
                                    haptics.performClick()
                                    onSwap(name.key)
                                } else if (growsNow) {
                                    haptics.performClick()
                                    onBig(at.y / size.height)
                                }
                            }
                        }
                    }
                }
                .pointerInput(state.words != null) {
                    if (stateNow.words == null) return@pointerInput
                    detectTileSlide(
                        tileAt = { at -> onImage(at).let { wordAt(spotsNow, it.x, it.y, reach)?.index } },
                        isPicked = { it in pickedNow },
                        onRange = { from, to, adding ->
                            haptics.performTick()
                            onPick(WordTiles.range(from, to), adding)
                        },
                    )
                },
        ) {
            val context = LocalPlatformContext.current
            val px = with(density) { frame.width.dp.roundToPx() }
            // Read once as large as it is first shown, and again only if it is shown larger, or made larger by hand.
            val most = remember { intArrayOf(0, 0) }
            val wanted = if (zoomed) minOf(px * ZoomRead, maxOf(px, picture.width)) else px
            if (wanted > most[0]) {
                most[1] = most[0]
                most[0] = wanted
            }
            // Opened, the page grows out of its print: until the picture is read the wall's smaller one stands here, not an
            // empty box for the print to fade into. The larger one waits behind the one that is there.
            val request = remember(path, most[0]) {
                shownRequest(context, path, most[0], if (most[1] == 0) printMemoryKey(path) else shownKey(path, most[1]))
            }
            AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.matchParentSize())
            if (picture.width > 0) {
                if (picture.reading.working) ReadingLight(picture, own)
                val marked = remember { mutableStateMapOf<String, Boolean>().apply { if (asLeft) marks.forEach { put(it.key, true) } } }
                state.songs.forEachIndexed { i, song ->
                    val mark = marks.firstOrNull { it.key == song.key } ?: return@forEachIndexed
                    key(song.key) {
                        SongMark(
                            song = song,
                            mark = mark,
                            width = picture.width,
                            drawn = asLeft && marked[song.key] == true,
                            // Put right, a song's own words are what is lit; while more are chosen, those on the list keep theirs.
                            shown = state.mode != ImageMode.Fix,
                            playing = state.nowKey == song.key && state.mode != ImageMode.Fix,
                            // One after the other, as the page opens; one marked since comes at once.
                            wait = if (marked[song.key] == true) 0L else FirstMarkMs + i * NextMarkMs,
                            onMarked = { marked[song.key] = true },
                        )
                    }
                }
                WordsOn(state, picture, words, spots, asLeft, onPick)
            }
        }
    }
}

/** Two fingers on the picture: where they are, how far they moved, how much further apart they are. One alone is left alone. */
private suspend fun PointerInputScope.detectPinch(onPinch: (at: Offset, moved: Offset, by: Float) -> Unit, onEnd: () -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    var pinched = false
    do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.changes.count { it.pressed } >= 2) {
            pinched = true
            onPinch(event.calculateCentroid(), event.calculatePan(), event.calculateZoom())
        }
        // Once it was two, the last finger to go neither drags nor taps.
        if (pinched) event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
    if (pinched) onEnd()
}

private fun shownKey(path: String, px: Int) = "$path@$px"

private fun shownRequest(context: PlatformContext, path: String, px: Int, until: String? = null): ImageRequest = ImageRequest.Builder(context)
    .data(File(path))
    .size(coil3.size.Size(Dimension(px.coerceAtLeast(1)), Dimension.Undefined))
    .memoryCacheKey(shownKey(path, px))
    .placeholderMemoryCacheKey(until)
    .build()

/** The pictures on either side of the one in view are read before they are wanted. */
@Composable
internal fun PicturesBeside(state: InboxImageScreenState, plan: ImagePlan) {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current
    LaunchedEffect(state.at, plan.fit, plan.pictureHeight, state.pictures.size) {
        for (picture in listOfNotNull(state.pictures.getOrNull(state.at + 1), state.pictures.getOrNull(state.at - 1))) {
            val px = with(density) { plan.frame(picture.ratio).width.dp.roundToPx() }
            SingletonImageLoader.get(context).enqueue(shownRequest(context, picture.filePath, px))
        }
    }
}

/** The picture on its way to its [frame], and up or down to what is to be seen of it ([looked]: there, a share of its height). */
@Composable
private fun FrameWay(state: InboxImageScreenState, picture: ImagePictureUi, own: LivePicture, frame: PictureFrame, space: ImageSpace, marks: List<NameMark>, looked: Float?, current: Boolean) {
    val springs = rememberInboxSprings()
    val zooms = state.words != null
    val scale = if (picture.width > 0) frame.width / picture.width else 1f
    val seen: List<Float>? = when {
        looked != null -> listOf(looked * frame.imageHeight)
        // Chosen by hand: the picture stays where the finger is.
        state.mode == ImageMode.Words -> null
        state.words != null -> marks.firstOrNull { it.key == state.words.target }?.boxes?.map { it.center.y * scale }
        else -> marks.filter { (state.nowKey == null || !state.playing || it.key == state.nowKey) }
            .flatMap { mark -> mark.boxes.map { it.center.y * scale } }
            .ifEmpty { marks.flatMap { mark -> mark.boxes.map { it.center.y * scale } }.ifEmpty { null } }
    }
    val before = remember { arrayOf<Any?>(space.copy(bottom = 0f), null) }
    LaunchedEffect(frame) {
        // Another window: it is there at once ([LivePlan]); and so is one that comes in from the side.
        val moved = before[0] != space.copy(bottom = 0f)
        before[0] = space.copy(bottom = 0f)
        if (moved || before[1] == null) {
            own.width.snapTo(frame.width)
            own.height.snapTo(frame.height)
        } else {
            launch { own.width.animateTo(frame.width, springs.place) }
            own.height.animateTo(frame.height, springs.place)
        }
    }
    LaunchedEffect(zooms, current) {
        if (zooms && current || own.zoom.value == 1f) return@LaunchedEffect
        launch { own.shift.animateTo(0f, springs.place) }
        own.zoom.animateTo(1f, springs.place)
    }
    LaunchedEffect(frame.height, frame.imageHeight, seen, zooms) {
        val to = panFor(frame, seen, own.pan.targetValue, if (zooms) own.zoom.value else 1f)
        if (before[1] != null) own.pan.animateTo(to, springs.place) else own.pan.snapTo(to)
        before[1] = true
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
private fun statusOf(state: InboxImageScreenState, picture: ImagePictureUi): Int? = when (picture.reading) {
    InboxImageReading.Reading -> R.string.inbox_image_reading
    InboxImageReading.Looking -> R.string.inbox_image_looking
    InboxImageReading.Downloading -> R.string.inbox_image_downloading
    InboxImageReading.NoText -> R.string.inbox_image_no_text_body
    InboxImageReading.NotRead -> R.string.inbox_image_not_read
    InboxImageReading.Unreached -> R.string.inbox_image_unlooked
    InboxImageReading.Done -> R.string.inbox_image_none_body
}.takeIf { state.found.none { picture.id in it.places } }

/** A song's name, as if a marker in its cover's colour had gone over it; fuller while it plays, a line under it while it isn't sure or not there. */
@Composable
private fun BoxScope.SongMark(song: ImageSongUi, mark: NameMark, width: Int, drawn: Boolean, shown: Boolean, playing: Boolean, wait: Long, onMarked: () -> Unit) {
    val springs = rememberInboxSprings()
    val cover = rememberInboxColor(song.coverUrl, InboxKind.Song, song.title)
    // Before there is a cover it keeps the colour its words were chosen in.
    val chosen = MaterialTheme.colorScheme.onPicture
    val color by animateColorAsState(if (song.coverUrl == null) chosen else cover, YoinMotion.effectsSpring(), label = "inboxImageMarkColor")
    val way = remember { Animatable(if (drawn && shown) 1f else 0f) }
    LaunchedEffect(shown) {
        if (shown && wait > 0L && !springs.reduced) delay(wait)
        way.animateTo(if (shown) 1f else 0f, if (shown) springs.place else springs.close)
        onMarked()
    }
    val full = animateFloatAsState(if (playing) 1f else 0f, springs.fade, label = "inboxImageMark")
    val sure = animateFloatAsState(if (song.found || song.state == ImageSongState.Looking) 1f else 0f, springs.close, label = "inboxImageSure")
    Spacer(
        Modifier.matchParentSize().drawBehind {
            val v = way.value
            if (v <= 0f) return@drawBehind
            val scale = size.width / width
            val on = sure.value.coerceIn(0f, 1f)
            val there = step(0f, .1f, v)
            val now = full.value.coerceIn(0f, 1f)
            for (place in mark.boxes) {
                val box = place.rect
                val whole = box.height * scale
                val line = LineUnder.toPx()
                val high = line + (whole - line) * on
                fun stroke(color: Color, alpha: Float, blend: BlendMode) = rotate(place.tilt, box.center * scale) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(box.left * scale, box.bottom * scale - high),
                        size = Size(box.width * scale * v, high),
                        cornerRadius = CornerRadius(minOf(high / 2, whole * .27f)),
                        alpha = alpha * there,
                        blendMode = blend,
                    )
                }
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
private fun BoxScope.WordsOn(
    state: InboxImageScreenState,
    picture: ImagePictureUi,
    words: ImagePicks?,
    shown: List<WordSpot>,
    /** They were there when it was turned away from. */
    asLeft: Boolean,
    onPick: (Set<Int>, Boolean) -> Unit,
) {
    val springs = rememberInboxSprings()
    val there = remember { Animatable(if (asLeft && shown.isNotEmpty()) 1f else 0f) }
    // On their way out they are still what they were.
    var held by remember { mutableStateOf(emptyList<WordSpot>()) }
    LaunchedEffect(shown) {
        if (shown.isNotEmpty()) held = shown
        there.animateTo(if (shown.isEmpty()) 0f else 1f, springs.close)
        if (shown.isEmpty()) held = emptyList()
    }
    val spots = shown.ifEmpty { held }
    if (spots.isEmpty()) return
    val picked = words?.picked.orEmpty()
    // The words of a song on the list have its mark.
    val covered = remember(picture.lines, state.songs, words?.tiles, state.mode) {
        val tiles = words?.tiles.orEmpty()
        if (state.mode != ImageMode.Words) emptySet() else tilesIn(picture.lines, tiles, state.songs.flatMap { song -> song.places[picture.id]?.let { spansOf(picture.lines, it) }.orEmpty() })
    }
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
        val scale = size.width / picture.width
        for (spot in spots) {
            val on = glow[spot.index]?.value?.coerceIn(0f, 1f) ?: 0f
            val rest = if (spot.index in covered) 0f else WordAlpha
            chip(spot, scale, color, (rest + (PickedAlpha - rest) * on) * there.value.coerceIn(0f, 1f))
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
        val scale = constraints.maxWidth.toFloat() / picture.width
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
        rotate(spot.tilt, spot.box.center * scale) {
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
}

/** The primary as it is on a light page: a picture is as light or dark as it is, whatever the theme. */
private val ColorScheme.onPicture: Color
    get() = if (surface.luminance() < .5f) inversePrimary else primary

/** While it is read a light goes down over it; the words, once they are known, light up as it passes. */
@Composable
private fun BoxScope.ReadingLight(picture: ImagePictureUi, own: LivePicture) {
    val springs = rememberInboxSprings()
    if (springs.reduced) return
    val color = MaterialTheme.colorScheme.onPicture
    var at by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withInfiniteAnimationFrameNanos { it }
        while (true) withInfiniteAnimationFrameNanos { at = ((it - start) / 1e9f * LightSpeed) % LightRound }
    }
    val words = remember(picture.lines) {
        if (picture.lines.isEmpty()) emptyList() else wordSpots(picture.lines, WordTiles.words(picture.text.orEmpty()))
    }
    Canvas(Modifier.matchParentSize()) {
        val y = (at * (own.height.value + 60f) - own.pan.value - 30f).dp.toPx()
        val reach = LightReach.dp.toPx()
        if (words.isEmpty()) {
            drawRect(
                brush = Brush.verticalGradient(listOf(color.copy(alpha = 0f), color.copy(alpha = .26f), color.copy(alpha = 0f)), y - reach, y + reach),
                topLeft = Offset(0f, y - reach),
                size = Size(size.width, 2 * reach),
            )
            return@Canvas
        }
        val scale = size.width / picture.width
        for (spot in words) chip(spot, scale, color, PickedAlpha * (1f - abs(spot.box.center.y * scale - y) / reach).coerceAtLeast(0f))
    }
}

private val PictureCorner = 32.dp
private val PictureShape = RoundedCornerShape(PictureCorner)
private val FocusRing = 3.dp
private const val ZoomRead = 3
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
