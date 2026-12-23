package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberFavoriteSymbolPainter
import com.gpo.yoin.ui.detail.TrackMenuQuickAction
import com.gpo.yoin.ui.detail.TrackMenuRecord
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.detail.TrackMenuSheetBody
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.EntityRow
import com.gpo.yoin.ui.library.LibraryEntityMenuBody
import com.gpo.yoin.ui.memories.MemoryEntityType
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
 * Review renders of a Home card's menus (YOI-163; not a check: skipped unless YOIN_RENDER_OUT names a folder): a
 * Jump Back In album, a memory and a lyric card, drawn in place over a scrim. A phone each, a tablet side by side
 * and a landscape phone, light and dark, EN and 中文. Files: `<YOIN_RENDER_OUT>/home-menu-<menu>-<frame>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*HomeCardMenuRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeCardMenuRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun albumPhoneLightZh() = phone("album-phone-light-zh") { AlbumMenu() }

    @Config(qualifiers = "en-rUS-w412dp-h915dp-night-xxhdpi")
    @Test fun albumPhoneDarkEn() = phone("album-phone-dark-en") { AlbumMenu() }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun memoryPhoneLightZh() = phone("memory-phone-light-zh") { MemoryMenu() }

    @Config(qualifiers = "en-rUS-w412dp-h915dp-night-xxhdpi")
    @Test fun memoryPhoneDarkEn() = phone("memory-phone-dark-en") { MemoryMenu() }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun lyricPhoneLightZh() = phone("lyric-phone-light-zh") { LyricMenu() }

    @Config(qualifiers = "en-rUS-w412dp-h915dp-night-xxhdpi")
    @Test fun lyricPhoneDarkEn() = phone("lyric-phone-dark-en") { LyricMenu() }

    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-notnight-xhdpi")
    @Test fun tabletLightEn() = tablet("all-tablet-light-en")

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-night-xhdpi")
    @Test fun tabletDarkZh() = tablet("all-tablet-dark-zh")

    /** Shorter than the menu: it scrolls. */
    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-night-xxhdpi")
    @Test fun memoryLandscapeDarkZh() = render("memory-landscape-dark-zh", 915, 412) {
        Box(Modifier.padding(horizontal = 137.dp).padding(top = 24.dp)) { Sheet { MemoryMenu() } }
    }

    private fun phone(name: String, menu: @Composable () -> Unit) = render(name, 412, 915) { Sheet(menu) }

    private fun tablet(name: String) = render(name, 1280, 800) {
        Row(
            Modifier.padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f)) { Sheet { AlbumMenu() } }
            Box(Modifier.weight(1f)) { Sheet { MemoryMenu() } }
            Box(Modifier.weight(1f)) { Sheet { LyricMenu() } }
        }
    }

    private fun render(name: String, width: Int, height: Int, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                            .background(Color.Black.copy(alpha = 0.32f)),
                        contentAlignment = Alignment.BottomCenter,
                    ) { content() }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "home-menu-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Sheet(content: @Composable () -> Unit) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(Modifier.padding(top = 36.dp)) { content() }
        }
    }

    private val rows = HomeCardMenuRows { it() }

    @Composable
    private fun EntityMenu(card: HomeWidgetCard) {
        val menu = card.cardMenu() as HomeCardMenu.Entity
        LibraryEntityMenuBody(
            target = menu.target,
            title = card.title,
            subtitle = card.subtitle,
            // The item's own rows as LibraryEntityMenuSheet lists them for a Spotify album.
            rows = rows.goToAlbum(menu.goToAlbum) {} + listOf(
                EntityRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) {},
                EntityRow(stringResource(R.string.track_menu_share), YoinSymbols.Share) {},
                EntityRow(stringResource(R.string.detail_menu_open_spotify), YoinSymbols.Launch) {},
            ),
            lastRows = rows.hide(menu.hides) { _, _ -> },
            onRowClick = {},
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }

    private fun card(title: String, artist: String, target: HomeWidgetTarget) = HomeWidgetCard(
        stableId = "grid",
        entityType = MemoryEntityType.ALBUM,
        title = title,
        subtitle = artist,
        coverArtUrl = null,
        target = target,
    )

    @Composable
    private fun AlbumMenu() = EntityMenu(card("Blue Rev", "Alvvays", HomeWidgetTarget.AlbumDetail("spotify:g1")))

    @Composable
    private fun MemoryMenu() =
        EntityMenu(card("Melodrama", "Lorde", HomeWidgetTarget.MemoryFocus(1L, MediaId.spotify("m1"))))

    @Composable
    private fun LyricMenu() {
        val lyric = HomeLyricHighlight(
            songId = MediaId.spotify("l1"),
            title = "Pharmacist",
            artist = "Alvvays",
            album = "Blue Rev",
            albumId = MediaId.spotify("g1"),
            coverKey = null,
            durationMs = 200_000L,
            text = "I know you're back, I saw your sister at the pharmacy",
            startMs = 12_000L,
            kind = LyricHighlightSelector.Bucket.HEAVY,
        )
        TrackMenuSheetBody(
            track = lyric.asTrack(),
            coverUrl = null,
            firstRows = rows.lyric(lyric, onShare = {}, onAnother = {}),
            record = TrackMenuRecord(
                songId = "spotify:l1",
                notes = 4,
                about = 2,
                rating = 8.6f,
                onRatingCommit = {},
                onOpenScrapbook = {},
            ),
            quickActions = listOf(
                TrackMenuQuickAction(
                    stringResource(R.string.detail_menu_add_to_queue),
                    { rememberVectorPainter(YoinSymbols.Queue) },
                    keepsOpen = true,
                ) {},
                TrackMenuQuickAction(
                    stringResource(R.string.track_menu_favorite),
                    { rememberFavoriteSymbolPainter(favorite = false) },
                    keepsOpen = true,
                ) {},
                TrackMenuQuickAction(
                    stringResource(R.string.track_menu_share),
                    { rememberVectorPainter(YoinSymbols.Share) },
                    keepsOpen = false,
                ) {},
            ),
            groups = listOf(
                listOf(
                    TrackMenuRow(stringResource(R.string.detail_menu_add_to_playlist), YoinSymbols.Playlist) {},
                    TrackMenuRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) {},
                ),
                listOf(
                    TrackMenuRow(stringResource(R.string.track_menu_go_to_album), YoinSymbols.Album) {},
                    TrackMenuRow(stringResource(R.string.track_menu_go_to_artist), YoinSymbols.Artist) {},
                    TrackMenuRow(stringResource(R.string.detail_menu_open_spotify), YoinSymbols.Launch) {},
                ),
            ),
            onRowClick = {},
            bottomPadding = 16.dp,
        )
    }
}
