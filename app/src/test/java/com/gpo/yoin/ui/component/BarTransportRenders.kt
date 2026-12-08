package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.flow.flowOf
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the bar's playback keys (not a check: skipped unless YOIN_RENDER_OUT names a
 * folder): the centred bar of the tablet upright (Medium) and on its side (Expanded), with shuffle and
 * repeat resting, lit and off, its merged pose over the detail column, and the phone's portrait bar,
 * which keeps none.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*BarTransportRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BarTransportRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "w800dp-h200dp-notnight")
    @Test fun medium() = render("bar-800-medium", centered = true, wide = false)

    @Config(qualifiers = "w800dp-h200dp-night")
    @Test fun mediumDark() = render("bar-800-medium-dark", centered = true, wide = false)

    @Config(qualifiers = "w1280dp-h200dp-notnight")
    @Test fun expanded() = render("bar-1280-expanded", centered = true, wide = true)

    @Config(qualifiers = "w1280dp-h200dp-night")
    @Test fun expandedDark() = render("bar-1280-expanded-dark", centered = true, wide = true)

    @Config(qualifiers = "w1280dp-h200dp-notnight")
    @Test fun expandedLit() = render("bar-1280-expanded-lit", centered = true, wide = true, mode = PlayMode.ShuffleRepeatOne)

    @Config(qualifiers = "w1280dp-h200dp-night")
    @Test fun expandedDarkLit() =
        render("bar-1280-expanded-dark-lit", centered = true, wide = true, mode = PlayMode.ShuffleRepeatOne)

    @Config(qualifiers = "w1280dp-h200dp-notnight")
    @Test fun expandedRepeatOff() =
        render("bar-1280-expanded-repeat-off", centered = true, wide = true, mode = PlayMode.RepeatOff)

    @Config(qualifiers = "w1280dp-h200dp-notnight")
    @Test fun merged() = render("bar-1280-merged", centered = true, wide = true, pane = 1f)

    @Config(qualifiers = "w412dp-h200dp-notnight")
    @Test fun phone() = render("bar-412-phone", centered = false, wide = false)

    private fun render(
        name: String,
        centered: Boolean,
        wide: Boolean,
        pane: Float = 0f,
        mode: PlayMode = PlayMode.RepeatAll,
    ) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val transport = BarTransport(
            onTogglePlayPause = {},
            onSkipNext = {},
            onSetPlayMode = {},
            playMode = flowOf(mode),
            initialPlayMode = { mode },
        )
        rule.setContent {
            YoinTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    YoinButtonGroup(
                        selectedSection = YoinSection.HOME,
                        currentTrackId = "subsonic:1",
                        currentTrackTitle = "Goodnight, Tokyo",
                        currentTrackArtist = "The Meridians",
                        currentTrackCoverArtUrl = null,
                        isPlaybackReady = true,
                        connectionErrorMessage = null,
                        playbackProgress = 0.275f,
                        isPlaying = true,
                        onHomeClick = {},
                        onNowPlayingClick = {},
                        onLibraryClick = {},
                        centered = centered,
                        wideMargin = wide,
                        paneProgress = { pane },
                        playSplitActions = if (pane > 0f) {
                            BarPlaySplitActions(
                                playContainer = MaterialTheme.colorScheme.primary,
                                playContent = MaterialTheme.colorScheme.onPrimary,
                                onPlay = {},
                                onShuffle = {},
                                menuItems = {},
                            )
                        } else {
                            null
                        },
                        transport = transport,
                    )
                }
            }
        }
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
