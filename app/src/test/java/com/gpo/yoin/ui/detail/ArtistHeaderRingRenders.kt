package com.gpo.yoin.ui.detail

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the artist page's header at every width the hero changes at (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder), into `<YOIN_RENDER_OUT>/artist-header-<frame>-light-zh.png`: a phone, a Fold
 * inner screen upright (Medium) and sideways (Wide), the Pixel Tablet upright (Medium) and full-screen sideways
 * (Wide), the 656dp detail pane beside the shell on that tablet, and a 1440dp desktop window. Owner 2026-11-30:
 * at Wide the ring round the portrait ran into the name and the meta line.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*ArtistHeaderRingRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtistHeaderRingRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("ArtistHeaderRing")

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun phone() = render("phone-393x852", 393, 852)

    @Config(qualifiers = "zh-rCN-w673dp-h841dp-notnight")
    @Test fun foldUpright() = render("fold-673x841", 673, 841)

    @Config(qualifiers = "zh-rCN-w841dp-h673dp-notnight")
    @Test fun foldSideways() = render("fold-841x673", 841, 673)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight")
    @Test fun tabletUpright() = render("tablet-800x1280", 800, 1280)

    @Config(qualifiers = "zh-rCN-w656dp-h800dp-notnight")
    @Test fun tabletDetailPane() = render("tablet-pane-656x800", 656, 800)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight")
    @Test fun tabletSideways() = render("tablet-1280x800", 1280, 800)

    @Config(qualifiers = "zh-rCN-w1440dp-h900dp-notnight")
    @Test fun desktop() = render("desktop-1440x900", 1440, 900)

    // YOI-65: the tablet's middle column (shell | artist | Now Playing): a narrow page in a wide window.
    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight")
    @Test fun tabletMiddleColumn() = render("tablet-column-460x800", 1280, 800, column = 460)

    private fun render(frame: String, width: Int, height: Int, column: Int? = null) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = column ?: width, heightDp = height) {
                    androidx.compose.foundation.layout.Box(
                        if (column != null) androidx.compose.ui.Modifier.width(column.dp) else androidx.compose.ui.Modifier,
                    ) {
                        ArtistDetailScreen(
                            uiState = ArtistDetailUiState.Content(
                                artistId = "applemusic:605800394",
                                artistName = "SZA",
                                heroCoverArtUrl = null,
                                albums = listOf(
                                    ArtistAlbum("1", "BOY IN RED - Single", null, 2026, 1, ReleaseType.Single, isExplicit = true),
                                    ArtistAlbum("2", "girl, get up. - Single", null, 2025, 1, ReleaseType.Single, isExplicit = true),
                                    ArtistAlbum("3", "SOS Deluxe: LANA", null, 2024, 42, ReleaseType.Album, isExplicit = true),
                                    ArtistAlbum("4", "SOS", null, 2022, 23, ReleaseType.Album, isExplicit = true),
                                    ArtistAlbum("5", "Ctrl", null, 2017, 14, ReleaseType.Album, isExplicit = true),
                                    ArtistAlbum("6", "Z", null, 2014, 10, ReleaseType.EP, isExplicit = true),
                                ),
                                listening = ArtistListeningSummary(
                                    playCount = 12,
                                    mostPlayed = listOf(
                                        ArtistPlayedSong("s1", "Saturn", "Saturn", null, 186, 7),
                                        ArtistPlayedSong("s2", "Good Days", "Good Days", null, 279, 5),
                                    ),
                                ),
                            ),
                            onBackClick = {},
                            onAlbumClick = {},
                            onRetry = {},
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        Goldens.saveRender(bitmap, File(dir, "artist-header-$frame-light-zh.png"), "ArtistHeaderRing/$frame-light-zh")
    }
}
