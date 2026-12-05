package com.gpo.yoin.ui.nowplaying.focusink

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.PowerManager
import android.os.Trace
import android.provider.Settings
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.gpo.yoin.ui.component.SystemBarIconsOverride
import com.gpo.yoin.ui.nowplaying.LyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Focus v15 on Android (owner's prototype yoin-focus-v15.html, docs/FOCUS-V15.md): the cover laid
 * at the top (full-bleed on a phone), its edge running into a slowly turning pool of its own inks,
 * the lyrics riding the pool, gathering out of the ink and bleeding back into it in place when they
 * leave; on a track change the old cover sinks while the new one rises.
 *
 * Frame budget (perf pass 2026-12-05): the pool is rendered OFF the UI thread into a small hardware
 * texture (0.5 px per dp, ≤ 30 Hz) and the composite cross-fades the last two, so the pool reads as
 * continuous motion at a fraction of its cost; the composite is drawn straight into the frame as one
 * shader rect (no offscreen), at ≤ 60 Hz, and only while something moves. Covers and glyph atlases are
 * hardware bitmaps uploaded off the RenderThread. If the pool texture can't be rendered the stage falls
 * back to the layer route (the pool as an offscreen layer under a RenderEffect).
 *
 * Below API 33 (or if a shader fails to build): a still gradient in the pool's colours behind the app's
 * own cover and lyric list. Reduced motion: one still frame, plain cuts.
 */

/** What the Now Playing layouts tell the stage. */
@Stable
class FocusInkHost {
    /** A layout is showing a focus v15 can lay out (the phone column, the enlarged column, the two columns). */
    var eligible by mutableStateOf(false)

    /** The two-column layout reports (cover top-left, lyrics in the right column). */
    var twoColumn by mutableStateOf(false)

    /** The ink lyrics' column (dp): left edge and width. NaN = the stage's own phone rule. */
    var lyricColumn by mutableStateOf(Float.NaN to Float.NaN)

    /** Root px, written on layout, read per frame (plain fields: no recomposition per frame). */
    var controlsTop = Float.NaN
    var titleTop = Float.NaN
    var lyricsTop = Float.NaN
    var lyricsBottom = Float.NaN

    /** 0..1: how much of the cover the stage draws (the layout fades its own cover by this). */
    var coverOwned by mutableFloatStateOf(0f)

    /** 0..1: the same for the lyric list. */
    var lyricsOwned by mutableFloatStateOf(0f)

    /** The stage paints the room: the background's own focus field steps aside. */
    var poolActive by mutableStateOf(false)
}

private class FocusTrackArt(
    val songId: String,
    val key: String,
    val art: Bitmap?,
    val art128: Bitmap?,
    val art32: Bitmap?,
    val light: FocusInkPalette,
    val dark: FocusInkPalette,
    val topLuminance: Float,
    val edge: FocusEdgeShape,
    val smallLight: Bitmap,
    val smallDark: Bitmap,
    val bandLight: Bitmap,
    val bandDark: Bitmap,
) {
    fun palette(dark: Boolean) = if (dark) this.dark else light
    fun small(dark: Boolean) = if (dark) smallDark else smallLight
    fun band(dark: Boolean) = if (dark) bandDark else bandLight
}

private class FocusTrackLyrics(
    val key: String,
    val starts: DoubleArray,
    val layouts: List<FocusLineLayout>,
) : FocusSongClock {
    override val lineCount: Int get() = starts.size
    override fun startSec(i: Int): Double = starts[i]
    val metrics: List<FocusLineMetric> = layouts.map { it.metric }
}

/** A hardware copy (uploaded off the RenderThread, by HWUI's bitmap uploader); the original if that fails. */
private fun Bitmap.toHardware(): Bitmap = runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: this

private fun bitmapOf(argb: IntArray, size: Int): Bitmap =
    Bitmap.createBitmap(argb, size, size, Bitmap.Config.ARGB_8888)

private fun bitmapShader(b: Bitmap, tile: Shader.TileMode = Shader.TileMode.CLAMP): BitmapShader =
    BitmapShader(b, tile, tile).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

/** How heavy the stage may be on this device right now; overridable for measuring (docs/FOCUS-V15.md). */
internal fun focusInkTier(context: Context): FocusInkTier {
    fun flag(tag: String) = runCatching { Log.isLoggable(tag, Log.DEBUG) }.getOrDefault(false)
    if (flag("FocusInkHigh")) return FocusInkTier.High
    if (flag("FocusInkLow")) return FocusInkTier.Low
    val power = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    val lowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    return if (power || lowRam) FocusInkTier.Low else FocusInkTier.Normal
}

private fun debugFlag(tag: String) = runCatching { Log.isLoggable(tag, Log.DEBUG) }.getOrDefault(false)

/**
 * The Focus v15 stage behind the Now Playing content. [focus] is the focus stage's progress (0 at
 * rest), read per frame — the whole enter / exit choreography hangs off it, so it follows the focus
 * spring, interruptible both ways; [coverRoot] the app cover's on-screen rect (root px) it grows from.
 */
@Composable
fun FocusInkStage(
    songId: String,
    coverUrl: String?,
    lyrics: List<LyricLine>,
    positionMs: () -> Long,
    isPlaying: Boolean,
    dark: Boolean,
    skipDirection: Int,
    focus: () -> Float,
    coverRoot: () -> Rect?,
    host: FocusInkHost,
    modifier: Modifier = Modifier,
) {
    val focusNow by rememberUpdatedState(focus)
    val visible by remember { derivedStateOf { host.eligible && focusNow() > 0.001f } }
    if (!visible) {
        SideEffect {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
            host.poolActive = false
        }
        return
    }
    DisposableEffect(host) {
        onDispose {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
            host.poolActive = false
        }
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val reduced = remember(context) { animationsOff(context) }
    val tier = remember(context) { focusInkTier(context) }
    val perf = remember { FocusInkPerf.create() }
    val state = remember { FocusInkStageState(perf, tier) }
    val scope = rememberCoroutineScope()
    val activeSizeDp = (FocusInkParams.FsActive * density.fontScale.coerceAtMost(1.3f)).toFloat()
    val builder = remember(context, density.density, activeSizeDp) {
        FocusInkAtlasBuilder(context, density.density, activeSizeDp)
    }
    val screenWidthDp = LocalWindowInfo.current.containerSize.width / density.density
    val column = host.lyricColumn
    val lyricWidthDp = (if (column.second.isNaN()) screenWidthDp - 48f else column.second).coerceAtLeast(120f)
    state.lyricWidthDp = lyricWidthDp

    // The cover: loaded at screen width, read for its palette and uploaded off the main thread.
    LaunchedEffect(songId, coverUrl) {
        val key = "$songId|$coverUrl"
        if (state.pendingArt?.key == key || state.art?.key == key) return@LaunchedEffect
        val widthPx = (screenWidthDp * density.density).roundToInt().coerceIn(256, 1600)
        val dir = if (skipDirection < 0) -1 else 1
        state.pendingArt = loadTrackArt(context, songId, key, coverUrl, widthPx)
        state.requestDir = dir
    }
    // The lyrics: synced lines only, laid out at the current size, off the main thread.
    val synced = remember(lyrics) { lyrics.filter { it.startMs != null }.sortedBy { it.startMs } }
    LaunchedEffect(songId, synced, builder, lyricWidthDp) {
        val laid = withContext(Dispatchers.Default) {
            FocusTrackLyrics(
                key = songId,
                starts = DoubleArray(synced.size) { synced[it].startMs!! / 1000.0 },
                layouts = focusLayoutLines(synced.map { it.text }, lyricWidthDp, activeSizeDp, builder.measure),
            )
        }
        state.pendingLyrics = laid
    }

    val gpu = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) FocusInkGpu.create(perf) else null
    }
    DisposableEffect(gpu) {
        onDispose { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) gpu?.close() }
    }
    val art = state.art
    SystemBarIconsOverride(lightStatusBars = (art?.topLuminance ?: 0.5f) >= 0.42f, lightNavigationBars = !dark)

    var origin by remember { mutableStateOf(Offset.Zero) }
    val latestPosition by rememberUpdatedState(positionMs)
    val latestPlaying by rememberUpdatedState(isPlaying)
    val latestDark by rememberUpdatedState(dark)
    val latestCoverRoot by rememberUpdatedState(coverRoot)
    val latestSong by rememberUpdatedState(songId)

    if (gpu == null) {
        // API < 33, or a shader that would not build: a still gradient in the pool's colours behind
        // the app's own cover and lyric list.
        SideEffect {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
            host.poolActive = false
        }
        LaunchedEffect(Unit) {
            snapshotFlow { state.pendingArt }.collect { a -> if (a != null) state.art = a }
        }
        StillPool(state, dark, focus, modifier)
        return
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    LaunchedEffect(gpu) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.0 else min(0.1, (now - last) / 1e9)
                last = now
                val t0 = System.nanoTime()
                Trace.beginSection("FocusInk.step")
                val drew = try {
                    state.step(
                    dt = dt,
                    nowNanos = now,
                    gpu = gpu,
                    densityPx = density.density,
                    dark = latestDark,
                    playing = latestPlaying,
                    reduced = reduced,
                    positionMs = latestPosition(),
                    songId = latestSong,
                    focus = focusNow(),
                    coverRoot = latestCoverRoot()?.translate(-origin),
                    origin = origin,
                    host = host,
                    rebuildAtlas = { layouts, regular, bold ->
                        if (state.atlasJob?.isActive != true) {
                            val widthDp = state.lyricWidthDp
                            state.atlasJob = scope.launch {
                                val built = withContext(Dispatchers.Default) {
                                    val a0 = System.nanoTime()
                                    Trace.beginSection("FocusInk.atlas")
                                    try {
                                        runCatching { builder.build(layouts, widthDp, regular, bold, null).toHardware() }
                                            .onFailure {
                                                Log.w(TAG, "focus atlas", it)
                                                state.atlasFailed = true
                                            }.getOrNull()
                                    } finally {
                                        Trace.endSection()
                                        perf.atlas(System.nanoTime() - a0)
                                    }
                                }
                                if (built != null && state.lyricsNow?.layouts === layouts) {
                                    state.atlas = built
                                    state.atlasLayouts = layouts
                                }
                            }
                        }
                    },
                    )
                } finally {
                    Trace.endSection()
                }
                perf.step(System.nanoTime() - t0, drew, gpu.lastSetCalls)
                perf.maybeLog(now) { state.describe() }
            }
        }
    }

    FocusInkLayers(gpu, state, perf, modifier) { origin = it }
}

/**
 * The texture route: one shader rect at screen size. The layer route (fallback): the pool as a small
 * offscreen layer scaled up, under the composite as a RenderEffect.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun FocusInkLayers(
    gpu: FocusInkGpu,
    state: FocusInkStageState,
    perf: FocusInkPerf,
    modifier: Modifier,
    onOrigin: (Offset) -> Unit,
) {
    val density = LocalDensity.current
    val placed = modifier
        .fillMaxSize()
        .onGloballyPositioned {
            onOrigin(it.positionInRoot())
            state.sizePx = it.size.width to it.size.height
        }
    if (!state.layerRoute) {
        val brush = remember(gpu) { ShaderBrush(gpu.composite) }
        Box(
            modifier = placed.drawBehind {
                state.tick.longValue
                if (!state.ready) return@drawBehind
                val t0 = System.nanoTime()
                drawRect(brush)
                perf.record(System.nanoTime() - t0)
            },
        )
        return
    }
    val layerComposite = remember(gpu) { gpu.layerComposite() }
    Box(
        modifier = placed.graphicsLayer {
            state.tick.longValue
            alpha = if (state.ready) 1f else 0f
            renderEffect = RenderEffect.createRuntimeShaderEffect(layerComposite, "uField").asComposeRenderEffect()
        },
    ) {
        val brush = remember(gpu) { ShaderBrush(gpu.poolMain) }
        Box(
            modifier = Modifier
                .layout { measurable, constraints ->
                    // the pool at the tier's px per dp, upscaled by the layer below
                    val wDp = constraints.maxWidth / density.density
                    val hDp = constraints.maxHeight / density.density
                    val k = focusPoolPx(wDp, hDp, state.tier)
                    val pw = (wDp * k).roundToInt().coerceAtLeast(1)
                    val ph = (hDp * k).roundToInt().coerceAtLeast(1)
                    val p = measurable.measure(Constraints.fixed(pw, ph))
                    layout(constraints.maxWidth, constraints.maxHeight) { p.place(0, 0) }
                }
                .graphicsLayer {
                    state.poolTick.longValue
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = state.sizePx.first / size.width.coerceAtLeast(1f)
                    scaleY = state.sizePx.second / size.height.coerceAtLeast(1f)
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawBehind {
                    // re-recorded only when the pool changes (≤ the tier's rate): HWUI reuses the layer otherwise
                    state.poolTick.longValue
                    drawRect(brush)
                },
        )
    }
}

/** A rendered pool texture and when its uniforms were sampled. */
internal class PoolFrame(val bitmap: Bitmap, val stampNanos: Long)

/**
 * The GPU objects: the composite on the UI thread, the pool on its own thread (texture route), or the
 * pool on the UI thread as a layer (layer route).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class FocusInkGpu private constructor(
    val composite: RuntimeShader,
    private val perf: FocusInkPerf,
) {
    private val bound = HashMap<String, Bitmap>()
    private val sent = HashMap<String, FloatArray>()
    private var layer: RuntimeShader? = null
    private val sentLayer = HashMap<String, FloatArray>()

    /** The pool shader used on the UI thread by the layer route (created on first use). */
    val poolMain: RuntimeShader by lazy { RuntimeShader(FocusInkShaders.POOL) }
    private val sentPoolMain = HashMap<String, FloatArray>()

    /** setFloatUniform calls in the last [setComposite] (perf log). */
    var lastSetCalls = 0
        private set

    val grainTile: Bitmap by lazy { bitmapOf(focusGrainTile(), GrainTileSize).toHardware() }
    val granTile: Bitmap by lazy {
        Bitmap.createBitmap(focusGranTile(), GranTileSize, GranTileSize, Bitmap.Config.ARGB_8888).toHardware()
    }

    // ---- the pool thread (texture route) ----
    private var executor: ExecutorService? = null
    private val poolShader: RuntimeShader by lazy { RuntimeShader(FocusInkShaders.POOL) }
    private val poolPaint: Paint by lazy { Paint().apply { shader = poolShader } }
    private val poolSent = HashMap<String, FloatArray>()
    private val poolBound = HashMap<String, Bitmap>()
    private val inFlight = AtomicBoolean(false)

    @Volatile var latestPool: PoolFrame? = null
        private set

    @Volatile var poolFailed = false
        private set

    fun layerComposite(): RuntimeShader = layer ?: RuntimeShader(FocusInkShaders.COMPOSITE_LAYER).also {
        layer = it
        CompositeChildren.forEach { name -> it.setInputShader(name, bitmapShader(BlankBitmap)) }
    }

    /** Uniforms on the active composite, only those whose values changed since the last frame. */
    fun setComposite(layerRoute: Boolean, uniforms: Map<String, FloatArray>) {
        val shader = if (layerRoute) layerComposite() else composite
        val memo = if (layerRoute) sentLayer else sent
        lastSetCalls = setChanged(shader, memo, uniforms)
    }

    fun setPoolMain(uniforms: Map<String, FloatArray>) {
        setChanged(poolMain, sentPoolMain, uniforms)
    }

    private fun setChanged(shader: RuntimeShader, memo: HashMap<String, FloatArray>, uniforms: Map<String, FloatArray>): Int {
        var n = 0
        for ((k, v) in uniforms) {
            val old = memo[k]
            if (old != null && old.contentEquals(v)) continue
            shader.setFloatUniform(k, v)
            memo[k] = v.copyOf()
            n++
        }
        return n
    }

    /** Binds [bitmap] as child [name] of the active composite (re-binds only when it changes). */
    fun bindComposite(layerRoute: Boolean, name: String, bitmap: Bitmap, tile: Shader.TileMode = Shader.TileMode.CLAMP) {
        val shader = if (layerRoute) layerComposite() else composite
        val key = (if (layerRoute) "l:" else "c:") + name
        if (bound[key] === bitmap) return
        bound[key] = bitmap
        shader.setInputShader(name, bitmapShader(bitmap, tile))
    }

    fun bindPoolMain(name: String, bitmap: Bitmap) {
        val key = "m:$name"
        if (bound[key] === bitmap) return
        bound[key] = bitmap
        poolMain.setInputShader(name, bitmapShader(bitmap))
    }

    /**
     * Renders the pool for [uniforms] into a [w] × [h] hardware bitmap on the pool thread (the GPU work
     * runs on the RenderThread through HWUI; the UI thread never waits). False if one is in flight.
     */
    fun requestPool(uniforms: Map<String, FloatArray>, small: Bitmap, band: Bitmap, smallB: Bitmap, w: Int, h: Int, stamp: Long): Boolean {
        if (poolFailed || !inFlight.compareAndSet(false, true)) return false
        val copy = HashMap<String, FloatArray>(uniforms.size)
        for ((k, v) in uniforms) copy[k] = v.copyOf()
        val exec = executor ?: Executors.newSingleThreadExecutor { r -> Thread(r, "FocusInkPool") }.also { executor = it }
        exec.execute {
            val t0 = System.nanoTime()
            Trace.beginSection("FocusInk.pool")
            try {
                setChanged(poolShader, poolSent, copy)
                for ((name, b) in listOf("uSmall" to small, "uBand" to band, "uSmallB" to smallB)) {
                    if (poolBound[name] !== b) {
                        poolBound[name] = b
                        poolShader.setInputShader(name, bitmapShader(b))
                    }
                }
                val picture = Picture()
                picture.beginRecording(w, h).drawPaint(poolPaint)
                picture.endRecording()
                latestPool = PoolFrame(Bitmap.createBitmap(picture, w, h, Bitmap.Config.HARDWARE), stamp)
            } catch (t: Throwable) {
                Log.e(TAG, "Focus v15 pool texture failed; using the layer route", t)
                poolFailed = true
            } finally {
                Trace.endSection()
                perf.pool(System.nanoTime() - t0)
                inFlight.set(false)
            }
        }
        return true
    }

    fun close() {
        executor?.shutdown()
    }

    companion object {
        val CompositeChildren = listOf(
            "uCovA", "uCovA1", "uCovA2", "uCovB", "uCovB1", "uCovB2", "uAtlasR", "uAtlasB", "uGrainTile", "uGranTile",
        )

        fun create(perf: FocusInkPerf): FocusInkGpu? = runCatching {
            FocusInkGpu(RuntimeShader(FocusInkShaders.COMPOSITE), perf).apply {
                // every child bound from the start: nothing is drawn with an unset input
                (CompositeChildren + listOf("uPoolA", "uPoolB")).forEach { composite.setInputShader(it, bitmapShader(BlankBitmap)) }
                listOf("uSmall", "uBand", "uSmallB").forEach { poolShader.setInputShader(it, bitmapShader(BlankBitmap)) }
            }
        }.onFailure { Log.e(TAG, "Focus v15 shaders did not build; using the still pool", it) }.getOrNull()
    }
}

/** Everything the stage keeps between frames. */
private class FocusInkStageState(val perf: FocusInkPerf, val tier: FocusInkTier) {
    val tick = mutableLongStateOf(0L)
    val poolTick = mutableLongStateOf(0L)
    var sizePx = 1 to 1
    var lyricWidthDp = 356f
    var ready = false

    /** The layer route: forced for A/B (`log.tag.FocusInkLayer`), or after the texture route failed. */
    var layerRoute by mutableStateOf(debugFlag("FocusInkLayer"))
    private val uncapped = debugFlag("FocusInk120")

    var pendingArt: FocusTrackArt? by mutableStateOf(null)
    var art: FocusTrackArt? by mutableStateOf(null)
    var pendingLyrics: FocusTrackLyrics? = null
    var lyricsNow: FocusTrackLyrics? = null
    var requestDir = 1

    // track change
    val change = FocusTrackChange()
    var oldArt: FocusTrackArt? = null
    var oldLyrics: FocusTrackLyrics? = null
    var oldSongSec = 0.0
    var oldAtlas: FocusInkAtlas? = null
    var incoming: FocusTrackArt? = null
    var lingering: Triple<List<DoubleArray>, DoubleArray, DoubleArray>? = null
    var paletteSeed = 0f
    var trackSeed = 0f
    var shown: FocusInkShown? = null
    var shownDark = false

    // clocks
    var fieldTime = 14.0
    var songSec = 0.0
    private var lastReported = Long.MIN_VALUE
    private var lastDraw = 0L
    private var lastSig = 0L
    var poolSeed: Pair<Float, Float>? = null

    // pool textures (texture route): the older and the newer one, cross-faded
    private var poolA: PoolFrame? = null
    private var poolB: PoolFrame? = null
    private var lastPoolRequest = 0L
    private val poolSnapshot = HashMap<String, FloatArray>()
    private var poolSize = 1 to 1
    private val uniforms = FocusInkUniforms()

    var atlas: FocusInkAtlas? = null
    var atlasLayouts: List<FocusLineLayout>? = null
    var atlasJob: Job? = null

    /** The glyphs could not be drawn (logged): the app's own lyric list shows instead. */
    @Volatile var atlasFailed = false

    fun describe(): String =
        "route ${if (layerRoute) "layer" else "texture"} tier $tier pool ${poolSize.first}x${poolSize.second} " +
            "screen ${sizePx.first}x${sizePx.second}"

    /** The song clock: the reported position, run on smoothly between its ~250 ms ticks. */
    private fun songClock(dt: Double, reportedMs: Long, playing: Boolean): Double {
        if (reportedMs != lastReported) {
            val rep = reportedMs / 1000.0
            val jump = lastReported == Long.MIN_VALUE || abs(rep - songSec) > 0.35 || !playing
            songSec = if (jump) rep else songSec + (rep - songSec) * 0.25
            lastReported = reportedMs
        } else if (playing) {
            songSec += dt
        }
        return songSec
    }

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** One frame: returns true if it issued a draw. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun step(
        dt: Double,
        nowNanos: Long,
        gpu: FocusInkGpu,
        densityPx: Float,
        dark: Boolean,
        playing: Boolean,
        reduced: Boolean,
        positionMs: Long,
        songId: String,
        focus: Float,
        coverRoot: Rect?,
        origin: Offset,
        host: FocusInkHost,
        rebuildAtlas: (List<FocusLineLayout>, IntRange, IntRange) -> Unit,
    ): Boolean {
        val (widthPx, heightPx) = sizePx
        if (widthPx <= 1 || host.controlsTop.isNaN()) return false
        if (!layerRoute && gpu.poolFailed) layerRoute = true
        val wDp = widthPx / densityPx
        val hDp = heightPx / densityPx
        val poolPx = focusPoolPx(wDp, hDp, tier)
        poolSize = (wDp * poolPx).roundToInt().coerceAtLeast(1) to (hDp * poolPx).roundToInt().coerceAtLeast(1)

        // ---- tracks: the first one cuts in; later ones sink / rise while focus shows ----
        val pending = pendingArt
        if (pending != null && pending !== art && pending !== incoming) {
            val current = art
            if (current == null || reduced || focus < 0.3f) {
                art = pending
                change.settle()
                incoming = null
                lingering = null
            } else if (change.on) {
                // another skip while one is under way: it hurries, this one follows (the latest wins)
                change.begin(reducedMotion = false)
            } else {
                change.request(requestDir)
                change.begin(reducedMotion = false)
                oldArt = current
                incoming = pending
                oldLyrics = lyricsNow
                oldSongSec = songSec
                oldAtlas = atlas?.takeIf { atlasLayouts === lyricsNow?.layouts }
                trackSeed = (Math.random() * 40).toFloat()
            }
        }
        if (change.step(dt)) {
            // half-way: the words and the pool's inks change hands; the old colours linger
            lingering = shown?.inks()
            paletteSeed = (Math.random() * 20).toFloat()
            art = incoming
            lastReported = Long.MIN_VALUE
        }
        if (!change.on && incoming != null) {
            incoming = null
            oldArt = null
            oldLyrics = null
            oldAtlas = null
        }
        // the words follow the cover: a song's lines show once its cover has taken over
        if (!(change.on && !change.swapped)) {
            val pl = pendingLyrics
            val song = art?.songId
            if (pl != null && pl !== lyricsNow && pl.key == song) {
                if (lyricsNow?.key != pl.key) lastReported = Long.MIN_VALUE
                lyricsNow = pl
            } else if (lyricsNow != null && lyricsNow?.key != song) {
                lyricsNow = null
            }
        }
        if (!change.lingerOn) lingering = null
        val a = art ?: return false
        if (poolSeed == null) poolSeed = focusPoolSeed(a.key)
        val target = a.palette(dark)
        val sh = shown
        if (sh == null || shownDark != dark) {
            shown = FocusInkShown(target)
            shownDark = dark
        } else {
            sh.chase(target, chase(dt, FocusInkParams.TrPal))
        }
        val look = shown!!

        // ---- geometry (dp, stage-local): the cover grows from the app cover to its focus rect ----
        val e = focus.coerceIn(0f, 1f)
        val col = host.lyricColumn
        val twoColumn = host.twoColumn
        val row1Raw = (host.controlsTop - origin.y) / densityPx
        val lyricsTop = if (host.lyricsTop.isNaN()) Float.NaN else (host.lyricsTop - origin.y) / densityPx
        fun dp(rootPx: Float, o: Float) = if (rootPx.isNaN()) Float.NaN else (rootPx - o) / densityPx
        val geo = focusStageGeometry(
            widthDp = wDp,
            heightDp = hDp,
            twoColumn = twoColumn,
            lyricLeftDp = col.first,
            lyricWidthDp = lyricWidthDp,
            controlsTopDp = row1Raw,
            titleTopDp = dp(host.titleTop, origin.y),
            lyricsTopDp = lyricsTop,
            lyricsBottomDp = dp(host.lyricsBottom, origin.y),
            appCoverRightDp = (coverRoot?.right ?: 0f) / densityPx,
            appCoverBottomDp = (coverRoot?.bottom ?: 0f) / densityPx,
        )
        val full = geo.coverFull
        val layout = geo.layout
        val frame = geo.frame
        val rest = coverRoot?.let {
            floatArrayOf(it.left / densityPx, it.top / densityPx, it.width / densityPx, it.height / densityPx)
        } ?: full
        val cover = FloatArray(4) { rest[it] + (full[it] - rest[it]) * e }

        // ---- the enter / exit choreography, all on e (docs/FOCUS-V15.md) ----
        val tr = focusTransition(e, densityPx, widthPx.toFloat(), heightPx.toFloat())
        val melt = tr.melt
        val corner = tr.cornerPx
        val lyricsAlpha = tr.lyricsAlpha
        val reveal = tr.reveal

        // ---- clocks ----
        if (playing && !reduced) fieldTime += dt
        val ft = if (reduced) 14.0 else fieldTime
        val song = if (lyricsNow?.key == songId) songClock(dt, positionMs, playing) else songSec
        val phase = change.phase
        val lyr = if (phase.old) oldLyrics else lyricsNow
        val songAt = if (phase.old) oldSongSec else song
        val shownAtlas = if (phase.old) oldAtlas else atlas?.takeIf { atlasLayouts === lyr?.layouts }
        val lines = if (lyr != null && lyr.lineCount > 0) {
            focusLineStates(lyr, lyr.metrics, frame, songAt, reduced, phase)
        } else {
            emptyList()
        }
        if (lyr != null && lines.isNotEmpty() && !phase.old) {
            val win = focusAtlasWindow(lines, lyr.lineCount).let { it.first..min(lyr.lineCount - 1, it.last + 1) }
            val boldWin = focusBoldWindow(lyr.lineAt(songAt).coerceAtLeast(0), lyr.lineCount)
            val have = atlas?.takeIf { atlasLayouts === lyr.layouts }
            if (have == null || !have.holds(win, boldWin)) rebuildAtlas(lyr.layouts, win, boldWin)
        }

        // ---- pool textures: take the newest, cross-fade with the one before ----
        val newest = gpu.latestPool
        if (newest != null && newest !== poolB) {
            poolA = poolB ?: newest
            poolB = newest
        }
        val periodNs = (1e9 / tier.poolHz).toLong()
        val pa = poolA
        val pb = poolB
        val poolMix = if (pa == null || pb == null || pb.stampNanos <= pa.stampNanos) {
            1f
        } else {
            ((nowNanos - periodNs - pa.stampNanos).toFloat() / (pb.stampNanos - pa.stampNanos)).coerceIn(0f, 1f)
        }
        ready = layerRoute || pb != null

        // ---- pace: ≤ 60 Hz (debug: every vsync), and only when something changed ----
        val gap = if (uncapped) 0L else 14_500_000L
        if (nowNanos - lastDraw < gap) return false
        val sig = signature(ft, songAt, e, poolMix, change, cover, lines.size, shownAtlas, a, dark, frame.row1, frame.winTop, ready)
        val poolDue = nowNanos - lastPoolRequest >= periodNs
        if (sig == lastSig && !poolDue) return false

        val coverA = (if (change.on) oldArt else a) ?: a
        val coverB = (if (change.on) incoming else a) ?: a
        val input = FocusInkFrameInput(
            widthDp = wDp, heightDp = hDp, density = densityPx, poolPx = poolPx, dark = dark,
            fieldTime = ft, spin = change.spin, poolSeed = poolSeed!!, shown = look,
            lingering = lingering, paletteSpread = change.paletteSpread, paletteSeed = paletteSeed,
            cover = cover, coverOn = coverA.art != null,
            coverSizeA = (coverA.art?.width ?: 1).toFloat() to (coverA.art?.height ?: 1).toFloat(),
            coverSizeB = (coverB.art?.width ?: 1).toFloat() to (coverB.art?.height ?: 1).toFloat(),
            edge = a.edge, coverTopLuminance = a.topLuminance, track = change, trackSeed = trackSeed,
            frame = frame, lines = if (shownAtlas == null) emptyList() else lines,
            metrics = lyr?.metrics.orEmpty(), slots = { shownAtlas?.slot(it) },
            stirs = if (lyr != null && !reduced) focusStirs(lines, lyr.metrics, frame, change.on) else emptyList(),
            poolMix = poolMix,
            poolScale = poolSize.first / widthPx.toFloat(),
            quality = tier.quality,
            layout = layout,
            reveal = reveal,
            coverCorner = corner,
            melt = melt,
            lyricsAlpha = lyricsAlpha,
        )
        focusInkUniforms(input, uniforms)
        val old = oldArt ?: a

        // the pool: a new texture when it is due and something in it changed
        if (poolDue && !poolSame(uniforms.pool)) {
            if (layerRoute) {
                gpu.setPoolMain(uniforms.pool)
                gpu.bindPoolMain("uSmall", a.small(dark))
                gpu.bindPoolMain("uBand", a.band(dark))
                gpu.bindPoolMain("uSmallB", old.small(dark))
                poolTick.longValue++
                rememberPool(uniforms.pool, nowNanos)
            } else if (gpu.requestPool(uniforms.pool, a.small(dark), a.band(dark), old.small(dark), poolSize.first, poolSize.second, nowNanos)) {
                rememberPool(uniforms.pool, nowNanos)
            }
        }
        if (sig == lastSig) return false
        lastSig = sig
        lastDraw = nowNanos

        host.coverOwned = if (a.art != null && ready) 1f else 0f
        host.lyricsOwned = if (lyr != null && lyr.lineCount > 0 && !atlasFailed && ready) lyricsAlpha else 0f
        host.poolActive = ready

        val lr = layerRoute
        gpu.setComposite(lr, uniforms.composite)
        val blank = BlankBitmap
        gpu.bindComposite(lr, "uCovA", coverA.art ?: blank)
        gpu.bindComposite(lr, "uCovA1", coverA.art128 ?: blank)
        gpu.bindComposite(lr, "uCovA2", coverA.art32 ?: blank)
        gpu.bindComposite(lr, "uCovB", coverB.art ?: blank)
        gpu.bindComposite(lr, "uCovB1", coverB.art128 ?: blank)
        gpu.bindComposite(lr, "uCovB2", coverB.art32 ?: blank)
        gpu.bindComposite(lr, "uAtlasR", shownAtlas?.regular ?: blank)
        gpu.bindComposite(lr, "uAtlasB", shownAtlas?.bold ?: blank)
        gpu.bindComposite(lr, "uGrainTile", gpu.grainTile, Shader.TileMode.REPEAT)
        gpu.bindComposite(lr, "uGranTile", gpu.granTile, Shader.TileMode.REPEAT)
        if (!lr) {
            gpu.bindComposite(false, "uPoolA", (pa ?: pb)?.bitmap ?: blank)
            gpu.bindComposite(false, "uPoolB", pb?.bitmap ?: blank)
        }
        tick.longValue++
        return true
    }

    private fun poolSame(pool: Map<String, FloatArray>): Boolean {
        if (poolSnapshot.size != pool.size) return false
        for ((k, v) in pool) if (!(poolSnapshot[k]?.contentEquals(v) ?: false)) return false
        return true
    }

    private fun rememberPool(pool: Map<String, FloatArray>, now: Long) {
        for ((k, v) in pool) {
            val s = poolSnapshot[k]
            if (s != null && s.size == v.size) v.copyInto(s) else poolSnapshot[k] = v.copyOf()
        }
        lastPoolRequest = now
    }

    /** A cheap fingerprint of everything that changes the composite. */
    private fun signature(
        ft: Double,
        songAt: Double,
        e: Float,
        poolMix: Float,
        change: FocusTrackChange,
        cover: FloatArray,
        lineCount: Int,
        atlas: FocusInkAtlas?,
        art: FocusTrackArt,
        dark: Boolean,
        row1: Float,
        winTop: Float,
        ready: Boolean,
    ): Long {
        var h = 1125899906842597L
        fun add(x: Long) {
            h = 31 * h + x
        }
        add(ft.toBits())
        add(songAt.toBits())
        add(e.toBits().toLong())
        add(poolMix.toBits().toLong())
        add(change.m.toBits())
        add(change.spin.toBits())
        add(change.linger.toBits())
        for (v in cover) add(v.toBits().toLong())
        add(lineCount.toLong())
        add(System.identityHashCode(atlas).toLong())
        add(System.identityHashCode(art).toLong())
        add(if (dark) 1 else 0)
        add(row1.toBits().toLong())
        add(winTop.toBits().toLong())
        add(if (ready) 1 else 0)
        add(System.identityHashCode(poolB).toLong())
        return h
    }
}

internal val BlankBitmap: Bitmap by lazy {
    createBitmap(2, 2).apply { eraseColor(android.graphics.Color.BLACK) }
}

/** "Remove animations" (animator duration scale 0): Focus shows one still frame. */
private fun animationsOff(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

private fun FocusInkAtlas.toHardware(): FocusInkAtlas = withBitmaps(regular.toHardware(), bold?.toHardware())

/** Loads one track's cover at [widthPx], reads its Focus palette and uploads its textures off the main thread. */
private suspend fun loadTrackArt(
    context: Context,
    songId: String,
    key: String,
    url: String?,
    widthPx: Int,
): FocusTrackArt {
    val bitmap = url?.let {
        runCatching {
            val request = ImageRequest.Builder(context).data(it).size(widthPx, widthPx).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
    }
    return withContext(Dispatchers.Default) {
        val art = bitmap?.let { b ->
            if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        }
        val source = art?.let { b ->
            val px = IntArray(b.width * b.height)
            b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            FocusInkSource.from(px, b.width, b.height)
        } ?: FocusInkSource(IntArray(40 * 40) { 0xFF808080.toInt() }, IntArray(32 * 32) { 0xFF808080.toInt() }, 0.2f)
        val art128 = art?.scale(128, 128)
        val art32 = art128?.scale(64, 64)?.scale(32, 32)
        val light = focusInkPalette(source, dark = false)
        val darkPal = focusInkPalette(source, dark = true)
        FocusTrackArt(
            songId = songId,
            key = key,
            art = art?.toHardware(),
            art128 = art128?.toHardware(),
            art32 = art32?.toHardware(),
            light = light,
            dark = darkPal,
            topLuminance = source.topLuminance,
            edge = FocusEdgeShape.of(key),
            smallLight = bitmapOf(light.small, 32).toHardware(),
            smallDark = bitmapOf(darkPal.small, 32).toHardware(),
            bandLight = bitmapOf(light.band, 32).toHardware(),
            bandDark = bitmapOf(darkPal.band, 32).toHardware(),
        )
    }
}

/** API < 33: the pool's colours as a still gradient (no shader), under the app's own cover and lyrics. */
@Composable
private fun StillPool(state: FocusInkStageState, dark: Boolean, focus: () -> Float, modifier: Modifier) {
    val art = state.art ?: return
    val pal = art.palette(dark)
    val colors = remember(pal) {
        val l = if (dark) pal.darkMean else pal.lightMean
        val inks = pal.area.map { lab -> Color(labToRgb(doubleArrayOf(l, lab[1] * 1.5, lab[2] * 1.5)).toArgb()) }
        val accent = Color(labToRgb(pal.accent).toArgb())
        listOf(inks[0], inks[1], inks.getOrElse(2) { inks[0] }, accent.copy(alpha = 0.55f), inks[0])
    }
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = sstep(0.0, 0.35, focus().toDouble()).toFloat() }
            .drawBehind {
                drawRect(Brush.verticalGradient(colors.take(3) + colors[4]))
                drawRect(
                    Brush.radialGradient(
                        listOf(colors[3], Color.Transparent),
                        center = Offset(size.width * 0.78f, size.height * 0.7f),
                        radius = size.width * 0.7f,
                    ),
                )
            },
    )
}

private const val TAG = "FocusInk"
