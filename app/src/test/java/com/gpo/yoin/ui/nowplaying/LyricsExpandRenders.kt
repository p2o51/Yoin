package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.local.SongAboutEntry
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the lyrics expanding and collapsing, pose by pose (YOI-160; not a
 * check: skipped unless YOIN_RENDER_OUT names a folder). Render two commits into two folders and compare the
 * files: a change meant only to make the reshape cheaper must leave every frame as it was.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LyricsExpandRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsExpandRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Test fun phone() = render("phone", 412, 915)

    @Test fun phoneFirstLine() = render("phone-first", 412, 915, positionMs = 2_000L)

    @Test fun phoneSecondLine() = render("phone-second", 412, 915, positionMs = 12_000L)

    @Test fun phoneLastLine() = render("phone-last", 412, 915, positionMs = LineCount * 10_000L - 2_000L)

    @Test fun phoneNearEnd() = render("phone-near-end", 412, 915, positionMs = (LineCount - 3) * 10_000L)

    @Test fun phoneTranslated() = render("phone-translated", 412, 915, translated = true)

    @Test fun phoneAbout() = render("phone-about", 412, 915, page = NowPlayingDetailPage.About)

    @Test fun phoneNote() = render("phone-note", 412, 915, page = NowPlayingDetailPage.Note)

    @Test fun phoneFromFocus() = render("phone-focus", 412, 915, rest = NowPlayingStageMode.Immersive)

    @Test fun shortPhone() = render("short", 360, 640)

    @Test fun shortPhoneFromFocus() = render("short-focus", 360, 640, rest = NowPlayingStageMode.Immersive)

    @Test fun tablet() = render("tablet", 800, 1280)

    @Test fun tabletFromFocus() = render("tablet-focus", 800, 1280, rest = NowPlayingStageMode.Immersive)

    private fun render(
        id: String,
        width: Int,
        height: Int,
        page: NowPlayingDetailPage = NowPlayingDetailPage.Lyrics,
        positionMs: Long = 125_000L,
        translated: Boolean = false,
        rest: NowPlayingStageMode = NowPlayingStageMode.Compact,
    ) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-mdpi")
        val enlarged = width >= 600
        var mode by mutableStateOf(rest)
        val restPose = StagePose(0f, if (rest == NowPlayingStageMode.Immersive) 1f else 0f)
        var pose by mutableStateOf(restPose)
        lateinit var stage: NowPlayingStageProgress
        rule.mainClock.autoAdvance = false
        rule.setContent {
            stage = rememberNowPlayingStageProgress(rest)
            LaunchedEffect(pose) {
                stage.snapDetail(pose.detail)
                stage.animateImmersiveTo(pose.immersive, snap())
            }
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = 32.dp, bottom = 24.dp),
                    ) {
                        NowPlayingScreen(
                            uiState = playing(translated),
                            positionMs = { positionMs },
                            bufferedMs = { positionMs },
                            hasAudioSpectrum = false,
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onSeek = {},
                            onRatingChange = {},
                            onToggleFavorite = {},
                            onAddCurrentToPlaylist = {},
                            onSkipToQueueItem = {},
                            aboutUiState = AboutUiState.Ready(about()),
                            stageMode = mode,
                            stageProgress = stage,
                            detailPage = page,
                            presentation = if (enlarged) NowPlayingPresentation.Enlarged else NowPlayingPresentation.Phone,
                            enlarged = if (enlarged) nowPlayingEnlargedSpec(width.dp) else null,
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_008L)
        shoot("$id-0-rest")
        fun at(detail: Float, name: String) {
            pose = StagePose(detail, restPose.immersive * (1f - detail))
            // A frame to move the stage, the others for what answers its new layout.
            repeat(4) { rule.mainClock.advanceTimeByFrame() }
            shoot(name)
        }
        mode = NowPlayingStageMode.Expanded
        Path.forEachIndexed { i, detail -> at(detail, "$id-1-expand-%02d".format(i)) }
        rule.mainClock.advanceTimeBy(1_008L)
        shoot("$id-2-expanded")
        mode = rest
        Path.reversed().forEachIndexed { i, detail -> at(detail, "$id-3-collapse-%02d".format(i)) }
        pose = restPose
        rule.mainClock.advanceTimeBy(1_008L)
        shoot("$id-4-rest")
    }

    private fun shoot(name: String) {
        val file = File(out!!.apply { mkdirs() }, "$name.png")
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun playing(translated: Boolean) = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        // Paused: the wave, the pulse and the room hold still, so two runs compare.
        isPlaying = false,
        durationMs = LineCount * 10_000L + 20_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = List(LineCount) { i ->
            LyricLine(
                startMs = i * 10_000L + 1_000L,
                text = Lines[i % Lines.size],
                translation = if (translated) "第 $i 行的译文，港口的灯一盏盏亮起" else null,
            )
        },
        showLyricsTranslation = translated,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "Goodnight, Tokyo", "The Meridians", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.None,
    )

    private fun about() = List(8) { i ->
        SongAboutEntry(
            titleKey = "goodnight tokyo",
            artistKey = "the meridians",
            albumKey = "glass orchard",
            titleDisplay = "Goodnight, Tokyo",
            artistDisplay = "The Meridians",
            albumDisplay = "Glass Orchard",
            kind = SongAboutEntry.KIND_CANONICAL,
            entryKey = listOf(
                SongAboutEntry.CANON_LYRICIST,
                SongAboutEntry.CANON_COMPOSER,
                SongAboutEntry.CANON_PRODUCER,
                SongAboutEntry.CANON_CREATION_TIME,
                SongAboutEntry.CANON_REVIEW,
            )[i % 5],
            promptText = null,
            titleText = null,
            answerText = "Written in a hotel room on the last night of the band's first Japan tour, take $i.",
            createdAt = 1L,
            updatedAt = 1L,
        )
    }.take(5)

    private data class StagePose(val detail: Float, val immersive: Float)

    private companion object {
        const val LineCount = 24

        /** The stage at fixed points of the reshape: poses, not a spring, so two runs show the same ones. */
        val Path = listOf(0.004f, 0.02f, 0.08f, 0.17f, 0.3f, 0.45f, 0.6f, 0.75f, 0.88f, 0.96f, 0.992f, 1f)
        val Lines = listOf(
            "Hold on to the afterglow",
            "Paper lanterns, carry me home",
            "I folded the evening into paper lanterns and sent them all the way down where the river goes",
            "Let them drift where the harbor meets the sky",
            "Every word a place where you and I",
        )
    }
}
