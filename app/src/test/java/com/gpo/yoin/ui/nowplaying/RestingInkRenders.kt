package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.resolveYoinWindowInfo
import com.gpo.yoin.ui.theme.CoverSeedExtractor
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the resting player's text over the room of a white, pale, mid, dark and saturated cover
 * (not a check: skipped unless YOIN_RENDER_OUT names a folder), in both themes, on a phone both ways up, a
 * tablet both ways up and a near-square window. Beside each picture a `.tsv` lists every text and its box in px,
 * to measure the contrast in.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*RestingInkRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RestingInkRenders {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneLight() = render(412, 915, NowPlayingPresentation.Phone, dark = false)

    @Config(qualifiers = "w412dp-h915dp-night-xhdpi")
    @Test fun phoneDark() = render(412, 915, NowPlayingPresentation.Phone, dark = true)

    @Config(qualifiers = "w914dp-h411dp-land-notnight-xhdpi")
    @Test fun landLight() = render(914, 411, NowPlayingPresentation.Landscape, dark = false)

    @Config(qualifiers = "w914dp-h411dp-land-night-xhdpi")
    @Test fun landDark() = render(914, 411, NowPlayingPresentation.Landscape, dark = true)

    @Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render(800, 1280, NowPlayingPresentation.Enlarged, dark = false)

    @Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = render(800, 1280, NowPlayingPresentation.Enlarged, dark = true)

    @Config(qualifiers = "w1280dp-h800dp-land-notnight-xhdpi")
    @Test fun tabletLandLight() = render(1280, 800, NowPlayingPresentation.DualPane, dark = false)

    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    @Test fun tabletLandDark() = render(1280, 800, NowPlayingPresentation.DualPane, dark = true)

    @Config(qualifiers = "w832dp-h750dp-notnight-xhdpi")
    @Test fun squareLight() = render(832, 750, NowPlayingPresentation.DualPane, dark = false)

    @Config(qualifiers = "w832dp-h750dp-night-xhdpi")
    @Test fun squareDark() = render(832, 750, NowPlayingPresentation.DualPane, dark = true)

    /** Half folded, standing on a table: the page above the fold, the keys below it. */
    @Config(qualifiers = "w841dp-h701dp-land-night-xhdpi")
    @Test fun hingeDark() = render(841, 701, NowPlayingPresentation.Tabletop, dark = true)

    /** The other pages of the lyrics' column: About, and Note with notes and without. */
    @Config(qualifiers = "w914dp-h411dp-land-night-xhdpi")
    @Test fun landDarkAbout() = render(914, 411, NowPlayingPresentation.Landscape, dark = true, NowPlayingDetailPage.About)

    @Config(qualifiers = "w914dp-h411dp-land-night-xhdpi")
    @Test fun landDarkNote() = render(914, 411, NowPlayingPresentation.Landscape, dark = true, NowPlayingDetailPage.Note)

    @Config(qualifiers = "w914dp-h411dp-land-night-xhdpi")
    @Test fun landDarkNoNotes() =
        render(914, 411, NowPlayingPresentation.Landscape, dark = true, NowPlayingDetailPage.Note, notes = emptyList())

    /** A cover's two colours, top-left to bottom-right. */
    private enum class Cover(val from: Int, val to: Int) {
        White(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
        Pale(0xFFF3E3CF.toInt(), 0xFFC9DCE8.toInt()),
        Mid(0xFF9A8F86.toInt(), 0xFF5F6E78.toInt()),
        Dark(0xFF1B1F2A.toInt(), 0xFF3A2430.toInt()),
        Saturated(0xFFFF7A00.toInt(), 0xFFE0115F.toInt()),
    }

    private class CoverRoom(val scheme: ColorScheme, val dark: ColorScheme, val field: CoverField?)

    private fun roomOf(cover: Cover, dark: Boolean): CoverRoom {
        val size = CoverSeedExtractor.BitmapSizePx
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawPaint(
            Paint().apply {
                shader = LinearGradient(
                    0f, 0f, size.toFloat(), size.toFloat(), cover.from, cover.to, Shader.TileMode.CLAMP,
                )
            },
        )
        // (a cover Palette finds nothing in, like plain white, keeps the app's own scheme)
        val seed = CoverSeedExtractor.seedSwatch(CoverSeedExtractor.palette(bitmap))?.rgb ?: 0xFF6750A4.toInt()
        val pixels = IntArray(size * size)
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
        return CoverRoom(
            scheme = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = dark),
            dark = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = true),
            field = buildCoverField(pixels, size, size),
        )
    }

    private fun render(
        width: Int,
        height: Int,
        presentation: NowPlayingPresentation,
        dark: Boolean,
        page: NowPlayingDetailPage = NowPlayingDetailPage.Lyrics,
        notes: List<SongNote> = someNotes(),
    ) {
        val out = System.getenv("YOIN_RENDER_OUT")?.let(::File)
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val rooms = Cover.entries.associateWith { roomOf(it, dark) }
        var cover by mutableStateOf(Cover.entries.first())
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    key(cover) {
                        val room = rooms.getValue(cover)
                        MaterialTheme(colorScheme = room.scheme) {
                            CompositionLocalProvider(
                                LocalCoverDarkScheme provides room.dark,
                                LocalCoverField provides room.field,
                            ) {
                                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                    if (presentation == NowPlayingPresentation.Tabletop) {
                                        HalfFolded(width, height) { Player(width, presentation, page, notes) }
                                    } else {
                                        Player(width, presentation, page, notes)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        for (c in Cover.entries) {
            rule.runOnIdle { cover = c }
            rule.mainClock.advanceTimeBy(3_000L)
            val of = when {
                page == NowPlayingDetailPage.Lyrics -> ""
                notes.isEmpty() -> "-empty"
                else -> "-${page.name.lowercase()}"
            }
            save(out, "${width}x$height$of-${if (dark) "dark" else "light"}-${c.name.lowercase()}")
        }
    }

    /** A window folded across its middle. */
    @androidx.compose.runtime.Composable
    private fun HalfFolded(width: Int, height: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        val fold = with(LocalDensity.current) { Rect(0f, (height / 2).dp.toPx(), width.dp.toPx(), (height / 2).dp.toPx()) }
        val info = resolveYoinWindowInfo(width = width.dp, height = height.dp, isTabletop = true, hingeBounds = fold)
        CompositionLocalProvider(LocalYoinWindowInfo provides info, content = content)
    }

    @androidx.compose.runtime.Composable
    private fun Player(width: Int, presentation: NowPlayingPresentation, page: NowPlayingDetailPage, notes: List<SongNote>) {
        NowPlayingScreen(
            uiState = playing(),
            positionMs = { 66_000L },
            bufferedMs = { 90_000L },
            hasAudioSpectrum = false,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onSeek = {},
            onRatingChange = {},
            onToggleFavorite = {},
            onAddCurrentToPlaylist = {},
            onSkipToQueueItem = {},
            aboutUiState = AboutUiState.Ready(if (page == NowPlayingDetailPage.About) listOf(review()) else about()),
            stageMode = NowPlayingStageMode.Compact,
            detailPage = page,
            notesState = if (page == NowPlayingDetailPage.Note) notes else emptyList(),
            presentation = presentation,
            enlarged = if (presentation == NowPlayingPresentation.Enlarged) nowPlayingEnlargedSpec(width.dp) else null,
            modifier = Modifier.fillMaxSize().padding(0.dp),
        )
    }

    private fun save(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val texts = rule.onAllNodes(
            SemanticsMatcher("has text or a name") {
                it.config.getOrNull(SemanticsProperties.Text) != null ||
                    it.config.getOrNull(SemanticsProperties.ContentDescription) != null
            },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        File(dir, "$name.tsv").writeText(
            texts.joinToString("\n") { node ->
                val b = node.boundsInRoot
                val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
                    ?: "[${node.config[SemanticsProperties.ContentDescription].joinToString(" ")}]"
                "${b.left.toInt()}\t${b.top.toInt()}\t${b.width.toInt()}\t${b.height.toInt()}\t$text"
            },
        )
    }

    private fun playing() = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = listOf(
            "Hold on to the afterglow", "Paper lanterns, carry me home", "I folded the evening away",
            "Let them drift by the harbor", "Every word a place", "Every light a word I never said",
            "Could stand a little longer", "Out where the water glows",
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

    private fun someNotes() = listOf(
        12_000L to "Bass walks up the stairs in the intro",
        48_000L to "Everyone shouts here",
        83_000L to "Chorus comes in, that last summer bus",
        null to "An old note with no moment",
    ).mapIndexed { i, (at, text) ->
        SongNote(
            id = "n$i",
            trackId = "1",
            content = text,
            createdAt = 1_700_000_000_000L + i,
            updatedAt = 1_700_000_000_000L + i,
            title = "Goodnight, Tokyo",
            artist = "The Meridians",
            positionMs = at,
        )
    }

    private fun about() = listOf(
        SongAboutEntry.CANON_LYRICIST to "Mara Quinn",
        SongAboutEntry.CANON_COMPOSER to "Ivo Brandt",
        SongAboutEntry.CANON_CREATION_TIME to "Spring 2019",
    ).map { (key, answer) -> entry(key, answer) }

    private fun review() = entry(
        SongAboutEntry.CANON_REVIEW,
        "A slow walk home through a harbour town, sung close to the microphone over brushed drums and a tape-worn piano.",
    )

    private fun entry(key: String, answer: String) =
        SongAboutEntry(
            titleKey = "goodnight tokyo",
            artistKey = "the meridians",
            albumKey = "glass orchard",
            titleDisplay = "Goodnight, Tokyo",
            artistDisplay = "The Meridians",
            albumDisplay = "Glass Orchard",
            kind = SongAboutEntry.KIND_CANONICAL,
            entryKey = key,
            promptText = null,
            titleText = null,
            answerText = answer,
            createdAt = 1L,
            updatedAt = 1L,
        )
}
