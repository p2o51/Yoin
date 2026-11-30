package com.gpo.yoin.ui.detail

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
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
 * Review renders of an Apple Music artist's discography (not a check: skipped unless YOIN_RENDER_OUT names a
 * folder): SZA as the owner saw her on 11-27, with Apple's " - Single" names and explicit / clean twins, on the
 * tablet in landscape and on a phone, into `<YOIN_RENDER_OUT>/artist-discography-<frame>-<theme>-<lang>.png`.
 * The rows are what the view model lists ([explicitTwinsKept]); YOIN_RENDER_ALL_RELEASES=1 lists every release
 * the service sent instead (the page before the twins rule).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*ArtistDiscographyRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtistDiscographyRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight")
    @Test fun tabletLightZh() = render("tablet", "light", "zh", 1280, 800)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night")
    @Test fun tabletDarkZh() = render("tablet", "dark", "zh", 1280, 800)

    @Config(qualifiers = "w1280dp-h800dp-notnight")
    @Test fun tabletLightEn() = render("tablet", "light", "en", 1280, 800)

    @Config(qualifiers = "zh-rCN-w393dp-h1500dp-notnight")
    @Test fun phoneLightZh() = render("phone", "light", "zh", 393, 1500)

    private fun render(frame: String, theme: String, lang: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val releases = sza()
        val listed = if (System.getenv("YOIN_RENDER_ALL_RELEASES") == "1") {
            releases
        } else {
            releases.explicitTwinsKept().map(releases::get)
        }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    ArtistDetailScreen(
                        uiState = ArtistDetailUiState.Content(
                            artistId = "applemusic:605800394",
                            artistName = "SZA",
                            heroCoverArtUrl = null,
                            albums = listed.map { album ->
                                ArtistAlbum(
                                    id = album.id.toString(),
                                    name = album.name,
                                    coverArtUrl = null,
                                    year = album.year,
                                    songCount = album.songCount,
                                    releaseType = album.releaseType,
                                    isExplicit = album.isExplicit,
                                )
                            },
                            listening = ArtistListeningSummary(playCount = 0, mostPlayed = emptyList()),
                        ),
                        onBackClick = {},
                        onAlbumClick = {},
                        onRetry = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val phase = if (System.getenv("YOIN_RENDER_ALL_RELEASES") == "1") "-all" else ""
        File(dir, "artist-discography-$frame-$theme-$lang$phase.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** SZA's Apple Music releases (US catalogue, 2026-11-30) in the order the owner's page listed them. */
    private fun sza(): List<Album> {
        fun am(id: String, name: String, rating: ContentRating?, date: ReleaseDate, tracks: Int, kind: ReleaseType) = Album(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, id),
            name = name,
            artist = if (name.startsWith("girl")) "Doechii & SZA" else "SZA",
            artistId = null,
            coverArt = null,
            songCount = tracks,
            durationSec = null,
            year = date.year,
            genre = null,
            releaseType = kind,
            releaseDate = date,
            contentRating = rating,
        )
        return listOf(
            am("1", "girl, get up. - Single", ContentRating.Explicit, ReleaseDate(2025, 12, 30), 1, ReleaseType.Single),
            am("2", "PT Cruiser - Single", ContentRating.Explicit, ReleaseDate(2025, 10, 15), 1, ReleaseType.Single),
            am("3", "SOS Deluxe: LANA", ContentRating.Clean, ReleaseDate(2025, 2, 8), 42, ReleaseType.Album),
            am("4", "girl, get up. - Single", ContentRating.Clean, ReleaseDate(2025, 12, 29), 1, ReleaseType.Single),
            am("5", "SOS Deluxe: LANA", ContentRating.Explicit, ReleaseDate(2024, 12, 20), 38, ReleaseType.Album),
            am("5b", "SOS Deluxe: LANA", ContentRating.Explicit, ReleaseDate(2024, 12, 20), 42, ReleaseType.Album),
            am("6", "Saturn - Single", null, ReleaseDate(2024, 2, 22), 5, ReleaseType.Single),
            am("7", "SOS", ContentRating.Explicit, ReleaseDate(2022, 12, 9), 23, ReleaseType.Album),
            am("8", "SOS", ContentRating.Clean, ReleaseDate(2022, 12, 9), 23, ReleaseType.Album),
            am("9", "Shirt - Single", ContentRating.Explicit, ReleaseDate(2022, 10, 28), 1, ReleaseType.Single),
            am("10", "Shirt - Single", ContentRating.Clean, ReleaseDate(2022, 10, 28), 1, ReleaseType.Single),
            am("11", "Ctrl", ContentRating.Explicit, ReleaseDate(2017, 6, 9), 14, ReleaseType.Album),
            am("12", "Ctrl", ContentRating.Clean, ReleaseDate(2017, 6, 9), 14, ReleaseType.Album),
        )
    }
}
