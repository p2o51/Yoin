package com.gpo.yoin.widget

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.composeForPreview
import androidx.glance.appwidget.provideContent
import androidx.glance.material3.ColorProviders
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.theme.defaultColorScheme
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the home-screen widgets (not a check: skipped unless YOIN_RENDER_OUT names a folder). Every
 * size of Continue playing (resume, playing) and Memories (an Apple Music memory, a Spotify one), the picker's
 * generated preview (stand-in data) and the Android 12–14 static preview, light / dark, EN / 中文, each on a
 * wallpaper swatch. The real Glance tree: composed to RemoteViews, applied, drawn.
 *
 * `YOIN_RENDER_OUT=/path YOIN_WIDGET_COVERS=/covers ./gradlew :app:testDebugUnitTest --tests '*WidgetRenders'`
 *
 * YOIN_WIDGET_COVERS holds sample covers (`<id>-256.webp`, the demo library's); without it the covers are
 * stand-ins. Covers are never committed.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_WIDGET_COVERS")?.let(::File)?.takeIf(File::isDirectory)
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Config(qualifiers = "w411dp-h891dp-notnight-xhdpi")
    @Test fun lightEn() = renderAll("light", "en")

    @Config(qualifiers = "w411dp-h891dp-night-xhdpi")
    @Test fun darkEn() = renderAll("dark", "en")

    @Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-xhdpi")
    @Test fun lightZh() = renderAll("light", "zh")

    @Config(qualifiers = "zh-rCN-w411dp-h891dp-night-xhdpi")
    @Test fun darkZh() = renderAll("dark", "zh")

    // The picker (YOI-135), on a screen wide enough for the tablet's frames.
    @Config(qualifiers = "w900dp-h891dp-notnight-xhdpi")
    @Test fun pickerLightEn() = renderPicker("light", "en")

    @Config(qualifiers = "w900dp-h891dp-night-xhdpi")
    @Test fun pickerDarkEn() = renderPicker("dark", "en")

    @Config(qualifiers = "zh-rCN-w900dp-h891dp-notnight-xhdpi")
    @Test fun pickerLightZh() = renderPicker("light", "zh")

    @Config(qualifiers = "zh-rCN-w900dp-h891dp-night-xhdpi")
    @Test fun pickerDarkZh() = renderPicker("dark", "zh")

    /**
     * Launcher cells as the proposal's prototype draws them (86 × 92dp, 8dp gaps), named as the owner names them
     * (2026-11-29): 1×2 the small wide one, 1×4 the strip, then 2×2, 4×2, 4×4.
     */
    private val sizes = linkedMapOf(
        "1x2" to DpSize(180.dp, 92.dp),
        "1x4" to DpSize(368.dp, 92.dp),
        "2x2" to DpSize(180.dp, 192.dp),
        "4x2" to DpSize(368.dp, 192.dp),
        "4x4" to DpSize(368.dp, 392.dp),
    )

    /** Memories has no one-row sizes (owner, 2026-11-29). */
    private val memorySizes = listOf("2x2", "4x2", "4x4")

    private fun renderAll(theme: String, lang: String) {
        assumeTrue("set YOIN_RENDER_OUT to render", out != null)
        val dir = File(out!!, "parts").apply { mkdirs() }
        val zh = lang == "zh"
        val sample = Sample(zh)
        val states = linkedMapOf(
            "cp-resume" to sample.continuePlaying(ContinuePlayingMode.Resume, playlist = false),
            "cp-playing" to sample.continuePlaying(ContinuePlayingMode.Playing, playlist = false),
            "cp-playlist" to sample.continuePlaying(ContinuePlayingMode.Resume, playlist = true),
        )
        val apple = sample.memory(spotify = false)
        val spotify = sample.memory(spotify = true)
        sizes.forEach { (name, size) ->
            states.forEach { (state, ui) ->
                save(dir, "$state-$name-$theme-$lang", size) { ContinuePlayingContent(ui, sample.art(ui)) }
            }
            if (name in memorySizes) {
                save(dir, "mem-apple-$name-$theme-$lang", size) { MemoryContent(apple) }
                save(dir, "mem-spotify-$name-$theme-$lang", size) { MemoryContent(spotify) }
            }
        }
        // The picker: Android 15+ generated preview before anything was played (stand-ins), at the default sizes.
        val stand = ContinuePlayingSample.ui(context)
        val standArt = ContinuePlayingArt(null, null, WidgetPalette.Fallback, emptyList(), WidgetBitmaps(context))
        save(dir, "picker-generated-cp-1x4-$theme-$lang", sizes.getValue("1x4")) { ContinuePlayingContent(stand, standArt) }
        save(dir, "picker-generated-cp-1x2-$theme-$lang", sizes.getValue("1x2")) { ContinuePlayingContent(stand, standArt) }
        val memStand = MemoryShown.of(context, MemorySample.ui(context), cover = null, timeline = emptyList())
        save(dir, "picker-generated-mem-2x2-$theme-$lang", sizes.getValue("2x2")) { MemoryContent(memStand) }
        save(dir, "picker-generated-mem-4x2-$theme-$lang", sizes.getValue("4x2")) { MemoryContent(memStand) }
        // Inbox (YOI-63): every size, and the build without a recognizer (two keys).
        sizes.forEach { (name, size) ->
            save(dir, "inbox-$name-$theme-$lang", size) { InboxWidgetContent(inboxWidgetKeys(canRecognize = true)) }
        }
        save(dir, "inbox-1x3-$theme-$lang", DpSize(274.dp, 92.dp)) { InboxWidgetContent(inboxWidgetKeys(canRecognize = true)) }
        save(dir, "inbox-1x4-norecognizer-$theme-$lang", sizes.getValue("1x4")) { InboxWidgetContent(inboxWidgetKeys(canRecognize = false)) }
        save(dir, "inbox-2x2-norecognizer-$theme-$lang", sizes.getValue("2x2")) { InboxWidgetContent(inboxWidgetKeys(canRecognize = false)) }
        // Android 12–14: the static previewLayout.
        saveView(dir, "picker-static-inbox-1x4-$theme-$lang", sizes.getValue("1x4"), R.layout.widget_preview_inbox)
        saveView(dir, "picker-static-cp-1x4-$theme-$lang", sizes.getValue("1x4"), R.layout.widget_preview_continue_playing)
        saveView(dir, "picker-static-mem-2x2-$theme-$lang", sizes.getValue("2x2"), R.layout.widget_preview_memories)
    }

    /**
     * The widget picker as it really draws (YOI-135): each widget's generated preview composed by Glance's own
     * preview path (its previewSizeMode), stored and read back the way the system keeps a generated preview
     * (RemoteViews' preview proto: every bitmap re-encoded as lossless WebP), then laid into the frame the picker
     * gives the target span, which picks the best-fitting size from the set. Frames are approximations of a Pixel
     * phone's and the Pixel Tablet's 4×1 / 2×2 cells.
     */
    private fun renderPicker(theme: String, lang: String) {
        assumeTrue("set YOIN_RENDER_OUT to render", out != null)
        val sample = Sample(lang == "zh")
        val dir = File(out!!, "picker").apply { mkdirs() }
        val frames = linkedMapOf(
            "phone" to (DpSize(400.dp, 102.dp) to DpSize(198.dp, 220.dp)),
            "tablet-port" to (DpSize(500.dp, 124.dp) to DpSize(240.dp, 262.dp)),
            "tablet-land" to (DpSize(760.dp, 112.dp) to DpSize(372.dp, 236.dp)),
        )
        // Drawn as providePreview draws them: bitmaps for the preview store (WidgetBitmaps' preview).
        val paused = sample.continuePlaying(ContinuePlayingMode.Paused, playlist = false)
        val stand = ContinuePlayingSample.ui(context)
        val standArt = ContinuePlayingArt(null, null, WidgetPalette.Fallback, emptyList(), WidgetBitmaps(context, preview = true))
        val pickers = listOf(
            Triple("cp", PlayWidget(), listOf<Pair<String, @Composable () -> Unit>>(
                "paused" to { ContinuePlayingContent(paused, sample.art(paused, preview = true)) },
                "sample" to { ContinuePlayingContent(stand, standArt) },
            )),
            Triple("mem", MemoryWidget(), listOf<Pair<String, @Composable () -> Unit>>(
                "apple" to { MemoryContent(sample.memory(spotify = false, preview = true)) },
                "spotify" to { MemoryContent(sample.memory(spotify = true, preview = true)) },
                "sample" to {
                    MemoryContent(MemoryShown.of(context, MemorySample.ui(context), cover = null, timeline = emptyList(), preview = true))
                },
            )),
            Triple("inbox", InboxWidget(), listOf<Pair<String, @Composable () -> Unit>>(
                "keys" to { InboxWidgetContent(inboxWidgetKeys(canRecognize = true)) },
            )),
        )
        pickers.forEach { (widgetName, real, contents) ->
            val target = if (widgetName == "mem") 1 else 0
            contents.forEach { (state, content) ->
                val stored = viaPreviewStore(composePreview(real, content))
                frames.forEach { (frameName, frame) ->
                    val size = if (target == 0) frame.first else frame.second
                    capture(dir, "$widgetName-$state-$frameName-$theme-$lang", size) { parent ->
                        applySized(stored, parent, SizeF(size.width.value, size.height.value))
                    }
                    // The same widget placed in a cell of that size, to hold the preview against.
                    save(dir, "$widgetName-$state-$frameName-placed-$theme-$lang", size, content)
                }
            }
            val static = when (widgetName) {
                "cp" -> R.layout.widget_preview_continue_playing
                "mem" -> R.layout.widget_preview_memories
                else -> R.layout.widget_preview_inbox
            }
            frames.forEach { (frameName, frame) ->
                val size = if (target == 0) frame.first else frame.second
                saveView(dir, "$widgetName-static-$frameName-$theme-$lang", size, static)
            }
        }
    }

    /** [real]'s generated preview, its previewSizeMode and all, drawing [content] in the renders' theme. */
    private fun composePreview(real: GlanceAppWidget, content: @Composable () -> Unit): RemoteViews {
        val widget = object : GlanceAppWidget() {
            override val previewSizeMode = real.previewSizeMode

            override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {}

            override suspend fun providePreview(context: Context, widgetCategory: Int) {
                provideContent { GlanceTheme(colors = themeColors()) { content() } }
            }
        }
        val metrics = context.resources.displayMetrics
        val info = AppWidgetProviderInfo().apply {
            minWidth = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 110f, metrics).toInt()
            minHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 50f, metrics).toInt()
        }
        return runBlocking { widget.composeForPreview(context, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, info) }
    }

    /** [views] applied as a widget host of [size] (dp) applies it: the sized layout that fits best (hidden API). */
    private fun applySized(views: RemoteViews, parent: FrameLayout, size: SizeF): View {
        val apply = RemoteViews::class.java.methods.single {
            it.name == "apply" && it.parameterTypes.size == 4 && it.parameterTypes[3] == SizeF::class.java
        }
        return apply.invoke(views, parent.context, parent, null, size) as View
    }

    /**
     * [views] written and read back as the system stores a generated preview (RemoteViews' preview proto, hidden
     * API: public methods looked up by name).
     */
    private fun viaPreviewStore(views: RemoteViews): RemoteViews {
        val outClass = Class.forName("android.util.proto.ProtoOutputStream")
        val inClass = Class.forName("android.util.proto.ProtoInputStream")
        val out = outClass.getConstructor().newInstance()
        RemoteViews::class.java.getMethod("writePreviewToProto", Context::class.java, outClass).invoke(views, context, out)
        val bytes = outClass.getMethod("getBytes").invoke(out) as ByteArray
        val input = inClass.getConstructor(ByteArray::class.java).newInstance(bytes)
        return RemoteViews::class.java.getMethod("createPreviewFromProto", Context::class.java, inClass)
            .invoke(null, context, input) as RemoteViews
    }

    private fun save(dir: File, name: String, size: DpSize, content: @Composable () -> Unit) {
        val widget = object : GlanceAppWidget() {
            override suspend fun provideGlance(context: Context, id: GlanceId) {
                provideContent {
                    GlanceTheme(colors = themeColors()) { content() }
                }
            }
        }
        val views: RemoteViews = runBlocking { widget.compose(context, size = size) }
        capture(dir, name, size) { parent -> views.apply(parent.context, parent) }
    }

    private fun saveView(dir: File, name: String, size: DpSize, layout: Int) =
        capture(dir, name, size) { parent -> LayoutInflater.from(parent.context).inflate(layout, parent, false) }

    private fun themeColors() = ColorProviders(
        light = defaultColorScheme(context, dark = false),
        dark = defaultColorScheme(context, dark = true),
    )

    private class Shot(val id: Int, val size: DpSize, val make: (FrameLayout) -> View)

    private var shot by mutableStateOf<Shot?>(null)
    private var shots = 0
    private var started = false

    private fun capture(dir: File, name: String, size: DpSize, make: (FrameLayout) -> View) {
        shot = Shot(++shots, size, make)
        if (!started) {
            started = true
            rule.setContent {
                val current = shot ?: return@setContent
                Box(
                    modifier = Modifier
                        .background(Brush.linearGradient(listOf(Color(0xFFB9D3E6), Color(0xFFD8E2EA), Color(0xFFE9D9CF))))
                        .padding(16.dp),
                ) {
                    key(current.id) {
                        AndroidView(
                            factory = { ctx -> FrameLayout(ctx).also { frame -> frame.addView(current.make(frame)) } },
                            modifier = Modifier.size(current.size.width, current.size.height),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Real-looking sample data: the proposal prototype's demo albums (titles, scores and excerpts are samples). */
    private inner class Sample(private val zh: Boolean) {
        private val now = System.currentTimeMillis()
        private fun cover(id: String): Bitmap? = covers?.let { File(it, "$id-256.webp") }?.takeIf(File::exists)
            ?.let { BitmapFactory.decodeFile(it.path) }

        private fun item(id: String, title: String, artist: String, entity: WidgetEntity = WidgetEntity.ALBUM) =
            PlayItem(entity, MediaId(MediaId.PROVIDER_APPLE_MUSIC, id), title, artist, "cover://$id")

        private val recents = listOf(
            item("clairo", "Charm", "Clairo"),
            item("hannah", if (zh) "夜里慢慢听" else "Slow at Night", if (zh) "你的歌单 · 32 首" else "Your playlist · 32 songs", WidgetEntity.PLAYLIST),
            item("cocteau", "Heaven or Las Vegas", "Cocteau Twins"),
            item("soda", "夏 / 狂熱", "苏打绿"),
            item("hippie", "離愁瓦斯", "PostmodernHippie"),
        )

        fun continuePlaying(mode: ContinuePlayingMode, playlist: Boolean): ContinuePlayingUi {
            val loaded = mode != ContinuePlayingMode.Resume
            val from = { name: String -> context.getString(R.string.widget_continue_from, name) }
            val albumLead = ContinuePlayingLead(
                title = "Andromeda",
                subtitle = if (loaded) "Titanic Rising · Weyes Blood" else from("Titanic Rising"),
                coverUrl = "cover://weyes",
                entity = WidgetEntity.ALBUM,
            )
            val lead = if (playlist) {
                ContinuePlayingLead(
                    title = "Movies",
                    subtitle = from(if (zh) "夜里慢慢听" else "Slow at Night"),
                    coverUrl = "cover://hannah",
                    entity = WidgetEntity.PLAYLIST,
                )
            } else {
                albumLead
            }
            return ContinuePlayingUi(
                mode = mode,
                lead = lead,
                albumLead = if (playlist) albumLead.copy(title = "Movies") else albumLead,
                open = if (loaded) ContinuePlayingOpen.NowPlaying else ContinuePlayingOpen.App,
                play = if (loaded) ContinuePlayingPlay.Transport(inBackground = true) else ContinuePlayingPlay.Resume,
                recents = recents.filterNot { playlist && it.id.rawId == "hannah" },
            )
        }

        fun art(ui: ContinuePlayingUi, preview: Boolean = false): ContinuePlayingArt {
            val lead = ui.lead.coverUrl?.removePrefix("cover://")?.let(::cover)
            val album = ui.albumLead.coverUrl?.removePrefix("cover://")?.let(::cover)
            return ContinuePlayingArt(
                lead,
                album,
                WidgetArt.palette(lead),
                ui.recents.map { cover(it.id.rawId) },
                WidgetBitmaps(context, preview),
            )
        }

        private fun daysAgo(days: Long) = now - TimeUnit.DAYS.toMillis(days)

        fun memory(spotify: Boolean, preview: Boolean = false): MemoryShown {
            val timelineIds = listOf("weyes" to 92L, "cocteau" to 5L, "clairo" to 0L, "soda" to 380L, "hippie" to 61L, "illit" to 12L)
            val card = if (spotify) {
                MemoryCard(
                    sessionId = 3L,
                    albumId = MediaId(MediaId.PROVIDER_SPOTIFY, "clairo"),
                    title = if (zh) "周日下午，窗帘拉开一半" else "Sunday afternoon, curtains half open",
                    titled = true,
                    albumName = "Charm",
                    artistName = "Clairo",
                    coverUrl = "cover://clairo",
                    score = 8.1f,
                    scoreKind = ScoreEmblemKind.Average,
                    trackRated = List(11) { it < 8 },
                    lastHeardAt = daysAgo(0),
                    excerpts = listOf(if (zh) "整张像《Titanic Rising》的白天版本。" else "The whole record is Titanic Rising by daylight."),
                )
            } else {
                MemoryCard(
                    sessionId = 2L,
                    albumId = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "cocteau"),
                    title = if (zh) "雾里说话的人" else "Someone talking in the fog",
                    titled = true,
                    albumName = "Heaven or Las Vegas",
                    artistName = "Cocteau Twins",
                    coverUrl = "cover://cocteau",
                    score = 9.2f,
                    scoreKind = ScoreEmblemKind.Album,
                    trackRated = List(10) { true },
                    lastHeardAt = daysAgo(5),
                    excerpts = listOf(if (zh) "吉他像一层雾，人声在雾里说话。" else "The guitars are a fog, and the voice talks inside it."),
                )
            }
            val timeline = timelineIds.mapIndexed { i, (id, days) ->
                MemoryTimelineItem(i.toLong() + 1, id, "cover://$id", daysAgo(days), orderIndex = i)
            }
            val picked = if (spotify) 2 else 1
            val ui = MemoryWidgetUi(card, timeline, count = timeline.size, epochDay = picked.toLong(), offset = 0)
            return MemoryShown.of(context, ui, cover(if (spotify) "clairo" else "cocteau"), timelineIds.map { cover(it.first) }, preview)
        }
    }
}
