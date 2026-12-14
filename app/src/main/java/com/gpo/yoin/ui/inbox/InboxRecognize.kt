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
 * 听歌识曲 in the "+" sheet (docs/design.md › Inbox; prototype v3, owner-approved 2026-12-07).
 *
 * Listening is Pixel Now Playing's structure made Yoin's: the sheet takes a faint primary tint, a dark Cookie9 sits in
 * the middle with a tiny abstract mark (a dot and two bars, the bars on the microphone's level), a lighter Cookie9 halo
 * breathes behind it and follows the level a little, and the whole sheet (handle and navigation bar included) is the
 * bottom field's halftone (SeamHalftone / SeamDissolveTokens: 6dp staggered lattice, opening up toward the foot, 16–32%
 * eased to the page), printed sparse and loose in slow drifts rather than as an even screen (YOI-65), with a faint ring
 * crossing it once a breath.
 *
 * Found: those dots are the cover's own cells. They gather from anywhere on the sheet while the mark shrinks away, grow
 * to whole print inside the cover's square (its edge is the clip from the first grown cell, so nothing snaps straight
 * at the end), and the round shape (WidgetBackdropArtwork's Circle) grows from behind it at the same time; the sheet
 * tints to the cover's colour. Nothing is added until 加入收件箱.
 */

/** The cover's side in the sheet and its box (the Circle), as WidgetBackdropArtwork's 72%. */
internal val RecognizeCoverSize = 150.dp
internal val RecognizeArtBox = 208.dp
private val MarkRadius = 52.dp
private val StageHeight = 268.dp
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
            launch { visuals.field.go(if (showsField) 1f else 0f, slow) }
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
    LaunchedEffect(clockActive, reduced) {
        if (!clockActive || reduced) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (isActive) {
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
 * The recognition's content in the sheet: the stage (the mark, or the found song forming), the words, the actions.
 * No 取消: back, or a tap above the sheet, closes it and stops listening.
 */
@Composable
internal fun InboxRecognizeContent(
    state: InboxRecognizeState,
    visuals: RecognizeVisuals,
    colors: () -> RecognizeColors,
    quietHint: Boolean,
    onIdentify: () -> Unit,
    onAllowMic: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onCancel: () -> Unit,
    onAddToInbox: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val permission = state is InboxRecognizeState.Rationale || state is InboxRecognizeState.Denied
    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(if (permission) 20.dp else 8.dp))
        if (!permission) {
            RecognizeStage(state, visuals, colors)
            // The song's words and buttons wait for its cover to be mostly there.
            val coverReady by remember(visuals) { derivedStateOf { visuals.gather.value >= WordsAfterGather } }
            RecognizeWords(state, quietHint, coverReady, onIdentify, onAddToInbox = {
                haptics.performClick()
                onAddToInbox()
            })
        } else {
            PermissionContent(state, onAllowMic, onOpenAppSettings, onCancel)
        }
    }
}

/** The stage: the listening mark, and the found song forming over it; the field around it is the sheet's. */
@Composable
private fun RecognizeStage(state: InboxRecognizeState, visuals: RecognizeVisuals, colors: () -> RecognizeColors) {
    val cookie = remember { MaterialShapes.Cookie9Sided.toPath().asComposePath() }
    val listening = stringResource(R.string.inbox_identify_listening)
    Box(
        Modifier
            .fillMaxWidth()
            .height(StageHeight)
            .onGloballyPositioned { visuals.stageCoords = it }
            .semantics { if (state == InboxRecognizeState.Listening) contentDescription = listening },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) { drawMark(visuals, colors(), cookie) }
        val hit = (state as? InboxRecognizeState.Found)?.hit ?: (state as? InboxRecognizeState.Adding)?.hit
        if (hit != null) {
            RecognizedArtwork(
                coverUrl = hit.coverUrl,
                title = hit.title,
                visuals = visuals,
                colors = colors,
                cookie = cookie,
                // Adding: the flight (above the sheet) carries it from here.
                hidden = state is InboxRecognizeState.Adding,
            )
        }
    }
}

/** Pixel Now Playing's mark, in Yoin's Cookie9: the dark cookie, the lighter halo breathing behind it, the glyph. */
private fun DrawScope.drawMark(visuals: RecognizeVisuals, colors: RecognizeColors, cookie: Path) {
    val mark = visuals.mark.value
    if (mark <= .01f) return
    val breath = visuals.breath.value
    val time = visuals.time
    val b = (1f - cos((time / BreathSeconds % 1f) * 2f * PI.toFloat())) / 2f
    val grow = .6f + .4f * smooth(mark)
    val r = MarkRadius.toPx()
    val quiet = visuals.quiet.value
    // The halo: the slow breath, plus the level (smoothed), a little.
    val halo = 1f + breath * (.1f + .16f * b) + .14f * visuals.haloLevel.value
    drawCookie(cookie, r * halo * grow, time * .014f * breath, colors.halo, mark * (1f - .6f * quiet))
    drawCookie(cookie, r * grow, -time * .0056f * breath, lerp(colors.mark, colors.halo, .55f * quiet), mark)
    // The glyph: a dot and two bars, the bars on the level (or a slow idle sway when the level isn't known).
    val level = if (visuals.levelKnown) visuals.barLevel.value else .25f + .2f * sin(time * 2.1f)
    val dp = density
    val barW = 5f * dp
    fun bar(x: Float, h: Float) {
        drawRoundRect(
            color = colors.glyph,
            topLeft = Offset(center.x + x * dp - barW / 2f, center.y - h * dp / 2f),
            size = Size(barW, h * dp),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f),
            alpha = mark,
        )
    }
    drawCircle(colors.glyph, radius = 4.2f * dp * grow, center = Offset(center.x - 9f * dp, center.y + 5f * dp), alpha = mark)
    bar(1.5f, (16f + 7f * level * breath) * grow)
    bar(10f, (9f + 6f * level * breath * (1f - b * .4f)) * grow)
}

private fun DrawScope.drawCookie(cookie: Path, radius: Float, turns: Float, color: Color, alpha: Float) {
    translate(center.x - radius, center.y - radius) {
        rotate(turns * 360f, pivot = Offset(radius, radius)) {
            scale(radius * 2f, pivot = Offset.Zero) { drawPath(cookie, color, alpha = alpha.coerceIn(0f, 1f)) }
        }
    }
}

/**
 * The found song: the Circle (WidgetBackdropArtwork's) growing from behind, and the cover, whose cells arrive and
 * grow to whole print inside its own square — masked by them until every one is whole.
 */
@Composable
private fun RecognizedArtwork(
    coverUrl: String?,
    title: String,
    visuals: RecognizeVisuals,
    colors: () -> RecognizeColors,
    cookie: Path,
    hidden: Boolean,
) {
    val circleColor = { colors().cover }
    Box(
        Modifier
            .size(RecognizeArtBox)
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
            // No cover anywhere (the account's track has none, nor has ShazamKit): the designed fallback, the
            // listening mark at rest on the cover-tint circle, rather than an empty square.
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = title }) {
                val c = colors()
                val e = smooth(visuals.emerge.value)
                if (e <= .002f) return@Canvas
                val r = MarkRadius.toPx() * (.7f + .3f * e)
                drawCookie(cookie, r, 0f, c.mark, e)
                val dp = density
                val barW = 5f * dp
                drawCircle(c.glyph, radius = 4.2f * dp, center = Offset(center.x - 9f * dp, center.y + 5f * dp), alpha = e)
                for ((x, h) in listOf(1.5f to 16f, 10f to 9f)) {
                    drawRoundRect(
                        color = c.glyph,
                        topLeft = Offset(center.x + x * dp - barW / 2f, center.y - h * dp / 2f),
                        size = Size(barW, h * dp),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f),
                        alpha = e,
                    )
                }
            }
            return@Box
        }
        Box(
            Modifier
                .size(RecognizeCoverSize)
                .offset {
                    val o = ((RecognizeArtBox - RecognizeCoverSize) / 2f * (1f + visuals.emerge.value)).roundToPx()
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

/** The words under the stage, and the actions: none while listening (back or a tap above closes). */
@Composable
private fun RecognizeWords(
    state: InboxRecognizeState,
    quietHint: Boolean,
    coverReady: Boolean,
    onIdentify: () -> Unit,
    onAddToInbox: () -> Unit,
) {
    val words = wordsOf(state, quietHint)
    AnimatedContent(
        targetState = if (words.kind == WordsKind.Found && !coverReady) Words(WordsKind.Gone) else words,
        transitionSpec = {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard)
                .togetherWith(YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                .using(
                    SizeTransform(clip = false) { _, _ ->
                        YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard, expressiveScheme = MotionScheme.standard())
                    },
                )
        },
        contentKey = { it.kind },
        label = "inboxRecognizeWords",
    ) { words ->
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Read out as one line when it changes: 正在听… / 找到了 + the song / 未能识别这首歌.
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (words.eyebrow != null) {
                    Text(stringResource(words.eyebrow), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    words.headline ?: "",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (words.body != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        words.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 360.dp),
                    )
                }
            }
            if (words.kind == WordsKind.Found || words.kind == WordsKind.Retry) {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    YoinFilledTonalButton(
                        onClick = onIdentify,
                        contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
                        modifier = Modifier.handPointer(),
                    ) {
                        Text(stringResource(R.string.inbox_identify_retry))
                    }
                    if (words.kind == WordsKind.Found) {
                        YoinButton(
                            onClick = onAddToInbox,
                            contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
                            modifier = Modifier.handPointer(),
                        ) {
                            Text(stringResource(R.string.inbox_sheet_add))
                        }
                    }
                }
            }
        }
    }
}

private enum class WordsKind { Listening, Quiet, Matching, Found, Retry, Gone }

private data class Words(val kind: WordsKind, val eyebrow: Int? = null, val headline: String? = null, val body: String? = null)

@Composable
private fun wordsOf(state: InboxRecognizeState, quietHint: Boolean): Words = when (state) {
    InboxRecognizeState.Listening -> if (quietHint) {
        Words(WordsKind.Quiet, headline = stringResource(R.string.inbox_identify_listening), body = stringResource(R.string.inbox_identify_quiet))
    } else {
        Words(WordsKind.Listening, headline = stringResource(R.string.inbox_identify_listening), body = stringResource(R.string.inbox_identify_listening_hint))
    }
    InboxRecognizeState.Matching -> Words(WordsKind.Matching, headline = stringResource(R.string.inbox_identify_matching))
    is InboxRecognizeState.Found -> Words(WordsKind.Found, R.string.inbox_identify_found, state.hit.title, state.hit.line)
    is InboxRecognizeState.Adding -> Words(WordsKind.Gone, R.string.inbox_identify_found, state.hit.title, state.hit.line)
    InboxRecognizeState.NoMatch -> Words(
        WordsKind.Retry,
        headline = stringResource(R.string.inbox_identify_no_match),
        body = stringResource(R.string.inbox_identify_no_match_hint),
    )
    is InboxRecognizeState.Failed -> Words(
        WordsKind.Retry,
        headline = stringResource(
            when (state.reason) {
                RecognitionError.Network -> R.string.inbox_identify_failed_network
                RecognitionError.Microphone -> R.string.inbox_identify_failed_microphone
                RecognitionError.PermissionMissing -> R.string.inbox_identify_mic_denied
                RecognitionError.Unauthorized, RecognitionError.Unavailable -> R.string.inbox_identify_failed_unavailable
            },
        ),
    )
    else -> Words(WordsKind.Gone)
}

/** Before Android asks, and after it said no. */
@Composable
private fun PermissionContent(state: InboxRecognizeState, onAllowMic: () -> Unit, onOpenAppSettings: () -> Unit, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 280.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(72.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialShapes.Cookie9Sided.toShape()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        val denied = state as? InboxRecognizeState.Denied
        Text(
            stringResource(if (denied != null) R.string.inbox_identify_mic_denied else R.string.inbox_identify_mic_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (denied == null) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.inbox_identify_mic_body, (SongRecognizer.MAX_LISTEN_MS / 1000).toInt()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes(), modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.inbox_identify_mic_not_now))
            }
            YoinButton(
                onClick = if (denied?.permanent == true) onOpenAppSettings else onAllowMic,
                contentPadding = YoinButtonDefaults.ExpressiveContentPadding,
                modifier = Modifier.handPointer(),
            ) {
                Text(
                    stringResource(
                        when {
                            denied == null -> R.string.inbox_identify_mic_continue
                            denied.permanent -> R.string.inbox_identify_mic_settings
                            else -> R.string.inbox_identify_mic_allow
                        },
                    ),
                )
            }
        }
    }
}

/** The colours of the sheet while recognizing, from the theme and the found cover's backdrop colour. */
@Composable
internal fun recognizeColors(page: Color, cover: Color, coverMix: Float): RecognizeColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < .4f
    val baseInk = if (dark) scheme.primaryContainer else scheme.onPrimaryContainer
    return RecognizeColors(
        page = page,
        ink = lerp(baseInk, cover, (if (dark) .6f else .7f) * coverMix),
        cover = cover,
        mark = if (dark) scheme.primaryContainer else scheme.onPrimaryContainer,
        halo = if (dark) scheme.primary.copy(alpha = .28f) else scheme.primaryContainer.copy(alpha = .75f),
        glyph = if (dark) scheme.onPrimaryContainer else scheme.primaryContainer,
    )
}

/** The sheet's colour: a faint primary tint while recognizing, the cover's colour once found (Pixel's tinted screen). */
@Composable
internal fun recognizeSheetColor(base: Color, listenTint: Float, cover: Color, coverTint: Float): Color {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < .4f
    val listen = lerp(base, scheme.primaryContainer, (if (dark) .14f else .42f) * listenTint)
    return lerp(listen, cover, (if (dark) .2f else .12f) * coverTint)
}


@Preview(showBackground = true)
@Composable
private fun InboxRecognizeListeningPreview() {
    YoinTheme {
        val visuals = rememberRecognizeVisuals()
        LaunchedEffect(Unit) {
            visuals.field.snapTo(1f)
            visuals.mark.snapTo(1f)
            visuals.breath.snapTo(1f)
        }
        val colors = recognizeColors(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.tertiary, 0f)
        InboxRecognizeContent(
            state = InboxRecognizeState.Listening,
            visuals = visuals,
            colors = { colors },
            quietHint = false,
            onIdentify = {},
            onAllowMic = {},
            onOpenAppSettings = {},
            onCancel = {},
            onAddToInbox = {},
            modifier = Modifier.recognizeField(visuals) { colors },
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun InboxRecognizeFoundPreview() {
    YoinTheme {
        val visuals = rememberRecognizeVisuals()
        LaunchedEffect(Unit) {
            visuals.field.snapTo(1f)
            visuals.gather.snapTo(1f)
            visuals.emerge.snapTo(1f)
        }
        val colors = recognizeColors(MaterialTheme.colorScheme.surfaceContainerLow, Color(0xFF7F3934), 1f)
        InboxRecognizeContent(
            state = InboxRecognizeState.Found(
                InboxHitUi(
                    key = "preview",
                    kind = InboxKind.Song,
                    title = "Heaven or Las Vegas",
                    line = "Cocteau Twins · Heaven or Las Vegas",
                    coverUrl = null,
                    inInbox = false,
                    draft = InboxDraft(InboxKind.Song, "Heaven or Las Vegas", "Cocteau Twins", origin = InboxOrigin.Recognized),
                ),
            ),
            visuals = visuals,
            colors = { colors },
            quietHint = false,
            onIdentify = {},
            onAllowMic = {},
            onOpenAppSettings = {},
            onCancel = {},
            onAddToInbox = {},
            modifier = Modifier.recognizeField(visuals) { colors },
        )
    }
}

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
private const val WordsAfterGather = .85f

