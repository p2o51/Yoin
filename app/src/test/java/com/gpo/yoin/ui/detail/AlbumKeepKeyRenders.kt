package com.gpo.yoin.ui.detail

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.ui.desktop.LocalDesktopShell
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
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
 * YOI-253 review renders of the album page's score and the key beside it (not a check: skipped unless YOIN_RENDER_OUT
 * names a folder), in each layout that draws them. Files: `<YOIN_RENDER_OUT>/<frame>-<size>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AlbumKeepKeyRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumKeepKeyRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var shown by mutableStateOf<Pair<String, AlbumDetailUiState.Content>?>(null)

    @Config(qualifiers = "zh-rCN-w427dp-h952dp-notnight-xxhdpi")
    @Test fun phone() = render("phone", 427, 952, dark = false)

    @Config(qualifiers = "zh-rCN-w427dp-h952dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone-dark", 427, 952, dark = true)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLandscape() = render("tablet-landscape", 1280, 800, dark = false)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletPortrait() = render("tablet-portrait", 800, 1280, dark = false)

    @Config(qualifiers = "zh-rCN-w420dp-h640dp-notnight-xxhdpi")
    @Test fun shortPortrait() = render("short", 420, 640, dark = false)

    @Config(qualifiers = "zh-rCN-w844dp-h390dp-notnight-xxhdpi")
    @Test fun phoneLandscape() = render("phone-landscape", 844, 390, dark = false)

    @Config(qualifiers = "zh-rCN-w1100dp-h800dp-notnight-xhdpi")
    @Test fun desktopShell() = render("desktop-shell", 1100, 800, dark = false, desktop = true)

    private fun render(size: String, width: Int, height: Int, dark: Boolean, desktop: Boolean = false) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val cover = AlbumShareEntryRenders.coverFile(File(context.cacheDir, "album-keep-covers").apply { mkdirs() })
        // Native graphics looks up its java.nio classes on first use: make that the test thread, not a loader's.
        Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).run {
            copyPixelsToBuffer(java.nio.ByteBuffer.allocate(64))
            compress(Bitmap.CompressFormat.PNG, 100, java.io.ByteArrayOutputStream())
        }
        rule.setContent {
            YoinTheme {
                MaterialTheme(colorScheme = ExpressiveColorSchemeFactory.fromSeed(AlbumShareEntryRenders.CoverSeed, isDark = dark)) {
                    ProvidePreviewWindow(widthDp = width, heightDp = height) {
                        val (name, content) = shown ?: return@ProvidePreviewWindow
                        if (name == MarkSizes) {
                            MarkSizesFrame(content)
                            return@ProvidePreviewWindow
                        }
                        CompositionLocalProvider(LocalDesktopShell provides desktop) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                key(name) { Page(content, height) }
                            }
                        }
                    }
                }
            }
        }
        for ((name, content) in frames(cover)) {
            rule.runOnIdle { shown = name to content }
            settle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "$name-$size.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Composable
    private fun Page(content: AlbumDetailUiState.Content, height: Int) = AlbumDetailScreen(
        uiState = content,
        onBackClick = {},
        onSongClick = {},
        onToggleStar = {},
        onRetry = {},
        modifier = Modifier.padding(top = if (height < 480) 0.dp else 28.dp),
    )

    /** The unrated mould at page 2's two sizes (on the cover), page 1's and the sheet's. */
    @Composable
    private fun MarkSizesFrame(content: AlbumDetailUiState.Content) {
        Row(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (size in listOf(64.dp, 72.dp)) {
                AlbumScoreMark(content.emblemSpec(), content.coverArtUrl, size, onCover = true)
            }
            for (size in listOf(AlbumPageEmblemSize, 120.dp)) {
                AlbumScoreMark(content.emblemSpec(), content.coverArtUrl, size, onCover = false)
            }
        }
    }

    private fun settle() {
        repeat(10) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(4_000)
        rule.waitForIdle()
    }

    private fun frames(cover: String): List<Pair<String, AlbumDetailUiState.Content>> {
        val rated = AlbumShareEntryRenders.album(cover).copy(lastPlayedAt = System.currentTimeMillis() - 3_600_000L)
        val average = rated.copy(userRating = null, userReview = "", userReviewAt = null)
        val unrated = average.copy(averageTrackRating = null, ratedTrackCount = 0, ratedSongIds = emptySet())
        return listOf(
            "unrated-not-saved" to unrated.copy(libraryRow = AlbumLibraryRow.Save),
            "unrated-saving" to unrated.copy(libraryRow = AlbumLibraryRow.Saving),
            "unrated-saved" to unrated.copy(libraryRow = AlbumLibraryRow.Remove),
            "average-saved" to average.copy(libraryRow = AlbumLibraryRow.InLibrary),
            "rated-comment-saved" to rated.copy(libraryRow = AlbumLibraryRow.Remove),
            "navidrome" to unrated.copy(albumFavorite = false),
            "navidrome-favorite" to unrated.copy(albumFavorite = true),
            "navidrome-comment" to rated.copy(albumFavorite = true),
            MarkSizes to unrated,
            "no-key" to unrated.copy(albumId = "plex:1"),
        )
    }

    private companion object {
        const val MarkSizes = "mark-sizes"
    }
}
