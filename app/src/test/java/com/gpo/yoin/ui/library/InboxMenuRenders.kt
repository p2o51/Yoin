package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.detail.DetailMenu
import com.gpo.yoin.ui.detail.DetailMenuRows
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.detail.TrackMenuSheetBody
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
 * Review renders of 加入收件箱 in the menus (YOI-63; not a check: skipped unless YOIN_RENDER_OUT names a folder): a
 * song's long-press sheet, an album's and an artist's long-press sheet in Library, and the album page's ▾ menu, side
 * by side over a scrim. Phone and tablet, light and dark, EN and 中文. Files: `<YOIN_RENDER_OUT>/inbox-menu-<frame>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxMenuRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxMenuRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLightEn() = render("phone-light-en", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDarkZh() = render("phone-dark-zh", 412, 915)

    @Config(qualifiers = "en-rUS-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDarkEn() = render("tablet-dark-en", 800, 1280)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLightZh() = render("tablet-light-zh", 800, 1280)

    private fun render(frame: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
                        if (width >= 600) {
                            Row(
                                Modifier.fillMaxSize().padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    PageMenu()
                                    EntitySheet(artist = true)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    EntitySheet(artist = false)
                                    SongSheet()
                                }
                            }
                        } else {
                            Column(
                                Modifier.fillMaxSize().padding(top = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
                            ) {
                                PageMenu()
                                EntitySheet(artist = false)
                                SongSheet()
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "inbox-menu-$frame.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun SheetFrame(content: @Composable () -> Unit) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
        ) {
            Box(Modifier.padding(top = 24.dp, bottom = 16.dp)) { content() }
        }
    }

    /** The album page's ▾ (the Play split button's menu). */
    @Composable
    private fun PageMenu() {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.padding(horizontal = 16.dp).width(260.dp),
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                DetailMenuRows(
                    DetailMenu(
                        onPlayNext = {},
                        onAddToQueue = {},
                        onAddToPlaylist = {},
                        openInLabel = stringResource(R.string.detail_menu_open_spotify),
                        onOpenIn = {},
                        onAddToInbox = {},
                    ),
                    dismissMenu = {},
                )
            }
        }
    }

    @Composable
    private fun EntitySheet(artist: Boolean) {
        SheetFrame {
            val target = if (artist) {
                LibraryEntityMenuTarget.ArtistTarget(Artist(MediaId.spotify("ar"), "Alvvays", 4, null), null)
            } else {
                LibraryEntityMenuTarget.AlbumTarget(
                    Album(MediaId.spotify("al"), "Blue Rev", "Alvvays", null, null, 14, null, 2022, null),
                    null,
                )
            }
            LibraryEntityMenuBody(
                target = target,
                title = if (artist) "Alvvays" else "Blue Rev",
                subtitle = if (artist) stringResource(R.string.library_kind_artist) else "Alvvays",
                rows = listOf(
                    EntityRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) {},
                    EntityRow(stringResource(R.string.track_menu_share), YoinSymbols.Share) {},
                    EntityRow(stringResource(R.string.detail_menu_open_spotify), YoinSymbols.Launch) {},
                ),
                onRowClick = {},
            )
        }
    }

    @Composable
    private fun SongSheet() {
        SheetFrame {
            TrackMenuSheetBody(
                track = testTrack(id = MediaId.spotify("t"), title = "Pharmacist", artist = "Alvvays"),
                coverUrl = null,
                groups = listOf(
                    listOf(
                        TrackMenuRow(stringResource(R.string.detail_menu_add_to_playlist), YoinSymbols.Playlist) {},
                        TrackMenuRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) {},
                    ),
                    listOf(TrackMenuRow(stringResource(R.string.track_menu_go_to_album), YoinSymbols.Album) {}),
                ),
                onRowClick = {},
                bottomPadding = 0.dp,
            )
        }
    }
}
