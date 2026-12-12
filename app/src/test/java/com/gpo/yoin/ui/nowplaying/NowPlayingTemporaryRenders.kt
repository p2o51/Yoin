package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.MediaId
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
 * Review renders of Now Playing while an Inbox entry's own audio plays (Inbox phase 2; not a check: skipped unless
 * YOIN_RENDER_OUT names a folder): the player at rest (the 收件箱 badge, 收进资料库 for the heart, the locked rating),
 * the locked notes page, the tablet's two columns, and 收进资料库's sheet with destinations and with none yet.
 * Files: `<YOIN_RENDER_OUT>/np-temp-<shot>-<theme>-<lang>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*NowPlayingTemporaryRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingTemporaryRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    enum class Shot { Rest, Note, Keep, KeepNone }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight")
    @Test fun phoneLightZh() = render("phone", 412, 915, "light", "zh")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night")
    @Test fun phoneDarkZh() = render("phone", 412, 915, "dark", "zh")

    @Config(qualifiers = "w412dp-h915dp-notnight")
    @Test fun phoneLightEn() = render("phone", 412, 915, "light", "en")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletLightZh() = render("tablet", 800, 1280, "light", "zh", tablet = true)

    private fun render(size: String, widthDp: Int, heightDp: Int, theme: String, lang: String, tablet: Boolean = false) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val zh = lang == "zh"
        var shot by mutableStateOf(Shot.Rest)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    CompositionLocalProvider(LocalNowPlayingTemporary provides NowPlayingTemporaryActions({}, {})) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .padding(top = if (tablet) 24.dp else 32.dp, bottom = 24.dp),
                        ) {
                            key(shot) {
                                NowPlayingScreen(
                                    uiState = playing(zh),
                                    positionMs = { 61_000L },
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
                                    stageMode = if (shot == Shot.Note) NowPlayingStageMode.Expanded else NowPlayingStageMode.Compact,
                                    detailPage = if (shot == Shot.Note) NowPlayingDetailPage.Note else NowPlayingDetailPage.Lyrics,
                                    presentation = if (tablet) NowPlayingPresentation.Enlarged else NowPlayingPresentation.Phone,
                                    enlarged = if (tablet) nowPlayingEnlargedSpec(widthDp.dp) else null,
                                )
                                if (shot == Shot.Keep || shot == Shot.KeepNone) KeepSheet(shot == Shot.KeepNone)
                            }
                        }
                    }
                }
            }
        }
        for (s in Shot.entries) {
            rule.runOnIdle { shot = s }
            rule.mainClock.advanceTimeBy(3_000L)
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "np-temp-$size-${s.name.lowercase()}-$theme-$lang.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    /** The sheet's look, drawn in place (a dialog window can't be captured with the page). */
    @androidx.compose.runtime.Composable
    private fun KeepSheet(none: Boolean) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                TemporaryKeepContent(
                    keep = TemporaryKeepUi(
                        entryId = "e1",
                        destinations = if (none) {
                            emptyList()
                        } else {
                            listOf(
                                TemporaryKeepDestination("nd", "My Navidrome", MediaId.PROVIDER_SUBSONIC, "Ajala  Where I'm Meant to Be", inLibrary = false),
                                TemporaryKeepDestination("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, "Ajala  Where I'm Meant to Be", inLibrary = true),
                            )
                        },
                        searching = false,
                    ),
                    onKeep = {},
                    modifier = Modifier.padding(top = 28.dp, bottom = 32.dp),
                )
            }
        }
    }

    private fun playing(zh: Boolean) = NowPlayingUiState.Playing(
        songTitle = "Ajala",
        artist = "Ezra Collective",
        albumName = "Where I'm Meant to Be",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 301_000L,
        songId = "inbox:e1:0",
        rating = null,
        isStarred = false,
        lyrics = listOf(LyricLine(startMs = null, text = if (zh) "（纯音乐）" else "(Instrumental)")),
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("inbox:e1:0", "Ajala", "Ezra Collective", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = null,
        artistId = null,
        activityContext = ActivityContext.None,
        // As the mapper builds it: a temporary track's "service" has no favourites or library.
        serviceFeatures = com.gpo.yoin.data.source.ServiceFeatureCatalog.forProvider(MediaId.PROVIDER_INBOX),
        temporary = NowPlayingTemporaryUi(entryId = "e1", from = if (zh) "Navidrome 分享" else "Navidrome share"),
    )
}
