package com.gpo.yoin.ui.nowplaying

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.CoverSeedExtractor
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of focus (tap the cover) with real covers and the focus room behind them: the cover's
 * melting edge ([focusCoverMelt], [drawFocusMeltPool]) on a phone, a phone on its side, the tablet's two
 * columns and the tablet's enlarged column, light and dark. Not a check: skipped unless YOIN_RENDER_OUT
 * names a folder. Each test writes `<YOIN_RENDER_OUT>/<scene>-<theme>-<cover>.png`.
 *
 * Covers come from YOIN_RENDER_COVERS (a folder of square PNGs, named by file), else four drawn ones
 * (busy, flat, dark, bright). Artwork is never checked in.
 *
 * `YOIN_RENDER_OUT=/out YOIN_RENDER_COVERS=/covers ./gradlew :app:testDebugUnitTest --tests '*FocusMeltRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusMeltRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "w393dp-h852dp-notnight")
    @Test fun phoneLight() = render(Scene.Phone, dark = false)

    @Config(qualifiers = "w393dp-h852dp-night")
    @Test fun phoneDark() = render(Scene.Phone, dark = true)

    @Config(qualifiers = "w915dp-h412dp-land-notnight")
    @Test fun landLight() = render(Scene.Land, dark = false)

    @Config(qualifiers = "w915dp-h412dp-land-night")
    @Test fun landDark() = render(Scene.Land, dark = true)

    @Config(qualifiers = "w1280dp-h800dp-land-notnight")
    @Test fun dualLight() = render(Scene.Dual, dark = false)

    @Config(qualifiers = "w1280dp-h800dp-land-night")
    @Test fun dualDark() = render(Scene.Dual, dark = true)

    @Config(qualifiers = "w800dp-h1280dp-notnight")
    @Test fun tabletLight() = render(Scene.Tablet, dark = false)

    @Config(qualifiers = "w800dp-h1280dp-night")
    @Test fun tabletDark() = render(Scene.Tablet, dark = true)

    private enum class Scene(
        val id: String,
        val width: Int,
        val height: Int,
        val presentation: NowPlayingPresentation,
        val top: Int,
        val bottom: Int,
    ) {
        Phone("phone-393x852", 393, 852, NowPlayingPresentation.Phone, 32, 24),
        Land("land-915x412", 915, 412, NowPlayingPresentation.Landscape, 24, 16),
        Dual("dual-1280x800", 1280, 800, NowPlayingPresentation.DualPane, 24, 16),
        Tablet("tablet-800x1280", 800, 1280, NowPlayingPresentation.Enlarged, 24, 24),
    }

    /** One cover as the playback theme reads it: both schemes and the focus field. */
    private class CoverRoom(val name: String, val bitmap: Bitmap, val light: androidx.compose.material3.ColorScheme, val dark: androidx.compose.material3.ColorScheme, val field: CoverField)

    private fun render(scene: Scene, dark: Boolean) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val rooms = covers().map(::roomOf)
        installLoader(rooms)
        var room by mutableStateOf(rooms.first())
        rule.mainClock.autoAdvance = false
        val enlarged = scene.presentation == NowPlayingPresentation.Enlarged
        rule.setContent {
            val r = room
            YoinTheme(colorSchemeOverride = if (dark) r.dark else r.light) {
                CompositionLocalProvider(
                    LocalCoverField provides r.field,
                    LocalCoverDarkScheme provides r.dark,
                ) {
                    ProvidePreviewWindow(widthDp = scene.width, heightDp = scene.height) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .padding(top = scene.top.dp, bottom = scene.bottom.dp),
                        ) {
                            key(r.name) {
                                NowPlayingScreen(
                                    uiState = playing(r.name),
                                    positionMs = { 66_000L },
                                    bufferedMs = { 180_000L },
                                    hasAudioSpectrum = false,
                                    onTogglePlayPause = {},
                                    onSkipNext = {},
                                    onSkipPrevious = {},
                                    onSeek = {},
                                    onRatingChange = {},
                                    onToggleFavorite = {},
                                    onAddCurrentToPlaylist = {},
                                    onSkipToQueueItem = {},
                                    stageMode = NowPlayingStageMode.Immersive,
                                    stageProgress = rememberNowPlayingStageProgress(NowPlayingStageMode.Immersive),
                                    detailPage = NowPlayingDetailPage.Lyrics,
                                    presentation = scene.presentation,
                                    enlarged = if (enlarged) nowPlayingEnlargedSpec(scene.width.dp) else null,
                                    topBarAction = if (enlarged) {
                                        { PanelToggleButton(fullscreen = true, onClick = {}) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        for (r in rooms) {
            rule.runOnIdle { room = r }
            // The cover's reveal, the field opening out and the springs landing.
            repeat(20) {
                rule.mainClock.advanceTimeBy(200L)
                rule.waitForIdle()
            }
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            val name = "${scene.id}-${if (dark) "dark" else "light"}-${r.name}"
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** The app's loader stand-in: `render://<name>` is that cover's bitmap, at once. */
    private fun installLoader(rooms: List<CoverRoom>) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val byUrl = rooms.associate { urlOf(it.name) to it.bitmap }
        val loader = ImageLoader.Builder(context)
            .coroutineContext(Dispatchers.Unconfined)
            .components {
                add(
                    Interceptor { chain ->
                        val bitmap = byUrl[chain.request.data.toString()]
                        val result: ImageResult = if (bitmap != null) {
                            SuccessResult(bitmap.asImage(), chain.request, DataSource.MEMORY)
                        } else {
                            ErrorResult(null, chain.request, IllegalStateException("no cover"))
                        }
                        result
                    },
                )
            }
            .build()
        SingletonImageLoader.setUnsafe(loader)
    }

    private fun roomOf(cover: Pair<String, Bitmap>): CoverRoom {
        val (name, source) = cover
        val size = CoverSeedExtractor.BitmapSizePx
        val small = Bitmap.createScaledBitmap(source, size, size, true)
        val palette = CoverSeedExtractor.palette(small)
        val seed = CoverSeedExtractor.seedSwatch(palette)?.rgb ?: 0xFF6750A4.toInt()
        val swatches = listOfNotNull(
            palette.vibrantSwatch,
            palette.mutedSwatch,
            palette.darkVibrantSwatch,
            palette.lightVibrantSwatch,
            palette.darkMutedSwatch,
            palette.lightMutedSwatch,
            palette.dominantSwatch,
        ).map { it.rgb }.distinct().toIntArray()
        val pixels = IntArray(size * size)
        small.getPixels(pixels, 0, size, 0, 0, size, size)
        return CoverRoom(
            name = name,
            bitmap = source,
            light = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = false),
            dark = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = true),
            field = requireNotNull(buildCoverField(pixels, size, size, swatches)),
        )
    }

    private fun covers(): List<Pair<String, Bitmap>> {
        val folder = System.getenv("YOIN_RENDER_COVERS")?.let(::File)?.takeIf { it.isDirectory }
        val files = folder?.listFiles { f -> f.extension.equals("png", ignoreCase = true) }?.sortedBy { it.name }
        if (!files.isNullOrEmpty()) {
            return files.map { f ->
                f.nameWithoutExtension to BitmapFactory.decodeFile(f.path).copy(Bitmap.Config.ARGB_8888, false)
            }
        }
        return listOf("busy" to busy(), "flat" to flat(), "dark" to darkCover(), "bright" to bright())
    }

    private fun canvasCover(draw: (Canvas, Paint) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(CoverPx, CoverPx, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), Paint(Paint.ANTI_ALIAS_FLAG))
        return bitmap
    }

    private fun busy() = canvasCover { c, p ->
        val rnd = Random(7)
        c.drawColor(0xFF3A6EA5.toInt())
        repeat(260) {
            p.color = (0xFF000000.toInt()) or rnd.nextInt(0xFFFFFF)
            val x = rnd.nextFloat() * CoverPx
            val y = rnd.nextFloat() * CoverPx
            c.drawCircle(x, y, 8f + rnd.nextFloat() * 40f, p)
        }
    }

    private fun flat() = canvasCover { c, p ->
        c.drawColor(0xFFE8452C.toInt())
        p.color = 0xFFF5E6D0.toInt()
        c.drawCircle(CoverPx * 0.5f, CoverPx * 0.42f, CoverPx * 0.2f, p)
    }

    private fun darkCover() = canvasCover { c, p ->
        c.drawColor(0xFF07070B.toInt())
        p.color = 0xFFB9B4FF.toInt()
        for (i in 0 until 40) {
            val x = CoverPx * (0.2f + 0.6f * i / 40f)
            c.drawCircle(x, CoverPx * (0.4f + 0.08f * sin(i * 0.5f)), 6f, p)
        }
    }

    private fun bright() = canvasCover { c, p ->
        c.drawColor(0xFFF7F7F4.toInt())
        p.color = 0xFF2E7BD6.toInt()
        p.textSize = 72f
        c.drawText("CHEETAH", CoverPx * 0.12f, CoverPx * 0.86f, p)
        p.color = 0xFFE7B9A6.toInt()
        c.drawRect(CoverPx * 0.3f, CoverPx * 0.15f, CoverPx * 0.7f, CoverPx * 0.55f, p)
    }

    private fun urlOf(name: String) = "render://$name"

    private fun playing(cover: String) = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = urlOf(cover),
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:$cover",
        rating = 8.4f,
        isStarred = true,
        lyrics = listOf(
            "Hold on to the afterglow", "Paper lanterns, carry me home", "I folded the evening into paper lanterns",
            "Let them drift where the harbor meets the sky", "Every word a place where you and I",
            "Every light a word I never said", "Could stand a little longer in the glow",
        ).mapIndexed { i, text -> LyricLine(startMs = i * 18_000L + 30_000L, text = text) },
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "Goodnight, Tokyo", "The Meridians", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.Album(albumId = "a1", albumName = "Glass Orchard"),
    )

    private companion object {
        const val CoverPx = 512
    }
}
