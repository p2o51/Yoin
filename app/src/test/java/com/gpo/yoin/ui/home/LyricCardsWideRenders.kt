package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.nio.file.Files
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Home's Lyric Cards on wide layouts (YOI-53 item 3, option A: the cover as the card's
 * backdrop). Not a check: skipped unless YOIN_RENDER_OUT names a folder. A foldable's inner screen and a tablet
 * in landscape, light and dark, each through four scenes: a full row at 2 units (a long lyric on a bright cover
 * beside a dark cover), the same at 1 unit, half a row (one card a page), and real covers when
 * YOIN_ECHOES_COVERS (`<name>-512.webp`) is set. The bright and dark covers are drawn here, so the worst cases
 * never depend on what's in that folder. Files are `<YOIN_RENDER_OUT>/lyric-a-<size>-<theme>-<scene>.png`.
 *
 * `YOIN_RENDER_OUT=/path YOIN_ECHOES_COVERS=/path ./gradlew :app:testDebugUnitTest --tests '*LyricCardsWideRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricCardsWideRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_ECHOES_COVERS")?.let(::File)

    // The inner screen (2208 × 1840 @420dpi ≈ 841 × 701dp) and a tablet in landscape (1280 × 800dp).
    @Config(qualifiers = "w841dp-h701dp-notnight-xhdpi")
    @Test fun foldLight() = render("fold-841", 841, 701, "light")

    @Config(qualifiers = "w841dp-h701dp-night-xhdpi")
    @Test fun foldDark() = render("fold-841", 841, 701, "dark")

    @Config(qualifiers = "w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet-1280", 1280, 800, "light")

    @Config(qualifiers = "w1280dp-h800dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet-1280", 1280, 800, "dark")

    private enum class Scene(val units: Int, val half: Boolean, val real: Boolean) {
        Full2(units = 2, half = false, real = false),
        Full1(units = 1, half = false, real = false),
        Half2(units = 2, half = true, real = false),
        Real2(units = 2, half = false, real = true),
    }

    private fun render(size: String, widthDp: Int, heightDp: Int, theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val drawn = Files.createTempDirectory("lyric-covers").toFile()
        val bright = drawCover(File(drawn, "bright.png"), dark = false)
        val dark = drawCover(File(drawn, "dark.png"), dark = true)
        val synthetic = listOf(
            card("l1", bright, "Paper Lanterns", "Mira Hale", LongLyric, LyricHighlightSelector.Bucket.HEAVY),
            card("l2", dark, "Glass Coast", "Night Office", ShortLyric, LyricHighlightSelector.Bucket.REDISCOVER),
            card("l3", bright, "掌聲落下", "苏打绿", LongCjkLyric, LyricHighlightSelector.Bucket.USER),
            card("l4", dark, "Undertow", "Mira Hale", ShortLyric, null),
        )
        val real = listOfNotNull(
            cover("soda")?.let { card("r1", it, "掌聲落下", "苏打绿", LongCjkLyric, LyricHighlightSelector.Bucket.HEAVY) },
            cover("annie")?.let { card("r2", it, "我們不要傷心了", "萬芳", CjkLyric, null) },
            cover("weyes")?.let { card("r3", it, "Andromeda", "Weyes Blood", ShortLyric, LyricHighlightSelector.Bucket.REDISCOVER) },
        )
        val played = albums(listOf(bright, dark, bright, dark, bright, dark))
        var scene by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val current = Scene.entries[scene]
            CompositionLocalProvider(
                LocalMotionProfile provides MotionProfile.Full,
                LocalHomeGreetingOverride provides "",
            ) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                        key(scene) {
                            val layout = layout(current)
                            val controller = rememberStandaloneHomeEditController(layout)
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                HomeEditorialContent(
                                    activities = emptyList(),
                                    editController = controller,
                                    sections = layout.sections,
                                    lyricHighlights = if (current.real) real else synthetic,
                                    lyricHighlightAvailable = true,
                                    recentlyPlayed = played,
                                    onNavigateToSettings = {},
                                    onNavigateToMemories = {},
                                    onAlbumClick = { _, _ -> },
                                    onArtistClick = {},
                                    onPlaylistClick = {},
                                    onSongClick = {},
                                    buildCoverArtUrl = { it },
                                )
                            }
                        }
                    }
                }
            }
        }
        Scene.entries.forEachIndexed { index, current ->
            if (current.real && real.isEmpty()) return@forEachIndexed
            scene = index
            settle()
            save(dir, "lyric-a-$size-$theme-${current.name.lowercase()}")
        }
    }

    /** The lyric row first, at [Scene.units]; for a half, beside Recently Played. */
    private fun layout(scene: Scene): HomeLayout {
        val first = listOf(HomeSection.LyricHighlight, HomeSection.RecentlyPlayed)
        val order = first + HomeLayout.Default.enabledSections.filterNot { it in first }
        val pairs = if (scene.half) mapOf(HomeSection.LyricHighlight to HomeSection.RecentlyPlayed) else emptyMap()
        // Only the lyric row and its partner, so the row sits under the header in one frame.
        val only = HomeLayout.Default.enabledSections.filterNot { it in first }
            .fold(HomeLayout.Default) { layout, section -> layout.withEnabled(section, false) }
        return only.withArrangement(order = first, pairs = pairs)
            .withUnits(HomeSection.LyricHighlight, scene.units)
    }

    private fun albums(covers: List<String>): List<Album> = covers.mapIndexed { i, cover ->
        Album(
            id = MediaId.subsonic("a$i"),
            name = "Album ${i + 1}",
            artist = "Artist ${i + 1}",
            artistId = null,
            coverArt = CoverRef.Url(cover),
            songCount = null,
            durationSec = null,
            year = null,
            genre = null,
        )
    }

    private fun card(
        id: String,
        cover: String,
        title: String,
        artist: String,
        text: String,
        kind: LyricHighlightSelector.Bucket?,
    ) = HomeLyricHighlight(
        songId = MediaId.subsonic(id),
        title = title,
        artist = artist,
        album = "",
        albumId = null,
        coverKey = cover,
        durationMs = 200_000L,
        text = text,
        startMs = 30_000L,
        kind = kind,
    )

    private fun settle() {
        repeat(6) {
            rule.mainClock.advanceTimeBy(1_000L)
            Thread.sleep(150)
        }
    }

    private fun save(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun cover(name: String): String? = covers?.let { File(it, "$name-512.webp") }?.takeIf { it.isFile }?.path

    /**
     * A busy cover at either extreme: near-white with pale shapes and fine dark lines (the worst under dark-mode
     * text), or near-black with bright specks and fine light lines (the worst under light-mode text).
     */
    private fun drawCover(file: File, dark: Boolean): String {
        val side = 512
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(if (dark) 0xFF0B0B10.toInt() else 0xFFFDFBF2.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = if (dark) 0xFF2A1E3A.toInt() else 0xFFFFE89A.toInt()
        canvas.drawCircle(side * .62f, side * .38f, side * .26f, paint)
        paint.color = if (dark) 0xFFF2F2F2.toInt() else 0xFF161616.toInt()
        paint.strokeWidth = 3f
        for (i in 0 until side step 22) canvas.drawLine(0f, i.toFloat(), side.toFloat(), (i + side / 3).toFloat(), paint)
        paint.color = 0xFFFFFFFF.toInt()
        for (i in 0 until 60) canvas.drawCircle((i * 97 % side).toFloat(), (i * 53 % side).toFloat(), 4f + i % 5, paint)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.path
    }

    private companion object {
        // Written for these renders (no song's words): one long, one short, two in Chinese.
        const val LongLyric = "We drove until the streetlights ran out of names\n" +
            "and every station sang the same slow refrain\n" +
            "so I kept your silence folded in the glovebox like a map"
        const val ShortLyric = "Hold the night a little longer,\nthe morning can wait"
        const val LongCjkLyric = "比夜更深的地方 所有星星都睡了\n只剩我们的影子 在路灯下慢慢拉长\n等一个人回来把灯点亮"
        const val CjkLyric = "下雨的时候 我们都不说话\n只是把伞往你那边多偏一点"
    }
}
