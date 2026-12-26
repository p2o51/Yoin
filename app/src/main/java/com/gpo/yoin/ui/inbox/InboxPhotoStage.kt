@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddKey
import com.gpo.yoin.ui.addpanel.AddLoader
import com.gpo.yoin.ui.addpanel.AddPanelState
import com.gpo.yoin.ui.addpanel.AddSprings
import com.gpo.yoin.ui.addpanel.ButtonSize
import com.gpo.yoin.ui.addpanel.addPanelColors
import com.gpo.yoin.ui.addpanel.mix
import com.gpo.yoin.ui.addpanel.ramp
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the brackets are: their middle from the stage's, their size, their tilt. dp and degrees. */
internal data class BracketPose(val x: Float, val y: Float, val w: Float, val h: Float, val tilt: Float = 0f)

/** The brackets around [corners] (0..1 across a stage of [width] × [height] dp): a little air, never more than a quarter turned. */
internal fun bracketsAround(corners: List<Offset>, width: Float, height: Float): BracketPose? {
    if (corners.size != 4) return null
    val at = corners.map { Offset(it.x * width, it.y * height) }
    val middle = Offset(at.map { it.x }.average().toFloat(), at.map { it.y }.average().toFloat())
    val across = (at[1] - at[0] + at[2] - at[3]) / 2f
    val down = (at[3] - at[0] + at[2] - at[1]) / 2f
    var tilt = Math.toDegrees(atan2(across.y, across.x).toDouble()).toFloat()
    var w = across.getDistance()
    var h = down.getDistance()
    while (tilt > 45f || tilt < -45f) {
        tilt += if (tilt > 0) -90f else 90f
        w = h.also { h = w }
    }
    return BracketPose(middle.x - width / 2, middle.y - height / 2, w + BracketAir, h + BracketAir, tilt)
}

private const val BracketAir = 32f

/** Where the brackets go while a photo is looked at, across the stage: x, y, side. */
private val Wander = listOf(
    Triple(-.2f, -.2f, .42f),
    Triple(.2f, -.06f, .36f),
    Triple(-.12f, .2f, .46f),
    Triple(.16f, .14f, .4f),
    Triple(0f, 0f, .62f),
)
private const val WanderMs = 460L

/** A code has to stay this long before the brackets take it, and be gone this long before they let go. */
private const val HoldMs = 160L
private const val LetGoMs = 500L

/**
 * What 拍照 grows into: the camera, then the photo taken there (or the picture picked). Four corners rest on it, take
 * hold of a code, and look the photo over while its songs are looked for.
 */
@Composable
internal fun BoxScope.InboxPhotoStage(
    state: AddPanelState,
    key: AddKey,
    view: InboxViewfinderState,
    finder: InboxFinder,
    live: Boolean,
    shot: InboxShot?,
    looking: Boolean,
    // The photo is somewhere else: on the results page, or on its way to the wall.
    away: Boolean,
    onSight: (InboxPictureCode?) -> Unit,
    onPhoto: (InboxPhoto?) -> Unit,
    onUnavailable: () -> Unit,
) {
    val size = state.stageSize ?: return
    val width = size.width
    val height = max(state.tall, 1f)
    var arrived by remember(shot?.image) { mutableStateOf(false) }
    val photoIn by animateFloatAsState(if (arrived) 1f else 0f, AddSprings.fade(), label = "photoIn")
    val flash = remember { Animatable(0f) }
    LaunchedEffect(view.taking) {
        if (!view.taking || state.reduced) return@LaunchedEffect
        flash.snapTo(.9f)
        flash.animateTo(0f, AddSprings.slowFade())
    }
    val haptics = rememberYoinHaptics()

    // The code held: seen for a moment, let go once gone for a moment.
    var held by remember { mutableStateOf<InboxSighting?>(null) }
    val seen = view.sighting
    val seenCode = seen?.code
    LaunchedEffect(seenCode, live) {
        if (!live) return@LaunchedEffect
        if (seenCode == held?.code) return@LaunchedEffect
        delay(if (seenCode == null) LetGoMs else HoldMs)
        held = view.sighting
        if (held != null) haptics.performTick()
        onSight(held?.code)
    }
    if (live && seen != null && seen.code == held?.code) held = seen
    val brackets = remember { Brackets() }
    val idle = BracketPose(0f, 0f, width * .46f, width * .46f)
    val locked = held?.takeIf { live }?.corners?.let { bracketsAround(it, width, height) }
    LaunchedEffect(locked ?: idle, looking) {
        if (looking) return@LaunchedEffect
        brackets.go(locked ?: idle, state.reduced)
    }
    LaunchedEffect(looking, state.reduced) {
        if (!looking) return@LaunchedEffect
        var i = 0
        while (true) {
            val (x, y, side) = Wander[i++ % Wander.size]
            launch { brackets.go(BracketPose(x * width, y * size.height, side * width, side * width), state.reduced) }
            delay(WanderMs)
        }
    }
    val hold by animateFloatAsState(if (locked != null) 1f else 0f, AddSprings.fast(), label = "bracketHold")
    val ink by animateFloatAsState(if (locked != null && seenCode is InboxPictureCode.Tide) 1f else 0f, AddSprings.fade(), label = "bracketInk")
    val showing by animateFloatAsState(if (live || looking) 1f else 0f, AddSprings.fade(), label = "bracketsShow")

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val e = state.grow[key.ordinal].value
            val whole = hypot(width, height) / 2f + 28f
            shape = CircleReveal(if (e > .98f) null else mix(12f, whole, e.coerceAtLeast(0f)) * ramp(0f, .12f, e))
            clip = true
        },
    ) {
        if (live || (shot != null && !arrived && view.held == null && view.taking)) {
            val label = stringResource(R.string.inbox_add_viewfinder)
            Box(Modifier.fillMaxSize().semantics { contentDescription = label }) {
                finder.Show(view, rememberSettled(width / height), Modifier.fillMaxSize(), onPhoto, onUnavailable)
            }
        }
        view.held?.takeIf { (view.taking || shot != null) && !away }?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (shot != null) {
            AsyncImage(
                model = shot.model,
                contentDescription = stringResource(R.string.inbox_image_photo),
                contentScale = ContentScale.Crop,
                onSuccess = { arrived = true },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (away) 0f else photoIn },
            )
        }
        if (flash.value > 0f) Canvas(Modifier.fillMaxSize()) { drawRect(Color.White, alpha = flash.value.coerceIn(0f, 1f)) }
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            val shown = ramp(.6f, 1f, state.grow[key.ordinal].value) * showing * mix(.85f, 1f, hold.coerceIn(0f, 1f))
            if (shown < .01f) return@Canvas
            val h = hold.coerceIn(0f, 1f)
            drawBrackets(brackets.pose, mix(30f, 16f, h), mix(10f, 6f, h), lerp(Color.White, TideInk, ink * h), shown)
        }
    }
}

/** The ink a tide code is printed in. */
private val TideInk = Color(0xFF263166)

private class Brackets {
    private val x = Animatable(0f)
    private val y = Animatable(0f)
    private val w = Animatable(190f)
    private val h = Animatable(190f)
    private val tilt = Animatable(0f)
    val pose get() = BracketPose(x.value, y.value, w.value, h.value, tilt.value)

    suspend fun go(to: BracketPose, reduced: Boolean) = kotlinx.coroutines.coroutineScope {
        listOf(x to to.x, y to to.y, w to to.w, h to to.h, tilt to to.tilt).forEach { (value, target) ->
            val speed = value.velocity
            launch { if (reduced) value.snapTo(target) else value.animateTo(target, AddSprings.move(), speed) }
        }
    }
}

/** Four rounded corners, no box between them. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBrackets(at: BracketPose, radius: Float, leg: Float, color: Color, alpha: Float) {
    val d = density
    val w = at.w * d / 2
    val h = at.h * d / 2
    val r = (radius * d).coerceAtMost(minOf(w, h))
    val l = leg * d
    translate(center.x + at.x * d, center.y + at.y * d) {
        rotate(at.tilt, Offset.Zero) {
            for (i in listOf(-1f, 1f)) {
                for (j in listOf(-1f, 1f)) {
                    val path = Path().apply {
                        moveTo(i * w, j * (h - r - l))
                        lineTo(i * w, j * (h - r))
                        val from = Offset(i * (w - r), j * (h - r))
                        arcTo(
                            Rect(from.x - r, from.y - r, from.x + r, from.y + r),
                            startAngleDegrees = if (i > 0) 0f else 180f,
                            sweepAngleDegrees = 90f * i * j,
                            forceMoveTo = false,
                        )
                        lineTo(i * (w - r - l), j * h)
                    }
                    drawPath(path, color, alpha = alpha.coerceIn(0f, 1f), style = Stroke(width = 4f * d, cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** A circle from the middle, [radius] dp; null: all of it. */
internal data class CircleReveal(val radius: Float?) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = radius?.times(density.density) ?: return Outline.Rectangle(Rect(Offset.Zero, size))
        val middle = Offset(size.width / 2, size.height / 2)
        return Outline.Rounded(androidx.compose.ui.geometry.RoundRect(Rect(middle, abs(r)), CornerRadius(abs(r))))
    }
}

/**
 * The shutter: a ring that takes a photo. Once the viewfinder holds something it knows, the ring is that album's cover, its
 * name comes beside it, and the same press adds it.
 */
@Composable
internal fun BoxScope.InboxShutter(state: AddPanelState, sight: InboxSight, enabled: Boolean, onTake: () -> Unit, onAct: () -> Unit) {
    val colors = addPanelColors()
    val haptics = rememberYoinHaptics()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    LaunchedEffect(pressed) { state.to(state.shutterPressed, if (pressed) 1f else 0f, AddSprings.fast()) }
    val hit = (sight as? InboxSight.Found)?.hit
    val failed = sight is InboxSight.Failed
    // Kept while the bar draws back together.
    var last by remember { mutableStateOf<InboxHitUi?>(null) }
    var lastFailed by remember { mutableStateOf(false) }
    if (hit != null) {
        last = hit
        lastFailed = false
    } else if (failed) {
        last = null
        lastFailed = true
    }
    val seek by animateFloatAsState(if (sight is InboxSight.Looking) 1f else 0f, AddSprings.fast(), label = "shutterSeek")
    val acts = hit != null || failed
    val name = when {
        hit != null -> stringResource(R.string.inbox_sheet_add) + " " + hit.title
        failed -> stringResource(R.string.inbox_identify_retry)
        else -> stringResource(R.string.inbox_add_take_photo)
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = ramp(.2f, .7f, state.shutter.value) * (1f - ramp(0f, .4f, state.split.value)) }
            .handPointer(enabled = enabled)
            .clickable(source, null, enabled = enabled, role = Role.Button) {
                haptics.performClick()
                if (acts) onAct() else onTake()
            }
            .then(
                if (enabled) {
                    Modifier.semantics {
                        contentDescription = name
                        liveRegion = LiveRegionMode.Polite
                    }
                } else {
                    Modifier.clearAndSetSemantics {}
                },
            ),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset {
                    val a = state.act.value
                    val x = mix((state.frame?.bar?.w ?: ButtonSize) / 2f, 34f, a)
                    IntOffset(((x - 24f) * density).roundToInt(), 0)
                }
                .size(48.dp)
                .graphicsLayer {
                    val a = state.act.value
                    val s = mix(1f, 40f / 48f, a) * mix(.3f, 1f, state.shutter.value.coerceIn(0f, 1f))
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val a = state.act.value.coerceIn(0f, 1f)
                val line = 4.dp.toPx() * (1f - a) * (1f - .75f * seek.coerceIn(0f, 1f))
                if (line < .1f) return@Canvas
                val r = mix(24f, 8f, a) * density
                drawRoundRect(
                    colors.onButton,
                    topLeft = Offset(line / 2, line / 2),
                    size = Size(this.size.width - line, this.size.height - line),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(line),
                )
            }
            if (seek > .01f) {
                AddLoader(
                    Modifier.graphicsLayer {
                        scaleX = seek.coerceAtLeast(0f)
                        scaleY = scaleX
                    },
                    size = 26.dp,
                )
            }
            last?.let { shown ->
                ExpressiveMediaArtwork(
                    model = shown.coverUrl,
                    contentDescription = null,
                    shape = YoinArtworkShapes.Thumb,
                    fallbackIcon = YoinSymbols.MusicNote,
                    tonalElevation = 0.dp,
                    requestSizePx = 160,
                    modifier = with(state) { Modifier.flightStart(shown.key) }.fillMaxSize().graphicsLayer {
                        val a = state.act.value
                        alpha = if (state.taken == shown.key) 0f else 1f
                        scaleX = a.coerceIn(0f, 1.1f)
                        scaleY = scaleX
                    },
                )
            }
        }
        val title = last?.title ?: stringResource(R.string.inbox_file_offline).takeIf { lastFailed }
        if (title != null) {
            Column(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .padding(start = if (last != null) 66.dp else 24.dp, end = 64.dp)
                    .graphicsLayer { alpha = ramp(.4f, .9f, state.act.value) }
                    .clearAndSetSemantics {},
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onButton, maxLines = if (last == null) 2 else 1, overflow = TextOverflow.Ellipsis)
                // Its line only where the bar holds two.
                last?.line?.takeIf { it.isNotBlank() && LocalDensity.current.fontScale < 1.6f }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onButton.copy(alpha = .78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 8.dp)
                    .size(48.dp)
                    .graphicsLayer {
                        val a = state.act.value
                        alpha = ramp(.4f, .9f, a)
                        scaleX = mix(.4f, 1f, a)
                        scaleY = scaleX
                    }
                    .clip(CircleShape)
                    .drawBehind { drawRect(colors.primary) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (lastFailed) YoinSymbols.Refresh else YoinSymbols.Add, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(24.dp))
            }
        }
    }
}

/**
 * [shape] once it has stopped changing: the camera is bound anew for each shape it is given, and the stage's changes
 * with every frame the keyboard slides away.
 */
@Composable
internal fun rememberSettled(shape: Float): Float {
    var settled by remember { mutableFloatStateOf(shape) }
    LaunchedEffect(shape) {
        if (shape == settled) return@LaunchedEffect
        delay(SettleMs)
        settled = shape
    }
    return settled
}

private const val SettleMs = 150L
