package com.gpo.yoin.ui.nowplaying.focusink

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.HardwareBuffer
import android.media.FaceDetector
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.gpo.yoin.ui.component.SystemBarIconsOverride
import com.gpo.yoin.ui.nowplaying.FocusPortraitInsetFraction
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/*
 * Focus v15 on Android (owner's prototype yoin-focus-v15.html, docs/FOCUS-V15.md): the cover laid
 * at the top (full-bleed on a phone), its edge running into a slowly turning pool of its own inks,
 * the lyrics riding the pool, gathering out of the ink and bleeding back into it in place when they
 * leave; on a track change the old cover sinks while the new one rises.
 *
 * The stage is composed whenever the layout can show it, so a song's cover, palette, lyric glyphs
 * and first pool texture are ready BEFORE focus is tapped: the first frame of focus is already the
 * stage (the app's own focus pose never shows). Entering and leaving run on the stage's own progress
 * ([FocusInkHandoff]), which follows the app's focus spring.
 *
 * Frame budget: the pool is rendered off the UI thread through a reused ImageReader + HardwareRenderer
 * (no allocation, no wait for the GPU) at ~0.35 px per dp and ≤ 20 Hz, and the composite cross-fades
 * the last two textures; the composite is three passes — the base (ink, paper) and the cover each in a
 * cached layer, the lines over them — drawn at the display's rate while something glides and ≤ 30 Hz while
 * only the pool moves, never when nothing changes; the base and a settled cover are re-recorded at most
 * every ~33 ms whatever the rest does ([FocusInkBackgroundClock]). A governor steps
 * down the quality ladder ([FocusInkLevels]) when frames keep missing their vsync. Covers and glyph
 * atlases are hardware bitmaps uploaded off the RenderThread. If the pool renderer can't be set up the
 * stage falls back to the layer route (the pool as an offscreen layer under a RenderEffect).
 *
 * Below API 33 (or if a shader fails to build): a still gradient in the pool's colours behind the app's
 * own cover and lyric list. Reduced motion: one still frame, plain cuts.
 */

/**
 * The governor's miss test: a frame-loop gap longer than 1.6 vsyncs, the vsync never taken shorter than
 * 60 Hz. An adaptive panel (the Pixel 11 Pro) runs the app at 120 Hz while something moves and drops to
 * 60 Hz while Focus only drifts; measured against the 8.3 ms seen while entering, every 60 Hz vsync read
 * as a miss and the ladder fell to its last rung within seconds of every Focus entry. Settled, the
 * composite never asks for more than 60 Hz, so a 60 Hz vsync is no miss.
 */
internal fun focusVsyncMissed(gapNs: Long, shortestNs: Long): Boolean =
    shortestNs != Long.MAX_VALUE && gapNs > maxOf(shortestNs, FocusGovernorVsyncFloorNs) * 16 / 10

internal const val FocusGovernorVsyncFloorNs = 16_666_667L

/** YOI-47: how far the stage has faded for a Now Playing pull-down at [progress] (0..1). */
fun focusDismissFade(progress: Float): Float = sstep(0.0, 1.0, progress.toDouble()).toFloat()

/** YOI-47, the like: how long the heart and its ring take (s): bloom, hold, dissolve; reduced motion's still fade. */
const val FocusLikeSec = 3.8
const val FocusLikeStillSec = 1.5

/** The controls' tap priority in Focus (YOI-47): while they show (or fade), their rect and a margin round it. */
fun focusTapOnControls(x: Float, y: Float, controls: Rect?, shown: Float, marginPx: Float): Boolean {
    val r = controls ?: return false
    return shown > 0.01f && x >= r.left - marginPx && x <= r.right + marginPx && y >= r.top - marginPx && y <= r.bottom + marginPx
}

/** What the Now Playing layouts tell the stage. */
@Stable
class FocusInkHost {
    /** A layout is showing a focus v15 can lay out (the phone column, the enlarged column, the two columns). */
    var eligible by mutableStateOf(false)

    /** The two-column layout reports (cover top-left, lyrics in the right column). */
    var twoColumn by mutableStateOf(false)

    /** The ink lyrics' column (dp): left edge and width. NaN = the stage's own phone rule. */
    var lyricColumn by mutableStateOf(Float.NaN to Float.NaN)

    /** The column width (dp) the lyric type is sized for, where the lines run wider than it; NaN = [lyricColumn]'s. */
    var lyricTypeColumn by mutableFloatStateOf(Float.NaN)

    /** Root px, written on layout, read per frame (plain fields: no recomposition per frame). */
    var controlsTop = Float.NaN
    var titleTop = Float.NaN
    var titleLeft = Float.NaN
    var titleBottom = Float.NaN

    /** The width of what the title's block has set in it (px), short of the block's own. */
    var titleInkWidth = Float.NaN

    /** The About facts' width and height as set (dp), and how much of them shows. */
    var aboutInk: FloatArray? = null
    var aboutInkShown = 0f

    /** How long the fact beside a cover ([spine]) is as set (dp, up from the strip's foot), and how much of it shows. */
    var spineInkLength = 0f
    var spineInkShown = 0f

    /** The size (dp) of the line being sung: the title of a short window keeps under it. */
    var lyricTypeDp by mutableFloatStateOf(Float.NaN)
    var lyricsTop = Float.NaN
    var lyricsBottom = Float.NaN
    var lyricsLeft = Float.NaN
    var listLineCenterPx: ((Int) -> Float)? = null

    /** 0..1: how much of the transport shows (1 awake, 0 at ease): the ink lyrics stay clear of it by this much. */
    var controlsShown = 1f
        get() = liveControlsShown?.invoke() ?: field

    /** The layout's own reading of it: set in composition the value was a frame old, and on the exit that is far. */
    var liveControlsShown: (() -> Float)? = null

    /**
     * The transport (its keys, the progress bar and the times) in root px, or null: while it shows a tap
     * there and in a margin round it is the controls', never a lyric line's (YOI-47).
     */
    var controlsRect: Rect? = null

    /** The progress bar's row in it, the times with it, in root px. */
    var timesRect: Rect? = null

    /**
     * 0..1: the layout's share of the lyric layout (YOI-47): 1 lyrics, 0 the centred composition of a song
     * without lyrics. Eased by the layout.
     */
    var lyricsLaid by mutableFloatStateOf(1f)
    var portraitInsetFraction = 0f

    /**
     * Two columns without lyrics: the cover's place (stage dp, x y w h), and on which side it is (0 right, 1 left,
     * [focusSoloEdges]); null: a single column. [columnShown] is how much of the text beside it shows.
     */
    var soloCover: FloatArray? = null
    var soloSide = 0f
    var columnWidth = Float.NaN
    var columnShown by mutableFloatStateOf(1f)

    /** The pool's own text tones (the palette's title and dim): the app's texts over the pool take them. */
    var textTitle by mutableStateOf(Color.Unspecified)
    var textDim by mutableStateOf(Color.Unspecified)

    /** The transport's keys in the pool's ink. */
    var keyInks by mutableStateOf<FocusKeyInks?>(null)
        private set
    private var keyInksOf: FocusInkPalette? = null

    internal fun inkKeys(palette: FocusInkPalette) {
        if (keyInksOf === palette) return
        keyInksOf = palette
        keyInks = focusKeyInks(palette)
    }

    /** Where the stage stands the album's spine (stage dp, x y w h), or null: the layout draws it there in focus. */
    var spine by mutableStateOf<FloatArray?>(null)

    /**
     * The About facts above the artist (stage dp: x, top, width, bottom — clear of the app's
     * title), or null. They show by [aboutShown].
     */
    var aboutBlock by mutableStateOf<FloatArray?>(null)

    /** 0..1: how much the About facts show (the controls, which sit in the same place, stepping away at ease). */
    var aboutShown by mutableFloatStateOf(0f)

    /**
     * A tap on a lyric line goes to it ([seekRequest]; 51, after YOI-47 had made every tap the controls'
     * only) and brings the controls up for a shorter while ([onLyricTap]). [lyricTapAt] is the line at a
     * point (root px) as drawn now. Elsewhere on the column ([lyricArea], root px) a tap stirs the ink a
     * little where it landed ([stirRequest], root px).
     */
    var seekRequest: FocusLyricTap? = null
    var lyricTapAt: (x: Float, y: Float) -> FocusLyricTap? = { _, _ -> null }
    var onLyricTap: () -> Unit = {}
    var stirRequest: FloatArray? = null
    var lyricArea: Rect? = null
    var summonRequest: FloatArray? = null

    /** YOI-47: a double tap on the cover liked the song here (root px): the heart and the ring, next frame. */
    var likeRequest: FloatArray? = null

    /** A finger is dragging the progress bar: the song's time is the finger's. */
    var scrubbing: () -> Boolean = { false }

    /** A tap at ([x], [y]) root px is the transport's: it shows, and the tap is on it or within [marginPx] of it. */
    fun onControls(x: Float, y: Float, marginPx: Float): Boolean = focusTapOnControls(x, y, controlsRect, controlsShown, marginPx)

    /** YOI-47: a tap at ([x], [y]) root px is on the lyric column. */
    fun onLyrics(x: Float, y: Float): Boolean = lyricArea?.contains(Offset(x, y)) == true

    /** YOI-47: the Now Playing pull-down's progress (0..1): Focus fades and hands its cover to the app's. */
    var dismissProgress: () -> Float = { 0f }

    /** 0..1: how much of the cover the stage draws (the layout fades its own cover by this). */
    var coverOwned by mutableFloatStateOf(0f)

    /** 0..1: the same for the lyric list. */
    var lyricsOwned by mutableFloatStateOf(0f)

    /** 0..1: how much of the app's own list shows. On the way out it waits for the ink to go ([focusReturnListShare]). */
    var listShown by mutableFloatStateOf(1f)

    /**
     * Nothing of the app's own list shows: it stays laid out (TalkBack, its rows for the way out) but isn't drawn.
     * Leaving, it is drawn again a few frames before its share comes up from 0: it is never late.
     */
    val listGone: Boolean by derivedStateOf { listShown <= 0f && stageProgress > ListDrawnAgain }

    /** The stage paints the room: the background's own focus field steps aside. */
    var poolActive by mutableStateOf(false)

    /** The stage's own progress (0 rest .. 1 focus), for the background's "pool covers the screen" test. */
    var stageProgress by mutableFloatStateOf(0f)

    /**
     * How far the app's own text and keys over the pool have taken its ink. Read in composition, so derived: past
     * either end of its stretch the stage's progress no longer recomposes them.
     */
    val textShown: Float by derivedStateOf {
        // round 7c: continuous with the stage (a step and its own tween lagged 200 ms behind Focus's end)
        val t = (((if (poolActive) stageProgress else 0f) - 0.25f) / 0.5f).coerceIn(0f, 1f)
        t * t * (3f - 2f * t)
    }

    /** focus-entry: how far the app's chrome (top bar, tabs, Queue / Write) has gone (by .30 s of the script). */
    var entryChrome by mutableFloatStateOf(0f)

    /** focus-entry: the edge dots rise ~.15 s after the water line. */
    var bandIn by mutableFloatStateOf(0f)

    /**
     * The stage drives Focus (prepared, eligible): the app's own immersive progress then rides the stage's
     * clock ([appPose]), so its layout and chrome move in step with the cover (round 7c).
     */
    var drivesFocus by mutableStateOf(false)

    /** The app's pose along the stage's clock (0 rest .. 1 focus): the sinking cover's own ease. */
    var appPose by mutableFloatStateOf(0f)

    /** Two columns: the app cover's size in its focus pose (dp; NaN = unknown), for a settled Focus cover. */
    var focusCoverSize = Float.NaN

    /**
     * The stage has the song ready (cover, pool texture, glyphs): the layout may hand its own cover and
     * list over on the very first frame of focus.
     */
    var armed by mutableStateOf(false)
}

/** Leaving, the stage's progress at which the app's list is drawn again: before [focusReturnListShare] starts, at .26. */
private const val ListDrawnAgain = 0.6f

/**
 * The art of song [key] if the stage has it already, the wanted one ([pending]) or the one still [shown]; null:
 * load it. Skipped away and back before the covers changed hands, the shown one must be wanted again: left at
 * that, the song skipped past took the stage and kept it.
 */
internal fun <A : Any> focusHeldArt(key: String, pending: A?, shown: A?, keyOf: (A) -> String): A? =
    listOfNotNull(pending, shown).firstOrNull { keyOf(it) == key }

private class FocusTrackArt(
    val songId: String,
    val key: String,
    val art: Bitmap?,
    val art128: Bitmap?,
    val art32: Bitmap?,
    val paper: FocusPaper?,
    val palette: FocusInkPalette,
    val topLuminance: Float,
    val edge: FocusEdgeShape,
    val small: Bitmap,
    val band: Bitmap,
    /** YOI-65: its faces and column detail, read once when the cover loads (where a side edge may stand). */
    val subjects: FocusCoverSubjects = FocusCoverSubjects.None,
    /** The white or black bars it is printed with: the stage shows, and reads, the picture inside them. */
    val matte: FocusCoverMatte = FocusCoverMatte.None,
) {
    /** The artwork itself (its URL; the key is "song|url"): consecutive songs of one album share it. */
    val coverKey: String get() = key.substringAfter('|').ifEmpty { key }
}

/**
 * One song's lines as laid out in one window. After a turn the window has another column width and maybe
 * another type size, while the rows can be the very same: glyphs are only ever drawn by [buildAtlas], at the
 * width and size these rows were measured at, never at what the window happens to have by then.
 */
internal class FocusTrackLyrics(
    val key: String,
    val starts: DoubleArray,
    val layouts: List<FocusLineLayout>,
    val columnWidthDp: Float = Float.NaN,
    val atlasBuilder: FocusInkAtlasBuilder? = null,
) : FocusSongClock {
    override val lineCount: Int get() = starts.size
    override fun startSec(i: Int): Double = starts[i]
    val metrics: List<FocusLineMetric> = layouts.map { it.metric }

    fun buildAtlas(regular: IntRange, bold: IntRange): FocusInkAtlas =
        checkNotNull(atlasBuilder).build(layouts, columnWidthDp, regular, bold)

    companion object {
        /** [texts] laid out in a column [columnWidthDp] wide, at [builder]'s type size. */
        fun laidOut(
            key: String,
            starts: DoubleArray,
            texts: List<String>,
            columnWidthDp: Float,
            builder: FocusInkAtlasBuilder,
        ) = FocusTrackLyrics(
            key = key,
            starts = starts,
            layouts = focusLayoutLines(texts, columnWidthDp, builder.activeSizeDp, builder.measure),
            columnWidthDp = columnWidthDp,
            atlasBuilder = builder,
        )
    }
}

/**
 * The glyphs asked for: this very layout ([track] by identity, not its rows, which a turn can leave equal)
 * and the lines wanted.
 */
internal data class FocusAtlasAsk(val track: FocusTrackLyrics, val regular: IntRange, val bold: IntRange)

/** A hardware copy (uploaded off the RenderThread, by HWUI's bitmap uploader); the original if that fails. */
private fun Bitmap.toHardware(): Bitmap = runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: this

private fun bitmapOf(argb: IntArray, size: Int): Bitmap =
    Bitmap.createBitmap(argb, size, size, Bitmap.Config.ARGB_8888)

// Shared immutable textures. First access is in loadTrackArt on Dispatchers.Default,
// never in the frame that takes ownership of the cover.
private object FocusPaper {
    val grain = bitmapOf(focusGrainTile(), GrainTileSize).toHardware()
    val granulation = bitmapOf(focusGranTile(), GranTileSize).toHardware()
}

private fun bitmapShader(b: Bitmap, tile: Shader.TileMode = Shader.TileMode.CLAMP): BitmapShader =
    BitmapShader(b, tile, tile).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }

/** Where this device starts on the quality ladder; overridable for measuring (docs/FOCUS-V15.md). */
internal fun focusInkTier(context: Context): FocusInkTier {
    if (debugFlag("FocusInkHigh")) return FocusInkTier.High
    if (debugFlag("FocusInkLow")) return FocusInkTier.Low
    val power = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    val lowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    return if (power || lowRam) FocusInkTier.Low else FocusInkTier.Normal
}

/**
 * The stage works on the composition's own dispatcher and draws by the layer route: no thread, no pool renderer, so
 * its frames are the same from run to run. The tips' demo renders provide it; false in the app, demo phone included.
 */
internal val LocalFocusInkInline = staticCompositionLocalOf { false }

private fun debugFlag(tag: String) = runCatching { Log.isLoggable(tag, Log.DEBUG) }.getOrDefault(false)

/**
 * The Focus v15 stage behind the Now Playing content, composed whenever [host] is eligible (it
 * prepares the song at rest and draws nothing until focus). [focus] is the app's focus progress, read
 * per frame; [coverRoot] the app cover's on-screen rect (root px).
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
    transportTap: () -> FocusTransportTap? = { null },
) {
    if (!host.eligible) {
        SideEffect {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
            host.listShown = 1f
            host.poolActive = false
            host.stageProgress = 0f
        }
        return
    }
    DisposableEffect(host) {
        onDispose {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
            host.listShown = 1f
            host.poolActive = false
            host.stageProgress = 0f
        }
    }
    val focusNow by rememberUpdatedState(focus)
    val context = LocalContext.current
    val density = LocalDensity.current
    val reduced = remember(context) { animationsOff(context) }
    val tier = remember(context) { focusInkTier(context) }
    val perf = remember { FocusInkPerf.create() }
    val inline = LocalFocusInkInline.current
    val work: CoroutineContext = if (inline) EmptyCoroutineContext else Dispatchers.Default
    val state = remember { FocusInkStageState(perf, tier, inline) }
    SideEffect { host.lyricTapAt = state::lyricTapAt }
    val scope = rememberCoroutineScope()
    // The original Focus lyric type: the current line in GoogleSansFlexRounded SemiBold, the rest in
    // GoogleSansFlex Normal, resolved the way the app's own list resolves them (CJK falls back to the
    // system CJK font at that weight), at the list's sp sizes (they follow the font scale).
    val window = LocalWindowInfo.current.containerSize
    val screenWidthDp = window.width / density.density
    val column = host.lyricColumn
    val lyricWidthDp = when {
        column.second.isNaN() -> screenWidthDp - 48f
        host.twoColumn -> focusWideLyricWidth(screenWidthDp, window.height / density.density, column.second)
        else -> column.second
    }.coerceAtLeast(120f)
    state.lyricWidthDp = lyricWidthDp
    val portraitPhone = !host.twoColumn && window.height > window.width && screenWidthDp < FocusSpineMinWindow
    val typeColumnDp = host.lyricTypeColumn.takeIf { !host.twoColumn && it.isFinite() } ?: lyricWidthDp
    val twoColumnHeightDp = if (host.twoColumn) window.height / density.density else Float.NaN
    val activeSizeDp = (focusActiveSize(typeColumnDp, portraitPhone, twoColumnHeightDp) * density.fontScale).toFloat()
    SideEffect { host.lyricTypeDp = activeSizeDp }
    val fonts = LocalFontFamilyResolver.current
    val currentFace = remember(fonts) {
        fonts.resolve(GoogleSansFlexRounded, FontWeight.SemiBold).value as? Typeface ?: Typeface.DEFAULT_BOLD
    }
    val restFace = remember(fonts) {
        fonts.resolve(GoogleSansFlex, FontWeight.Normal).value as? Typeface ?: Typeface.DEFAULT
    }
    val builder = remember(currentFace, restFace, density.density, activeSizeDp) {
        FocusInkAtlasBuilder(currentFace, restFace, density.density, activeSizeDp)
    }

    val gpu = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) FocusInkGpu.create(perf) else null
    }
    DisposableEffect(gpu) {
        onDispose { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) gpu?.close() }
    }
    // Only the compatibility renderer uses the ordinary, theme-coloured Compose
    // lyrics. Its static gradient must match that text. The live pool has its own ink.
    val stillDark = if (gpu == null) dark else null
    // The cover: loaded at screen width, read for its palette and uploaded off the main thread — at rest.
    LaunchedEffect(songId, coverUrl, stillDark) {
        val key = if (stillDark == null) "$songId|$coverUrl" else "$songId:$stillDark|$coverUrl"
        val dir = if (skipDirection < 0) -1 else 1
        val held = focusHeldArt(key, state.pendingArt, state.art) { it.key }
        if (held != null) {
            if (held !== state.pendingArt) {
                state.pendingArt = held
                state.requestDir = dir
            }
            return@LaunchedEffect
        }
        // YOI-47: the next song of the same album — its cover is the one showing (and no other is on its way):
        // nothing to load, decode or swap; the cover, its edge and the pool stay exactly as they are
        val pendingOther = state.pendingArt?.let { it !== state.art && it.coverKey != coverUrl } == true
        if (stillDark == null && coverUrl != null && state.art?.coverKey == coverUrl && !pendingOther) return@LaunchedEffect
        val widthPx = (screenWidthDp * density.density).roundToInt().coerceIn(256, 1600)
        state.pendingArt = loadTrackArt(context, songId, key, coverUrl, widthPx, stillDark, work)
        state.requestDir = dir
    }
    // The lyrics: synced lines only, laid out at the current size, off the main thread — at rest.
    val synced = remember(lyrics) { lyrics.filter { it.startMs != null }.sortedBy { it.startMs } }
    SideEffect {
        // the lyrics' track change rides the way the queue moved (a step back runs it the other way)
        state.lyricDir = if (skipDirection < 0) -1 else 1
    }
    LaunchedEffect(songId, synced, builder, lyricWidthDp) {
        val laid = withContext(work) {
            FocusTrackLyrics.laidOut(
                key = songId,
                starts = DoubleArray(synced.size) { synced[it].startMs!! / 1000.0 },
                texts = synced.map { it.text },
                columnWidthDp = lyricWidthDp,
                builder = builder,
            )
        }
        state.pendingLyrics = laid
    }

    if (state.drawing) {
        SystemBarIconsOverride(lightStatusBars = (state.art?.topLuminance ?: 0.5f) >= 0.42f, lightNavigationBars = state.art?.palette?.dark == false)
    }

    var origin by remember { mutableStateOf(Offset.Zero) }
    val latestPosition by rememberUpdatedState(positionMs)
    val latestPlaying by rememberUpdatedState(isPlaying)
    val latestCoverRoot by rememberUpdatedState(coverRoot)
    val latestTap by rememberUpdatedState(transportTap)
    val latestSong by rememberUpdatedState(songId)

    if (gpu == null) {
        // API < 33, or a shader that would not build: a still gradient in the pool's colours behind
        // the app's own cover and lyric list.
        SideEffect {
            host.coverOwned = 0f
            host.lyricsOwned = 0f
            host.listShown = 1f
            host.poolActive = false
        }
        LaunchedEffect(Unit) {
            snapshotFlow { state.pendingArt }.collect { a -> if (a != null) state.art = a }
        }
        StillPool(state, dark, focus, modifier)
        return
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

    fun runStep(now: Long, dt: Double): Boolean = state.step(
        dt = dt,
        nowNanos = now,
        gpu = gpu,
        densityPx = density.density,
        playing = latestPlaying,
        reduced = reduced,
        positionMs = latestPosition(),
        songId = latestSong,
        appFocus = focusNow(),
        coverRoot = latestCoverRoot()?.translate(-origin),
        origin = origin,
        host = host,
        transportTap = latestTap(),
        rebuildAtlas = { track, regular, bold ->
            val layouts = track.layouts
            val ask = FocusAtlasAsk(track, regular, bold)
            // one build at a time, and the same window not twice (a column too tall for one texture
            // holds less than it was asked: asking again would only build the same again)
            if (state.atlasJob?.isActive != true && ask != state.lastAtlasAsk) {
                state.lastAtlasAsk = ask
                state.atlasJob = scope.launch {
                    val built = withContext(work) {
                        val a0 = System.nanoTime()
                        Trace.beginSection("FocusInk.atlas")
                        try {
                            runCatching { track.buildAtlas(regular, bold).toHardware() }
                                .onFailure {
                                    Log.w(TAG, "focus atlas", it)
                                    state.atlasFailed = true
                                }.getOrNull()
                        } finally {
                            Trace.endSection()
                            perf.atlas(System.nanoTime() - a0)
                        }
                    }
                    if (built != null && (state.lyricsNow?.layouts === layouts || state.pendingLyrics?.layouts === layouts)) {
                        state.atlas = built
                        state.atlasLayouts = layouts
                    }
                }
            }
        },
    )

    // One frame loop for as long as the layout can show focus. At rest it prepares the song (cover,
    // pool texture, glyphs) and then sleeps until focus moves or the song changes — so the frame the
    // app's focus starts, the stage is already there (no relaunch, no first-frame gap).
    LaunchedEffect(gpu, density.density) {
        var last = 0L
        // frames spent preparing at rest: a bounded budget, then it sleeps anyway (a texture that never
        // arrives must not keep the frame clock busy); focus or a song change wakes it
        var restFrames = 0
        while (true) {
            val atRest = focusNow() <= 0.001f && !state.stageActive
            val settled = state.pendingArt === state.art && state.pendingLyrics === state.lyricsNow
            val ready = state.art == null || state.preparedFor(state.art)
            // The last atlas or pool can arrive between frames. Arm before sleeping so the
            // layout never takes a head start while waiting for the first active frame.
            if (atRest && ready && state.art != null && host.eligible) {
                host.armed = true
                host.drivesFocus = true
            }
            // The app's keys come back on this clock too: asleep before that, they stayed a shade dim.
            if (atRest && ((settled && ready && state.chromeHome) || restFrames > RestPrepareFrames)) {
                last = 0L
                restFrames = 0
                // wake for focus, or when a new song's cover or lyrics arrive after this point
                val art0 = state.pendingArt
                val lyrics0 = state.pendingLyrics
                // YOI-65: and when the app's cover moves at rest (Now Playing still rising, a relayout): one
                // step re-latches its resting rect, so Focus never starts from where the cover was mid-rise
                val cover0 = latestCoverRoot()
                snapshotFlow {
                    focusNow() > 0.001f || state.pendingArt !== art0 || state.pendingLyrics !== lyrics0 ||
                        latestCoverRoot() != cover0
                }.first { it }
            }
            if (atRest) restFrames++ else restFrames = 0
            withFrameNanos { now ->
                if (state.mayIdle(now, focusNow(), host, latestTap())) return@withFrameNanos
                val dt = if (last == 0L) 0.0 else min(0.1, (now - last) / 1e9)
                last = now
                val t0 = System.nanoTime()
                Trace.beginSection("FocusInk.step")
                val drew = try {
                    runStep(now, dt)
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
        val baseBrush = remember(gpu) { ShaderBrush(gpu.baseShader) }
        val coverBrush = remember(gpu) { ShaderBrush(gpu.coverShader) }
        val lineBrush = remember(gpu) { ShaderBrush(gpu.lineShader) }
        // While it draws, the base and the cover are each their own offscreen layer: HWUI re-renders one only
        // when it is re-recorded (baseTick, coverTick) and composites its cached texture on every other frame
        // of the window (the lines' glides, the edge dots' ~30 Hz clock, the controls). The base, the full-screen
        // ink and paper (the bulk of the stage's ~16 ms GPU frame on a 1280×2856 panel), is re-recorded at most every ~33 ms
        // (FocusInkBackgroundClock); the cover every frame only while it moves. The lines draw straight into
        // the frame on every composite frame: small quads, cheap. Out of Focus: no layers.
        val cached = Modifier
            .fillMaxSize()
            .graphicsLayer {
                compositingStrategy = if (state.drawing) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
        Box(placed) {
            Box(
                modifier = cached.drawBehind {
                    state.baseTick.longValue
                    if (!state.drawing) return@drawBehind
                    val t0 = System.nanoTime()
                    // the base everywhere
                    drawRect(baseBrush)
                    perf.record(System.nanoTime() - t0)
                },
            )
            Box(
                modifier = cached.drawBehind {
                    state.coverTick.longValue
                    if (!state.drawing) return@drawBehind
                    // the cover's rect grown past its dissolving edges: its dye runs on into the pool
                    val cr = state.coverReach ?: return@drawBehind
                    val left = cr[0].coerceAtLeast(0f)
                    val top = cr[1].coerceAtLeast(0f)
                    val right = (cr[0] + cr[2]).coerceAtMost(size.width)
                    val bottom = (cr[1] + cr[3]).coerceAtMost(size.height)
                    if (right > left && bottom > top) drawRect(coverBrush, Offset(left, top), Size(right - left, bottom - top))
                },
            )
            Box(
                modifier = Modifier.fillMaxSize().graphicsLayer().drawBehind {
                    state.tick.longValue
                    if (!state.drawing) return@drawBehind
                    val t0 = System.nanoTime()
                    val u = state.compositeUniforms
                    // each line only over its own quad
                    val count = u["uLineCount"]?.get(0)?.toInt() ?: 0
                    val quads = u["uLQuad"]
                    if (quads != null && (u["uLyrAlpha"]?.get(0) ?: 0f) > 0.002f) {
                        for (i in 0 until count) {
                            val left = quads[i * 4].coerceAtLeast(0f)
                            val top = quads[i * 4 + 1].coerceAtLeast(0f)
                            val right = (quads[i * 4] + quads[i * 4 + 2]).coerceAtMost(size.width)
                            val bottom = (quads[i * 4 + 1] + quads[i * 4 + 3]).coerceAtMost(size.height)
                            if (right <= left || bottom <= top) continue
                            // YOI-47: a leaving song's lines read their own glyphs
                            state.bindLineAtlas(gpu, state.lineSet(i))
                            gpu.setLine(i, u)
                            drawRect(lineBrush, Offset(left, top), Size(right - left, bottom - top))
                        }
                    }
                    perf.record(System.nanoTime() - t0)
                },
            )
        }
        return
    }
    val layerComposite = remember(gpu) { gpu.layerComposite() }
    Box(
        modifier = placed.graphicsLayer {
            state.tick.longValue
            alpha = if (state.drawing) 1f else 0f
            renderEffect = RenderEffect.createRuntimeShaderEffect(layerComposite, "uField").asComposeRenderEffect()
        },
    ) {
        val brush = remember(gpu) { ShaderBrush(gpu.poolMain) }
        Box(
            modifier = Modifier
                .layout { measurable, constraints ->
                    // the pool at the level's px per dp, upscaled by the layer below
                    val wDp = constraints.maxWidth / density.density
                    val hDp = constraints.maxHeight / density.density
                    val k = focusPoolPx(wDp, hDp, FocusInkLevels[state.level].poolPx)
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
                    // re-recorded only when the pool changes: HWUI reuses the layer otherwise
                    state.poolTick.longValue
                    drawRect(brush)
                },
        )
    }
}

/** A rendered pool texture, when its uniforms were sampled, and the ImageReader image behind it. */
internal class PoolFrame(val bitmap: Bitmap, val stampNanos: Long, val image: Image?)

/**
 * Renders the pool off the UI thread: a RenderNode drawn by its own HardwareRenderer into an
 * ImageReader's buffers (reused; nothing allocated per frame, nobody waits for the GPU — the image
 * arrives when it is done). Images stay open while the composite may still sample them.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class FocusInkPoolRenderer(private val perf: FocusInkPerf) {
    private val thread = HandlerThread("FocusInkPool").apply { start() }
    private val handler = Handler(thread.looper)
    private val shader = RuntimeShader(FocusInkShaders.POOL)
    private val paint = Paint().apply { shader = this@FocusInkPoolRenderer.shader }
    private val sent = HashMap<String, FloatArray>()
    private val bound = HashMap<String, Bitmap>()
    private val inFlight = AtomicBoolean(false)
    private var reader: ImageReader? = null
    private var renderer: HardwareRenderer? = null
    private var node: RenderNode? = null
    private var size = 0 to 0
    private var pendingStamp = 0L
    private var requestedAt = 0L
    private val open = ArrayDeque<Image>()

    @Volatile var latest: PoolFrame? = null
        private set

    @Volatile var failed = false
        private set

    init {
        listOf("uSmall", "uBand", "uSmallB", "uPrev").forEach { shader.setInputShader(it, bitmapShader(BlankBitmap)) }
    }

    private fun ensure(w: Int, h: Int) {
        if (size == w to h && renderer != null) return
        renderer?.destroy()
        reader?.close()
        val r = ImageReader.newInstance(
            w,
            h,
            PixelFormat.RGBA_8888,
            MaxImages,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
        )
        r.setOnImageAvailableListener({ onImage(it) }, handler)
        val n = RenderNode("FocusInkPool").apply { setPosition(0, 0, w, h) }
        renderer = HardwareRenderer().apply {
            setSurface(r.surface)
            setContentRoot(n)
            isOpaque = true
        }
        reader = r
        node = n
        size = w to h
    }

    private fun onImage(r: ImageReader) {
        val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        val hb = img.hardwareBuffer
        val bmp = hb?.let { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB)) }
        hb?.close()
        if (bmp == null) {
            img.close()
            inFlight.set(false)
            return
        }
        open.addLast(img)
        // the composite samples the newest two; one more stays open for frames still in flight
        while (open.size > KeepOpen) open.removeFirst().close()
        latest = PoolFrame(bmp, pendingStamp, img)
        perf.pool(System.nanoTime() - requestedAt)
        inFlight.set(false)
    }

    /** Renders the pool for [uniforms]; false while the previous one is still on its way. */
    fun request(uniforms: Map<String, FloatArray>, small: Bitmap, band: Bitmap, smallB: Bitmap, w: Int, h: Int, stamp: Long, prev: Bitmap? = null): Boolean {
        if (failed) return false
        if (!inFlight.compareAndSet(false, true)) {
            // a lost image never blocks the pool for good
            if (System.nanoTime() - requestedAt < 600_000_000L) return false
        }
        val copy = HashMap<String, FloatArray>(uniforms.size)
        for ((k, v) in uniforms) copy[k] = v.copyOf()
        // A quality change or rotation can invalidate the previous pool mid-gesture.
        // Draw fresh ink for this frame instead of carrying the black placeholder forward.
        val history = prev?.takeIf { it.width == w && it.height == h && (copy["uAdv"]?.get(0) ?: 0f) > 0.5f }
        if (history == null) copy["uAdv"]?.set(0, 0f)
        handler.post {
            Trace.beginSection("FocusInk.pool")
            try {
                ensure(w, h)
                for ((k, v) in copy) {
                    val old = sent[k]
                    if (old != null && old.contentEquals(v)) continue
                    shader.setFloatUniform(k, v)
                    sent[k] = v
                }
                for ((name, b) in listOf("uSmall" to small, "uBand" to band, "uSmallB" to smallB, "uPrev" to (history ?: BlankBitmap))) {
                    if (bound[name] !== b) {
                        bound[name] = b
                        shader.setInputShader(name, bitmapShader(b))
                    }
                }
                val n = node!!
                val c = n.beginRecording(w, h)
                c.drawPaint(paint)
                n.endRecording()
                pendingStamp = stamp
                requestedAt = System.nanoTime()
                renderer!!.createRenderRequest().setWaitForPresent(false).syncAndDraw()
            } catch (t: Throwable) {
                Log.e(TAG, "Focus v15 pool renderer failed; using the layer route", t)
                failed = true
                inFlight.set(false)
            } finally {
                Trace.endSection()
            }
        }
        return true
    }

    fun close() {
        handler.post {
            renderer?.destroy()
            while (open.isNotEmpty()) open.removeFirst().close()
            reader?.close()
            thread.quitSafely()
        }
    }

    private companion object {
        const val MaxImages = 5
        const val KeepOpen = 3
    }
}

/** What a shader declares: its float uniforms (name → float count) and its child shaders. */
internal class FocusInkDecl(src: String) {
    val floats: Map<String, Int> = Regex("""uniform\s+(float|vec2|vec3|vec4)\s+(\w+)(\[(\d+)])?\s*;""").findAll(src).associate { m ->
        val n = when (m.groupValues[1]) {
            "float" -> 1
            "vec2" -> 2
            "vec3" -> 3
            else -> 4
        }
        m.groupValues[2] to n * (m.groupValues[4].toIntOrNull() ?: 1)
    }
    val children: Set<String> = Regex("""uniform\s+shader\s+(\w+)\s*;""").findAll(src).map { it.groupValues[1] }.toSet()
}

/**
 * The GPU objects. Texture route: three small composite passes on the UI thread — the base (full
 * screen), the cover (its rect) and one draw per lyric line (its quad) — and the pool on its own
 * renderer. Layer route: one composite RenderEffect over the pool drawn as a layer.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class FocusInkGpu private constructor(private val perf: FocusInkPerf) {
    private class Pass(val shader: RuntimeShader, val decl: FocusInkDecl) {
        val sent = HashMap<String, FloatArray>()
        val bound = HashMap<String, Bitmap>()

        /** A uniform or child changed since its layer was last re-recorded ([takeBaseDirty], [takeCoverDirty]). */
        var dirty = true
    }

    private val base = Pass(RuntimeShader(FocusInkShaders.BASE), FocusInkDecl(FocusInkShaders.BASE))
    private val cover = Pass(RuntimeShader(FocusInkShaders.COVER), FocusInkDecl(FocusInkShaders.COVER))
    private val line = Pass(RuntimeShader(FocusInkShaders.LINE), FocusInkDecl(FocusInkShaders.LINE))
    private val texturePasses = listOf(base, cover, line)

    // The passes a frame updates (FocusInkBackgroundClock): the lines always, the base and the cover when their
    // layers are re-recorded this frame. A layer not re-recorded keeps the uniforms it was recorded with.
    private val baseAndLines = listOf(base, line)
    private val coverAndLines = listOf(cover, line)
    private val linesOnly = listOf(line)

    private fun passes(layerRoute: Boolean, withBase: Boolean, withCover: Boolean): List<Pass> = when {
        layerRoute -> listOf(layer())
        withBase && withCover -> texturePasses
        withBase -> baseAndLines
        withCover -> coverAndLines
        else -> linesOnly
    }

    /** The base's layer needs re-recording (it is then taken as recorded). */
    fun takeBaseDirty(): Boolean = base.dirty.also { base.dirty = false }

    /** The cover's layer needs re-recording (it is then taken as recorded). */
    fun takeCoverDirty(): Boolean = cover.dirty.also { cover.dirty = false }
    private var layerPass: Pass? = null
    private var poolRenderer: FocusInkPoolRenderer? = null
    private var rendererUnavailable = false

    val baseShader: RuntimeShader get() = base.shader
    val coverShader: RuntimeShader get() = cover.shader
    val lineShader: RuntimeShader get() = line.shader

    /** The pool shader used on the UI thread by the layer route (created on first use). */
    val poolMain: RuntimeShader by lazy {
        // the layer route draws no interactions: its history is never bound
        RuntimeShader(FocusInkShaders.POOL).also { it.setInputShader("uPrev", bitmapShader(BlankBitmap)) }
    }
    private val sentPoolMain = HashMap<String, FloatArray>()
    private val boundPoolMain = HashMap<String, Bitmap>()

    /** setFloatUniform calls in the last [setComposite] (perf log). */
    var lastSetCalls = 0
        private set

    val latestPool: PoolFrame? get() = poolRenderer?.latest

    /** The texture route can't run (no renderer could be made, or it failed): use the layer route. */
    val poolFailed: Boolean get() = rendererUnavailable || poolRenderer?.failed == true

    private fun layer(): Pass = layerPass ?: Pass(
        RuntimeShader(FocusInkShaders.COMPOSITE_LAYER),
        FocusInkDecl(FocusInkShaders.COMPOSITE_LAYER),
    ).also { p ->
        layerPass = p
        p.decl.children.filter { it != "uField" }.forEach { p.shader.setInputShader(it, bitmapShader(BlankBitmap)) }
    }

    fun layerComposite(): RuntimeShader = layer().shader

    /** The composite's uniforms, each pass getting only what it declares and only what changed. */
    fun setComposite(layerRoute: Boolean, uniforms: Map<String, FloatArray>, withBase: Boolean = true, withCover: Boolean = true) {
        var n = 0
        for (pass in passes(layerRoute, withBase, withCover)) {
            for ((k, size) in pass.decl.floats) {
                val v = uniforms[k] ?: continue
                if (v.size != size) continue
                n += setIfChanged(pass, k, v)
            }
        }
        lastSetCalls = n
    }

    private fun setIfChanged(pass: Pass, k: String, v: FloatArray): Int {
        val old = pass.sent[k]
        if (old != null && old.contentEquals(v)) return 0
        pass.shader.setFloatUniform(k, v)
        if (old != null && old.size == v.size) v.copyInto(old) else pass.sent[k] = v.copyOf()
        pass.dirty = true
        return 1
    }

    private val lineSlice = HashMap<String, FloatArray>()

    /** Sets line [i]'s own uniforms (its slice of the line arrays) on the line pass, before its draw. */
    fun setLine(i: Int, uniforms: Map<String, FloatArray>) {
        for ((name, array) in FocusInkShaders.LinePerLine) {
            val src = uniforms[array] ?: continue
            val dst = lineSlice.getOrPut(name) { FloatArray(4) }
            src.copyInto(dst, 0, i * 4, i * 4 + 4)
            setIfChanged(line, name, dst)
        }
    }

    /** Binds [bitmap] as child [name] of every pass of the active route that reads it. */
    fun bindComposite(
        layerRoute: Boolean,
        name: String,
        bitmap: Bitmap,
        tile: Shader.TileMode = Shader.TileMode.CLAMP,
        withBase: Boolean = true,
        withCover: Boolean = true,
    ) {
        for (pass in passes(layerRoute, withBase, withCover)) {
            if (name !in pass.decl.children || pass.bound[name] === bitmap) continue
            pass.bound[name] = bitmap
            pass.shader.setInputShader(name, bitmapShader(bitmap, tile))
            pass.dirty = true
        }
    }

    fun setPoolMain(uniforms: Map<String, FloatArray>) {
        for ((k, v) in uniforms) {
            val old = sentPoolMain[k]
            if (old != null && old.contentEquals(v)) continue
            poolMain.setFloatUniform(k, v)
            sentPoolMain[k] = v.copyOf()
        }
    }

    fun bindPoolMain(name: String, bitmap: Bitmap) {
        if (boundPoolMain[name] === bitmap) return
        boundPoolMain[name] = bitmap
        poolMain.setInputShader(name, bitmapShader(bitmap))
    }

    /** Renders the pool off the UI thread; false while one is on its way (or the renderer failed). */
    fun requestPool(uniforms: Map<String, FloatArray>, small: Bitmap, band: Bitmap, smallB: Bitmap, w: Int, h: Int, stamp: Long, prev: Bitmap? = null): Boolean {
        if (rendererUnavailable) return false
        val r = poolRenderer ?: runCatching { FocusInkPoolRenderer(perf) }
            .onFailure {
                Log.e(TAG, "Focus v15 pool renderer unavailable; using the layer route", it)
                rendererUnavailable = true
            }
            .getOrNull()
            .also { poolRenderer = it }
            ?: return false
        return r.request(uniforms, small, band, smallB, w, h, stamp, prev)
    }

    fun close() {
        poolRenderer?.close()
    }

    init {
        // every child bound from the start: nothing is drawn with an unset input
        for (pass in texturePasses) pass.decl.children.forEach { pass.shader.setInputShader(it, bitmapShader(BlankBitmap)) }
    }

    companion object {
        fun create(perf: FocusInkPerf): FocusInkGpu? = runCatching { FocusInkGpu(perf) }
            .onFailure { Log.e(TAG, "Focus v15 shaders did not build; using the still pool", it) }
            .getOrNull()
    }
}

/** Everything the stage keeps between frames. */
private class FocusInkStageState(val perf: FocusInkPerf, val tier: FocusInkTier, inline: Boolean) {
    val tick = mutableLongStateOf(0L)
    val poolTick = mutableLongStateOf(0L)

    // Texture route: the base's and the cover's layers are re-recorded only when these move
    // (FocusInkBackgroundClock); [tick] re-records the lines.
    val baseTick = mutableLongStateOf(0L)
    val coverTick = mutableLongStateOf(0L)

    /** The cover's draw rect (px: x y w h) as its layer was last recorded, or null (no cover). */
    var coverReach: FloatArray? = null
    private val background = FocusInkBackgroundClock()

    /** `log.tag.FocusInkBgFull`: the background every composite frame again, for A/B on a device. */
    private val backgroundFull = debugFlag("FocusInkBgFull")
    private var lastControlsShown = Float.NaN
    var sizePx = 1 to 1
    var lyricWidthDp = 356f

    /** The stage draws (focus is on its way in, there, or on its way out). */
    var drawing by mutableStateOf(false)

    /** The stage's progress hasn't come back to rest (keeps the frame loop running). */
    var stageActive by mutableStateOf(false)
    val handoff = FocusInkHandoff()
    private var window = 0f to 0f

    /** The layer route: forced for A/B (`log.tag.FocusInkLayer`), or after the texture route failed. */
    var layerRoute by mutableStateOf(inline || debugFlag("FocusInkLayer"))
    private val uncapped = debugFlag("FocusInk120")

    /** Where on [FocusInkLevels] this session is (the governor steps it down). */
    var level = tier.startLevel
    private var windowStart = 0L
    private var windowFrames = 0
    private var windowMissed = 0
    private var lastVsync = 0L
    private var shortest = Long.MAX_VALUE

    var pendingArt: FocusTrackArt? by mutableStateOf(null)
    var art: FocusTrackArt? by mutableStateOf(null)
    var pendingLyrics: FocusTrackLyrics? by mutableStateOf(null)
    var lyricsNow: FocusTrackLyrics? by mutableStateOf(null)
    var requestDir = 1

    /** +1 the queue moved on, −1 back: the lyrics' track change runs that way. */
    var lyricDir = 1

    // YOI-47: the centred composition's cover (where the app's cover settles in focus, latched there) and
    // lyrics turning up late, gathering out of the ink as in the entry
    private var floatLatch: FloatArray? = null
    private var floatLatchWin = 0f to 0f
    // YOI-47: the like's heart and ring (stage dp, its clock in s; NaN = none)
    private var likeX = 0f
    private var likeY = 0f
    private var likeT = Double.NaN
    private var likeStill = false
    private var arriveFor: List<FocusLineLayout>? = null
    private var arriveT = Double.NaN

    // track change
    val change = FocusTrackChange()
    var oldArt: FocusTrackArt? = null
    /** YOI-47: the lyrics' own track change (Now Playing's), whatever the cover does. */
    val swap = FocusLyricSwap()
    var incoming: FocusTrackArt? = null
    var lingering: Triple<List<DoubleArray>, DoubleArray, DoubleArray>? = null
    var paletteSeed = 0f

    /** The title's and artist's tones to turn from while the pool changes between a light and a dark paper. */
    private var turnsFrom: Pair<Color, Color>? = null
    var trackSeed = 0f
    var shown: FocusInkShown? = null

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

    /** The interaction layer (focus-interact): impulses in the pool, its pace while paused, the seek's glide. */
    val interactions = FocusInkInteractions()
    private var lastLines: List<FocusLineState> = emptyList()
    private var lastTapSeen = 0L
    private var seekTarget = Double.NaN
    private var motionSec = Double.NaN
    private var scrollFor: FocusTrackLyrics? = null

    /** How many lines showed after the current one in the last frame, and one more. */
    private var linesBelow = 4

    private fun motionClock(lyr: FocusTrackLyrics, raw: Double, dt: Double, playing: Boolean): Double {
        // (carried by a drag or a seek, the lines go where the song is, back as well as on)
        if (scroll.on) {
            motionSec = raw
            return raw
        }
        if (motionSec.isNaN() || abs(motionSec - raw) > 3.0 || raw > motionSec) motionSec = raw
        if (!playing && lyr.lineCount > 0) {
            val i = lyr.lineAt(motionSec).coerceAtLeast(0)
            val start = lyr.startSec(i)
            val next = if (i + 1 < lyr.lineCount) lyr.startSec(i + 1) else Double.MAX_VALUE
            val hold = maxOf(2.4, FocusInkParams.ExitDur + 0.2, FocusInkParams.EnDur + 0.2)
            val cap = minOf(next - 0.05, start + hold)
            if (motionSec < cap) motionSec = minOf(cap, motionSec + dt)
        }
        return motionSec
    }
    private var seekHoldUntil = 0L

    // the stack while the song's clock skips: a drag on the progress bar, a seek
    private val scroll = FocusLyricScroll()
    private var clockJumped = false
    private var chromeK = 0f

    /** The app's own chrome is all the way back. */
    val chromeHome: Boolean get() = chromeK == 0f
    private var quietInset = 0f
    private var poolArtKey: String? = null
    private var poolIn = 0f
    private var lastPoolRequest = 0L
    private val poolSnapshot = HashMap<String, FloatArray>()
    private var poolSize = 1 to 1
    private val uniforms = FocusInkUniforms()

    /** The composite's uniforms as last set (the draw reads the cover rect and each line's slice). */
    val compositeUniforms: Map<String, FloatArray> get() = uniforms.composite

    var atlas: FocusInkAtlas? by mutableStateOf(null)
    var atlasLayouts: List<FocusLineLayout>? = null
    var atlasJob: Job? = null

    /** The last window asked of the atlas builder: the same ask isn't repeated while one is held back. */
    var lastAtlasAsk: FocusAtlasAsk? = null

    /** The glyphs could not be drawn (logged): the app's own lyric list shows instead. */
    @Volatile var atlasFailed = false

    /**
     * The centred composition's cover (stage dp): the app's own cover where it settles in focus — taken
     * live while the app is there (it moves as lyrics come and go), latched for the way in and out; on a
     * first entry before any latch, read back from the app's cover in motion (its pose runs on [pose]).
     */
    private fun floatingCover(
        appCover: FloatArray?,
        rest: FloatArray,
        pose: Float,
        wDp: Float,
        hDp: Float,
    ): FloatArray? {
        if (floatLatchWin != wDp to hDp) {
            floatLatch = null
            floatLatchWin = wDp to hDp
        }
        if (appCover == null) return floatLatch
        if (pose >= 0.999f) {
            floatLatch = appCover.copyOf()
            return floatLatch
        }
        floatLatch?.let { return it }
        return if (pose > 0.2f) FloatArray(4) { rest[it] + (appCover[it] - rest[it]) / pose } else null
    }

    /**
     * The entry the lines follow: the stage's own while it runs; once Focus is open, lyrics that turn up
     * (a new set of layouts, its glyphs ready) replay the lines' part of it over [FocusEntrySec]. [plain]:
     * reduced motion, or a track change under way (its own crossing brings the new lines).
     */
    private fun arrivalEntry(lyr: FocusTrackLyrics?, ready: Boolean, e: Float, en: FocusEntry, dt: Double, plain: Boolean): FocusEntry {
        val lay = lyr?.layouts?.takeIf { lyr.lineCount > 0 }
        if (lay == null || !ready) return en
        if (lay !== arriveFor) {
            // a re-lay of the same lines (the column moved) isn't an arrival
            val relaid = arriveFor != null && arriveFor!!.size == lay.size && lyricsNow?.key == arriveKey
            arriveFor = lay
            arriveKey = lyricsNow?.key
            // (arriving late in the entry too: past its lines' own gather they would pop in)
            arriveT = if (!plain && !relaid && (e >= 0.999f || e > 0.35f && !en.outward)) 0.0 else Double.NaN
        }
        if (arriveT.isNaN()) return en
        if (en.on && en.outward) {
            arriveT = Double.NaN
            return en
        }
        arriveT += dt
        val k = (arriveT / FocusEntrySec).toFloat()
        if (k >= 1f) {
            arriveT = Double.NaN
            return en
        }
        return focusEntry(if (en.on) minOf(k, en.e) else k)
    }
    private var arriveKey: String? = null

    /** Line [i]'s glyph set as last laid out. */
    fun lineSet(i: Int): Int = uniforms.lineSets.getOrNull(i)?.toInt() ?: 0

    /** Binds the glyphs of line set [set] (0 this song's, 1 the leaving song's) for the next line draw. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun bindLineAtlas(gpu: FocusInkGpu, set: Int) {
        val at = if (set == 1) swap.oldAtlas else atlas?.takeIf { atlasLayouts === lyricsNow?.layouts }
        val blank = BlankBitmap
        gpu.bindComposite(false, "uAtlasR", at?.regular ?: blank)
        gpu.bindComposite(false, "uAtlasB", at?.bold ?: blank)
    }

    fun describe(): String =
        "route ${if (layerRoute) "layer" else "texture"} tier $tier level $level " +
            "pool ${poolSize.first}x${poolSize.second}@${FocusInkLevels[level].poolHz.toInt()}Hz " +
            "screen ${sizePx.first}x${sizePx.second}"

    /** At rest: the song's pool texture (or the layer route) and glyphs are ready for focus. */
    fun preparedFor(a: FocusTrackArt?): Boolean =
        a != null && (layerRoute || (poolB != null && poolArtKey == a.coverKey)) &&
            (lyricsNow == null || lyricsNow!!.lineCount == 0 || atlas != null || atlasFailed)

    // the frame [lastLines] were laid out in, for a tap on them
    private var tapFrame: FocusLyricFrame? = null
    private var tapOrigin = Offset.Zero
    private var tapDensity = 1f

    /** The lyric line at a point (root px) of the last frame. */
    fun lyricTapAt(xRoot: Float, yRoot: Float): FocusLyricTap? {
        val f = tapFrame ?: return null
        val lyr = lyricsNow?.takeIf { it.lineCount > 0 } ?: return null
        return focusLyricTap(
            lastLines, lyr.metrics, f,
            (xRoot - tapOrigin.x) / tapDensity, (yRoot - tapOrigin.y) / tapDensity,
        ) { (lyr.startSec(it) * 1000).roundToLong() }
    }

    /** A tapped line: the song's clock is there at once, and the lines glide from where they are. */
    private fun seekTo(tap: FocusLyricTap, frame: FocusLyricFrame, nowNanos: Long, reduced: Boolean, controlsShown: Float) {
        val lyr = lyricsNow?.takeIf { tap.line < it.lineCount } ?: return
        val from = lyr.lineAt(songSec)
        val start = lyr.startSec(tap.line)
        // (a hair on: the player may land just short of the line)
        val target = start + 1e-3
        if (tap.line == from || lastLines.isEmpty()) {
            // the line being sung, from its start: it stays where it is, the ink gives a little
            if (!reduced) interactions.push(tap.xDp, tap.yDp, FocusInteractParams.Summon * 0.5, 40f, 0.45)
            scroll.hold()
        } else {
            val settled = focusLineStates(
                lyr, lyr.metrics, frame, start + FocusInkParams.ScrollSec + 0.05, true, controlsShown = controlsShown,
            ).associate { it.index to it.y }
            interactions.seek(lastLines, lyr.metrics, frame, from, tap.line, { settled[it] }, reduced)
            scroll.release(start)
        }
        songSec = target
        motionSec = target
        seekTarget = target
        seekHoldUntil = nowNanos + SeekHoldNs
    }

    /** The song clock: the reported position, run on smoothly between its ~250 ms ticks. */
    private fun songClock(dt: Double, reportedMs: Long, playing: Boolean, nowNanos: Long = 0L, scrubbing: Boolean = false): Double {
        clockJumped = false
        if (scrubbing) {
            // the time under the finger, frame for frame
            songSec = reportedMs / 1000.0
            lastReported = reportedMs
            seekHoldUntil = 0L
            return songSec
        }
        if (reportedMs != lastReported) {
            val rep = reportedMs / 1000.0
            // a lyric-tap seek jumps the clock at once; the player's stale reports are ignored until it gets there
            if (nowNanos < seekHoldUntil && !seekTarget.isNaN() && abs(rep - seekTarget) > 0.35) {
                lastReported = reportedMs
                if (playing) songSec += dt
                return songSec
            }
            clockJumped = lastReported != Long.MIN_VALUE && abs(rep - songSec) > 0.35
            val jump = lastReported == Long.MIN_VALUE || clockJumped || !playing
            songSec = if (jump) rep else songSec + (rep - songSec) * 0.25
            lastReported = reportedMs
        } else if (playing) {
            val estimate = songSec + dt
            songSec = if (nowNanos < seekHoldUntil) estimate else lyricsNow?.interpolatedTime(reportedMs / 1000.0, estimate) ?: estimate
        }
        return songSec
    }

    /** Frames that keep missing their vsync step the ladder down (2 s windows, ≥ 8 % missed). */
    private fun govern(nowNanos: Long, active: Boolean) {
        if (!active) {
            lastVsync = 0L
            return
        }
        if (lastVsync != 0L) {
            val gap = nowNanos - lastVsync
            if (gap in 1 until shortest) shortest = gap
            windowFrames++
            if (focusVsyncMissed(gap, shortest)) windowMissed++
        }
        lastVsync = nowNanos
        if (windowStart == 0L) windowStart = nowNanos
        if (nowNanos - windowStart >= 2_000_000_000L) {
            if (windowFrames > 30 && windowMissed * 100 > windowFrames * 8 && level < FocusInkLevels.lastIndex) {
                level++
                Log.i(TAG, "Focus v15: frames missing their vsync ($windowMissed of $windowFrames); quality level → $level")
            }
            windowStart = nowNanos
            windowFrames = 0
            windowMissed = 0
        }
    }

    /** One frame (or, at rest, one preparation pass): returns true if it issued a draw. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun step(
        dt: Double,
        nowNanos: Long,
        gpu: FocusInkGpu,
        densityPx: Float,
        playing: Boolean,
        reduced: Boolean,
        positionMs: Long,
        songId: String,
        appFocus: Float,
        coverRoot: Rect?,
        origin: Offset,
        host: FocusInkHost,
        transportTap: FocusTransportTap?,
        rebuildAtlas: (FocusTrackLyrics, IntRange, IntRange) -> Unit,
    ): Boolean {
        val (widthPx, heightPx) = sizePx
        if (widthPx <= 1 || host.controlsTop.isNaN()) return false
        if (!layerRoute && gpu.poolFailed) layerRoute = true
        val wDp = widthPx / densityPx
        val hDp = heightPx / densityPx
        val lvl = FocusInkLevels[level]
        val poolPx = focusPoolPx(wDp, hDp, lvl.poolPx)
        poolSize = (wDp * poolPx).roundToInt().coerceAtLeast(1) to (hDp * poolPx).roundToInt().coerceAtLeast(1)

        if (window != wDp to hDp) {
            if (window.first > 0f) handoff.relayout()
            window = wDp to hDp
        }

        // ---- the stage's own progress: follows the app's focus direction on a slower spring ----
        val appCover = coverRoot?.let {
            floatArrayOf(it.left / densityPx, it.top / densityPx, it.width / densityPx, it.height / densityPx)
        }
        val appLyricsTop = if (host.lyricsTop.isNaN()) Float.NaN else (host.lyricsTop - origin.y) / densityPx
        val e = handoff.step(appFocus, dt, reduced, appCover, appLyricsTop)
        val armedNow = preparedFor(art)
        if (host.armed != armedNow) host.armed = armedNow
        val drives = host.eligible && armedNow
        if (host.drivesFocus != drives) host.drivesFocus = drives
        val active = handoff.active
        if (stageActive != active) stageActive = active
        host.stageProgress = e
        val en = handoff.entry(reduced)
        // the app's own layout (its pose, chrome, controls) rides the stage's clock, in step with the cover
        val pose = if (reduced) e else en.geo
        if (host.appPose != pose) host.appPose = pose
        // the chrome leaves with the entry (~.3 s) and comes back early in the exit (once e is under .6), on one
        // eased value — no snap at either end or at a reversal (round 7c: on the way out it only returned in
        // the exit's last .15 s)
        val chromeTarget = if (reduced) e else if (handoff.inward || e > 0.6f) 1f else 0f
        val chromeDt = if (handoff.inward) dt.toFloat() else dt.toFloat().coerceAtMost(FocusExitMaxStep)
        chromeK += (chromeTarget - chromeK) * (1f - kotlin.math.exp(-chromeDt / (if (handoff.inward) 0.1f else 0.05f)))
        if (abs(chromeK - chromeTarget) < 1e-3f) chromeK = chromeTarget
        host.entryChrome = if (host.twoColumn) en.chrome else chromeK
        // the edge dots bloom with the water once the colour ink reaches the screen's edges, not before
        // (round 7b: rising early they outlined the still-dry margin like a frame)
        // round 7c: opening with their burst (born at app pose .5)
        host.bandIn = if (reduced) e else sstep(0.42, 0.75, e.toDouble()).toFloat()
        govern(nowNanos, active)

        // ---- tracks: the first one cuts in; later ones sink / rise while focus shows ----
        val pending = pendingArt
        if (pending != null && pending !== art && pending !== incoming) {
            val current = art
            if (current == null || reduced || e < 0.3f) {
                art = pending
                change.settle()
                incoming = null
                lingering = null
            } else if (change.on) {
                // another skip while one is under way: it hurries, this one follows (the latest wins)
                change.begin(reducedMotion = false)
            } else if (current.coverKey == pending.coverKey) {
                // YOI-47 (51): the same cover (the album going on) has nothing to sink or rise: it stays, only the
                // lyrics change hands (and inks still spreading from the song before go on spreading)
                art = pending
            } else {
                change.request(requestDir)
                change.begin(reducedMotion = false)
                oldArt = current
                incoming = pending
                trackSeed = (Math.random() * 40).toFloat()
            }
        }
        val spreadBefore = change.paletteSpread
        if (change.step(dt)) {
            // half-way: the words and the pool's inks change hands; the old colours linger
            // (what is really in the pool: skipped on early, the inks before the last ones are most of it still)
            lingering = shown?.inks()?.let { new -> lingering?.let { focusInksInPool(it, new, spreadBefore) } ?: new }
            paletteSeed = (Math.random() * 20).toFloat()
            // (light type on a paper still light, or dark on dark, is no type at all: it waits for the pool, from
            // where the change before has brought it)
            turnsFrom = if (turnsFrom == null && art?.palette?.dark == incoming?.palette?.dark) null else host.textTitle to host.textDim
            art = incoming
            lastReported = Long.MIN_VALUE
        }
        if (!change.on && incoming != null) {
            incoming = null
            oldArt = null
        }
        // the words: YOI-47 (51) — a new song's lines take over as Now Playing's lyrics do (FocusLyricSwap),
        // whatever the cover does (it may not change at all)
        run {
            val pl = pendingLyrics
            val now = lyricsNow
            // the same song re-laid (its column moved) while its lines show: keep drawing the old layout until
            // the new one's glyphs are built, then swap in one frame (round 7d: the swap left the column blank
            // for seconds, then the lines popped in)
            val relayHold = pl != null && now != null && pl !== now && pl.key == now.key && now.lineCount > 0 &&
                pl.lineCount > 0 && e > 1e-5f && atlasLayouts !== pl.layouts
            fun leave(from: FocusTrackLyrics?, toKey: String) {
                if (e > 1e-3f && !reduced && from != null && from.key != toKey && swap.inKey != toKey) {
                    swap.start(from, atlas?.takeIf { atlasLayouts === from.layouts }, songSec, toKey, lyricDir)
                }
            }
            if (relayHold) {
                val i = pl!!.lineAt(songSec).coerceAtLeast(0)
                val last = pl.lineCount - 1
                rebuildAtlas(
                    pl,
                    (i - AtlasBehind - 2).coerceIn(0, last)..(i + AtlasAhead + 4).coerceAtMost(last),
                    (i - 1).coerceIn(0, last)..(i + 2 + AtlasBoldAhead).coerceAtMost(last),
                )
            } else if (pl != null && pl !== now && pl.key == songId) {
                if (now?.key != pl.key) {
                    leave(now, pl.key)
                    lastReported = Long.MIN_VALUE
                }
                lyricsNow = pl
            } else if (now != null && now.key != songId) {
                // the song moved on before its lyrics are laid out: the old lines leave all the same
                leave(now, songId)
                lyricsNow = null
            }
        }
        if (!change.lingerOn) lingering = null
        val a = art
        if (a == null) {
            if (drawing) drawing = false
            host.coverOwned = 0f
            host.lyricsOwned = 0f
            host.listShown = 1f
            host.poolActive = false
            return false
        }
        if (poolSeed == null) poolSeed = focusPoolSeed(a.coverKey)
        val target = a.palette
        val dark = target.dark
        if (change.typeTurn >= 1f) turnsFrom = null
        val from = turnsFrom
        val typeTurn = if (from == null) 1f else change.typeTurn
        fun turned(old: Color?, new: Color) = if (old == null || old == Color.Unspecified) new else androidx.compose.ui.graphics.lerp(old, new, typeTurn)
        val tTitle = turned(from?.first, Color(target.title.toArgb()))
        val tDim = turned(from?.second, Color(target.dim.toArgb()))
        if (host.textTitle != tTitle) host.textTitle = tTitle
        if (host.textDim != tDim) host.textDim = tDim
        host.inkKeys(target)
        val sh = shown
        if (sh == null) {
            shown = FocusInkShown(target)
        } else {
            val k = chase(dt, FocusInkParams.TrPal)
            sh.chase(target, k, type = if (from == null) k else k * change.lineTurn)
        }
        val look = shown!!

        // ---- geometry (dp, stage-local): the cover runs from the app cover's RESTING rect to its focus rect ----
        val col = host.lyricColumn
        val row1Raw = (host.controlsTop - origin.y) / densityPx
        fun dp(rootPx: Float, o: Float) = if (rootPx.isNaN()) Float.NaN else (rootPx - o) / densityPx
        val inset = host.portraitInsetFraction * hDp
        val geo = focusStageGeometry(
            widthDp = wDp,
            heightDp = hDp,
            twoColumn = host.twoColumn,
            lyricLeftDp = col.first,
            lyricWidthDp = lyricsNow?.columnWidthDp?.takeIf { it.isFinite() } ?: lyricWidthDp,
            controlsTopDp = row1Raw,
            titleTopDp = dp(host.titleTop, origin.y),
            lyricsTopDp = if (handoff.focusLyricsTop.isNaN()) appLyricsTop else handoff.focusLyricsTop,
            lyricsBottomDp = dp(host.lyricsBottom, origin.y),
            // two columns: the Focus cover from settled geometry (its focus pose's size from the layout, at
            // its resting corner), never from the app cover in motion (round 7c)
            appCoverRightDp = handoff.restCover?.takeIf { !host.focusCoverSize.isNaN() }?.let { it[0] + host.focusCoverSize }
                ?: ((coverRoot?.right ?: 0f) / densityPx),
            appCoverBottomDp = handoff.restCover?.takeIf { !host.focusCoverSize.isNaN() }?.let { it[1] + host.focusCoverSize }
                ?: ((coverRoot?.bottom ?: 0f) / densityPx),
            coverInsetDp = inset,
        )
        val sp = geo.spine
        if (!(sp?.contentEquals(host.spine) ?: (host.spine == null))) host.spine = sp
        val portraitAbout = if (!host.twoColumn && hDp > wDp && sp == null && host.aboutShown > 0f) {
            focusPortraitAbout(dp(host.titleLeft, origin.x), dp(host.titleTop, origin.y), wDp)
        } else {
            null
        }
        val ab = portraitAbout ?: geo.about?.let { t ->
            val titleTop = dp(host.titleTop, origin.y)
            val end = if (titleTop.isNaN()) hDp - 120f else titleTop - 8f
            val x = dp(host.titleLeft, origin.x).takeIf { it.isFinite() } ?: t[0]
            when {
                // without lyrics they stand right over the artist, in the title's column
                host.twoColumn && host.lyricsLaid < 0.5f -> floatArrayOf(x, end - FocusSoloAboutHeight, host.columnWidth, end)
                end - t[1] < 24f -> null
                else -> floatArrayOf(x, t[1], t[2], end)
            }
        }
        if (!(ab?.contentEquals(host.aboutBlock) ?: (host.aboutBlock == null))) host.aboutBlock = ab
        val returnProgress = if (host.twoColumn && e > 0f && host.listLineCenterPx != null) en.lyricReturnProgress() else 0f
        val frame = if (returnProgress > 0f && host.lyricsLeft.isFinite()) {
            val left = dp(host.lyricsLeft, origin.x)
            geo.frame.copy(lyricX = geo.frame.lyricX + (left - geo.frame.lyricX) * returnProgress)
        } else {
            geo.frame
        }
        // the whole current line's room, over the title at ease and over the controls while they show: the
        // lines take it themselves (focusLineStates), the cover's foot and the masks glide after them
        val roomK = if (reduced || e <= 0.001f) 1f else 1f - kotlin.math.exp(-dt.toFloat() / CutGlideSec)
        fun roomAt(shown: Float) = lyricsNow?.let { focusLineRoom(it, it.metrics, frame, songSec, shown) } ?: FocusLineRoom.None
        val easeTarget = roomAt(0f)
        val overTarget = roomAt(1f)
        roomEase = roomEase.glide(easeTarget, roomK)
        roomOver = roomOver.glide(overTarget, roomK)
        val room = roomEase.toward(roomOver, focusRoomShare(host.controlsShown))
        val drawFrame = frame.withRoom(room)
        val rest = handoff.restCover ?: appCover ?: geo.coverFull
        // YOI-47: without lyrics (or none yet) the centred composition — the cover where the app's own cover
        // settles. Late lyrics shift it back as the layout eases (lyricsLaid).
        val absent = (1f - host.lyricsLaid).coerceIn(0f, 1f)
        val floatAt = if (absent > 0.001f) {
            host.soloCover ?: floatingCover(appCover, rest, pose, wDp, hDp)
        } else {
            null
        }
        val full = when {
            floatAt != null -> lerpRect(geo.coverFull, floatAt, absent)
            inset > 0f || room.coverGive > 0f -> focusCoverGiving(geo.coverFull, inset, room.coverGive)
            else -> geo.coverFull
        }
        val plainLayout = when {
            floatAt != null && host.soloCover != null ->
                focusFloatingLayout(geo.layout, absent, focusSoloEdges(host.soloSide, floatAt[3] < hDp - 0.5f))
            floatAt != null -> focusFloatingLayout(geo.layout, absent)
            inset > 0f -> geo.layout.copy(
                // Use a short upper wash to preserve lettering printed near the top.
                edges = geo.layout.edges.copyOf().apply { this[1] = 0.55f * host.portraitInsetFraction / FocusPortraitInsetFraction },
                far = geo.layout.far.copyOf().apply { this[1] = 0f },
            )
            else -> geo.layout
        }
        val cover = focusEntryRect(rest, full, en)
        // a cover printed with wide white or black bars: its edges draw in off them with the melt (and back out
        // on leaving, onto the app's own cover) — before its edges dissolve, so no white is ever dissolved; on a
        // track change they glide to the new cover's
        val melt = if (reduced) e else en.melt
        val barsOff = if (reduced) melt else sstep(0.0, 0.45, melt.toDouble()).toFloat()
        val matteTarget = a.matte.inset
        val matteK = if (reduced || e <= 0.001f || matteInset == null) 1f else 1f - kotlin.math.exp(-dt.toFloat() / CutGlideSec)
        val bars = FloatArray(4) { i ->
            val from = matteInset?.get(i) ?: 0f
            val to = from + (matteTarget[i] - from) * matteK
            if (abs(to - matteTarget[i]) < 5e-4f) matteTarget[i] else to
        }
        matteInset = bars
        val matteMoving = !bars.contentEquals(matteTarget)
        val picture = focusMatteRect(cover, bars, barsOff)
        val pictureFull = focusMatteRect(full, bars, 1f)
        val layout = if (bars.all { it == 0f }) {
            plainLayout
        } else {
            val depth = layoutFadeBottom(a, plainLayout) * pictureFull[3] * plainLayout.sideFeather
            plainLayout.withMatte(bars, barsOff, (FocusMatteFeather * min(pictureFull[2], pictureFull[3]) / depth.coerceAtLeast(1f)).coerceAtMost(1f))
        }

        // ---- the pool's first texture for this song: bleed in when it lands (if it wasn't ready already) ----
        val newest = gpu.latestPool
        if (newest != null && newest !== poolB) {
            poolA = poolB ?: newest
            poolB = newest
        }
        val poolReady = layerRoute || poolB != null
        poolIn = if (!poolReady) 0f else if (reduced) 1f else (poolIn + dt.toFloat() / 0.3f).coerceAtMost(1f)
        if (e <= 0.001f && poolReady) poolIn = 1f
        val fronts = focusEntryFronts(en, cover, wDp, hDp, poolIn)
        val coverCorner = 16f * densityPx * (1f - if (reduced) e else en.geo)
        // YOI-65: where a dissolving right edge stands for this cover (clear of its faces), eased in with the
        // melt and out for the centred composition; a new cover's edge glides to its own place
        // (the cover without lyrics dissolves toward its column alike on either side)
        val cutTarget = if (absent > 0.5f) {
            FocusCoverCut.Full
        } else {
            coverCutFor(a, plainLayout, pictureFull, if (host.twoColumn) frame.lyricX - pictureFull[0] else Float.NaN)
        }
        val cutGlide = if (reduced || cutK.isNaN()) 1f else 1f - kotlin.math.exp(-dt.toFloat() / CutGlideSec)
        cutK = if (cutK.isNaN()) cutTarget.k else cutK + (cutTarget.k - cutK) * cutGlide
        cutF = if (cutF.isNaN()) cutTarget.f else cutF + (cutTarget.f - cutF) * cutGlide
        if (abs(cutK - cutTarget.k) < 1e-3f && abs(cutF - cutTarget.f) < 1e-3f) {
            cutK = cutTarget.k
            cutF = cutTarget.f
        }
        val cutOn = melt * (1f - absent)
        val coverCut = FocusCoverCut(
            1f - (1f - cutK) * cutOn,
            1f - (1f - cutF) * cutOn,
            if (cutTarget.bottom.isNaN()) Float.NaN else layoutFadeBottom(a, layout) * (1f - cutOn) + cutTarget.bottom * cutOn,
        )

        // ---- clocks ----
        // the pool slows to a quarter while paused (eased over ~1.2 s) and comes back on play
        if (!reduced && e > 0.001f) fieldTime += dt * interactions.flowK
        val ft = if (reduced) 14.0 else fieldTime
        // ---- interactions: taps on the ink lyrics, the transport, the stage ----
        val ix = interactions
        if (e > 1e-5f) ix.step(dt, playing) else ix.clear()
        val settledIn = e >= 0.999f
        if (transportTap != null && transportTap.uptimeMs != lastTapSeen) {
            lastTapSeen = transportTap.uptimeMs
            if (settledIn && !reduced) {
                val tx = (transportTap.xRoot - origin.x) / densityPx
                val ty = (transportTap.yRoot - origin.y) / densityPx
                // the tap comes before the toggle: playing now means it is about to pause. YOI-47 (51): skips
                // make no ripple any more (the lyrics' own track change carries them)
                if (transportTap.kind == 0) ix.ripple(tx, ty, if (playing) "pause" else "play")
            }
        }
        val summon = host.summonRequest
        if (summon != null) {
            host.summonRequest = null
            if (settledIn && !reduced) {
                val sx = (summon[0] - origin.x) / densityPx
                val sy = (summon[1] - origin.y) / densityPx
                val fr = geo.frame
                // the controls surface out of the ink: it parts from the finger, and a little under the controls
                ix.push(sx, sy, FocusInteractParams.Summon, 70f, 0.6)
                ix.push(fr.lyricX + fr.lyricWidth * 0.35f, fr.row1 + 28f, FocusInteractParams.Summon * 0.6, 120f, 0.7)
            }
        }
        val likeReq = host.likeRequest
        if (likeReq != null) {
            host.likeRequest = null
            if (e > 0.5f) {
                likeX = (likeReq[0] - origin.x) / densityPx
                likeY = (likeReq[1] - origin.y) / densityPx
                likeT = 0.0
                likeStill = reduced
                // the ring rides on the pool's own ripple (the play key's); reduced motion: the heart alone
                if (!reduced && !layerRoute) ix.ripple(likeX, likeY, "play")
            }
        }
        if (!likeT.isNaN()) {
            likeT += dt
            if (likeT > (if (likeStill) FocusLikeStillSec else FocusLikeSec) || e < 1e-5f) likeT = Double.NaN
        }
        val stir = host.stirRequest
        if (stir != null) {
            host.stirRequest = null
            // YOI-47: a tap on the lyrics stirs the ink a little where it landed (no seek)
            if (settledIn && !reduced) {
                ix.push((stir[0] - origin.x) / densityPx, (stir[1] - origin.y) / densityPx, FocusInteractParams.Summon * 0.5, 40f, 0.45)
            }
        }
        val tapped = host.seekRequest
        if (tapped != null) {
            host.seekRequest = null
            if (settledIn && lyricsNow?.key == songId) seekTo(tapped, geo.frame, nowNanos, reduced, host.controlsShown)
        }
        val songRaw = if (lyricsNow?.key == songId) songClock(dt, positionMs, playing, nowNanos, host.scrubbing()) else songSec
        // a finger on the progress bar, or a seek: the stack slides there on the list's spring
        // (a line tapped has its own glide)
        if (lyricsNow !== scrollFor) {
            if (lyricsNow?.key != scrollFor?.key) scroll.reset()
            scrollFor = lyricsNow
        }
        if (host.scrubbing()) ix.dropSeek()
        if (host.scrubbing() || clockJumped) scroll.hold()
        // paused, the lyrics' clock runs on only until the current line's motion has settled, then holds; on
        // play the song catches up with it (focus-interact)
        val song = lyricsNow?.let { lm -> motionClock(lm, songRaw, dt, playing) } ?: songRaw
        val lyr = lyricsNow
        val songAt = song
        val shownAtlas = atlas?.takeIf { atlasLayouts === lyr?.layouts }
        swap.step(dt, shownAtlas != null && lyr != null && lyr.key == swap.inKey)
        val swapIn = lyr != null && swap.entering(lyr.key)
        // YOI-47: lines that turn up once Focus is open (late lyrics) gather out of the ink as in the entry,
        // from when their glyphs are ready — not popped in; a new song's rise in with its track change
        val enLines = arrivalEntry(lyr, shownAtlas != null, e, en, dt, reduced || swapIn)
        val travel = (frame.winBottom - frame.winTop) * FocusLyricSwap.Travel
        val ownLines = if (lyr != null && lyr.lineCount > 0) {
            val at = scroll.step(
                dt = dt,
                clock = lyr,
                nowSec = songAt,
                scrubbing = host.scrubbing(),
                jumped = clockJumped,
                reduced = reduced,
                held = shownAtlas?.regularRange,
                above = frame.history + 1,
                below = linesBelow,
            )
            val live = focusLineStates(
                lyr, lyr.metrics, frame, songAt, reduced,
                controlsShown = host.controlsShown, scroll = at, calmBefore = scroll.calmBefore, whole = false,
            )
            linesBelow = (live.lastOrNull()?.rel ?: 0).coerceAtLeast(0) + 1
            val lines = if (returnProgress > 0f) {
                focusReturnLines(live, returnProgress) { rank ->
                    dp(host.listLineCenterPx?.invoke(rank) ?: Float.NaN, origin.y)
                }
            } else {
                focusEntryLines(live, enLines, cover, fronts[1], frame.dir)
            }
            focusSeekLines(lines, ix.seek)
                .let { ls -> if (ix.reducedFade < 1f) ls.map { it.copy(entryOp = it.entryOp * ix.reducedFade) } else ls }
                .let { ls ->
                    if (!swapIn) {
                        ls
                    } else {
                        val drop = travel * swap.dir * swap.inDrop()
                        val alpha = swap.inAlpha()
                        ls.map { it.copy(y = it.y + drop, yCenter = it.yCenter + drop, entryOp = it.entryOp * alpha, moving = true) }
                    }
                }
                .let { focusWholeLines(it, lyr.metrics, drawFrame, host.controlsShown) }
        } else {
            emptyList()
        }
        // the song before, leaving: frozen at its last playhead, drifting up and dissolving (the texture route
        // binds its glyphs per line; the fallback route has one atlas and lets it go at once)
        val oldSet = swap.old
        // (laid out for another width — the window turned as the song changed — they go at once: drawn in this
        // column their glyphs would be squeezed)
        val sameColumn = oldSet != null && (oldSet.columnWidthDp.isNaN() || abs(oldSet.columnWidthDp - frame.lyricWidth) < 0.5f)
        val leavingLines = if (oldSet != null && sameColumn && swap.leaving && !layerRoute) {
            val lift = travel * swap.dir * swap.outLift()
            val alpha = swap.outAlpha()
            focusLineStates(oldSet, oldSet.metrics, frame, swap.oldSec, reduced, controlsShown = host.controlsShown, whole = false)
                .map { it.copy(y = it.y - lift, yCenter = it.yCenter - lift, entryOp = it.entryOp * alpha, moving = true, set = 1) }
                .let { focusWholeLines(it, oldSet.metrics, frame, host.controlsShown) }
        } else {
            emptyList()
        }
        val lines = if (leavingLines.isEmpty()) ownLines else focusSwapLines(ownLines, leavingLines, FocusInkShaders.MaxLines)
        lastLines = ownLines
        tapFrame = frame.takeIf { settledIn }
        tapOrigin = origin
        tapDensity = densityPx
        // the lyric column (root px): a tap there belongs to the lyrics
        host.lyricArea = if (settledIn && lyr != null && lyr.lineCount > 0) {
            Rect(
                origin.x + (frame.lyricX - FocusLyricMargin) * densityPx,
                origin.y + (frame.winTop - 24f) * densityPx,
                origin.x + (frame.lyricX + frame.lyricWidth + FocusLyricMargin) * densityPx,
                origin.y + frame.winBottom * densityPx,
            )
        } else {
            null
        }
        if (lyr != null && ownLines.isNotEmpty()) {
            // carried, the glyphs wanted are those round the line under the finger, wherever the stack is by now
            val win = if (scroll.on) {
                focusCarriedWindow(lyr.lineAt(songAt), frame.history + 1, linesBelow, lyr.lineCount)
            } else {
                focusAtlasWindow(ownLines, lyr.lineCount).let { it.first..min(lyr.lineCount - 1, it.last + 1) }
            }
            val boldWin = focusBoldWindow(lyr.lineAt(songAt).coerceAtLeast(0), lyr.lineCount)
            val have = atlas?.takeIf { atlasLayouts === lyr.layouts }
            if (have == null || !have.holds(win, boldWin)) {
                // device check (round 6): one rebuild per line change, each landing after the lines it was
                // for had started — upcoming lines went missing for seconds on a tablet. Build well ahead
                // instead, so a rebuild is rare and lands before its lines are needed.
                val last = lyr.lineCount - 1
                val askR = (win.first - AtlasBehind).coerceAtLeast(0)..(win.last + AtlasAhead).coerceAtMost(last)
                val askB = boldWin.first..(boldWin.last + AtlasBoldAhead).coerceAtMost(last)
                rebuildAtlas(lyr, askR, askB)
            }
        }

        // YOI-65 (cooler): paused, the pool turns at a quarter of its pace (focus-interact) — it renders and is
        // composited proportionally less often, so each frame still moves it as far as when playing
        val pace = if (uncapped) 1f else ix.flowK.coerceIn(FocusPausedPaceMin, 1f)
        val periodNs = (1e9 / (lvl.poolHz * pace)).toLong()
        val pa = poolA
        val pb = poolB
        val poolMix = if (pa == null || pb == null || pb.stampNanos <= pa.stampNanos) {
            1f
        } else {
            ((nowNanos - periodNs - pa.stampNanos).toFloat() / (pb.stampNanos - pa.stampNanos)).coerceIn(0f, 1f)
        }
        val drawNow = e > 1e-5f
        if (drawing != drawNow) drawing = drawNow
        // the hand-over to the app's own cover and list follows the stage (not the app's faster spring)
        // the stage owns the lyric area in Focus — with lines, with none (the centred composition) and while
        // they load. Only timed lines belong on the ink.
        val ho = focusHandover(e, a.art != null, true, atlasFailed && lyr != null && lyr.lineCount > 0, poolReady, reduced, en.outward)
        // YOI-47: pulling Now Playing down, the app's own cover takes over again (it is the one that flies to
        // the mini player) as the stage fades with the pull
        host.coverOwned = ho.coverOwned * (1f - focusDismissFade(host.dismissProgress()))
        host.lyricsOwned = ho.lyricsOwned
        host.listShown = ho.listShown
        host.poolActive = ho.poolActive

        // Keep the composite in step with the moving frame. The background pool still
        // runs at its own lower rate, and a settled screen can skip idle frames.
        val stageMoving = (e > 1e-5f && e < 0.999f) ||
            host.portraitInsetFraction != quietInset || (absent > 0f && absent < 1f)
        val moving = stageMoving || change.on || poolIn < 1f || ix.active || ix.seek != null || scroll.on || ix.reducedFade < 1f ||
            !arriveT.isNaN() || !likeT.isNaN() || swap.leaving || (lyr != null && swap.entering(lyr.key)) ||
            cutK != cutTarget.k || cutF != cutTarget.f || matteMoving || roomEase != easeTarget || roomOver != overTarget ||
            lines.any { it.entry > 0f || (it.rel == 0 && it.cur < 0.999f) || (it.exitOn && it.soak < 0.5f) }
        val gap = when {
            uncapped || stageMoving -> 0L
            moving -> 14_500_000L
            else -> (1e9 / (lvl.quietHz * pace)).toLong() - 2_000_000L
        }
        // YOI-65: settled and quiet, the frame loop needn't run this step again until something is due
        quietSettled = !moving && !uncapped && e >= 0.999f
        quietGap = gap
        poolPeriod = periodNs
        quietControls = host.controlsShown
        quietInset = host.portraitInsetFraction
        val poolDue = nowNanos - lastPoolRequest >= periodNs
        // The lines (and a moving cover) take every vsync while anything glides or the controls fade over them:
        // the base no longer rides along (FocusInkBackgroundClock), so the old 60 Hz cap on glides is gone.
        val controlsMoving = host.controlsShown != lastControlsShown
        lastControlsShown = host.controlsShown
        val drawGap = if (moving || controlsMoving) 0L else gap
        val bgDue = uncapped || backgroundFull || background.due(nowNanos)
        val owed = background.owed && bgDue
        if (nowNanos - lastDraw < drawGap && !(poolDue && !drawNow) && !owed) return false
        // the lines under the controls dim while they show — where the controls sit over the lyrics (not in
        // two columns, where they sit beside them)
        val controlsShown = if (host.twoColumn) 0f else host.controlsShown
        val text = host.textGround(target.dim, wDp, ::dp, origin.x, origin.y, densityPx, typeTurn)
        val sig = (
            (signature(ft, songAt, e, poolMix, poolIn, change, picture, lines.size, shownAtlas, a, dark, drawFrame.row1, drawFrame.winTop) * 31 + controlsShown.toBits()) * 31 +
                likeT.hashCode()
            ) * 31 + (coverCut.k.toBits() * 31 + coverCut.f.toBits()) * 31 + text.signature()
        if (sig == lastSig && !poolDue && !owed) return false

        val coverA = (if (change.on) oldArt else a) ?: a
        val coverB = (if (change.on) incoming else a) ?: a
        val input = FocusInkFrameInput(
            widthDp = wDp, heightDp = hDp, density = densityPx, poolPx = poolPx, dark = dark,
            fieldTime = ft, spin = change.spin + if (en.on && !reduced) en.spin else 0f, poolSeed = poolSeed!!, shown = look,
            lingering = lingering, paletteSpread = change.paletteSpread, paletteSeed = paletteSeed,
            cover = picture, coverOn = coverA.art != null,
            coverSizeA = (coverA.art?.width ?: 1).toFloat() to (coverA.art?.height ?: 1).toFloat(),
            coverSizeB = (coverB.art?.width ?: 1).toFloat() to (coverB.art?.height ?: 1).toFloat(),
            edge = a.edge, coverTopLuminance = a.topLuminance, track = change, trackSeed = trackSeed,
            frame = drawFrame, lines = if (shownAtlas == null) leavingLines else lines,
            metrics = lyr?.metrics.orEmpty(), slots = { shownAtlas?.slot(it) },
            metricsOld = oldSet?.metrics.orEmpty(), slotsOld = { swap.oldAtlas?.slot(it) },
            stirs = entryStirs(if (lyr != null && !reduced) focusStirs(ownLines, lyr.metrics, frame, change.on) else emptyList(), en, cover, change.on),
            poolMix = poolMix,
            // Each texture keeps its own scale across a quality change, including the
            // frames between requesting a smaller pool and receiving it.
            poolScale = (pb?.bitmap?.width ?: poolSize.first) / widthPx.toFloat(),
            poolScaleY = (pb?.bitmap?.height ?: poolSize.second) / heightPx.toFloat(),
            previousPoolScale = (pa ?: pb)?.bitmap?.width?.div(widthPx.toFloat()),
            previousPoolScaleY = (pa ?: pb)?.bitmap?.height?.div(heightPx.toFloat()),
            quality = lvl.quality,
            layout = layout,
            entry = en.takeIf { it.on && e > 1e-5f },
            interactions = ix.takeIf { !reduced && !layerRoute },
            advDt = ((nowNanos - lastPoolRequest) / 1e9).toFloat().coerceIn(0.016f, 0.12f),
            flowK = ix.flowK,
            entryFronts = fronts,
            focusCover = pictureFull,
            coverCorner = coverCorner,
            melt = melt,
            lyricsAlpha = if (en.outward) ho.lyricsOwned else 1f,
            like = if (likeT.isNaN()) null else floatArrayOf(likeX, likeY, likeT.toFloat(), if (likeStill) 1f else 0f),
            coverCut = coverCut,
            sides = if (reduced) null else focusTravellingSides(cover, rest, full, wDp, melt),
            coverMapA = focusMatteSampling(coverA.matte, bars, barsOff),
            coverMapB = focusMatteSampling(coverB.matte, bars, barsOff),
            textGround = text,
        )
        focusInkUniforms(input, uniforms)
        val old = oldArt ?: a

        // the pool: a new texture when it is due and something in it changed (also at rest, to be ready)
        if (poolDue && (!poolSame(uniforms.pool) || poolArtKey != a.coverKey)) {
            if (layerRoute) {
                gpu.setPoolMain(uniforms.pool)
                gpu.bindPoolMain("uSmall", a.small)
                gpu.bindPoolMain("uBand", a.band)
                gpu.bindPoolMain("uSmallB", old.small)
                poolTick.longValue++
                rememberPool(uniforms.pool, nowNanos)
            } else if (gpu.requestPool(uniforms.pool, a.small, a.band, old.small, poolSize.first, poolSize.second, nowNanos, poolB?.bitmap)) {
                rememberPool(uniforms.pool, nowNanos)
                if (poolArtKey != a.coverKey) {
                    // this song's first texture is on its way: the cross-fade starts from it
                    poolArtKey = a.coverKey
                    poolA = null
                    poolB = null
                }
            }
        }
        if (!drawNow) {
            background.reset()
            return false
        }
        if (sig == lastSig && !owed) return false
        lastSig = sig
        lastDraw = nowNanos

        val lr = layerRoute
        // The base takes the background's ~30 Hz frame; the cover every frame while it moves (its rect, the
        // entry's fray and soak, a track change, its edge gliding, the like's heart), else the background's too.
        val coverMoving = stageMoving || change.on || !likeT.isNaN() || cutK != cutTarget.k || cutF != cutTarget.f || matteMoving
        val withBase = bgDue
        val withCover = bgDue || coverMoving
        gpu.setComposite(lr, uniforms.composite, withBase, withCover)
        val blank = BlankBitmap
        fun bind(name: String, bitmap: Bitmap, tile: Shader.TileMode = Shader.TileMode.CLAMP) =
            gpu.bindComposite(lr, name, bitmap, tile, withBase, withCover)
        bind("uCovA", coverA.art ?: blank)
        bind("uCovA1", coverA.art128 ?: blank)
        bind("uCovA2", coverA.art32 ?: blank)
        bind("uCovB", coverB.art ?: blank)
        bind("uCovB1", coverB.art128 ?: blank)
        bind("uCovB2", coverB.art32 ?: blank)
        bind("uAtlasR", shownAtlas?.regular ?: blank)
        bind("uAtlasB", shownAtlas?.bold ?: blank)
        bind("uGrainTile", a.paper?.grain ?: blank, Shader.TileMode.REPEAT)
        bind("uGranTile", a.paper?.granulation ?: blank, Shader.TileMode.REPEAT)
        if (!lr) {
            bind("uPoolA", (pa ?: pb)?.bitmap ?: blank)
            bind("uPoolB", pb?.bitmap ?: blank)
            val base = withBase && gpu.takeBaseDirty()
            if (base) baseTick.longValue++
            val cov = withCover && gpu.takeCoverDirty()
            if (cov) {
                val u = uniforms.composite
                val cr = u["uCovX"] ?: u["uCovR"]
                coverReach = if (u["uCovOn"]?.get(0) == 1f && cr != null && cr.size == 4) {
                    (coverReach ?: FloatArray(4)).also { cr.copyInto(it) }
                } else {
                    null
                }
                coverTick.longValue++
            }
            perf.layers(base, cov)
        }
        background.drew(nowNanos, withBase)
        tick.longValue++
        return true
    }

    // YOI-65 (cooler): the last step was settled and quiet — its cadence, for [mayIdle]
    private var quietSettled = false
    private var quietGap = 0L
    private var poolPeriod = 0L
    private var quietControls = 0f

    /**
     * YOI-65 (cooler): this vsync can be skipped — Focus is settled, nothing glides, no draw or pool texture
     * is due yet and nothing asks for a response (a tap, a gesture, a new song). The step used to run on every
     * vsync (120 Hz on a phone) only to find nothing due; skipped, its dt carries over to the next step.
     */
    fun mayIdle(now: Long, appFocus: Float, host: FocusInkHost, tap: FocusTransportTap?): Boolean {
        if (!quietSettled || host.portraitInsetFraction != quietInset || appFocus < 0.999f || handoff.e < 0.999f) return false
        if (host.dismissProgress() > 0f) return false
        if (host.seekRequest != null || host.stirRequest != null || host.summonRequest != null || host.likeRequest != null) return false
        if (tap != null && tap.uptimeMs != lastTapSeen) return false
        if (scroll.on || host.scrubbing()) return false
        if (pendingArt !== art || pendingLyrics !== lyricsNow || host.controlsShown != quietControls) return false
        if (now >= minOf(lastDraw + quietGap, lastPoolRequest + poolPeriod) - IdleMarginNs) return false
        // a skipped vsync is not a missed one: the governor measures from here
        lastVsync = now
        return true
    }

    // YOI-65: the cover's right-edge cut (FocusInkSubjects), chosen once per cover and layout, and its glide
    private var cutK = Float.NaN
    private var cutF = Float.NaN
    private var cutArt: FocusTrackArt? = null
    private var cutValue = FocusCoverCut.Full

    // the wide bars the cover's edges stand clear of just now (left, top, right, bottom)
    private var matteInset: FloatArray? = null

    // the current line's room at ease and over the controls, gliding from line to line
    private var roomEase = FocusLineRoom.None
    private var roomOver = FocusLineRoom.None

    private fun coverCutFor(a: FocusTrackArt, lay: FocusInkLayout, full: FloatArray, lyricLeft: Float): FocusCoverCut {
        // only where the cover's right edge runs into the pool beside it (two columns, the big cover)
        if (lay.edges[2] < 0.5f || lay.edges[0] > 0.5f || !lay.general || full[2] <= 1f || full[3] <= 1f) return FocusCoverCut.Full
        if (a !== cutArt) {
            cutArt = a
            cutValue = focusCoverCut(a.subjects)
        }
        // The bottom keeps its short dissolve. A print running behind the lyric column
        // loses detail earlier on the right, except where that would cut through a face.
        val band = focusRightBand(a.subjects, lyricLeft, full[2], cutValue.k)
        val f = band * full[2] / (FocusWideBand * full[3] * lay.sideFeather)
        return FocusCoverCut(cutValue.k, f, FocusWideBand)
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
        poolIn: Float,
        change: FocusTrackChange,
        cover: FloatArray,
        lineCount: Int,
        atlas: FocusInkAtlas?,
        art: FocusTrackArt,
        dark: Boolean,
        row1: Float,
        winTop: Float,
    ): Long {
        var h = 1125899906842597L
        fun add(x: Long) {
            h = 31 * h + x
        }
        add(ft.toBits())
        add(songAt.toBits())
        add(e.toBits().toLong())
        add(poolMix.toBits().toLong())
        add(poolIn.toBits().toLong())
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
        add(System.identityHashCode(poolB).toLong())
        add(level.toLong())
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
    stillDark: Boolean?,
    work: CoroutineContext,
): FocusTrackArt {
    val bitmap = url?.let {
        runCatching {
            val request = ImageRequest.Builder(context).data(it).size(widthPx, widthPx).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
    }
    return withContext(work) {
        val art = bitmap?.let { b ->
            if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        }
        val pixels = art?.let { b -> IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) } }
        // the white or black bars it may be printed with: everything below reads the picture inside them
        val matte = if (art != null && pixels != null) focusCoverMatte(pixels, art.width, art.height) else FocusCoverMatte.None
        val inside = if (matte.none) {
            art
        } else {
            art?.let { b ->
                val w = matte.window
                Bitmap.createBitmap(
                    b, (w[0] * b.width).roundToInt(), (w[1] * b.height).roundToInt(),
                    (w[2] * b.width).toInt().coerceAtLeast(1), (w[3] * b.height).toInt().coerceAtLeast(1),
                )
            }
        }
        // (skipped past while it was being read: the cover that is wanted now goes first)
        ensureActive()
        val source = inside?.let { b ->
            val px = if (b === art && pixels != null) pixels else IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            FocusInkSource.from(px, b.width, b.height)
        } ?: FocusInkSource(IntArray(40 * 40) { 0xFF808080.toInt() }, IntArray(32 * 32) { 0xFF808080.toInt() }, 0.2f)
        // the blurred copies keep the cover's own place, its bars painted over: no white in the blur beside them
        val plain = if (matte.none || art == null || pixels == null) {
            art
        } else {
            createBitmap(art.width, art.height).apply {
                setPixels(focusMatteFilled(pixels, art.width, art.height, matte), 0, art.width, 0, 0, art.width, art.height)
            }
        }
        val art128 = plain?.scale(128, 128)
        val art32 = art128?.scale(64, 64)?.scale(32, 32)
        ensureActive()
        // YOI-65: the cover's subjects, once per cover, here off the main thread (cached with the art)
        val subjects = inside?.let { b ->
            val detail = (if (matte.none) art128 else b.scale(128, 128))?.let { s ->
                val px = IntArray(s.width * s.height)
                s.getPixels(px, 0, s.width, 0, 0, s.width, s.height)
                focusColumnDetail(px, s.width, s.height)
            } ?: FloatArray(0)
            FocusCoverSubjects(detectFaces(b), detail)
        } ?: FocusCoverSubjects.None
        ensureActive()
        val palette = if (stillDark == null) focusCoverInk(source) else focusInkPalette(source, stillDark)
        FocusTrackArt(
            songId = songId,
            key = key,
            art = art?.toHardware(),
            art128 = art128?.toHardware(),
            art32 = art32?.toHardware(),
            paper = if (stillDark == null) FocusPaper else null,
            palette = palette,
            // (off a letterbox the status bar stands on the paper, not on the picture)
            topLuminance = if (matte.inset[1] > 0f) relativeLuminance(palette.paper).toFloat() else source.topLuminance,
            // keyed on the artwork, not the song: one album's songs share their cover's wave edge (YOI-47)
            edge = FocusEdgeShape.of(url ?: key),
            small = bitmapOf(palette.small, 32).toHardware(),
            band = bitmapOf(palette.band, 32).toHardware(),
            subjects = subjects,
            matte = matte,
        )
    }
}

/**
 * YOI-65: the cover's frontal faces (Android's own detector, on a copy at most [FaceScanPx] wide), as uv.
 * Empty when there are none or the detector can't run.
 */
private fun detectFaces(art: Bitmap): List<FocusFace> = runCatching {
    Trace.beginSection("FocusInk.faces")
    try {
        val scale = min(1f, FaceScanPx.toFloat() / art.width)
        // the detector wants RGB_565 at an even width
        val w = ((art.width * scale).roundToInt() / 2 * 2).coerceAtLeast(2)
        val h = (art.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = if (w == art.width && h == art.height) art else art.scale(w, h)
        val rgb565 = scaled.copy(Bitmap.Config.RGB_565, false) ?: return@runCatching emptyList()
        val found = arrayOfNulls<FaceDetector.Face>(MaxFaces)
        val n = FaceDetector(w, h, MaxFaces).findFaces(rgb565, found)
        if (rgb565 !== art) rgb565.recycle()
        if (scaled !== art && scaled !== rgb565) scaled.recycle()
        val mid = PointF()
        (0 until n).mapNotNull { i ->
            val f = found[i]?.takeIf { it.confidence() >= FaceDetector.Face.CONFIDENCE_THRESHOLD } ?: return@mapNotNull null
            f.getMidPoint(mid)
            // a face is about 2.2 eye distances wide; with the hair, the ears, a little more
            FocusFace(cx = mid.x / w, cy = mid.y / h, halfW = f.eyesDistance() * 1.4f / w)
        }
    } finally {
        Trace.endSection()
    }
}.onFailure { Log.w(TAG, "focus face scan", it) }.getOrDefault(emptyList())

private const val FaceScanPx = 480
private const val MaxFaces = 8

/** API < 33: the pool's colours as a still gradient (no shader), under the app's own cover and lyrics. */
@Composable
private fun StillPool(state: FocusInkStageState, dark: Boolean, focus: () -> Float, modifier: Modifier) {
    val art = state.art ?: return
    val pal = art.palette
    val colors = remember(pal, dark) {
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

/** The layout's own bottom dissolve depth (a share of the cover's height): the shader's uFB. */
private fun layoutFadeBottom(a: FocusTrackArt, lay: FocusInkLayout): Float =
    (FocusInkParams.CoverFadeBottom * a.edge.depth).toFloat() * lay.bottomFeather

/** YOI-65 (cooler): paused, Focus renders at no less than this share of its playing rate. */
private const val FocusPausedPaceMin = 0.4f

/** YOI-65: an idle vsync is skipped only if the next due step is further away than this. */
private const val IdleMarginNs = 4_000_000L

/** After a lyric tap, the player's reports from before it are ignored for this long. */
private const val SeekHoldNs = 1_500_000_000L

/** YOI-65: a new cover's right edge glides to its own place over about this (s). */
private const val CutGlideSec = 0.35f

/** At rest, at most this many frames go into preparing a song before the loop sleeps. */
private const val RestPrepareFrames = 90

/** A transport key tap (focus-interact): its centre (root px), when, and which (0 play/pause, 1 next, 2 previous). */
data class FocusTransportTap(val xRoot: Float, val yRoot: Float, val uptimeMs: Long, val kind: Int)

/**
 * focus-entry: one stir at the cover's dissolving edge (the idle third slot) while Focus comes in, unless
 * a track change is stirring there.
 */
private fun entryStirs(base: List<FocusStir>, en: FocusEntry, cover: FloatArray, trackOn: Boolean): List<FocusStir> {
    if (trackOn || !en.on || en.reduced || en.stir <= 0.001f) return base
    val stir = FocusStir(
        cx = cover[0] + cover[2] / 2f,
        cy = cover[1] + cover[3] * 0.97f,
        rx = cover[2] * 0.45f,
        ry = 74f,
        amp = 1.2f * en.stir,
        soak = sstep(0.35, 1.40, en.tau.toDouble()).toFloat(),
        seed = 7.7f,
    )
    return base.take(2) + stir
}

/** The atlas is built this many lines behind / ahead of what a frame needs (bold: ahead of its window). */
private const val AtlasBehind = 2
private const val AtlasAhead = 8
private const val AtlasBoldAhead = 3
