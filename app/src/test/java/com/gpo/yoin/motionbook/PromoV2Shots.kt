package com.gpo.yoin.motionbook

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import com.gpo.yoin.ui.nowplaying.StageCoverTag
import kotlin.math.abs
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.component.ScoreEmblem
import com.gpo.yoin.ui.component.ScoreEmblemColors
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.YoinChromeGroup
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.ShellChromeForm
import com.gpo.yoin.ui.home.HomeWidgetCard
import com.gpo.yoin.ui.home.HomeWidgetGridSection
import com.gpo.yoin.ui.home.HomeWidgetTarget
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import com.gpo.yoin.ui.memories.emblem.GrooveType
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.FavoriteButton
import com.gpo.yoin.ui.nowplaying.LyricsFullscreenPane
import com.gpo.yoin.ui.nowplaying.NowPlayingPresentation
import com.gpo.yoin.ui.nowplaying.NowPlayingRatingBar
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.RatingClearSlot
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingStageProgress
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinSerifTitle
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Motion book promo v2: the shots, each composed from the app's real components on a 960×540 dp stage at
 * 4× density (3840×2160 px frames, twice the 1920×1080 cut; scripts/motion-book-promo-v2.py downscales and
 * joins them). Camera moves are graphicsLayer transforms on the stage, so everything — corners included —
 * stays vector-drawn at the frame's resolution. Timed off YoinMotion's own springs; component motion
 * (presses, song changes, the translation wave) runs on the components' own animations, frame by frame.
 * Real songs from YOIN_MOTION_FIXTURES; the lyrics shot keeps the book's own lines (no real lyrics).
 * Not a check: skipped unless YOIN_MOTION_OUT is set. Output: `<YOIN_MOTION_OUT>/promo/v2/<shot>/NNNN.png`.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w960dp-h540dp-land-notnight-xxxhdpi")
class PromoV2Shots {

    @get:Rule
    val rule = createComposeRule()

    // ── time & springs ─────────────────────────────────────────────────────────────────────────────
    private var t by mutableLongStateOf(0L)

    /** While true the camera holds still at 1× (bounds are measured in stage coordinates). */
    private var measuring by mutableStateOf(false)

    private val expressive = MotionScheme.expressive()
    private val fast = YoinMotion.fastSpatialSpec<Float>(YoinMotionRole.Expressive, expressive)
    private val default = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Expressive, expressive)
    private val slow = YoinMotion.slowSpatialSpec<Float>(YoinMotionRole.Expressive, expressive)
    private val calm = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard, expressive)
    private val anims = HashMap<FiniteAnimationSpec<Float>, TargetBasedAnimation<Float, AnimationVector1D>>()

    /** The spring [spec] going 0 → 1, [ms] after it starts. */
    private fun s(spec: FiniteAnimationSpec<Float>, ms: Long): Float {
        if (ms <= 0) return 0f
        val a = anims.getOrPut(spec) { TargetBasedAnimation(spec, Float.VectorConverter, 0f, 1f) }
        return a.getValueFromNanos(ms * 1_000_000L)
    }

    private fun mix(a: Float, b: Float, p: Float) = a + (b - a) * p

    private fun song(key: String) = MotionSong.fixtures.firstOrNull { it.key == key } ?: MotionSong.Book

    // ── the stage ──────────────────────────────────────────────────────────────────────────────────
    private fun take(
        name: String,
        frames: Int,
        settleMs: Long = 3_000L,
        bars: Boolean = false,
        prepare: () -> Unit = {},
        script: (frame: Int) -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        assumeTrue("YOIN_MOTION_FIXTURES not set", MotionSong.fixtures.isNotEmpty())
        MotionSong.useLead()
        val (original, loader) = MotionStage.serveCovers()
        try {
            MotionStage.useMillisecondFrames(rule)
            rule.mainClock.autoAdvance = false
            t = 0L
            rule.setContent {
                if (bars) MotionStage.SystemBars(top = 28.dp, bottom = 20.dp)
                Box(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) { content() }
            }
            repeat((settleMs / 50).toInt()) {
                rule.mainClock.advanceTimeBy(50L, ignoreFrameDuration = true)
                Thread.sleep(8) // palette extraction runs off the main thread
            }
            measuring = true
            rule.mainClock.advanceTimeBy(50L, ignoreFrameDuration = true)
            prepare()
            measuring = false
            rule.mainClock.advanceTimeBy(50L, ignoreFrameDuration = true)
            val stage = MotionStage(rule, File(root!!, "promo/v2/$name"))
            // YOIN_PROMO_PROBE=n saves every n-th frame only (a quick look), the clock still runs through them all.
            val every = System.getenv("YOIN_PROMO_PROBE")?.toIntOrNull() ?: 1
            for (f in 0 until frames) {
                stage.frame(
                    input = {
                        t = (f * 1000L) / 60
                        Snapshot.sendApplyNotifications()
                        script(f)
                    },
                    capture = f % every == 0 || f == frames - 1,
                )
            }
            println("motion-book promo/v2/$name: ${stage.frames} frames")
        } finally {
            SingletonImageLoader.setUnsafe(original)
            loader.shutdown()
        }
    }

    /** The camera: [scale] about the stage point ([fx], [fy]) dp, which lands on the frame's centre. */
    @Composable
    private fun Camera(scale: () -> Float, fx: () -> Float, fy: () -> Float, content: @Composable BoxScope.() -> Unit) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (measuring) return@graphicsLayer
                val k = scale()
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = k
                scaleY = k
                translationX = (480f - fx() * k) * density
                translationY = (270f - fy() * k) * density
            },
            content = content,
        )
    }

    @Composable
    private fun SongTheme(key: String, content: @Composable () -> Unit) {
        val s = song(key)
        val cover = remember(key) { s.cover() }
        val scheme = remember(key) { MotionStage.coverScheme(cover) }
        YoinTheme(colorSchemeOverride = scheme) { MotionStage.ProvideCoverRoom(cover) { content() } }
    }

    /** A phone screen at [scale], clipped at a phone screen's corner radius (28 dp, ScreenCorners' stand-in). */
    @Composable
    private fun Phone(scale: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
        Box(modifier.size((412 * scale).dp, (915 * scale).dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.requiredSize(412.dp, 915.dp).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    shape = RoundedCornerShape(28.dp)
                    clip = true
                    // Its own offscreen layer: a phone fading over another never lets the two bleed.
                    compositingStrategy = CompositingStrategy.Offscreen
                },
            ) { ProvidePreviewWindow(widthDp = 412, heightDp = 915) { content() } }
        }
    }

    @Composable
    private fun NowPlaying(key: String, playing: Boolean = true, rating: Float = 8.4f) {
        NowPlayingScreen(
            uiState = MotionSong.playing(song = song(key), lyrics = emptyList(), rating = rating).copy(isPlaying = playing),
            positionMs = { 47_000L + t },
            bufferedMs = { 120_000L },
            hasAudioSpectrum = false,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onSeek = {},
            onRatingChange = {},
            onToggleFavorite = {},
            onAddCurrentToPlaylist = {},
            onSkipToQueueItem = {},
            aboutUiState = AboutUiState.Ready(emptyList()),
            stageMode = NowPlayingStageMode.Compact,
            stageProgress = rememberNowPlayingStageProgress(NowPlayingStageMode.Compact),
            presentation = NowPlayingPresentation.Phone,
        )
    }

    private fun card(key: String, type: MemoryEntityType, expanded: Boolean = false): HomeWidgetCard {
        val s = song(key)
        return HomeWidgetCard(
            stableId = "v2:$key",
            entityType = type,
            title = if (type == MemoryEntityType.SONG) s.title else s.album,
            subtitle = s.artist,
            coverArtUrl = s.coverUrl,
            ratingText = if (expanded) "9.0" else null,
            ratingBasis = if (expanded) "Based on 6/10 tracks" else null,
            comment = if (expanded) "Rain on the window, the whole record at once" else null,
            commentIsHeadline = expanded,
            expanded = expanded,
            target = if (type == MemoryEntityType.PLAYLIST) HomeWidgetTarget.PlaylistDetail("pl:$key") else HomeWidgetTarget.AlbumDetail("subsonic:$key"),
        )
    }

    private val shelf
        get() = listOf(
            card("cocteau", MemoryEntityType.ALBUM, expanded = true),
            card("brat", MemoryEntityType.SONG),
            card("joni", MemoryEntityType.ALBUM),
            card("mla", MemoryEntityType.PLAYLIST),
            card("nujabes", MemoryEntityType.ALBUM),
            card("anri", MemoryEntityType.SONG),
            card("illit", MemoryEntityType.ALBUM),
            card("ringo", MemoryEntityType.PLAYLIST),
        )

    @Composable
    private fun Bar(key: String, section: YoinSection, onHome: () -> Unit = {}, onLibrary: () -> Unit = {}) {
        val s = song(key)
        YoinChromeGroup(
            form = ShellChromeForm.PortraitBar,
            selectedSection = section,
            currentTrackId = "motion-$key",
            currentTrackTitle = s.title,
            currentTrackArtist = s.artist,
            currentTrackCoverArtUrl = s.coverUrl,
            isPlaybackReady = true,
            connectionErrorMessage = null,
            playbackProgress = 0.38f + t / 200_000f,
            isPlaying = true,
            onHomeClick = onHome,
            onNowPlayingClick = {},
            onLibraryClick = onLibrary,
        )
    }

    /** A RoundedPolygon morph as a Compose Shape (the same Morph the app's press morph uses). */
    private class MorphShape(val morph: Morph, val progress: Float) : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            val path = Path()
            val cubics = morph.asCubics(progress)
            cubics.forEachIndexed { i, c ->
                if (i == 0) path.moveTo(c.anchor0X * size.width, c.anchor0Y * size.height)
                path.cubicTo(
                    c.control0X * size.width, c.control0Y * size.height,
                    c.control1X * size.width, c.control1Y * size.height,
                    c.anchor1X * size.width, c.anchor1Y * size.height,
                )
            }
            path.close()
            return Outline.Generic(path)
        }
    }

    private fun RoundedPolygon.unit() = normalized()

    // ── 01 The cover on its shape: album (Bun) → single (Circle) → playlist (Ghostish) ─────────────────
    @Test fun s01_coverOnShape() {
        val keys = listOf("cocteau", "brat", "mla")
        val m1 = Morph(MaterialShapes.Bun.unit(), MaterialShapes.Circle.unit())
        val m2 = Morph(MaterialShapes.Circle.unit(), MaterialShapes.Ghostish.unit())
        take("s01", frames = 180) {
            val covers = remember { keys.map { song(it).cover().asImageBitmap() } }
            val schemes = remember { keys.map { MotionStage.coverScheme(song(it).cover()) } }
            val backdrops = keys.map { key ->
                rememberExpressiveBackdropColors(song(key).coverUrl, Color.Gray, Color.Gray).baseColor
            }
            val p1 = s(fast, t - 700)
            val p2 = s(fast, t - 1600)
            val c1 = s(calm, t - 700).coerceIn(0f, 1f)
            val c2 = s(calm, t - 1600).coerceIn(0f, 1f)
            val field = lerp(lerp(schemes[0].primaryContainer, schemes[1].primaryContainer, c1), schemes[2].primaryContainer, c2)
            val shapeColor = lerp(lerp(backdrops[0], backdrops[1], c1), backdrops[2], c2)
            val shape = if (t < 1600) MorphShape(m1, p1) else MorphShape(m2, p2)
            // Out to the size the same card has in the next shot's first frame, on that shot's surface.
            val out = s(slow, t - 2350)
            val zoom = 1f - 0.32f * out
            val shelfSurface = remember { MotionStage.coverScheme(song("cocteau").cover()).surface }
            Box(Modifier.fillMaxSize().background(lerp(field, shelfSurface, out.coerceIn(0f, 1f))), contentAlignment = Alignment.Center) {
                Box(Modifier.size(380.dp).graphicsLayer { scaleX = zoom; scaleY = zoom }) {
                    Box(Modifier.fillMaxSize().clip(shape).background(shapeColor))
                    // The cover: drops onto its shape, then the next one takes its place at each morph's middle.
                    val drop = s(default, t - 120)
                    val which = when {
                        t >= 1600 + 120 -> 2
                        t >= 700 + 120 -> 1
                        else -> 0
                    }
                    val swap = when (which) {
                        1 -> s(fast, t - 820)
                        2 -> s(fast, t - 1720)
                        else -> drop
                    }
                    Image(
                        bitmap = covers[which],
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize(0.72f)
                            .align(Alignment.BottomEnd)
                            .graphicsLayer {
                                val k = 0.86f + 0.14f * swap
                                scaleX = k
                                scaleY = k
                                alpha = swap.coerceIn(0f, 1f)
                                translationY = (1f - drop) * -40f * density
                            }
                            .clip(YoinArtworkShapes.Thumb),
                    )
                }
            }
        }
    }

    // ── 02 Jump Back In: in from the playlist card, the shelf, a card pressed (its shape bends) ─────────
    @Test fun s02_jumpBackIn() {
        var focus by mutableStateOf(Offset(480f, 270f))
        var expanded: Rect? = null
        take(
            "s02",
            frames = 180,
            prepare = {
                fun bounds(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).getBoundsInRoot()
                    .let { Rect(it.left.value, it.top.value, it.right.value, it.bottom.value) }
                focus = bounds("一個眼神").let { Offset(it.left + 50f, it.top - 54f) }
                expanded = bounds("9.0")
            },
            script = { f ->
                val node = rule.onNodeWithText("Blue", useUnmergedTree = true)
                if (f == 78) node.performTouchInput { down(Offset(width / 2f, -60f * rule.density.density)) }
                if (f == 98) node.performTouchInput { up() }
            },
        ) {
            YoinTheme(colorSchemeOverride = remember { MotionStage.coverScheme(song("cocteau").cover()) }) {
                val out = s(slow, t)
                val inn = s(default, t - 2250)
                val target = expanded?.center ?: Offset(480f, 270f)
                Camera(
                    scale = { mix(mix(2.6f, 1f, out), 2.4f, inn) },
                    fx = { mix(mix(focus.x, 480f, out), target.x, inn) },
                    fy = { mix(mix(focus.y, 270f, out), target.y, inn) },
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                        Box(Modifier.padding(top = 24.dp).size(412.dp, 516.dp)) {
                            ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                                HomeWidgetGridSection(title = "Jump Back In", cards = shelf, extractBackdropColors = true, onCardClick = {})
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 03 The rating bar, dragged down, the cover it rates beside it; the camera pulls back ────────────
    @Test fun s03_rating() {
        var rating by mutableStateOf<Float?>(9.0f)
        val bar = SemanticsMatcher("rating bar") {
            it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.let { info -> info.range == 0f..10f } == true
        }
        var top = Offset(700f, 120f)
        var h = 0f
        take(
            "s03",
            frames = 150,
            prepare = {
                val b = rule.onNode(bar).getBoundsInRoot()
                top = Offset((b.left.value + b.right.value) / 2f, b.top.value + (b.bottom.value - b.top.value) * 0.1f)
                rule.onNode(bar).performTouchInput { h = height.toFloat() }
            },
            script = { f ->
                val node = rule.onNode(bar)
                fun y(fr: Float) = h * (1f - fr)
                when {
                    f == 12 -> node.performTouchInput { down(Offset(centerX, y(0.9f))) }
                    f in 13..110 -> {
                        val p = (f - 12) / 98f
                        val e = p * p * (3 - 2 * p)
                        node.performTouchInput { moveTo(Offset(centerX, y(0.9f - 0.32f * e)), delayMillis = 0) }
                    }
                    f == 118 -> node.performTouchInput { up() }
                }
            },
        ) {
            SongTheme("joni") {
                val out = s(slow, t - 100)
                Camera(scale = { mix(2.3f, 1f, out) }, fx = { mix(top.x, 480f, out) }, fy = { mix(top.y, 270f, out) }) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WidgetBackdropArtwork(
                                model = song("joni").coverUrl,
                                kind = WidgetShapeKind.Album,
                                contentDescription = "",
                                extractBackdropColors = true,
                                modifier = Modifier.size(370.dp),
                            )
                            Spacer(Modifier.width(56.dp))
                            val clear = remember { RatingClearTarget() }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(YoinTokens.NowPlaying.PHONE_RATING_COLUMN.dp).height(430.dp),
                            ) {
                                NowPlayingRatingBar(
                                    songId = "v2-joni",
                                    rating = rating,
                                    onRatingCommit = { rating = it },
                                    clear = clear,
                                    onRatingClear = { rating = null },
                                    modifier = Modifier.weight(1f).fillMaxSize(),
                                )
                                Spacer(Modifier.height(YoinTokens.NowPlaying.RATING_TO_HEART_GAP.dp))
                                RatingClearSlot(target = clear, starred = true) { FavoriteButton(isStarred = true, onClick = {}) }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 04 Pulled back: Now Playing among its neighbours; the focus settles on it ───────────────────
    @Test fun s04_together() = take("s04", frames = 150, bars = true) {
        SongTheme("joni") {
            val out = s(slow, t)
            val dim = s(calm, t - 1250).coerceIn(0f, 1f)
            val push = s(default, t - 1900)
            Camera(
                scale = { mix(mix(2.1f, 1f, out), 1.9f, push) },
                fx = { mix(mix(560f, 480f, out), 480f, push) },
                fy = { mix(mix(150f, 270f, out), 230f, push) },
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                        Box(Modifier.size(310.dp, 390.dp).graphicsLayer { alpha = 1f - 0.6f * dim }, contentAlignment = Alignment.Center) {
                            ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                                Box(Modifier.requiredSize(412.dp, 516.dp).graphicsLayer { scaleX = 0.75f; scaleY = 0.75f }) {
                                    HomeWidgetGridSection(title = "Jump Back In", cards = shelf, extractBackdropColors = true, onCardClick = {})
                                }
                            }
                        }
                        Phone(0.53f) { NowPlaying("joni", rating = 5.8f) }
                        Column(Modifier.graphicsLayer { alpha = 1f - 0.6f * dim }, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            Box(Modifier.width(300.dp)) {
                                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                                    Box(Modifier.requiredSize(412.dp, 92.dp).graphicsLayer { scaleX = 0.72f; scaleY = 0.72f }) {
                                        Bar("joni", YoinSection.HOME)
                                    }
                                }
                            }
                            WidgetBackdropArtwork(
                                model = song("nujabes").coverUrl,
                                kind = WidgetShapeKind.Playlist,
                                contentDescription = "",
                                extractBackdropColors = true,
                                modifier = Modifier.size(200.dp).offset(x = 50.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    // ── 05 Now Playing takes in the next song: covers on their shapes above, the phone moving right ────
    @Test fun s05_absorb() {
        val keys = listOf("cocteau", "brat", "joni", "nujabes")
        val kinds = listOf(WidgetShapeKind.Album, WidgetShapeKind.Song, WidgetShapeKind.Album, WidgetShapeKind.Playlist)
        val xs = listOf(165f, 375f, 585f, 795f)
        val step = 1250L
        val first = 550L
        val ps = 0.42f
        val phoneTop = 150f
        // The flight runs on the calm (Standard default) spatial spring; it has landed once it is within 0.1 %.
        val flightMs = (0..2000).first { ms -> (ms..2000 step 10).all { abs(1f - s(calm, it.toLong())) < 0.001f } }.toLong()
        fun flyStart(k: Int) = first + (k - 1) * step + 300
        fun landing(k: Int) = flyStart(k) + flightMs
        // Measured once, at rest: the Now Playing cover's box inside the phone (dp, unscaled phone coordinates).
        var coverCenter = Offset(172f, 264f)
        var coverSide = 296f
        // The artist + title lines (unscaled phone dp): the incoming song's words also wait for the hand-off.
        var titleBand = 0f to 0f
        take(
            "s05",
            frames = 270,
            bars = true,
            prepare = {
                // Bounds in the stage (the phone's scale included), back to the unscaled 412×915 screen.
                val b = rule.onAllNodesWithTag(StageCoverTag, useUnmergedTree = true)[0].getBoundsInRoot()
                val left0 = xs[0] - 412f * ps / 2f
                coverSide = (b.right.value - b.left.value) / ps
                coverCenter = Offset(((b.left.value + b.right.value) / 2f - left0) / ps, ((b.top.value + b.bottom.value) / 2f - phoneTop) / ps)
                // The hero title is the lowest node carrying the song's title (the queue carries it too).
                val titles = rule.onAllNodesWithText(song(keys[0]).title, useUnmergedTree = true).fetchSemanticsNodes()
                titles.forEach { println("motion-book s05 title node: ${it.boundsInRoot}") }
                val hero = titles.maxBy { it.boundsInRoot.bottom }.boundsInRoot
                val dp = rule.density.density
                titleBand = ((hero.top / dp - phoneTop) / ps - 24f) to ((hero.bottom / dp - phoneTop) / ps + 4f)
                println("motion-book s05 cover: side $coverSide dp at $coverCenter, title band $titleBand")
            },
        ) {
            // Which song Now Playing holds: the last one whose cover has landed.
            val shown = (1..3).count { t >= landing(it) }
            fun phoneX(): Float {
                var x = xs[0]
                for (k in 1..3) x = mix(x, xs[k], s(default, t - (first + (k - 1) * step)))
                return x
            }
            Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
                // The covers, on their shape colours, in a row above; a taken one stays as its shape's ghost.
                keys.forEachIndexed { i, key ->
                    val gone = i == 0 || t >= flyStart(i)
                    Box(Modifier.offset((xs[i] - 62f).dp, 14.dp).size(124.dp).graphicsLayer { alpha = if (gone) 0.35f else 1f }) {
                        WidgetBackdropArtwork(model = song(key).coverUrl, kind = kinds[i], contentDescription = "", extractBackdropColors = true, modifier = Modifier.fillMaxSize())
                    }
                }
                // Now Playing, one composed per song (each at rest, so a song change never rides a cover in under
                // the flying one). The one it holds is opaque; the next one fades in over it while its cover is in
                // flight, with its own cover cut out — and takes over whole in the frame the flying cover lands.
                val left = phoneX() - 412f * ps / 2f
                keys.forEachIndexed { k, key ->
                    val incoming = k == shown + 1 && t >= flyStart(k)
                    val alpha = when {
                        k == shown -> 1f
                        incoming -> s(calm, t - flyStart(k)).coerceIn(0f, 1f)
                        else -> 0f
                    }
                    Box(
                        Modifier
                            .offset(left.dp, phoneTop.dp)
                            .graphicsLayer {
                                this.alpha = alpha
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                if (incoming) {
                                    val k = ps * density
                                    val side = coverSide * k
                                    drawRect(
                                        color = Color.Black,
                                        topLeft = Offset(coverCenter.x * k - side / 2f, coverCenter.y * k - side / 2f),
                                        size = Size(side, side),
                                        blendMode = BlendMode.Clear,
                                    )
                                    // The words' band, feathered top and bottom so its edge never shows.
                                    val top = titleBand.first * k
                                    val bottom = titleBand.second * k
                                    val feather = 14f * k
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.22f to Color.Black,
                                            0.78f to Color.Black,
                                            1f to Color.Transparent,
                                            startY = top - feather,
                                            endY = bottom + feather,
                                        ),
                                        topLeft = Offset(0f, top - feather),
                                        size = Size(412f * k, bottom - top + 2 * feather),
                                        blendMode = BlendMode.DstOut,
                                    )
                                }
                            },
                    ) {
                        SongTheme(key) { Phone(ps) { NowPlaying(key) } }
                    }
                }
                // The cover in flight: from its place on the shape down onto Now Playing's cover, landing exactly on
                // it (same box, same corner) — then gone in the frame the phone shows it.
                for (k in 1..3) {
                    if (t < flyStart(k) || t >= landing(k)) continue
                    // Seated exactly a few frames before it hands off (the spring's last 3 % is not waited for).
                    val p = (s(calm, t - flyStart(k)) / 0.97f).coerceAtMost(1f)
                    val fromCx = xs[k] - 62f + 124f * (0.28f + 0.36f)
                    val fromCy = 14f + 124f * (0.28f + 0.36f)
                    val toCx = left + coverCenter.x * ps
                    val toCy = phoneTop + coverCenter.y * ps
                    // A hair larger than the slot while it settles (gone by the landing), so the held song's cover
                    // never shows at its edge in the spring's last pixels.
                    val scale = mix(124f * 0.72f / coverSide, ps, p) * (1f + 0.04f * (1f - p).coerceIn(0f, 1f))
                    Box(
                        Modifier
                            .offset((mix(fromCx, toCx, p) - coverSide / 2f).dp, (mix(fromCy, toCy, p) - coverSide / 2f).dp)
                            .requiredSize(coverSide.dp)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .clip(YoinArtworkShapes.NowPlayingCover),
                    ) {
                        Image(
                            bitmap = remember(k) { song(keys[k]).cover().asImageBitmap() },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    // ── 06 PLAY / PAUSE, very close: the word's weight, tracking and stretch on the pill's spring ─────
    @Test fun s06_playPause() {
        var playing by mutableStateOf(true)
        var focus = Offset(480f, 270f)
        take(
            "s06",
            frames = 150,
            bars = true,
            prepare = {
                val b = rule.onNodeWithText("PAUSE", useUnmergedTree = true).getBoundsInRoot()
                focus = Offset((b.left.value + b.right.value) / 2f, (b.top.value + b.bottom.value) / 2f)
            },
            script = { f ->
                val word = if (playing) "PAUSE" else "PLAY"
                val node = rule.onNodeWithText(word, useUnmergedTree = true)
                when (f) {
                    24 -> node.performTouchInput { down(center) }
                    40 -> { node.performTouchInput { up() }; playing = !playing }
                    92 -> node.performTouchInput { down(center) }
                    106 -> { node.performTouchInput { up() }; playing = !playing }
                }
            },
        ) {
            SongTheme("nujabes") {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    Camera(scale = { 3.4f + 0.12f * (t / 2500f) }, fx = { focus.x }, fy = { focus.y }) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Phone(1f) {
                                NowPlayingScreen(
                                    uiState = MotionSong.playing(song = song("nujabes"), lyrics = emptyList()).copy(isPlaying = playing),
                                    positionMs = { 47_000L },
                                    bufferedMs = { 120_000L },
                                    hasAudioSpectrum = false,
                                    onTogglePlayPause = {},
                                    onSkipNext = {},
                                    onSkipPrevious = {},
                                    onSeek = {},
                                    onRatingChange = {},
                                    onToggleFavorite = {},
                                    onAddCurrentToPlaylist = {},
                                    onSkipToQueueItem = {},
                                    aboutUiState = AboutUiState.Ready(emptyList()),
                                    presentation = NowPlayingPresentation.Phone,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 07 Yoin's type, set together ───────────────────────────────────────────────────────────────
    @Test fun s07_type() = take("s07", frames = 150) {
        SongTheme("cocteau") {
            val ink = MaterialTheme.colorScheme.onSurface
            val sub = MaterialTheme.colorScheme.onSurfaceVariant
            val accent = MaterialTheme.colorScheme.primary
            val (scoreFamily, scoreWeight) = remember { GrooveType.score(GrooveKind.Album, fourCharacters = false, sizeDp = 120.0) }
            @Composable
            fun Item(i: Int, content: @Composable () -> Unit) {
                val p = s(default, t - 150 - i * 110L)
                Box(Modifier.graphicsLayer { alpha = p.coerceIn(0f, 1f); translationY = (1f - p) * 26f * density }) { content() }
            }
            val label = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = sub)
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).graphicsLayer {
                val k = 1f + 0.035f * (t / 2500f)
                scaleX = k
                scaleY = k
            }) {
                Row(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 48.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                    Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                        Item(0) {
                            Column {
                                Text("Heaven or Las Vegas", style = MaterialTheme.typography.displayMedium.copy(color = ink))
                                Text("Google Sans Flex · display", style = label)
                            }
                        }
                        Item(2) {
                            Column {
                                Text(
                                    "Paper lanterns, carry me home",
                                    style = TextStyle(fontFamily = GoogleSansFlexRounded, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, color = accent),
                                )
                                Text("Rounded · wght 600 · ROND 100 — the lyric's current line", style = label)
                            }
                        }
                        Item(4) {
                            Column {
                                Text(
                                    "Rain on the window, the whole record at once",
                                    style = TextStyle(fontFamily = YoinSerifTitle, fontSize = 26.sp, color = ink),
                                )
                                Text("Serif — a memory's title", style = label)
                            }
                        }
                        Item(5) {
                            Column {
                                Text(
                                    "HEAVEN OR LAS VEGAS — COCTEAU TWINS\nTracks .............. 10\nPlayed .............. 26\nRated ........... 6 / 10",
                                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 24.sp, color = ink),
                                )
                                Text("Monospace — the scrapbook receipt", style = label)
                            }
                        }
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Item(1) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("9.0", style = TextStyle(fontFamily = scoreFamily, fontWeight = scoreWeight, fontSize = 150.sp, color = accent))
                                Text("GrooveType · wght 690 · wdth 92 · ROND 50", style = label)
                            }
                        }
                        Item(3) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                Text("PLAY", style = MaterialTheme.typography.titleLarge.copy(fontSize = 44.sp, fontWeight = FontWeight.Medium, color = ink))
                                Text("PAUSE", style = MaterialTheme.typography.titleLarge.copy(fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = ink))
                            }
                        }
                        Item(3) { Text("wght 500 → 700 · tracking 0 → +0.5", style = label) }
                    }
                }
            }
        }
    }

    // ── 08 The bar, very close: Library pressed, then Home ──────────────────────────────────────────
    @Test fun s08_navBar() {
        var section by mutableStateOf(YoinSection.HOME)
        take(
            "s08",
            frames = 120,
            script = { f ->
                val lib = rule.onNodeWithContentDescription("Library", useUnmergedTree = true)
                val home = rule.onNodeWithContentDescription("Home", useUnmergedTree = true)
                when (f) {
                    16 -> lib.performTouchInput { down(center) }
                    30 -> { lib.performTouchInput { up() }; section = YoinSection.LIBRARY }
                    74 -> home.performTouchInput { down(center) }
                    86 -> { home.performTouchInput { up() }; section = YoinSection.HOME }
                }
            },
        ) {
            SongTheme("nujabes") {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(900.dp, 202.dp), contentAlignment = Alignment.Center) {
                        ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                            Box(Modifier.requiredSize(412.dp, 92.dp).graphicsLayer { scaleX = 2.18f; scaleY = 2.18f }) {
                                Bar("nujabes", section)
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 08b Yoin's own symbols morphing, one at a time: play mode, play / pause, the sing mic → heart, translate ─
    @Test fun s08b_symbols() {
        var mode by mutableStateOf(com.gpo.yoin.symbols.SymbolPlayMode.RepeatAll)
        var playing by mutableStateOf(true)
        var translating by mutableStateOf(false)
        take(
            "s08b",
            frames = 150,
            script = { f ->
                when (f) {
                    10 -> mode = com.gpo.yoin.symbols.SymbolPlayMode.Shuffle
                    34 -> mode = com.gpo.yoin.symbols.SymbolPlayMode.RepeatOne
                    52 -> playing = false
                    100 -> translating = true
                    130 -> translating = false
                }
            },
        ) {
            SongTheme("nujabes") {
                val scheme = MaterialTheme.colorScheme
                val mic = s(default, t - 1150)
                Box(Modifier.fillMaxSize().background(scheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
                    Row(horizontalArrangement = Arrangement.spacedBy(56.dp), verticalAlignment = Alignment.CenterVertically) {
                        @Composable
                        fun Key(content: @Composable () -> Unit) {
                            Box(Modifier.size(170.dp).clip(RoundedCornerShape(85.dp)).background(scheme.secondaryContainer), contentAlignment = Alignment.Center) { content() }
                        }
                        val tint = androidx.compose.ui.graphics.ColorFilter.tint(scheme.onSecondaryContainer)
                        Key { Image(com.gpo.yoin.symbols.rememberPlayModeSymbolPainter(mode), null, Modifier.size(92.dp), colorFilter = tint) }
                        Key { Image(com.gpo.yoin.symbols.rememberPlayPauseSymbolPainter(playing), null, Modifier.size(92.dp), colorFilter = tint) }
                        Key {
                            com.gpo.yoin.ui.nowplaying.SingHeartMicMorphIcon(
                                morph = mic,
                                slashProgress = 0f,
                                heartFillAlpha = s(calm, t - 1500).coerceIn(0f, 1f),
                                tint = scheme.onSecondaryContainer,
                                size = 92.dp,
                            )
                        }
                        Key { Image(com.gpo.yoin.symbols.rememberTranslateSymbolPainter(translating), null, Modifier.size(92.dp), colorFilter = tint) }
                    }
                }
            }
        }
    }

    // ── 09 Lyrics: the translation opens, then the line moves on (the book's own song) ──────────────
    @Test fun s09_lyrics() {
        var translated by mutableStateOf(false)
        take(
            "s09",
            frames = 180,
            script = { f -> if (f == 24) translated = true },
        ) {
            MotionSong.use(MotionSong.Book)
            val cover = remember { MotionSong.Book.cover() }
            YoinTheme(colorSchemeOverride = remember { MotionStage.coverScheme(cover) }) {
                MotionStage.ProvideCoverRoom(cover) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Camera(scale = { 1.65f }, fx = { 330f }, fy = { 205f + 8f * (t / 3000f) }) {
                            Box(Modifier.offset(x = 90.dp).size(560.dp, 540.dp)) {
                                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                                    LyricsFullscreenPane(
                                        lyrics = MotionSong.lyrics(),
                                        // Line 5 → 6 lands 2.0 s into the take.
                                        positionMs = { MotionSong.LineStartMs(6) - 2_000L + (t / 250L) * 250L },
                                        loading = false,
                                        showTranslation = translated,
                                        autoScrollEnabled = true,
                                        recenterRequestKey = 0,
                                        onUserScroll = {},
                                        onSeekToMs = {},
                                        trackKey = "book",
                                        songTitle = MotionSong.Book.title,
                                        artist = MotionSong.Book.artist,
                                        durationMs = MotionSong.Book.durationMs,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 10 The Memories seal: the memory's line of text wraps round its score ──────────────────────
    private val ring = "3 DAYS AGO  •  HEAVEN OR LAS VEGAS  •  COCTEAU TWINS  •  "

    @Composable
    private fun Seal(wrap: (Int) -> Float, grow: Float, size: Float, scoreAlpha: Float, fill: Color, ink: Color) {
        val measurer = rememberTextMeasurer()
        val (scoreFamily, scoreWeight) = remember { GrooveType.score(GrooveKind.Album, false, 96.0) }
        val ringStyle = TextStyle(fontFamily = GoogleSansFlex, fontWeight = FontWeight.SemiBold, fontSize = (size * 0.052f).sp, letterSpacing = (size * 0.004f).sp, color = ink)
        val cookie = remember { MaterialShapes.Cookie12Sided.unit() }
        val glyphs = remember(size) { ring.map { measurer.measure(it.toString(), ringStyle) } }
        val score = remember(size) { measurer.measure("9.0", TextStyle(fontFamily = scoreFamily, fontWeight = scoreWeight, fontSize = (size * 0.27f).sp, color = ink)) }
        Canvas(Modifier.size(size.dp)) {
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val s = this.size.width * grow
            if (s > 0f) {
                val path = Path()
                val cubics = cookie.cubics
                cubics.forEachIndexed { i, cu ->
                    fun p(x: Float, y: Float) = Offset(c.x + (x - 0.5f) * s, c.y + (y - 0.5f) * s)
                    if (i == 0) p(cu.anchor0X, cu.anchor0Y).let { path.moveTo(it.x, it.y) }
                    val a = p(cu.control0X, cu.control0Y)
                    val b = p(cu.control1X, cu.control1Y)
                    val d = p(cu.anchor1X, cu.anchor1Y)
                    path.cubicTo(a.x, a.y, b.x, b.y, d.x, d.y)
                }
                path.close()
                drawPath(path, fill)
            }
            val r = this.size.width * 0.345f
            val total = glyphs.sumOf { it.size.width.toDouble() }.toFloat()
            var lineX = c.x - total / 2
            var arc = 0f
            glyphs.forEachIndexed { i, g ->
                val w = g.size.width.toFloat()
                val p = wrap(i)
                // On the line: left to right through the centre. On the ring: clockwise from 12 o'clock.
                val lx = lineX + w / 2
                val ly = c.y + this.size.height * 0.36f
                val ang = (arc + w / 2) / r - (PI / 2).toFloat()
                val rx = c.x + r * cos(ang)
                val ry = c.y + r * sin(ang)
                val x = lx + (rx - lx) * p
                val y = ly + (ry - ly) * p
                val rot = (ang + (PI / 2).toFloat()) * p * 180f / PI.toFloat()
                translate(x - w / 2, y - g.size.height / 2) {
                    rotate(rot, pivot = Offset(w / 2, g.size.height / 2f)) { drawText(g) }
                }
                lineX += w
                arc += w * (2 * PI.toFloat() * r) / total
            }
            if (scoreAlpha > 0f) {
                translate(c.x - score.size.width / 2, c.y - score.size.height / 2) { drawText(score, alpha = scoreAlpha) }
            }
        }
    }

    @Test fun s10_seal() = take("s10", frames = 120) {
        SongTheme("cocteau") {
            val scheme = MaterialTheme.colorScheme
            Box(Modifier.fillMaxSize().background(scheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
                Seal(
                    wrap = { i -> s(default, t - 250 - i * 14L).coerceAtMost(1.04f) },
                    grow = s(default, t - 700),
                    size = 430f,
                    scoreAlpha = s(calm, t - 1150).coerceIn(0f, 1f),
                    fill = scheme.primaryContainer,
                    ink = scheme.onPrimaryContainer,
                )
            }
        }
    }

    // ── 11 Onto the home screen: the seal becomes the Memories 2×2 widget ────────────────────────────
    @Test fun s11_widget() = take("s11", frames = 120) {
        SongTheme("cocteau") {
            val scheme = MaterialTheme.colorScheme
            val land = s(slow, t - 100)
            val wall = s(calm, t).coerceIn(0f, 1f)
            // The 2×2's own layout (MemoryAnchorLayout.of(true)): cover 120 at (0, 64), emblem 110 at (74, 0) on 184.
            val u = 330f / 184f
            val wx = 300f
            val wy = 95f
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(lerp(scheme.surfaceContainerLow, scheme.primary, wall), lerp(scheme.surfaceContainerLow, scheme.primaryContainer, wall))),
                ),
            ) {
                // The cover rises into the widget's bottom-left.
                Image(
                    bitmap = remember { song("cocteau").cover().asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .offset((wx + 0f * u).dp, (wy + 64f * u).dp)
                        .size((120f * u).dp)
                        .graphicsLayer {
                            alpha = land.coerceIn(0f, 1f)
                            translationY = (1f - land) * 60f * density
                        }
                        .clip(RoundedCornerShape((4f * u).dp)),
                )
                // The seal from the last shot settles into the emblem's place and turns into the ScoreEmblem.
                val sx = mix(480f - 215f, wx + 74f * u, land)
                val sy = mix(270f - 215f, wy, land)
                val ss = mix(430f, 110f * u, land)
                val swap = s(calm, t - 650).coerceIn(0f, 1f)
                Box(Modifier.offset(sx.dp, sy.dp).size(ss.dp).graphicsLayer { alpha = 1f - swap }) {
                    Box(Modifier.requiredSize(430.dp).graphicsLayer { scaleX = ss / 430f; scaleY = ss / 430f }) {
                        Seal(wrap = { 1f }, grow = 1f, size = 430f, scoreAlpha = 1f, fill = scheme.primaryContainer, ink = scheme.onPrimaryContainer)
                    }
                }
                Box(Modifier.offset(sx.dp, sy.dp).graphicsLayer { alpha = swap }) {
                    ScoreEmblem(
                        score = 9.0,
                        kind = ScoreEmblemKind.Album,
                        trackRated = listOf(true, true, false, true, true, true, false, true, true, false),
                        colors = ScoreEmblemColors(scheme.primaryContainer, scheme.primary),
                        size = ss.dp,
                    )
                }
                // The app on the same screen.
                Column(
                    Modifier.offset(760.dp, 380.dp).graphicsLayer { alpha = wall },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(32.dp))) {
                        Image(painterResource(R.drawable.ic_yoin_launcher_background), null, Modifier.fillMaxSize())
                        Image(painterResource(R.drawable.ic_yoin_launcher_foreground), null, Modifier.requiredSize(96.dp))
                    }
                    Text("Yoin", style = MaterialTheme.typography.labelMedium.copy(color = Color.White), modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }

    // ── 12 The mark, still ──────────────────────────────────────────────────────────────────────────
    @Test fun s12_mark() = take("s12", frames = 150, settleMs = 500L) {
        val p = s(default, t - 200)
        Box(Modifier.fillMaxSize().background(Color(0xFFF7F2EA)), contentAlignment = Alignment.Center) {
            Image(
                painterResource(R.drawable.ic_yoin_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(420.dp).graphicsLayer {
                    val k = 0.72f + 0.28f * p
                    scaleX = k
                    scaleY = k
                    alpha = (p * 1.6f).coerceIn(0f, 1f)
                },
            )
        }
    }
}
