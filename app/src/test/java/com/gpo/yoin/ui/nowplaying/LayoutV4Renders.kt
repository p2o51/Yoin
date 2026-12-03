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
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/**
 * Review renders of layout v4 (not a check: skipped unless YOIN_RENDER_OUT names a folder). Every
 * reference window draws its Full player at rest, in focus, in focus at ease, and in focus with no
 * lyrics, into `<YOIN_RENDER_OUT>/<id>-<w>x<h>-<shot>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LayoutV4Renders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutV4Renders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Test fun pp() = render("pp", 412, 915)

    @Test fun pl() = render("pl", 915, 412)

    @Test fun sp() = render("sp", 360, 780)

    @Test fun pf() = render("pf", 874, 906)

    @Test fun pfl() = render("pfl", 906, 874)

    @Test fun gf() = render("gf", 832, 750)

    @Test fun gfl() = render("gfl", 750, 832)

    @Test fun gfo() = render("gfo", 475, 750)

    @Test fun tp() = render("tp", 800, 1280)

    @Test fun tl() = render("tl", 1280, 800)

    @Test fun half() = render("half", 640, 800)

    @Test fun ipl() = render("ipl", 1376, 1032)

    @Test fun d1() = render("d1", 1024, 700)

    @Test fun d2() = render("d2", 1440, 900)

    @Test fun split() = render("split", 412, 450)

    @Test fun w744() = render("744", 744, 600)

    @Test fun w853() = render("853", 853, 800)

    @Test fun hd() = render("1080p", 1920, 1080)

    @Test fun w687() = render("687", 687, 833)

    private enum class Shot(val stage: NowPlayingStageMode, val atEase: Boolean = false, val lyrics: Boolean = true) {
        Rest(NowPlayingStageMode.Compact),
        Focus(NowPlayingStageMode.Immersive),
        FocusAtEase(NowPlayingStageMode.Immersive, atEase = true),
        FocusNoLyrics(NowPlayingStageMode.Immersive, lyrics = false),
    }

    private fun render(id: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-notnight")
        val layoutMode = when {
            width >= 840 -> LayoutMode.Wide
            width >= 600 -> LayoutMode.Medium
            else -> LayoutMode.Compact
        }
        val presentation = nowPlayingFullPresentation(layoutMode, width.dp, height.dp)
        var shot by mutableStateOf(Shot.Rest)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = 24.dp, bottom = if (height < 480) 0.dp else 24.dp),
                    ) {
                        key(shot) {
                            NowPlayingScreen(
                                uiState = playing(shot.lyrics),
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
                                aboutUiState = AboutUiState.Ready(about()),
                                stageMode = shot.stage,
                                presentation = presentation,
                                enlarged = if (presentation == NowPlayingPresentation.Enlarged) {
                                    nowPlayingEnlargedSpec(width.dp)
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
        for (s in Shot.entries) {
            rule.runOnIdle { shot = s }
            if (s.atEase) {
                // The idle count reads SystemClock, which Robolectric holds still.
                rule.mainClock.advanceTimeBy(1_000L)
                ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(10))
                rule.mainClock.advanceTimeBy(5_000L)
            }
            rule.mainClock.advanceTimeBy(3_000L)
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            val name = "$id-${width}x$height-${s.name.lowercase()}"
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun playing(lyrics: Boolean) = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = if (lyrics) lines() else emptyList(),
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

    private fun lines(): List<LyricLine> = listOf(
        "Hold on to the afterglow", "Paper lanterns, carry me home", "I folded the evening into paper lanterns",
        "Let them drift where the harbor meets the sky", "Every word a place where you and I",
        "Every light a word I never said", "Could stand a little longer in the glow",
        "Before the tide decides what we can keep", "Oh, the city hums a song I used to know",
        "Paper lanterns, carry me to sleep",
    ).mapIndexed { i, text -> LyricLine(startMs = i * 18_000L + 30_000L, text = text) }

    private fun about() = listOf(
        SongAboutEntry(
            titleKey = "goodnight tokyo",
            artistKey = "the meridians",
            albumKey = "glass orchard",
            titleDisplay = "Goodnight, Tokyo",
            artistDisplay = "The Meridians",
            albumDisplay = "Glass Orchard",
            kind = SongAboutEntry.KIND_CANONICAL,
            entryKey = SongAboutEntry.CANON_CREATION_TIME,
            promptText = null,
            titleText = null,
            answerText = "Late 2018 (recording); written on the band's first Japan tour",
            createdAt = 1L,
            updatedAt = 1L,
        ),
    )
}
