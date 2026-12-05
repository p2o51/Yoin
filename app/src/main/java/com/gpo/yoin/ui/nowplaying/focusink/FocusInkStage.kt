package com.gpo.yoin.ui.nowplaying.focusink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Focus v15 on Android (owner's prototype yoin-focus-v15.html, docs/FOCUS-V15.md): the cover laid
 * full-bleed at the top, its bottom running into a slowly turning pool of its own inks, the lyrics
 * riding the pool's left side — gathering out of the ink behind the PAUSE row, bleeding back into it
 * in place when they leave at the top — and on a track change the old cover sinking while the new
 * one rises, the old colours lingering in pockets of the pool.
 *
 * API 33+: two AGSL passes (FocusInkShaders) — the pool at 1 px per dp in an offscreen layer, and a
 * full-resolution RenderEffect over it that lays the cover and the lyrics. Below 33 (or if a
 * shader fails to build): a still gradient in the pool's colours behind the app's own cover and
 * lyric list. Reduced motion: one still frame, plain cuts.
 */

/** What the single column tells the stage. */
@Stable
class FocusInkHost {
    /** The phone column is showing a focus v15 can lay out (false: tablets, short windows, no lyric list). */
    var eligible by mutableStateOf(false)

    /** Root px, written on layout, read per frame (not snapshot state: no recomposition per frame). */
    var controlsTop = Float.NaN
    var titleTop = Float.NaN

    /** 0..1: how much of the cover the stage draws (the column fades its own cover by this). */
    var coverOwned by mutableFloatStateOf(0f)

    /** 0..1: the same for the lyric list. */
    var lyricsOwned by mutableFloatStateOf(0f)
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
) {
    fun palette(dark: Boolean) = if (dark) this.dark else light
    val smallLight: Bitmap by lazy { bitmapOf(light.small, 32) }
    val smallDark: Bitmap by lazy { bitmapOf(dark.small, 32) }
    val bandLight: Bitmap by lazy { bitmapOf(light.band, 32) }
    val bandDark: Bitmap by lazy { bitmapOf(dark.band, 32) }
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

private fun bitmapOf(argb: IntArray, size: Int): Bitmap = Bitmap.createBitmap(argb, size, size, Bitmap.Config.ARGB_8888)

private fun bitmapShader(b: Bitmap): BitmapShader =
    BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

/**
 * The Focus v15 stage behind the Now Playing content. [focus] is the focus stage's progress (0 at
 * rest), read per frame; [coverRoot] the app cover's on-screen rect (root px) it grows from.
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
        }
        return
    }
    DisposableEffect(host) {
        onDispose {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
        }
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val reduced = remember(context) { animationsOff(context) }
    val state = remember { FocusInkStageState() }
    val scope = rememberCoroutineScope()
    val activeSizeDp = (FocusInkParams.FsActive * density.fontScale.coerceAtMost(1.3f)).toFloat()
    val builder = remember(context, density.density, activeSizeDp) {
        FocusInkAtlasBuilder(context, density.density, activeSizeDp)
    }
    val screenWidthDp = LocalWindowInfo.current.containerSize.width / density.density
    val lyricWidthDp = (screenWidthDp - 2 * FocusInkParams.LyricX.toFloat()).coerceAtLeast(120f)
    state.lyricWidthDp = lyricWidthDp

    // The cover: loaded at screen width, read for its palette off the main thread.
    LaunchedEffect(songId, coverUrl) {
        val key = "$songId|$coverUrl"
        if (state.pendingArt?.key == key || state.art?.key == key) return@LaunchedEffect
        val widthPx = (screenWidthDp * density.density).roundToInt().coerceIn(256, 1600)
        val dir = if (skipDirection < 0) -1 else 1
        state.pendingArt = loadTrackArt(context, songId, key, coverUrl, widthPx)
        state.requestDir = dir
    }
    // The lyrics: synced lines only, laid out at the current size.
    val synced = remember(lyrics) { lyrics.filter { it.startMs != null }.sortedBy { it.startMs } }
    LaunchedEffect(songId, synced, builder, lyricWidthDp) {
        val widthDp = lyricWidthDp
        val laid = withContext(Dispatchers.Default) {
            FocusTrackLyrics(
                key = songId,
                starts = DoubleArray(synced.size) { synced[it].startMs!! / 1000.0 },
                layouts = focusLayoutLines(synced.map { it.text }, widthDp, activeSizeDp, builder.measure),
            )
        }
        state.pendingLyrics = laid
    }

    val shaders = remember { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) FocusInkGpu.create() else null }
    val art = state.art
    val topLum = art?.topLuminance ?: 0.5f
    SystemBarIconsOverride(lightStatusBars = topLum >= 0.42f, lightNavigationBars = !dark)

    var origin by remember { mutableStateOf(Offset.Zero) }
    val latestPosition by rememberUpdatedState(positionMs)
    val latestPlaying by rememberUpdatedState(isPlaying)
    val latestDark by rememberUpdatedState(dark)
    val latestCoverRoot by rememberUpdatedState(coverRoot)
    val latestSong by rememberUpdatedState(songId)

    if (shaders == null) {
        // API < 33, or a shader that would not build: a still gradient in the pool's colours behind
        // the app's own cover and lyric list.
        SideEffect {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
        }
        LaunchedEffect(Unit) {
            snapshotFlow { state.pendingArt }.collect { a -> if (a != null) state.art = a }
        }
        StillPool(state, dark, focus, modifier)
        return
    }

    LaunchedEffect(shaders) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.0 else min(0.1, (now - last) / 1e9)
                last = now
                state.step(
                    dt = dt,
                    nowNanos = now,
                    shaders = shaders,
                    widthPx = state.sizePx.first,
                    heightPx = state.sizePx.second,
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
                    rebuildAtlas = { layouts, regular, bold, previous ->
                        if (state.atlasJob?.isActive != true) {
                            val widthDp = state.lyricWidthDp
                            state.atlasJob = scope.launch {
                                val built = withContext(Dispatchers.Default) {
                                    runCatching { builder.build(layouts, widthDp, regular, bold, previous) }
                                        .onFailure {
                                            Log.w(TAG, "focus atlas", it)
                                            state.atlasFailed = true
                                        }.getOrNull()
                                }
                                if (built != null && state.lyricsNow?.layouts === layouts) {
                                    state.atlas = built
                                    state.atlasLayouts = layouts
                                }
                            }
                        }
                    },
                )
            }
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        FocusInkLayers(shaders, state, modifier) { origin = it }
    }
}

/** The pool's offscreen layer and the composite RenderEffect over it. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun FocusInkLayers(
    shaders: FocusInkGpu,
    state: FocusInkStageState,
    modifier: Modifier,
    onOrigin: (Offset) -> Unit,
) {
    val density = LocalDensity.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned {
                onOrigin(it.positionInRoot())
                state.sizePx = it.size.width to it.size.height
            }
            .graphicsLayer {
                state.tick.longValue
                alpha = state.alpha
                renderEffect = RenderEffect.createRuntimeShaderEffect(shaders.composite, "uField")
                    .asComposeRenderEffect()
            },
    ) {
        val brush = remember(shaders) { ShaderBrush(shaders.pool) }
        Box(
            modifier = Modifier
                .layout { measurable, constraints ->
                    // the pool at ~1 px per dp (focusPoolPx), upscaled by the layer below
                    val wDp = constraints.maxWidth / density.density
                    val hDp = constraints.maxHeight / density.density
                    val k = focusPoolPx(wDp, hDp)
                    val pw = (wDp * k).roundToInt().coerceAtLeast(1)
                    val ph = (hDp * k).roundToInt().coerceAtLeast(1)
                    val p = measurable.measure(Constraints.fixed(pw, ph))
                    layout(constraints.maxWidth, constraints.maxHeight) { p.place(0, 0) }
                }
                .graphicsLayer {
                    state.tick.longValue
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = state.sizePx.first / size.width.coerceAtLeast(1f)
                    scaleY = state.sizePx.second / size.height.coerceAtLeast(1f)
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawBehind {
                    state.tick.longValue
                    drawRect(brush)
                },
        )
    }
}

/** The two AGSL passes, built once. Null (with a log) if this device's AGSL rejects them. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class FocusInkGpu private constructor(val pool: RuntimeShader, val composite: RuntimeShader) {
    private val bound = HashMap<String, Bitmap>()

    fun set(shader: RuntimeShader, uniforms: Map<String, FloatArray>) {
        for ((k, v) in uniforms) shader.setFloatUniform(k, v)
    }

    /** Binds [bitmap] as child [name] of [shader] (re-binds only when the bitmap changes). */
    fun bind(shader: RuntimeShader, name: String, bitmap: Bitmap) {
        val key = (if (shader === pool) "p:" else "c:") + name
        if (bound[key] === bitmap) return
        bound[key] = bitmap
        shader.setInputShader(name, bitmapShader(bitmap))
    }

    companion object {
        private val PoolChildren = listOf("uSmall", "uBand", "uSmallB")
        private val CompositeChildren =
            listOf("uCovA", "uCovA1", "uCovA2", "uCovB", "uCovB1", "uCovB2", "uAtlasR", "uAtlasB")

        fun create(): FocusInkGpu? = runCatching {
            FocusInkGpu(RuntimeShader(FocusInkShaders.POOL), RuntimeShader(FocusInkShaders.COMPOSITE)).apply {
                // every child bound from the start: nothing is drawn with an unset input
                PoolChildren.forEach { bind(pool, it, BlankBitmap) }
                CompositeChildren.forEach { bind(composite, it, BlankBitmap) }
            }
        }.onFailure { Log.e(TAG, "Focus v15 shaders did not build; using the still pool", it) }.getOrNull()
    }
}

/** Everything the stage keeps between frames. */
private class FocusInkStageState {
    val tick = mutableLongStateOf(0L)
    var alpha = 0f
    var sizePx = 1 to 1
    var lyricWidthDp = 356f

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
    var lastDraw = 0L
    private var lastSig: List<Any?>? = null
    var poolSeed: Pair<Float, Float>? = null

    var atlas: FocusInkAtlas? = null
    var atlasLayouts: List<FocusLineLayout>? = null
    var atlasJob: Job? = null

    /** The glyphs could not be drawn (logged): the app's own lyric list shows instead. */
    @Volatile var atlasFailed = false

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

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun step(
        dt: Double,
        nowNanos: Long,
        shaders: FocusInkGpu,
        widthPx: Int,
        heightPx: Int,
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
        rebuildAtlas: (List<FocusLineLayout>, IntRange, IntRange, FocusInkAtlas?) -> Unit,
    ) {
        if (widthPx <= 1 || host.controlsTop.isNaN()) return
        val wDp = widthPx / densityPx
        val hDp = heightPx / densityPx
        val poolPx = focusPoolPx(wDp, hDp)

        // ---- tracks: the first one cuts in; later ones sink / rise while focus shows ----
        val pending = pendingArt
        if (pending != null && pending !== art && pending !== incoming) {
            val current = art
            if (current == null || reduced || alpha < 0.05f) {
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
        val holding = change.on && !change.swapped
        if (!holding) {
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
        val a = art ?: return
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

        // ---- the stage's geometry (dp, stage-local) ----
        val e = focus.coerceIn(0f, 1f)
        val full = floatArrayOf(0f, 0f, wDp, wDp)
        val rest = coverRoot?.let {
            floatArrayOf(it.left / densityPx, it.top / densityPx, it.width / densityPx, it.height / densityPx)
        } ?: full
        val cover = FloatArray(4) { rest[it] + (full[it] - rest[it]) * e }
        val row1 = (host.controlsTop - origin.y) / densityPx
        val coverBottom = cover[1] + cover[3]
        val winTop = (row1 - 199f).coerceIn(coverBottom + 40f, coverBottom + 83f)
        val frame = FocusLyricFrame(
            winTop = winTop,
            winBottom = if (host.titleTop.isNaN()) row1 + 120f else (host.titleTop - origin.y) / densityPx,
            row1 = row1,
            lyricX = FocusInkParams.LyricX.toFloat(),
            lyricWidth = lyricWidthDp,
        )

        // ---- clocks ----
        if (playing && !reduced) fieldTime += dt
        val ft = if (reduced) 14.0 else fieldTime
        // the clock is the playing song's; while another song's words still show it holds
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
            if (have == null || !have.holds(win, boldWin)) rebuildAtlas(lyr.layouts, win, boldWin, have)
        }

        // ---- pace: every frame while something glides, ~30 fps for the pool alone ----
        val fast = change.on ||
            lines.any { it.entry > 0f || (it.rel == 0 && it.cur < 0.999f) || (it.rel == -2 && it.soak < 0.5f) }
        val minGap = if (fast) 0L else 31_000_000L
        val newAlpha = (sstep(0.0, 0.35, e.toDouble())).toFloat()
        if (nowNanos - lastDraw < minGap && abs(newAlpha - alpha) < 0.002f) return
        // nothing moved (paused, or a still frame for reduced motion): keep the last frame
        val sig = listOf(
            ft, songAt, change.m, change.spin, change.linger, newAlpha,
            cover.toList(), a, shownAtlas, lines.size, dark, row1,
        )
        if (sig == lastSig) return
        lastSig = sig
        lastDraw = nowNanos
        alpha = newAlpha
        host.coverOwned = if (a.art != null) alpha else 0f
        // the stage keeps the words while their glyphs (re)build — a few frames — so the app's list never flashes
        host.lyricsOwned = if (lyr != null && lyr.lineCount > 0 && !atlasFailed) alpha else 0f

        // ---- uniforms + children ----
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
        )
        val u = focusInkUniforms(input)
        shaders.set(shaders.pool, u.pool)
        shaders.set(shaders.composite, u.composite)
        val old = oldArt
        shaders.bind(shaders.pool, "uSmall", if (dark) a.smallDark else a.smallLight)
        shaders.bind(shaders.pool, "uBand", if (dark) a.bandDark else a.bandLight)
        shaders.bind(shaders.pool, "uSmallB", (old ?: a).let { if (dark) it.smallDark else it.smallLight })
        val blank = BlankBitmap
        shaders.bind(shaders.composite, "uCovA", coverA.art ?: blank)
        shaders.bind(shaders.composite, "uCovA1", coverA.art128 ?: blank)
        shaders.bind(shaders.composite, "uCovA2", coverA.art32 ?: blank)
        shaders.bind(shaders.composite, "uCovB", coverB.art ?: blank)
        shaders.bind(shaders.composite, "uCovB1", coverB.art128 ?: blank)
        shaders.bind(shaders.composite, "uCovB2", coverB.art32 ?: blank)
        shaders.bind(shaders.composite, "uAtlasR", shownAtlas?.regular ?: blank)
        shaders.bind(shaders.composite, "uAtlasB", shownAtlas?.bold ?: blank)
        tick.longValue++
    }
}

internal val BlankBitmap: Bitmap by lazy {
    createBitmap(2, 2).apply { eraseColor(android.graphics.Color.BLACK) }
}

/** "Remove animations" (animator duration scale 0): Focus shows one still frame. */
private fun animationsOff(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/** Loads one track's cover at [widthPx] and reads its Focus palette off the main thread. */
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
        FocusTrackArt(
            songId = songId,
            key = key,
            art = art,
            art128 = art128,
            art32 = art32,
            light = focusInkPalette(source, dark = false),
            dark = focusInkPalette(source, dark = true),
            topLuminance = source.topLuminance,
            edge = FocusEdgeShape.of(key),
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
                drawRect(Brush.verticalGradient(colors.map { it.copy(alpha = 1f) }.take(3) + colors[4]))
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
