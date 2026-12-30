package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LibraryMembership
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
 * Review renders of an Apple Music album page with its ▾ menu open, in the library row's three states (YOI-237; not a
 * check: skipped unless YOIN_RENDER_OUT names a folder). Phone and tablet, light and dark, EN and 中文. Files:
 * `<YOIN_RENDER_OUT>/album-library-<state>-<frame>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AlbumLibraryRowRenders'`
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumLibraryRowRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var row by mutableStateOf(AlbumLibraryRow.Save)

    @Config(qualifiers = "en-rUS-w393dp-h852dp-notnight-xhdpi")
    @Test fun phoneLight() = render("phone-light-en", 393, 852, "More play options")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xhdpi")
    @Test fun phoneDark() = render("phone-dark-zh", 393, 852, "更多播放选项")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet-light-zh", 800, 1280, "更多播放选项")

    @Config(qualifiers = "en-rUS-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet-dark-en", 800, 1280, "More play options")

    private fun render(frame: String, width: Int, height: Int, chevron: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize()) {
                        AlbumDetailScreen(
                            uiState = content(row),
                            onBackClick = {},
                            onSongClick = {},
                            onToggleStar = {},
                            onRetry = {},
                            menu = DetailMenu(
                                onPlayNext = {},
                                onAddToQueue = {},
                                library = row,
                                onToggleLibrary = {},
                                openInLabel = stringResource(R.string.detail_menu_open_apple_music),
                                onOpenIn = {},
                                onAddToInbox = {},
                            ),
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(4_000)
        rule.onNodeWithContentDescription(chevron).performClick()
        for (state in listOf(AlbumLibraryRow.Save, AlbumLibraryRow.Saving, AlbumLibraryRow.InLibrary)) {
            rule.runOnIdle { row = state }
            rule.mainClock.advanceTimeBy(2_000)
            rule.waitForIdle()
            // The whole screen: the menu is a window of its own.
            captureScreenRoboImage(
                File(dir, "album-library-${state.name.lowercase()}-$frame.png").path,
                RoborazziOptions(taskType = RoborazziTaskType.Record),
            )
        }
    }

    private fun content(row: AlbumLibraryRow) = AlbumDetailUiState.Content(
        albumId = "applemusic:1440857781",
        albumName = "Blue Rev",
        artistName = "Alvvays",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2022,
        songCount = 14,
        totalDuration = 38 * 60 + 40,
        songs = listOf("Pharmacist", "Easy On Your Own?", "After the Earthquake", "Tom Verlaine", "Pressed", "Many Mirrors")
            .mapIndexed { index, title ->
                AlbumSong(
                    id = "applemusic:${index + 1}",
                    title = title,
                    artist = "Alvvays",
                    trackNumber = index + 1,
                    duration = 190 + index * 7,
                    isStarred = false,
                    // One song was there before: the album still offers to be saved.
                    libraryMembership = if (row == AlbumLibraryRow.InLibrary || index == 1) {
                        LibraryMembership.Added
                    } else {
                        LibraryMembership.NotAdded
                    },
                )
            },
        libraryRow = row,
    )
}
