package com.gpo.yoin.ui.inbox.proto

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryInboxChip
import com.gpo.yoin.ui.library.LibraryInboxSlot
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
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
 * YOI-97 Inbox redesign prototype renders (fake data, nothing wired). Not a check and not a golden: skipped unless
 * YOIN_RENDER_OUT names a folder, and outside the GoldenTest category, so CI's goldens never see it.
 * Three layouts inside the real Library page (A pinboard, B scrapbook, C calm grid) and an opened screenshot.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxProtoRenders' -Pyoin.desktop=false`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxProtoRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var screen by mutableStateOf(Screen.A)

    enum class Screen(val file: String) { A("a-pinboard"), B("b-scrapbook"), C("c-grid"), Detail("detail") }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280)

    private fun render(frame: String, theme: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val covers = File(context.cacheDir, "inbox-proto-covers").apply { mkdirs() }
        ProtoCovers.cover = { name, seed -> InboxRenders.coverFile(covers, name, seed) }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    key(screen) { Content(screen) }
                }
            }
        }
        for (shown in Screen.entries) {
            screen = shown
            settle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "inbox-proto-${shown.file}-$frame-$theme.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Composable
    private fun Content(shown: Screen) {
        when (shown) {
            Screen.A -> Library { PinboardPane(it) }
            Screen.B -> Library { ScrapbookPane(it) }
            Screen.C -> Library { CalmGridPane(it) }
            Screen.Detail -> ShotDetail()
        }
    }

    /** The real Library page with the Inbox chip on; the Inbox's own pane swapped for the prototype's. */
    @Composable
    private fun Library(pane: @Composable (Modifier) -> Unit) {
        Box(Modifier.fillMaxSize()) {
            LibraryContent(
                uiState = LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    artists = emptyList(),
                    albums = listOf(Album(MediaId.spotify("a"), "Blue Rev", "Alvvays", null, CoverRef.Url(ProtoCovers.cover("al9", 12)), 14, null, 2022, null)),
                    songs = emptyList(),
                    playlists = emptyList(),
                    favorites = null,
                    searchQuery = "",
                    searchResults = null,
                    isSearching = false,
                    availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                ),
                onTabSelected = {},
                onSearchQueryChanged = {},
                onClearSearch = {},
                onNavigateToSettings = {},
                onArtistClick = {},
                onAlbumClick = {},
                onPlaylistClick = {},
                onSongClick = {},
                onRetry = {},
                coverArtUrlBuilder = null,
                inbox = LibraryInboxSlot(
                    chip = LibraryInboxChip(selected = true, full = false, onSelectedChange = {}, onFullClick = {}),
                ) { modifier -> pane(modifier) },
            )
        }
    }

    private fun settle() {
        repeat(10) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }
}
