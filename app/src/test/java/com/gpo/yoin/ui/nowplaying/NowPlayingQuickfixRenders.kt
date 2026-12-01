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
import com.gpo.yoin.data.lyrics.LrcParser
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.ServiceFeatureCatalog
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
 * Review renders for the Now Playing quick fixes of 2026-12-01 (not a check: skipped unless YOIN_RENDER_OUT
 * names a folder): an Apple Music song at rest (no Devices entry), a Subsonic song (where the cast icon sat
 * beside the pills while a Chromecast was on the network), and NetEase's instrumental placeholder for Ludovico
 * Einaudi's "Nuvole Bianche" at rest, on the Lyrics page and in Focus (the no-lyrics state). Phone, tablet
 * portrait, tablet landscape.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*NowPlayingQuickfixRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingQuickfixRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "w412dp-h915dp-notnight")
    @Test fun phoneEn() = render(Frame.Phone, zh = false)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight")
    @Test fun phoneZh() = render(Frame.Phone, zh = true)

    @Config(qualifiers = "w800dp-h1280dp-notnight")
    @Test fun tabletEn() = render(Frame.Tablet, zh = false)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletZh() = render(Frame.Tablet, zh = true)

    @Config(qualifiers = "w1280dp-h800dp-land-notnight")
    @Test fun tabletLandEn() = render(Frame.TabletLand, zh = false)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-notnight")
    @Test fun tabletLandZh() = render(Frame.TabletLand, zh = true)

    private enum class Frame(
        val id: String,
        val width: Int,
        val height: Int,
        val presentation: NowPlayingPresentation,
    ) {
        Phone("phone-412x915", 412, 915, NowPlayingPresentation.Phone),
        Tablet("tablet-800x1280", 800, 1280, NowPlayingPresentation.Enlarged),
        TabletLand("tablet-1280x800", 1280, 800, NowPlayingPresentation.DualPane),
    }

    private enum class Song { AppleMusic, SubsonicCast, Einaudi }

    private data class Shot(
        val name: String,
        val song: Song,
        val stage: NowPlayingStageMode,
        val advanceMs: Long = 3_000L,
    )

    private val shots = listOf(
        Shot("apple-music-rest", Song.AppleMusic, NowPlayingStageMode.Compact),
        Shot("subsonic-cast-rest", Song.SubsonicCast, NowPlayingStageMode.Compact),
        Shot("einaudi-rest", Song.Einaudi, NowPlayingStageMode.Compact),
        Shot("einaudi-lyrics", Song.Einaudi, NowPlayingStageMode.Expanded),
        Shot("einaudi-focus", Song.Einaudi, NowPlayingStageMode.Immersive, advanceMs = 1_500L),
    )

    private fun render(frame: Frame, zh: Boolean) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val lang = if (zh) "zh" else "en"
        var shot by mutableStateOf(shots.first())
        val enlarged = frame.presentation == NowPlayingPresentation.Enlarged
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = frame.width, heightDp = frame.height) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = if (frame == Frame.Phone) 32.dp else 24.dp, bottom = 24.dp),
                    ) {
                        key(shot) {
                            NowPlayingScreen(
                                uiState = playing(shot.song, zh),
                                positionMs = { 47_000L },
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
                                aboutUiState = AboutUiState.Ready(emptyList()),
                                stageMode = shot.stage,
                                detailPage = NowPlayingDetailPage.Lyrics,
                                presentation = frame.presentation,
                                enlarged = if (enlarged) nowPlayingEnlargedSpec(frame.width.dp) else null,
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
        for (s in shots) {
            rule.runOnIdle { shot = s }
            rule.mainClock.advanceTimeBy(s.advanceMs)
            save(dir, "${frame.id}-$lang-${s.name}")
        }
    }

    private fun save(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun playing(song: Song, zh: Boolean): NowPlayingUiState.Playing = when (song) {
        Song.Einaudi -> NowPlayingUiState.Playing(
            songTitle = "Nuvole Bianche",
            artist = "Ludovico Einaudi",
            albumName = "Una Mattina",
            coverArtUrl = null,
            isPlaying = true,
            durationMs = 357_000L,
            songId = "applemusic:1",
            rating = 0f,
            isStarred = false,
            // What NetEase sends for the song, through the parser every lyric goes through.
            lyrics = LrcParser.parse(EINAUDI_NETEASE).toUi(),
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = listOf(QueueItem("1", "Nuvole Bianche", "Ludovico Einaudi", null)),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "a1",
            artistId = "ar1",
            activityContext = ActivityContext.None,
            serviceFeatures = ServiceFeatureCatalog.appleMusic,
        )
        Song.AppleMusic, Song.SubsonicCast -> NowPlayingUiState.Playing(
            songTitle = if (zh) "东京晚安" else "Goodnight, Tokyo",
            artist = if (zh) "子午线" else "The Meridians",
            albumName = if (zh) "玻璃果园" else "Glass Orchard",
            coverArtUrl = null,
            isPlaying = true,
            durationMs = 240_000L,
            songId = if (song == Song.AppleMusic) "applemusic:2" else "subsonic:2",
            rating = 8.4f,
            isStarred = true,
            lyrics = listOf(
                LyricLine(startMs = 30_000L, text = if (zh) "抓住午后最后一点光" else "Hold on to the afterglow"),
                LyricLine(startMs = 48_000L, text = if (zh) "纸灯笼，带我回家" else "Paper lanterns, carry me home"),
                LyricLine(
                    startMs = 66_000L,
                    text = if (zh) "我把傍晚折进纸灯笼" else "I folded the evening into paper lanterns",
                ),
            ),
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = listOf(QueueItem("2", "Goodnight, Tokyo", "The Meridians", null)),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "a2",
            artistId = "ar2",
            activityContext = ActivityContext.None,
            serviceFeatures = if (song == Song.AppleMusic) {
                ServiceFeatureCatalog.appleMusic
            } else {
                ServiceFeatureCatalog.subsonic
            },
        )
    }

    private fun Lyrics.toUi(): List<LyricLine> = when (this) {
        is Lyrics.Synced -> lines.map { LyricLine(startMs = it.startMs, text = it.text) }
        is Lyrics.Unsynced -> text.lines().map(String::trim).filter(String::isNotEmpty)
            .map { LyricLine(startMs = null, text = it) }
    }

    private companion object {
        /** NetEase's lyric for Ludovico Einaudi's "Nuvole Bianche", as it comes. */
        const val EINAUDI_NETEASE = "[00:00.000] 作曲 : Ludovico Einaudi\n[99:00.00]纯音乐，请欣赏\n"
    }
}
