package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxInspection
import com.gpo.yoin.ui.inbox.InboxPane
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.inbox.InboxUiState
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
 * Review renders of Library before its lists are in (YOI-234; not a check: skipped unless YOIN_RENDER_OUT names a
 * folder): the page while its lists load, the Inbox open meanwhile, and lists that couldn't be read. A phone (412dp)
 * and a tablet in landscape (1280dp), light and dark, in Chinese; the phone in English too.
 * Files: `<YOIN_RENDER_OUT>/library-<page>-<frame>-<theme>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibraryLoadingRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryLoadingRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var page by mutableStateOf(Page.Loading)

    private enum class Page { NoAccountYet, Loading, InboxWhileLoading, Failed, InboxWhileFailed }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun wideLight() = render("wide", "light", 1280, 800)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night-xhdpi")
    @Test fun wideDark() = render("wide", "dark", 1280, 800)

    @Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneEnglishLight() = render("phone-en", "light", 412, 915)

    private fun render(frame: String, theme: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        InboxInspection.still = true
        val covers = File(context.cacheDir, "library-loading-covers").apply { mkdirs() }
        val cover: (String, Int) -> String = { name, seed -> InboxRenders.coverFile(covers, name, seed) }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) { key(page) { Library(page, cover) } }
            }
        }
        for (shown in Page.entries) {
            page = shown
            repeat(10) {
                rule.mainClock.advanceTimeBy(500)
                rule.waitForIdle()
            }
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "library-${shown.name.lowercase()}-$frame-$theme.png").outputStream()
                .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** An Apple Music account as it is once its service is known, before any list. */
    private fun account(): LibraryUiState.Content {
        val features = ServiceFeatureCatalog.appleMusic
        val options = LibraryTab.entries.associateWith { librarySortOptions(it, features) }.filterValues { it.isNotEmpty() }
        return libraryBeforeLists("account").copy(
            accountReady = true,
            availableTabs = visibleLibraryTabs(features.capabilities, MediaId.PROVIDER_APPLE_MUSIC),
            canCreatePlaylists = true,
            sortOptions = options,
            sorts = options.mapValues { it.value.first() },
        )
    }

    @Composable
    private fun Library(shown: Page, cover: (String, Int) -> String) {
        LibraryContent(
            uiState = when (shown) {
                Page.NoAccountYet -> libraryBeforeLists("account")
                Page.Loading, Page.InboxWhileLoading -> account()
                Page.Failed, Page.InboxWhileFailed -> account().copy(
                    listsFailure = LibraryListsFailure(UiText.Res(R.string.library_error_load_library), "report"),
                )
            },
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
                chip = LibraryInboxChip(
                    selected = shown == Page.InboxWhileLoading || shown == Page.InboxWhileFailed,
                    full = false,
                    onSelectedChange = {},
                    onFullClick = {},
                ),
            ) { modifier ->
                InboxPane(
                    state = InboxUiState(InboxRenders.rows(cover), loaded = true),
                    onAddToLibrary = { _, _ -> },
                    onResearch = { _, _ -> },
                    onAddClick = {},
                    onCapacityClick = {},
                    modifier = modifier,
                    now = InboxRenders.NOW,
                )
            },
        )
    }
}
