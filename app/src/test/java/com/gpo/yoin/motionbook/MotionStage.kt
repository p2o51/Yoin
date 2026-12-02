package com.gpo.yoin.motionbook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import java.io.File
import java.lang.reflect.Field
import kotlin.math.roundToLong

/**
 * The motion book's stage: records one real composable as a 60 fps PNG sequence with alpha
 * (transparent everywhere the component does not paint), straight from the app's own springs.
 *
 * Compose's test clock only produces a frame every 16 ms (62.5 fps), so a 60 fps sequence off it
 * would play ~4 % slow. [useMillisecondFrames] drops the test frame clock's period to 1 ms (by
 * reflection — ui-test has no knob for it); [frame] then lands each capture on the true 60 fps
 * timestamp round(n × 1000 / 60) ms, ≤ 0.5 ms off, and every animation in between is still driven
 * frame by frame by the app's own code. Frames are `<dir>/0001.png`, `0002.png`, …
 */
class MotionStage(
    private val rule: ComposeContentTestRule,
    private val dir: File,
    private val tag: String = StageTag,
    /** Keep only this part of the stage (px), e.g. a screen's header strip. */
    private val crop: android.graphics.Rect? = null,
    /** What to capture instead of the [tag]ged node (e.g. a dialog window's root). */
    private val node: (() -> androidx.compose.ui.test.SemanticsNodeInteraction)? = null,
) {
    private var startMs = -1L
    var frames = 0
        private set

    /** Virtual ms since the first frame. */
    val elapsedMs: Long get() = rule.mainClock.currentTime - startMs

    init {
        dir.deleteRecursively()
        dir.mkdirs()
    }

    /**
     * Captures the stage at the next 60 fps timestamp (the first call captures "now"). [input] (a
     * touch event, a state flip) goes out first, at the previous frame's time, so the frames in
     * between handle it as a device's next vsync would.
     */
    fun frame(capture: Boolean = true, input: (() -> Unit)? = null) {
        input?.invoke()
        if (startMs < 0) {
            startMs = rule.mainClock.currentTime
        } else {
            val target = startMs + (frames * 1000.0 / Fps).roundToLong()
            val delta = target - rule.mainClock.currentTime
            if (delta > 0) rule.mainClock.advanceTimeBy(delta, ignoreFrameDuration = true)
        }
        frames += 1
        // A probe run advances the clock through every frame but saves only some of them.
        if (!capture) return
        val full = (node?.invoke() ?: rule.onNodeWithTag(tag)).captureToImage().asAndroidBitmap()
        val bitmap = crop?.let { Bitmap.createBitmap(full, it.left, it.top, it.width(), it.height()) } ?: full
        File(dir, "%04d.png".format(frames)).outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    fun frames(count: Int) = repeat(count) { frame() }

    /**
     * For a take whose motion starts on its own (a timer): drops the still frames off both ends but
     * [keep] on each side (the holds), and shortens any still stretch inside the take to [maxStill]
     * frames (an edit: a long dwell plays for that long), renumbering from 0001. Returns how many frames
     * came off the front.
     */
    fun trimStill(keep: Int = 30, maxStill: Int = Int.MAX_VALUE): Int {
        val files = (1..frames).map { File(dir, "%04d.png".format(it)) }
        val digests = files.map { java.security.MessageDigest.getInstance("MD5").digest(it.readBytes()).toList() }
        val changed = (1 until files.size).filter { digests[it] != digests[it - 1] }
        if (changed.isEmpty()) return 0
        val first = (changed.first() - 1 - keep).coerceAtLeast(0)
        val last = (changed.last() + keep).coerceAtMost(files.size - 1)
        val kept = mutableListOf<Int>()
        var still = 0
        for (i in first..last) {
            still = if (i > first && digests[i] == digests[i - 1]) still + 1 else 0
            if (i == first || i == last || i < changed.first() || i > changed.last() || still < maxStill) kept += i
        }
        files.forEachIndexed { i, file -> if (i !in kept) file.delete() }
        kept.forEachIndexed { n, i -> files[i].renameTo(File(dir, "%04d.png".format(n + 1))) }
        frames = kept.size
        return first
    }

    companion object {
        const val Fps = 60
        const val StageTag = "motion-stage"

        /**
         * Clears the window behind the stage (the activity theme's window background and the
         * decor's), so the capture keeps alpha 0 wherever the component paints nothing. Call first
         * thing inside setContent.
         */
        @Composable
        fun TransparentWindow() {
            val view = LocalView.current
            SideEffect {
                generateSequence(view.parent) { it.parent }.filterIsInstance<android.view.View>().forEach {
                    it.background = null
                }
                view.background = null
                view.rootView.background = null
                (view.context as? android.app.Activity ?: view.rootView.context as? android.app.Activity)
                    ?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            }
        }

        /**
         * A phone's status bar and gesture bar (Robolectric's window has neither), handed to the
         * composition as real window insets, so a screen that pads for `WindowInsets.systemBars` sits
         * as it does on a device while its background runs edge to edge. Call inside setContent.
         */
        @Composable
        fun SystemBars(top: androidx.compose.ui.unit.Dp = 32.dp, bottom: androidx.compose.ui.unit.Dp = 24.dp) {
            val view = LocalView.current
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.LaunchedEffect(Unit) {
                // After the first frame: Compose's insets listener is on the view by then.
                androidx.compose.runtime.withFrameNanos { }
                val topPx = with(density) { top.roundToPx() }
                val bottomPx = with(density) { bottom.roundToPx() }
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, topPx, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bottomPx))
                    .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                    .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                    .build()
                ViewCompat.dispatchApplyWindowInsets(view, insets)
            }
        }

        /**
         * The app's playhead as Now Playing reads it: a snapshot state ticking every 250 ms
         * (PlaybackPositionTracker.POSITION_UPDATE_INTERVAL_MS) on the test clock, at [takeStartMs] when
         * the take starts after a [preRollMs] settle. Read the returned lambda as `positionMs`.
         */
        @Composable
        fun playhead(takeStartMs: Long, preRollMs: Long = 2_000L): () -> Long {
            val position = androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(takeStartMs - preRollMs) }
            androidx.compose.runtime.LaunchedEffect(Unit) {
                val t0 = androidx.compose.runtime.withFrameMillis { it }
                while (true) {
                    kotlinx.coroutines.delay(PlayheadTickMs)
                    position.longValue = takeStartMs - preRollMs + androidx.compose.runtime.withFrameMillis { it } - t0
                }
            }
            return { position.longValue }
        }

        const val PlayheadTickMs = 250L

        /** Where the motion book's sequences go; null skips the recording (it is not a check). */
        val outRoot: File? get() = System.getenv("YOIN_MOTION_OUT")?.let(::File)

        /**
         * Test frames every 1 ms instead of every 16 ms. Call before setContent. Both the frame clock
         * (its frame delay) and the main clock (its advance rounding) carry the period.
         */
        fun useMillisecondFrames(rule: ComposeContentTestRule) {
            val clocks = findAll(rule, setOf("frameDelayNanos", "frameDelayMillis"))
            check(clocks.any { it.second.name == "frameDelayNanos" }) { "frame clock not found" }
            check(clocks.any { it.second.name == "frameDelayMillis" }) { "main clock not found" }
            clocks.forEach { (owner, field) ->
                field.setLong(owner, if (field.name == "frameDelayNanos") 1_000_000L else 1L)
            }
        }

        /**
         * Serve every song's artwork (MotionSong.all, by its cover URL; anything else gets the current
         * song's), as Coil would from the network.
         */
        fun serveCovers(): Pair<ImageLoader, ImageLoader> {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val original = SingletonImageLoader.get(context)
            val bitmaps = MotionSong.all.associate { it.coverUrl to it.cover() }
            val fallback = MotionSong.cover()
            val loader = ImageLoader.Builder(context).memoryCache(null).diskCache(null).components {
                add(
                    Interceptor { chain ->
                        val bitmap = bitmaps[chain.request.data.toString()] ?: fallback
                        SuccessResult(bitmap.asImage(), chain.request, DataSource.MEMORY)
                    },
                )
            }.build()
            SingletonImageLoader.setUnsafe(loader)
            return original to loader
        }

        /** Serve every image request with [cover] (a test resource), as Coil would from the network. */
        fun serveCover(resource: String): Pair<ImageLoader, ImageLoader> {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val original = SingletonImageLoader.get(context)
            val bitmap = loadBitmap(resource)
            val loader = ImageLoader.Builder(context).memoryCache(null).diskCache(null).components {
                add(Interceptor { chain -> SuccessResult(bitmap.asImage(), chain.request, DataSource.MEMORY) })
            }.build()
            SingletonImageLoader.setUnsafe(loader)
            return original to loader
        }

        /**
         * The colour scheme YoinTheme derives from a playing cover (its coverBitmap path: one seed off
         * the cover, an Expressive scheme from it), for the configuration's light / dark — resolved up
         * front, so the palette never lands mid-recording (the theme extracts it off the main thread).
         */
        fun coverScheme(cover: Bitmap): androidx.compose.material3.ColorScheme {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val night = context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
            val seed = kotlinx.coroutines.runBlocking { com.gpo.yoin.ui.theme.CoverSeedExtractor.extractSeedArgb(cover) }
            return com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory.fromSeed(seedArgb = checkNotNull(seed), isDark = night)
        }

        /**
         * What the app root provides for the playing cover besides the theme (YoinActivityRoot, from
         * PlaybackThemeState): the cover's field (Now Playing's room tint and Focus's dotted field) and
         * its dark scheme. Wrap a Now Playing stage in this, or its background lacks the cover's room.
         */
        @Composable
        fun ProvideCoverRoom(cover: Bitmap, content: @Composable () -> Unit) {
            val room = androidx.compose.runtime.remember(cover) {
                val palette = com.gpo.yoin.ui.theme.CoverSeedExtractor.palette(cover)
                val swatches = listOfNotNull(
                    palette.vibrantSwatch,
                    palette.mutedSwatch,
                    palette.darkVibrantSwatch,
                    palette.lightVibrantSwatch,
                    palette.darkMutedSwatch,
                    palette.lightMutedSwatch,
                    palette.dominantSwatch,
                ).map { it.rgb }.distinct().toIntArray()
                val pixels = IntArray(cover.width * cover.height)
                cover.getPixels(pixels, 0, cover.width, 0, 0, cover.width, cover.height)
                val seed = checkNotNull(com.gpo.yoin.ui.theme.CoverSeedExtractor.seedSwatch(palette)).rgb
                com.gpo.yoin.ui.nowplaying.buildCoverField(pixels, cover.width, cover.height, swatches) to
                    com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory.fromSeed(seedArgb = seed, isDark = true)
            }
            androidx.compose.runtime.CompositionLocalProvider(
                com.gpo.yoin.ui.nowplaying.LocalCoverField provides room.first,
                com.gpo.yoin.ui.nowplaying.LocalCoverDarkScheme provides room.second,
                content = content,
            )
        }

        fun loadBitmap(resource: String): Bitmap =
            MotionStage::class.java.classLoader!!.getResourceAsStream(resource).use(BitmapFactory::decodeStream)

        /** Every long field named one of [names] reachable from [root] (breadth-first, a few hops). */
        private fun findAll(root: Any, names: Set<String>): List<Pair<Any, Field>> {
            val found = mutableListOf<Pair<Any, Field>>()
            val seen = java.util.IdentityHashMap<Any, Unit>()
            var level = listOf(root)
            repeat(5) {
                val next = mutableListOf<Any>()
                level.forEach { obj ->
                    if (seen.put(obj, Unit) != null) return@forEach
                    var type: Class<*>? = obj.javaClass
                    while (type != null && type != Any::class.java) {
                        type.declaredFields.forEach { field ->
                            if (java.lang.reflect.Modifier.isStatic(field.modifiers)) return@forEach
                            if (field.type.isPrimitive) {
                                if (field.name in names && field.type == Long::class.javaPrimitiveType) {
                                    field.isAccessible = true
                                    found += obj to field
                                }
                                return@forEach
                            }
                            val pkg = field.type.name
                            if (pkg.startsWith("java.") || pkg.startsWith("kotlin.") || pkg.startsWith("android.")) {
                                return@forEach
                            }
                            runCatching {
                                field.isAccessible = true
                                field.get(obj)
                            }.getOrNull()?.let(next::add)
                        }
                        type = type.superclass
                    }
                }
                level = next
            }
            return found
        }
    }
}
