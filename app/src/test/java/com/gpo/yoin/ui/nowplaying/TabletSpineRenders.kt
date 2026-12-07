package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * Review renders of the two-column player's About / Notes (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder): at rest (the phone's resting page block over the controls; where
 * short, one line: the spine's facts turning (YOI-5), its next fact a dwell later, the text tabs with no
 * facts; on About and on Note), the left page open on About and on Notes (the Expanded stage), and in
 * focus, on the tablet on its side, a foldable's inner screen and desktop windows, plus the tablet
 * upright (unchanged).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*TabletSpineRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletSpineRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "w1280dp-h800dp-land-notnight")
    @Test fun tabletLand() = render("tablet-1280x800", 1280, 800, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-night")
    @Test fun tabletLandZhDark() = render("tablet-1280x800-zh-dark", 1280, 800, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "w1280dp-h800dp-land-night")
    @Test fun tabletLandDark() = render("tablet-1280x800-dark", 1280, 800, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-notnight")
    @Test fun tabletLandZh() = render("tablet-1280x800-zh", 1280, 800, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "w1024dp-h700dp-land-notnight")
    @Test fun desktopShort() = render("desktop-1024x700", 1024, 700, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "w832dp-h750dp-notnight")
    @Test fun foldInner() = render("fold-832x750", 832, 750, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "w1024dp-h640dp-land-notnight")
    @Test fun shortDesktop() = render("desktop-1024x640", 1024, 640, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "w1100dp-h900dp-land-notnight")
    @Test fun desktop() = render("desktop-1100x900", 1100, 900, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "zh-rCN-w1100dp-h900dp-land-night")
    @Test fun desktopZhDark() = render("desktop-1100x900-zh-dark", 1100, 900, NowPlayingPresentation.DualPane)

    @Config(qualifiers = "w800dp-h1280dp-notnight")
    @Test fun tabletPortrait() = render("tablet-800x1280", 800, 1280, NowPlayingPresentation.Enlarged)

    private data class Shot(
        val name: String,
        val page: NowPlayingDetailPage,
        val stage: NowPlayingStageMode,
        val about: Boolean = true,
        // Further rest after the first frame: the one-line ticker's next fact (YOI-5).
        val hold: Long = 0L,
    )

    private val shots = listOf(
        Shot("rest", NowPlayingDetailPage.Lyrics, NowPlayingStageMode.Compact),
        Shot("rest-next", NowPlayingDetailPage.Lyrics, NowPlayingStageMode.Compact, hold = SpineDwellMs + 1_000L),
        Shot("rest-nofacts", NowPlayingDetailPage.Lyrics, NowPlayingStageMode.Compact, about = false),
        Shot("rest-note", NowPlayingDetailPage.Note, NowPlayingStageMode.Compact),
        Shot("about", NowPlayingDetailPage.About, NowPlayingStageMode.Expanded),
        Shot("notes", NowPlayingDetailPage.Note, NowPlayingStageMode.Expanded),
        Shot("focus", NowPlayingDetailPage.Lyrics, NowPlayingStageMode.Immersive),
    )

    private fun render(id: String, width: Int, height: Int, presentation: NowPlayingPresentation) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        var shot by mutableStateOf(shots.first())
        val enlarged = presentation == NowPlayingPresentation.Enlarged
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = 24.dp, bottom = 24.dp),
                    ) {
                        key(shot) {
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
                                aboutUiState = if (shot.about) AboutUiState.Ready(about()) else AboutUiState.Idle,
                                notesState = notes(),
                                stageMode = shot.stage,
                                detailPage = shot.page,
                                presentation = presentation,
                                enlarged = if (enlarged) nowPlayingEnlargedSpec(width.dp) else null,
                            )
                        }
                    }
                }
            }
        }
        for (s in shots) {
            rule.runOnIdle { shot = s }
            rule.mainClock.advanceTimeBy(2_000L + s.hold)
            save(dir, "$id-${s.name}")
        }
    }

    private fun save(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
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

    private fun about() = listOf(
        entry(SongAboutEntry.CANON_LYRICIST, "Mara Quinn"),
        entry(SongAboutEntry.CANON_COMPOSER, "Ivo Brandt"),
        entry(SongAboutEntry.CANON_CREATION_TIME, "Spring 2019"),
        entry(
            SongAboutEntry.CANON_REVIEW,
            "A slow-burning city ballad: the band recorded it live in one take after a night walk through " +
                "Shibuya, and the paper-lantern image came from the lyricist's grandmother.",
        ),
    )

    private fun entry(key: String, answer: String) = SongAboutEntry(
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

    private fun notes() = listOf(
        note("n1", "The harbor line always gets me.", 48_000L),
        note("n2", "Heard this on the last train home.", 102_000L),
        note("n3", "Lanterns again — the whole album circles back to them.", 150_000L),
    )

    private fun note(id: String, text: String, at: Long) = SongNote(
        id = id,
        trackId = "1",
        content = text,
        createdAt = 1L,
        updatedAt = 1L,
        title = "Goodnight, Tokyo",
        artist = "The Meridians",
        positionMs = at,
    )
}
