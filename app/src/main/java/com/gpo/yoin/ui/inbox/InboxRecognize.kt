@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.ui.inbox

import android.graphics.Paint as AndroidPaint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.toPath
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size as CoilSize
import coil3.toBitmap
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.SongRecognizer
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.SeamDissolveTokens
import com.gpo.yoin.ui.component.SeamHalftone
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinButtonDefaults
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * 听歌识曲's field and its found cover (docs/design.md › Inbox; prototype v3, owner-approved 2026-12-07), in the "+"
 * panel's listening stage (InboxListenStage.kt, which draws the mark and the words).
 *
 * The whole stage is the bottom field's halftone (SeamHalftone / SeamDissolveTokens: 6dp staggered lattice, opening up toward the foot, 16–32%
 * eased to the page), printed sparse and loose in slow drifts rather than as an even screen (YOI-65), with a faint ring
 * crossing it once a breath.
 *
 * Found: those dots are the cover's own cells. They gather from anywhere on the sheet while the mark shrinks away, grow
 * to whole print inside the cover's square (its edge is the clip from the first grown cell, so nothing snaps straight
 * at the end), and the round shape (WidgetBackdropArtwork's Circle) grows from behind it at the same time; the sheet
 * tints to the cover's colour. Nothing is added until 加入收件箱.
 */

/** The cover's side in the sheet and its box (the Circle), the share it has on the wall. */
internal val RecognizeCoverSize = 158.dp
internal val RecognizeArtBox = 208.dp
private const val BreathSeconds = 2.8f

/** One cell of the found cover, on the bottom field's lattice: where it sits in the cover (0..1), its colour. */
@Stable
internal class CoverCell(val u: Float, val v: Float, val color: Color, val seed: Float)

/** The colours the sheet draws with this frame (the field's ink and page, the cover's own colour). */
@Stable
internal data class RecognizeColors(val page: Color, val ink: Color, val cover: Color, val mark: Color, val halo: Color, val glyph: Color)

/** What the sheet's background (the field) and the stage share while recognizing. */
@Stable
internal class RecognizeVisuals {
    val field = Animatable(0f)
    val mark = Animatable(0f)
    val breath = Animatable(0f)
    val quiet = Animatable(0f)
    val gather = Animatable(0f)
    val emerge = Animatable(0f)
    val haloLevel = Animatable(0f)
    val barLevel = Animatable(0f)
    var levelKnown by mutableStateOf(false)
    var time by mutableFloatStateOf(0f)
    var cells by mutableStateOf<List<CoverCell>>(emptyList())

    /** Laid out each frame; read in draw only. */
    var fieldCoords: LayoutCoordinates? = null
    var stageCoords: LayoutCoordinates? = null
    var artCoords: LayoutCoordinates? = null

    /** The cover box's bounds on screen as the flight starts. */
    fun artBoundsOnScreen(): Rect? = artCoords?.takeIf { it.isAttached }?.let { Rect(it.positionOnScreen(), it.size.toSize()) }

    internal val buckets = HashMap<Int, PointBucket>()
    internal var fieldShader: Any? = null
    internal val shaderPaint = AndroidPaint()
    internal val paint = AndroidPaint().apply {
        isAntiAlias = true
        strokeCap = AndroidPaint.Cap.ROUND
        style = AndroidPaint.Style.STROKE
    }
}

private fun androidx.compose.ui.unit.IntSize.toSize() = Size(width.toFloat(), height.toFloat())

internal class PointBucket {
    var points = FloatArray(256)
    var count = 0
    var color = 0
    var radius = 0f

    fun add(x: Float, y: Float) {
        if (count + 2 > points.size) points = points.copyOf(points.size * 2)
        points[count++] = x
        points[count++] = y
    }
}

@Composable
internal fun rememberRecognizeVisuals(): RecognizeVisuals = remember { RecognizeVisuals() }

/**
 * Drives [visuals] for [state]: what shows, the breath's clock, the level's springs. [level] is the recognizer's
 * microphone level (null: it can't tell, the mark breathes on its own); [coverModel] the found song's cover.
 */
@Composable
internal fun DriveRecognizeVisuals(
    visuals: RecognizeVisuals,
    state: InboxRecognizeState,
    level: Flow<Float?>,
    coverModel: String?,
    reduced: Boolean,
) {
    val listening = state == InboxRecognizeState.Listening
    val showsField = state is InboxRecognizeState.Listening || state is InboxRecognizeState.Matching ||
        state is InboxRecognizeState.Found || state is InboxRecognizeState.NoMatch || state is InboxRecognizeState.Failed ||
        state is InboxRecognizeState.Adding
    val stateKey = state::class
    val slow = YoinMotion.slowEffectsSpec<Float>(role = YoinMotionRole.Standard)
    val crisp = YoinMotion.defaultEffectsSpec<Float>(role = YoinMotionRole.Standard)
    LaunchedEffect(stateKey, reduced) {
        suspend fun Animatable<Float, *>.go(target: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>) {
            if (reduced) snapTo(target) else animateTo(target, spec)
        }
        coroutineScope {
            // Nothing heard: the dots draw back too, and what there is to say reads.
            launch { visuals.field.go(if (!showsField) 0f else if (state.gaveUp) .3f else 1f, slow) }
            launch { visuals.quiet.go(if (state == InboxRecognizeState.NoMatch) 1f else 0f, slow) }
            launch { visuals.breath.go(if (listening) 1f else 0f, slow) }
            when (state) {
                is InboxRecognizeState.Found, is InboxRecognizeState.Adding -> {
                    // The mark shrinks away while the dots already gather: one move, not two.
                    launch { visuals.mark.go(0f, crisp) }
                    launch { visuals.gather.go(1f, YoinMotion.recognitionGatherSpring()) }
                    launch {
                        if (!reduced) delay(EmergeLeadMs)
                        visuals.emerge.go(1f, YoinMotion.recognitionCircleSpring())
                    }
                }
                InboxRecognizeState.Listening, InboxRecognizeState.Matching, InboxRecognizeState.NoMatch,
                is InboxRecognizeState.Failed,
                -> {
                    // From a found song (重试): the cover breaks back into the sheet first, then the mark returns.
                    val back = visuals.gather.value > .02f
                    launch { visuals.emerge.go(0f, crisp) }
                    launch { visuals.gather.go(0f, YoinMotion.recognitionUngatherSpring()) }
                    launch {
                        if (back && !reduced) delay(RetryMarkDelayMs)
                        visuals.mark.go(1f, slow)
                    }
                }
                else -> {
                    launch { visuals.mark.go(0f, slow) }
                    launch { visuals.gather.snapTo(0f) }
                    launch { visuals.emerge.snapTo(0f) }
                }
            }
        }
    }
    // The wave clock: keeps gliding seamlessly from listening into convergence so ribbons never snap-freeze.
    val clockActive = listening || state == InboxRecognizeState.Matching || state is InboxRecognizeState.Found
    LaunchedEffect(clockActive, state is InboxRecognizeState.Found, reduced) {
        if (!clockActive || reduced) return@LaunchedEffect
        var last = withFrameNanos { it }
        // A found song's cover all there, nothing moves any more.
        while (isActive && !(state is InboxRecognizeState.Found && visuals.gather.value >= .995f)) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, .05f)
            last = now
            val g = visuals.gather.value
            if (g < .995f) visuals.time += dt * (1f - .55f * g)
        }
    }
    // The level: the halo on a short critically damped spring (no jitter), the bars on a quicker one.
    LaunchedEffect(level, reduced) {
        level.collectLatest { value ->
            visuals.levelKnown = value != null
            val v = if (reduced) 0f else value ?: 0f
            coroutineScope {
                launch { visuals.haloLevel.animateTo(v, YoinMotion.recognitionLevelSpring(HaloLevelStiffness)) }
                launch { visuals.barLevel.animateTo(v, YoinMotion.recognitionLevelSpring(BarLevelStiffness)) }
            }
        }
    }
    // The cover's cells: its colours sampled once, on the bottom field's lattice.
    val context = LocalContext.current
    LaunchedEffect(coverModel) {
        visuals.cells = emptyList()
        val model = coverModel ?: return@LaunchedEffect
        visuals.cells = withContext(Dispatchers.IO) { coverCells(context, model) }
    }
}

private val InboxRecognizeState.gaveUp: Boolean get() = this == InboxRecognizeState.NoMatch || this is InboxRecognizeState.Failed

private const val EmergeLeadMs = 120L
private const val RetryMarkDelayMs = 650L
private const val HaloLevelStiffness = 120f
private const val BarLevelStiffness = 700f

/** The cover's cells across a lattice of [RecognizeCoverSize] / the field's pitch, each with its sampled colour. */
private suspend fun coverCells(context: android.content.Context, model: String): List<CoverCell> {
    val across = (RecognizeCoverSize.value / SeamDissolveTokens.Pitch.value).roundToInt()
    val request = ImageRequest.Builder(context).data(model).size(CoilSize(64, 64)).allowHardware(false).build()
    val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
    val rows = (across / .866f).toInt() + 1
    val cells = ArrayList<CoverCell>(across * rows)
    for (r in 0 until rows) {
        for (q in -1..across) {
            val u = (q + .5f + if (r % 2 == 1) .5f else 0f) / across
            val v = (r + .5f) * .866f / across
            if (u < -.02f || u > 1.02f || v > 1.02f) continue
            val color = bitmap?.let {
                val px = (u.coerceIn(0f, .999f) * it.width).toInt()
                val py = (v.coerceIn(0f, .999f) * it.height).toInt()
                Color(it.getPixel(px, py))
            } ?: Color.Gray
            cells += CoverCell(u, v, color, cellHash(r * 131 + q * 17 + 5))
        }
    }
    return cells
}

private fun cellHash(n: Int): Float {
    val s = sin(n * 127.1) * 43758.5453
    return (s - floor(s)).toFloat()
}

private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * The sheet's whole background while recognizing — all of it, the handle's band and the strip under the navigation
 * bar included (YOI-67): two alternating diagonal silk/caustic light ribbons sweep across a 21°-rotated fine
 * hexagonal micro-dot lattice with generous calm negative space, a soft diffuse caustic mist underneath, and
 * restrained optical chromatic dispersion (RGB in dark mode, subtractive optical ink in light mode). On API 33+
 * hardware canvases this runs in one AGSL fragment pass; older APIs and software renders draw the same wave field
 * on Canvas. While a cover gathers, the wave fades back while its cells fly in from the field.
 */
internal fun Modifier.recognizeField(visuals: RecognizeVisuals, colors: () -> RecognizeColors): Modifier = this
    .onGloballyPositioned { visuals.fieldCoords = it }
    .drawBehind { drawRecognizeField(visuals, colors()) }

private fun DrawScope.drawRecognizeField(visuals: RecognizeVisuals, colors: RecognizeColors) {
    val field = visuals.field.value
    if (field <= .01f) return
    val gather = visuals.gather.value.coerceIn(0f, 1f)
    val fieldFade = 1f - smooth((gather - .68f) / .30f)
    val vis = field * fieldFade
    if (vis > .004f) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            drawRecognizeFieldAgsl(visuals, colors, field, vis, gather)
        } else {
            drawRecognizeFieldCanvas(visuals, colors, vis, gather)
        }
    }
    val lattice = SeamHalftone.lattice(size.width, SeamDissolveTokens.Pitch.toPx())
    val rows = (size.height / lattice.rowHeight).toInt() + 1
    val k0 = SeamHalftone.radiusForCoverage(SeamDissolveTokens.FieldCoverage)
    drawFlyingCells(visuals, colors, lattice.columns, rows, lattice.rowHeight, lattice.cellWidth, k0)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawRecognizeFieldAgsl(
    visuals: RecognizeVisuals,
    colors: RecognizeColors,
    fieldAlpha: Float,
    vis: Float,
    gather: Float,
) {
    val shader = visuals.fieldShader as? RuntimeShader
        ?: RuntimeShader(RecognizeFieldWave.AGSL).also { visuals.fieldShader = it }
    val focus = (if (gather > .001f) coverRectInField(visuals)?.center else null) ?: markCentre(visuals)
    val dark = colors.page.luminance() < .4f
    shader.setFloatUniform("uSize", size.width, size.height)
    shader.setFloatUniform("uDensity", density)
    shader.setFloatUniform("uTime", visuals.time)
    shader.setFloatUniform("uField", fieldAlpha)
    shader.setFloatUniform("uVis", vis)
    shader.setFloatUniform("uGather", gather)
    shader.setFloatUniform("uBreath", visuals.breath.value)
    shader.setFloatUniform("uLevel", visuals.haloLevel.value)
    shader.setFloatUniform("uMark", focus?.x ?: -1f, focus?.y ?: -1f)
    shader.setFloatUniform("uDark", if (dark) 1f else 0f)
    shader.setColorUniform("uPage", colors.page.toArgb())
    shader.setColorUniform("uInk", colors.ink.toArgb())
    drawIntoCanvas { canvas ->
        val paint = visuals.shaderPaint
        paint.shader = shader
        canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
    }
}

/** Pre-API 33 and software-canvas (Robolectric) fallback: the same 21°-rotated hex lattice and caustic ribbons. */
private fun DrawScope.drawRecognizeFieldCanvas(
    visuals: RecognizeVisuals,
    colors: RecognizeColors,
    vis: Float,
    gather: Float,
) {
    val wDp = size.width / density
    val hDp = size.height / density
    val pitch = RecognizeFieldWave.PitchDp
    val rowStep = pitch * .8660254f
    val ca = RecognizeFieldWave.Cos21
    val sa = RecognizeFieldWave.Sin21
    val t = visuals.time
    val level = visuals.haloLevel.value
    val breath = visuals.breath.value
    val focus = (if (gather > .001f) coverRectInField(visuals)?.center else null) ?: markCentre(visuals)
    val focusXDp = focus?.let { it.x / density } ?: (wDp * .5f)
    val focusYDp = focus?.let { it.y / density } ?: (hDp * .5f)
    val markXDp = focus?.let { it.x / density } ?: -1f
    val markYDp = focus?.let { it.y / density } ?: -1f
    val pull = smooth(gather / .88f)
    val maxR = max(hypot(wDp * .55f, hDp * .55f), 1f)
    val dark = colors.page.luminance() < .4f
    val baseTint = if (dark) lerp(colors.ink, Color(0xFFF2F2FC), .42f) else colors.ink
    val warmTint = lerp(baseTint, Color(0xFFE86A7A), if (dark) .28f else .22f)
    val coolTint = lerp(baseTint, Color(0xFF56B8E6), if (dark) .28f else .22f)
    val diagDp = hypot(wDp, hDp)
    val halfSpan = diagDp * .55f
    val cxDp = wDp * .5f
    val cyDp = hDp * .5f
    val jMin = floor((-halfSpan) / rowStep).toInt()
    val jMax = floor(halfSpan / rowStep).toInt()
    val iMin = floor((-halfSpan) / pitch).toInt()
    val iMax = floor(halfSpan / pitch).toInt()

    visuals.buckets.values.forEach { it.count = 0 }
    for (j in jMin..jMax) {
        val off = if (abs(j) % 2 == 1) pitch * .5f else 0f
        val ry = j * rowStep
        for (i in iMin..iMax) {
            val rx = i * pitch + off
            val sx = cxDp + rx * ca - ry * sa
            val sy = cyDp + rx * sa + ry * ca
            if (sx < -pitch || sx > wDp + pitch || sy < -pitch || sy > hDp + pitch) continue
            var dx = sx
            var dy = sy
            if (pull > .001f) {
                val vx = sx - focusXDp
                val vy = sy - focusYDp
                val d = hypot(vx, vy)
                val radNorm = d / maxR
                val swirl = .20f * pull * (1f - smooth(radNorm / 1.15f))
                val cs = cos(swirl)
                val sn = sin(swirl)
                val rvx = vx * cs - vy * sn
                val rvy = vx * sn + vy * cs
                val shrink = 1f / (1f + pull * .56f + 112f * pull * pull / (d + 26f + 112f * pull * pull))
                dx = focusXDp + rvx * shrink
                dy = focusYDp + rvy * shrink
            }
            val w = RecognizeFieldWave.waveAt(
                xDp = dx,
                yDp = dy,
                widthDp = wDp,
                heightDp = hDp,
                time = t,
                level = level,
                breath = breath,
                markXDp = markXDp,
                markYDp = markYDp,
                gather = gather,
            )
            if (w <= .04f) continue
            val rDp = pitch * .34f * w.pow(.72f) * (.92f + .18f * level) * (1f + .16f * pull)
            if (rDp <= .18f) continue
            val strength = ((.30f + .70f * w) * (if (dark) .46f else .38f) * vis).coerceIn(0f, 1f)
            val tone = (strength * ToneSteps).roundToInt()
            val radiusStep = (rDp / pitch * RadiusSteps).roundToInt()
            val key = tone * 1000 + radiusStep
            val bucket = visuals.buckets.getOrPut(key) { PointBucket() }
            bucket.color = lerp(colors.page, baseTint, tone / ToneSteps.toFloat()).toArgb()
            bucket.radius = radiusStep / RadiusSteps.toFloat() * pitch * density
            bucket.add(dx * density, dy * density)
        }
    }
    val dispX = .82f * density
    val dispY = .28f * density
    drawIntoCanvas { canvas ->
        val paint = visuals.paint
        for (bucket in visuals.buckets.values) {
            if (bucket.count == 0) continue
            paint.strokeWidth = bucket.radius * 2f
            // Subtle warm / cool chromatic edge passes beneath the clean core dot.
            paint.color = warmTint.toArgb()
            paint.alpha = (android.graphics.Color.alpha(bucket.color) * (if (dark) .26f else .18f) * vis).toInt()
            canvas.nativeCanvas.save()
            canvas.nativeCanvas.translate(dispX, dispY)
            canvas.nativeCanvas.drawPoints(bucket.points, 0, bucket.count, paint)
            canvas.nativeCanvas.restore()

            paint.color = coolTint.toArgb()
            paint.alpha = (android.graphics.Color.alpha(bucket.color) * (if (dark) .26f else .18f) * vis).toInt()
            canvas.nativeCanvas.save()
            canvas.nativeCanvas.translate(-dispX, -dispY)
            canvas.nativeCanvas.drawPoints(bucket.points, 0, bucket.count, paint)
            canvas.nativeCanvas.restore()

            paint.color = bucket.color
            paint.alpha = 255
            canvas.nativeCanvas.drawPoints(bucket.points, 0, bucket.count, paint)
        }
    }
}

/** Pure-Kotlin wave math and AGSL shader source for the YOI-67 prismatic caustic dot field. */
internal object RecognizeFieldWave {
    const val PitchDp = 5.4f
    const val CycleSeconds = 6.2f
    const val ActiveFraction = .62f
    const val StartPhaseSeconds = 1.45f
    const val Cos21 = .9335804f
    const val Sin21 = .3583679f

    private fun fract(x: Float): Float = x - floor(x)

    fun waveRaw(
        xDp: Float,
        yDp: Float,
        widthDp: Float,
        heightDp: Float,
        time: Float,
        level: Float = 0f,
        breath: Float = 0f,
        markXDp: Float = -1f,
        markYDp: Float = -1f,
    ): Float {
        val halfMax = max(max(widthDp, heightDp) * .5f, 1f)
        val ux = (xDp - widthDp * .5f) / halfMax
        val uy = (yDp - heightDp * .5f) / halfMax
        val t = time + StartPhaseSeconds

        val pA = fract(t / CycleSeconds)
        val uA = (pA / ActiveFraction).coerceIn(0f, 1f)
        val winA = max(sin(PI.toFloat() * uA), 0f).pow(.75f)
        val cA = -1.22f + 2.44f * smooth(uA)
        val alongA = ux * .67f + uy * .74f
        val acrossA = ux * .74f - uy * .67f
        val bendA = .13f * sin(alongA * 2.8f - t * 1.25f) + .055f * sin(alongA * 4.9f + t * .8f)
        val wA = .33f + .055f * sin(alongA * 2.1f + t * .95f) + .06f * level
        val dA = acrossA - cA + bendA
        val bandA = exp(-(dA * dA) / (wA * wA)) * winA

        val pB = fract(t / CycleSeconds + .5f)
        val uB = (pB / ActiveFraction).coerceIn(0f, 1f)
        val winB = max(sin(PI.toFloat() * uB), 0f).pow(.75f)
        val cB = -1.22f + 2.44f * smooth(uB)
        val alongB = ux * .78f - uy * .62f
        val acrossB = ux * .62f + uy * .78f
        val bendB = .13f * sin(alongB * 2.6f + t * 1.15f + 1.1f) + .055f * sin(alongB * 4.7f - t * .75f)
        val wB = .32f + .055f * cos(alongB * 2.0f - t * .9f) + .06f * level
        val dB = acrossB - cB + bendB
        val bandB = exp(-(dB * dB) / (wB * wB)) * winB

        var v = (bandA + bandB - .38f * bandA * bandB).coerceIn(0f, 1f)
        if (breath > .01f && markXDp >= 0f && markYDp >= 0f) {
            val ringPhase = fract(time / BreathSeconds)
            val ringR = ringPhase * max(widthDp, heightDp) * .58f
            val distM = hypot(xDp - markXDp, yDp - markYDp)
            val rz = (distM - ringR) / 34f
            val pulse = exp(-rz * rz) * sin(PI.toFloat() * ringPhase)
            v = (v + breath * (.07f + .14f * level) * pulse).coerceIn(0f, 1f)
        }
        return v
    }

    fun waveAt(
        xDp: Float,
        yDp: Float,
        widthDp: Float,
        heightDp: Float,
        time: Float,
        level: Float = 0f,
        breath: Float = 0f,
        markXDp: Float = -1f,
        markYDp: Float = -1f,
        gather: Float = 0f,
    ): Float {
        var raw = waveRaw(xDp, yDp, widthDp, heightDp, time, level, breath, markXDp, markYDp)
        if (gather > .001f) {
            val cx = if (markXDp >= 0f) markXDp else widthDp * .5f
            val cy = if (markYDp >= 0f) markYDp else heightDp * .5f
            val distC = hypot(xDp - cx, yDp - cy)
            val maxR = max(hypot(widthDp * .55f, heightDp * .55f), 1f)
            val radNorm = distC / maxR
            val pull = smooth(gather / .88f)
            val horizon = 1.38f + (.22f - 1.38f) * smooth((gather - .04f) / .86f)
            val inwardWindow = 1f - smooth((radNorm - (horizon - .36f)) / .50f)
            val frontDist = (radNorm - (horizon - .10f)) / .26f
            val convergeFront = exp(-frontDist * frontDist) * smooth(gather / .24f) * (1f - smooth((gather - .68f) / .28f))
            val coreDist = max(distC - 72f * (1f - .25f * pull), 0f) / 86f
            val corePool = exp(-coreDist * coreDist) * smooth(gather / .28f) * (1f - smooth((gather - .70f) / .28f))
            raw = (raw * inwardWindow + .48f * convergeFront + .42f * corePool).coerceIn(0f, 1f)
        }
        val ex = min(xDp, widthDp - xDp)
        val ey = min(yDp, heightDp - yDp)
        val feather = .35f + .65f * smooth(ex / 22f) * smooth(ey / 22f)
        return raw * feather
    }

    const val AGSL = """
        uniform float2 uSize;
        uniform float uDensity;
        uniform float uTime;
        uniform float uField;
        uniform float uVis;
        uniform float uGather;
        uniform float uBreath;
        uniform float uLevel;
        uniform float2 uMark;
        uniform float uDark;
        layout(color) uniform half4 uPage;
        layout(color) uniform half4 uInk;

        const float PI = 3.14159265;

        float waveRaw(float2 p, float2 size, float t, float level, float breath, float2 mark) {
            float halfMax = max(max(size.x, size.y) * 0.5, 1.0);
            float2 u = (p - size * 0.5) / halfMax;
            const float cycle = 6.2;
            const float activeFrac = 0.62;

            float pA = fract(t / cycle);
            float uA = clamp(pA / activeFrac, 0.0, 1.0);
            float winA = pow(max(sin(PI * uA), 0.0), 0.75);
            float cA = mix(-1.22, 1.22, smoothstep(0.0, 1.0, uA));
            float alongA = u.x * 0.67 + u.y * 0.74;
            float acrossA = u.x * 0.74 - u.y * 0.67;
            float bendA = 0.13 * sin(alongA * 2.8 - t * 1.25) + 0.055 * sin(alongA * 4.9 + t * 0.8);
            float wA = 0.33 + 0.055 * sin(alongA * 2.1 + t * 0.95) + 0.06 * level;
            float dA = acrossA - cA + bendA;
            float bandA = exp(-(dA * dA) / (wA * wA)) * winA;

            float pB = fract(t / cycle + 0.5);
            float uB = clamp(pB / activeFrac, 0.0, 1.0);
            float winB = pow(max(sin(PI * uB), 0.0), 0.75);
            float cB = mix(-1.22, 1.22, smoothstep(0.0, 1.0, uB));
            float alongB = u.x * 0.78 - u.y * 0.62;
            float acrossB = u.x * 0.62 + u.y * 0.78;
            float bendB = 0.13 * sin(alongB * 2.6 + t * 1.15 + 1.1) + 0.055 * sin(alongB * 4.7 - t * 0.75);
            float wB = 0.32 + 0.055 * cos(alongB * 2.0 - t * 0.9) + 0.06 * level;
            float dB = acrossB - cB + bendB;
            float bandB = exp(-(dB * dB) / (wB * wB)) * winB;

            float val = clamp(bandA + bandB - 0.38 * bandA * bandB, 0.0, 1.0);
            if (breath > 0.01 && mark.x >= 0.0 && mark.y >= 0.0) {
                float ringPhase = fract((t - 1.45) / 2.8);
                float ringR = ringPhase * max(size.x, size.y) * 0.58;
                float distM = length(p - mark);
                float rz = (distM - ringR) / 34.0;
                float pulse = exp(-rz * rz) * sin(PI * ringPhase);
                val = clamp(val + breath * (0.07 + 0.14 * level) * pulse, 0.0, 1.0);
            }
            return val;
        }

        float convergeEnvelope(float wBase, float2 pScreen, float2 size, float2 center, float gather) {
            if (gather <= 0.001) return wBase;
            float distC = length(pScreen - center);
            float maxR = max(length(size * 0.55), 1.0);
            float radNorm = distC / maxR;
            float pull = smoothstep(0.0, 0.88, gather);
            float horizon = mix(1.38, 0.22, smoothstep(0.04, 0.90, gather));
            float inwardWindow = 1.0 - smoothstep(horizon - 0.36, horizon + 0.14, radNorm);
            float frontDist = (radNorm - (horizon - 0.10)) / 0.26;
            float convergeFront = exp(-frontDist * frontDist) * smoothstep(0.0, 0.24, gather) * (1.0 - smoothstep(0.68, 0.96, gather));
            float coreDist = max(distC - 72.0 * (1.0 - 0.25 * pull), 0.0) / 86.0;
            float corePool = exp(-coreDist * coreDist) * smoothstep(0.0, 0.28, gather) * (1.0 - smoothstep(0.70, 0.98, gather));
            return clamp(wBase * inwardWindow + 0.48 * convergeFront + 0.42 * corePool, 0.0, 1.0);
        }

        float2 warpForGather(float2 p, float2 size, float2 center, float gather) {
            if (gather <= 0.001) return p;
            float pull = smoothstep(0.0, 0.88, gather);
            float2 vec = p - center;
            float distC = length(vec);
            float maxR = max(length(size * 0.55), 1.0);
            float radNorm = distC / maxR;
            float softR = distC / (distC + 26.0);
            float radialShift = pull * (distC * 0.56 + 112.0 * pull * softR);
            float swirl = 0.20 * pull * (1.0 - smoothstep(0.0, 1.15, radNorm));
            float cs = cos(swirl);
            float sn = sin(swirl);
            float2 rotVec = float2(vec.x * cs + vec.y * sn, -vec.x * sn + vec.y * cs);
            float scaleR = distC > 0.001 ? (distC + radialShift) / distC : 1.0;
            return center + rotVec * scaleR;
        }

        float2 sampleChannel(float2 pos, float2 disp, float waveShift, float2 size,
                             float t, float level, float breath, float2 mark, float2 center, float gather, float feather) {
            const float pitch = 5.4;
            const float rowStep = pitch * 0.8660254;
            const float ca = 0.9335804;
            const float sa = 0.3583679;

            float pull = smoothstep(0.0, 0.88, gather);
            float2 pScreen = pos + disp;
            float2 p = warpForGather(pScreen, size, center, gather);
            float2 rot = float2(p.x * ca + p.y * sa, -p.x * sa + p.y * ca);
            float j0 = floor(rot.y / rowStep);
            float bestD2 = 1e9;
            float2 bestC = float2(0.0);
            for (int dk = 0; dk < 2; dk++) {
                float j = j0 + float(dk);
                float odd = mod(abs(j), 2.0) > 0.5 ? 1.0 : 0.0;
                float off = odd * pitch * 0.5;
                float i = floor((rot.x - off) / pitch + 0.5);
                float2 c = float2(i * pitch + off, j * rowStep);
                float2 diff = rot - c;
                float d2 = dot(diff, diff);
                if (d2 < bestD2) {
                    bestD2 = d2;
                    bestC = c;
                }
            }
            float2 sc = float2(bestC.x * ca - bestC.y * sa, bestC.x * sa + bestC.y * ca);
            float wBase = waveRaw(sc + float2(waveShift * 5.0, waveShift * 2.5), size, t, level, breath, mark);
            float w = convergeEnvelope(wBase, pScreen, size, center, gather) * feather;
            float r = pitch * 0.34 * pow(max(w, 0.0), 0.72) * (0.92 + 0.18 * level) * (1.0 + 0.24 * pull);
            float dist = sqrt(bestD2);
            float aa = 0.62 * (1.0 + 0.35 * pull);
            float dotMask = (1.0 - smoothstep(r - aa, r + aa, dist)) * smoothstep(0.03, 0.16, w);
            float dotVal = dotMask * (0.30 + 0.70 * w);
            float mistBase = waveRaw(p + float2(waveShift * 6.0, waveShift * 3.0), size, t, level, breath, mark);
            float mistW = convergeEnvelope(mistBase, pScreen, size, center, gather) * feather;
            float mistVal = pow(max(mistW, 0.0), 1.55);
            return float2(dotVal, mistVal);
        }

        half4 main(float2 fragCoord) {
            float invD = 1.0 / max(uDensity, 0.5);
            float2 pos = fragCoord * invD;
            float2 sizeDp = uSize * invD;
            float2 markDp = uMark.x >= 0.0 ? uMark * invD : float2(-1.0);
            float2 centerDp = markDp.x >= 0.0 ? markDp : sizeDp * 0.5;
            float ex = min(pos.x, sizeDp.x - pos.x);
            float ey = min(pos.y, sizeDp.y - pos.y);
            float feather = 0.35 + 0.65 * smoothstep(0.0, 22.0, ex) * smoothstep(0.0, 22.0, ey);

            float t = uTime + 1.45;
            float2 disp = float2(0.82, 0.28);
            float2 chR = sampleChannel(pos,  disp,  1.0, sizeDp, t, uLevel, uBreath, markDp, centerDp, uGather, feather);
            float2 chG = sampleChannel(pos, float2(0.0), 0.0, sizeDp, t, uLevel, uBreath, markDp, centerDp, uGather, feather);
            float2 chB = sampleChannel(pos, -disp, -1.0, sizeDp, t, uLevel, uBreath, markDp, centerDp, uGather, feather);

            float chroma = uDark > 0.5 ? 0.42 : 0.34;
            float dMono = (chR.x + chG.x + chB.x) / 3.0;
            float mMono = (chR.y + chG.y + chB.y) / 3.0;
            float3 dVec = mix(float3(dMono), float3(chR.x, chG.x, chB.x), chroma);
            float3 mVec = mix(float3(mMono), float3(chR.y, chG.y, chB.y), chroma * 0.7);

            float3 bg = float3(uPage.rgb);
            float3 ink = float3(uInk.rgb);
            float3 outRgb;
            if (uDark > 0.5) {
                float3 tint = mix(ink, float3(0.95, 0.95, 0.99), 0.42);
                outRgb = bg + mVec * tint * 0.10 + dVec * tint * 0.46 * (1.0 - bg);
            } else {
                float3 comp = 1.0 - ink;
                outRgb = bg - mVec * (0.075 * comp + 0.015) - dVec * (0.34 * comp + 0.06);
            }
            outRgb = clamp(mix(bg, outRgb, uVis), 0.0, 1.0);
            return half4(half3(outRgb) * half(uField), half(uField));
        }
    """
}

private const val ToneSteps = 12
private const val RadiusSteps = 50

/** The stage's centre in the field (the mark's place), or null before both are laid out. */
private fun markCentre(visuals: RecognizeVisuals): Offset? {
    val field = visuals.fieldCoords?.takeIf { it.isAttached } ?: return null
    val stage = visuals.stageCoords?.takeIf { it.isAttached } ?: return null
    return field.localPositionOf(stage, Offset(stage.size.width / 2f, stage.size.height / 2f))
}

/** The cover's cells still on their way (arcing inward with the converging field, turning from sheet ink to cover colour). */
private fun DrawScope.drawFlyingCells(
    visuals: RecognizeVisuals,
    colors: RecognizeColors,
    columns: Int,
    rows: Int,
    rowHeight: Float,
    pitch: Float,
    k0: Float,
) {
    val gather = visuals.gather.value
    if (gather <= .003f || gather >= .999f || visuals.cells.isEmpty()) return
    val cover = coverRectInField(visuals) ?: return
    val cell = cover.width / (RecognizeCoverSize.value / SeamDissolveTokens.Pitch.value)
    val p = gather * GatherReach
    val dark = colors.page.luminance() < .4f
    val start = if (dark) lerp(colors.ink, Color(0xFFF2F2FC), .42f) else colors.ink
    val maxDim = max(size.width, size.height).coerceAtLeast(1f)
    for (c in visuals.cells) {
        val local = cellLocal(c, p, cover, columns, rows, rowHeight, pitch, size)
        if (local <= 0f || cellGrowth(local) > 0f) continue
        val (sx, sy) = cellStart(c, columns, rows, rowHeight, pitch)
        val tx = cover.left + c.u * cover.width
        val ty = cover.top + c.v * cover.height
        val dx = tx - sx
        val dy = ty - sy
        val far = (hypot(dx, dy) / maxDim).coerceIn(0f, 1f)
        val arc = sin(PI.toFloat() * local) * .14f * (1f - .35f * far)
        val px = sx + dx * local - dy * arc
        val py = sy + dy * local + dx * arc
        drawCircle(
            color = lerp(start, c.color, (local * 1.15f).coerceAtMost(1f)),
            radius = (k0 * (1.08f + .18f * (1f - local))) * cell,
            center = Offset(px, py),
            alpha = smooth(local / .14f),
        )
    }
}

private const val GatherReach = 1.24f

/** Where a cell starts: a site of the field's own lattice, anywhere on the sheet. */
private fun cellStart(c: CoverCell, columns: Int, rows: Int, rowHeight: Float, pitch: Float): Pair<Float, Float> {
    val row = floor(cellHash((c.seed * 9_173).toInt()) * rows).toInt()
    val column = floor(c.seed * columns).toInt()
    return ((column + .5f + if (row % 2 == 1) .5f else 0f) * pitch) to ((row + .5f) * rowHeight)
}

/** A cell's journey (0 at its site → 1 home): the far ones set off later, each with its own lag. */
private fun cellLocal(c: CoverCell, p: Float, cover: Rect, columns: Int, rows: Int, rowHeight: Float, pitch: Float, field: Size): Float {
    val (sx, sy) = cellStart(c, columns, rows, rowHeight, pitch)
    val far = hypot(sx - (cover.left + c.u * cover.width), sy - (cover.top + c.v * cover.height)) / max(field.width, field.height)
    return smooth((p - (.02f + .48f * far + .16f * cellHash((c.seed * 7_919).toInt()))) / .50f)
}

/** Once home, a cell grows from the field's print to whole print. */
private fun cellGrowth(local: Float): Float = smooth((local - .7f) / .3f)

/** The cover's square in the field, where it is this frame (it moves to the box's bottom end as the Circle grows). */
private fun coverRectInField(visuals: RecognizeVisuals): Rect? {
    val field = visuals.fieldCoords?.takeIf { it.isAttached } ?: return null
    val art = visuals.artCoords?.takeIf { it.isAttached } ?: return null
    val box = art.size.width.toFloat()
    val side = box * (RecognizeCoverSize / RecognizeArtBox)
    val offset = (box - side) / 2f * (1f + visuals.emerge.value)
    return Rect(field.localPositionOf(art, Offset(offset, offset)), Size(side, side))
}

/**
 * The found song: the Circle (WidgetBackdropArtwork's) growing from behind, and the cover, whose cells arrive and
 * grow to whole print inside its own square — masked by them until every one is whole.
 */
@Composable
internal fun RecognizedArtwork(
    coverUrl: String?,
    title: String,
    visuals: RecognizeVisuals,
    colors: () -> RecognizeColors,
    hidden: Boolean,
    modifier: Modifier = Modifier,
    // What stands in for a song with no cover anywhere, on the circle.
    fallback: @Composable () -> Unit = {},
    box: Dp = RecognizeArtBox,
) {
    val circleColor = { colors().cover }
    val side = box * (RecognizeCoverSize / RecognizeArtBox)
    Box(
        modifier
            .size(box)
            .onGloballyPositioned { visuals.artCoords = it }
            .graphicsLayer { alpha = if (hidden) 0f else 1f }
            .drawBehind {
                val e = visuals.emerge.value
                if (e > .002f) {
                    drawCircle(circleColor(), radius = size.minDimension / 2f * smooth(e), alpha = (e * 1.6f).coerceAtMost(1f))
                }
            },
    ) {
        if (coverUrl == null) {
            // No cover anywhere (the account's track has none, nor has ShazamKit): the listening mark at rest on the
            // cover-tint circle, rather than an empty square.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val e = smooth(visuals.emerge.value)
                        alpha = e
                        scaleX = .7f + .3f * e
                        scaleY = scaleX
                    }
                    .semantics { contentDescription = title },
                contentAlignment = Alignment.Center,
            ) { fallback() }
            return@Box
        }
        Box(
            Modifier
                .size(side)
                .offset {
                    val o = ((box - side) / 2f * (1f + visuals.emerge.value)).roundToPx()
                    IntOffset(o, o)
                }
                .coverCellMask(visuals),
        ) {
            ExpressiveMediaArtwork(
                model = coverUrl,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                shape = YoinArtworkShapes.Thumb,
                fallbackIcon = YoinSymbols.MusicNote,
                tonalElevation = 1.dp,
                requestSizePx = 512,
            )
        }
    }
}

/** The cover shows only through its grown cells until all are whole: its square is the clip all along. */
private fun Modifier.coverCellMask(visuals: RecognizeVisuals): Modifier = this
    .graphicsLayer { compositingStrategy = if (visuals.gather.value < .999f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        val gather = visuals.gather.value
        if (gather >= .999f) {
            drawContent()
            return@drawWithContent
        }
        val field = visuals.fieldCoords?.takeIf { it.isAttached }
        val cells = visuals.cells
        if (field == null || cells.isEmpty() || gather <= .003f) return@drawWithContent
        drawContent()
        val lattice = SeamHalftone.lattice(field.size.width.toFloat(), SeamDissolveTokens.Pitch.toPx())
        val rows = (field.size.height / lattice.rowHeight).toInt() + 1
        val cover = coverRectInField(visuals) ?: return@drawWithContent
        val p = gather * GatherReach
        val cell = size.width / (RecognizeCoverSize.value / SeamDissolveTokens.Pitch.value)
        val k0 = SeamHalftone.radiusForCoverage(SeamDissolveTokens.FieldCoverage)
        val fieldSize = Size(field.size.width.toFloat(), field.size.height.toFloat())
        drawIntoCanvas { it.saveLayer(size.toRect(), MaskPaint) }
        for (c in cells) {
            val growth = cellGrowth(cellLocal(c, p, cover, lattice.columns, rows, lattice.rowHeight, lattice.cellWidth, fieldSize))
            if (growth <= 0f) continue
            val radius = (k0 + (SeamDissolveTokens.DotRadius + .06f - k0) * growth) * cell
            drawCircle(Color.Black, radius = radius, center = Offset(c.u * size.width, c.v * size.height))
        }
        drawIntoCanvas { it.restore() }
    }

private val MaskPaint = Paint().apply { blendMode = BlendMode.DstIn }

/** The found cover completes: the confirm haptic, timed to it (at once under reduced motion). */
@Composable
internal fun FoundHaptic(found: Boolean, visuals: RecognizeVisuals) {
    val haptics = rememberYoinHaptics()
    LaunchedEffect(found) {
        if (!found) return@LaunchedEffect
        snapshotFlow { visuals.gather.value }.first { it >= FoundHapticAt }
        haptics.performConfirm()
    }
}

private const val FoundHapticAt = .97f
internal const val WordsAfterGather = .85f

