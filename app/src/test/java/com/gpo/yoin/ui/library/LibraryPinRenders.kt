package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Library's pins (YOI-162; not a check: skipped unless YOIN_RENDER_OUT names a folder), light and
 * dark: All, Playlists and Blends with pins as grid and list, the menu's 置顶 and 取消置顶, and an album on its
 * way to the top and back, into `<YOIN_RENDER_OUT>/pin-<what>-<frame>-<theme>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibraryPinRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryPinRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File

    private var tab by mutableStateOf(LibraryTab.All)
    private var layout by mutableStateOf(LibraryLayout.Grid)
    private var pins by mutableStateOf(Pinned)
    private var page by mutableStateOf(Page.Library)

    private enum class Page { Library, Menus }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280)

    @Config(qualifiers = "en-rUS-w1280dp-h800dp-night-xhdpi")
    @Test fun landscapeDark() = render("landscape", "dark", 1280, 800)

    private fun render(frame: String, theme: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
        covers = File(context.cacheDir, "pin-render-covers").apply { mkdirs() }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        when (page) {
                            Page.Library -> Library()
                            Page.Menus -> Menus()
                        }
                    }
                }
            }
        }
        fun shot(what: String) = rule.onRoot().captureToImage().asAndroidBitmap().let { bitmap ->
            File(dir, "pin-$what-$frame-$theme.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        for (view in listOf(LibraryTab.All, LibraryTab.Playlists, LibraryTab.Blends)) {
            for (shown in LibraryLayout.entries) {
                tab = view
                layout = shown
                settle()
                shot("${view.name.lowercase()}-${shown.name.lowercase()}")
            }
        }
        // 夜航, the seventh, to the end of the pins, and back.
        tab = LibraryTab.All
        layout = LibraryLayout.Grid
        settle()
        for ((what, then) in listOf("motion-pin" to LibraryPins(Pinned.keys + "album:spotify:al2"), "motion-unpin" to Pinned)) {
            rule.mainClock.autoAdvance = false
            pins = then
            var elapsed = 0L
            for (at in listOf(48L, 128L, 240L, 600L)) {
                rule.mainClock.advanceTimeBy(at - elapsed)
                elapsed = at
                shot("$what-${at.toString().padStart(3, '0')}ms")
            }
            rule.mainClock.autoAdvance = true
            settle()
        }
        page = Page.Menus
        settle()
        shot("menu")
    }

    private fun settle() {
        // Covers come off the image loader's own threads: give them a few rounds.
        repeat(8) {
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    @Composable
    private fun Library() {
        val playlists = listOf("Late Night Drive", "雨天通勤", "Slow Swim", "白天听的", "周日早晨").mapIndexed { i, name ->
            Playlist(MediaId.spotify("pl$i"), name, "Dana", cover("pl$i", i + 7), 12 + i * 7, 2_400 + i * 900, ownedByMe = true)
        }
        val blends = listOf("周日早晨", "通勤混一混").mapIndexed { i, title -> blend(i, title) }
        val playlistItems = listOf(
            LibraryItem.PlaylistItem(playlists[0]), LibraryItem.PlaylistItem(playlists[1]), LibraryItem.BlendItem(blends[0]),
            LibraryItem.PlaylistItem(playlists[2]), LibraryItem.PlaylistItem(playlists[3]), LibraryItem.BlendItem(blends[1]),
            LibraryItem.PlaylistItem(playlists[4]),
        )
        // As Spotify (no counts) and a server (counts) give them.
        val artists = listOf("Kiri Ono" to null, "林间" to null, "Sora Hayama" to 4).mapIndexed { i, (name, count) ->
            Artist(MediaId.spotify("ar$i"), name, albumCount = count, coverArt = cover("ar$i", i + 2))
        }
        val albums = listOf("午後のソーダ" to "Sora Hayama", "Low Tide Static" to "Kiri Ono", "夜航" to "林间", "Paper Lanterns" to "Ada Vale")
            .mapIndexed { i, (name, artist) ->
                Album(
                    MediaId.spotify("al$i"), name, artist, null, cover("al$i", i * 2 + 1), 10, null, 2024, null,
                    releaseType = if (i == 0) ReleaseType.EP else ReleaseType.Album,
                )
            }
        val all = listOf(
            LibraryItem.AlbumItem(albums[0]), LibraryItem.PlaylistItem(playlists[1]), LibraryItem.ArtistItem(artists[1]),
            LibraryItem.AlbumItem(albums[1]), LibraryItem.AlbumItem(albums[2]), LibraryItem.PlaylistItem(playlists[0]),
            LibraryItem.ArtistItem(artists[0]), LibraryItem.PlaylistItem(playlists[2]), LibraryItem.AlbumItem(albums[3]),
            LibraryItem.ArtistItem(artists[2]), LibraryItem.PlaylistItem(playlists[3]), LibraryItem.PlaylistItem(playlists[4]),
            LibraryItem.BlendItem(blends[0]), LibraryItem.BlendItem(blends[1]),
        )
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = tab,
                artists = artists,
                albums = albums,
                songs = emptyList(),
                playlists = playlists,
                playlistItems = pins.first(playlistItems, LibraryItem::key),
                blends = pins.first(blends) { LibraryPinKey.blend(it.id) },
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                allItems = pins.first(all, LibraryItem::key),
                sorts = LibraryTab.entries.associateWith { LibrarySort.Recents },
                sortOptions = LibraryTab.entries.associateWith { listOf(LibrarySort.Recents, LibrarySort.Alphabetical) },
                pins = pins,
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
            libraryLayout = layout,
            onLibraryLayoutChange = {},
            blend = slot(),
        )
    }

    private fun slot() = LibraryBlendSlot(chip = LibraryBlendChip(selected = tab == LibraryTab.Blends) {})

    private fun blend(i: Int, title: String) = BlendSummary(
        id = "b$i",
        title = title,
        blockCount = 3,
        trackCount = 8 - i * 3,
        coverRefs = (0 until 4).map { BlendCoverRef(MediaId.PROVIDER_SUBSONIC, null, cover("b$i$it", i * 5 + it)) },
        providers = setOf(MediaId.PROVIDER_SUBSONIC),
        createdAt = 0L,
        updatedAt = 0L,
        lastRefreshedAt = 0L,
    )


    /** An album not pinned, then a pinned Blend: the sheet's content as it stands over the page. */
    @Composable
    private fun Menus() {
        Column(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val album = Album(MediaId.spotify("al0"), "午後のソーダ", "Sora Hayama", null, cover("al0", 1), 6, null, 2024, null)
            val blend = blend(1, "通勤混一混")
            val pinLabel = stringResource(R.string.library_menu_pin)
            val unpinLabel = stringResource(R.string.library_menu_unpin)
            val store = LibraryPinStore.InMemory().apply { setPinned("p", LibraryPinKey.blend(blend.id), true) }
            val albumTarget = LibraryEntityMenuTarget.AlbumTarget(album, (album.coverArt as CoverRef.Url).url)
            val albumRows = listOf(
                EntityRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) {},
                EntityRow(stringResource(R.string.track_menu_share), YoinSymbols.Share) {},
                EntityRow(stringResource(R.string.detail_menu_open_spotify), YoinSymbols.Launch) {},
            )
            val blendRows = listOf(
                EntityRow(stringResource(R.string.blend_menu_rename), YoinSymbols.Edit) {},
                EntityRow(stringResource(R.string.blend_menu_delete), YoinSymbols.Delete) {},
            )
            for ((target, rest) in listOf(albumTarget to albumRows, LibraryEntityMenuTarget.BlendTarget(blend, slot()) to blendRows)) {
                Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Box(Modifier.padding(top = 24.dp, bottom = 16.dp)) {
                        LibraryEntityMenuBody(
                            target = target,
                            title = if (target === albumTarget) album.name else blend.title,
                            subtitle = if (target === albumTarget) {
                                album.artist
                            } else {
                                pluralStringResource(R.plurals.blend_track_count, blend.trackCount, blend.trackCount)
                            },
                            rows = listOf(libraryPinRow(store, "p", target.pinKey, pinLabel, unpinLabel).row) + rest,
                            onRowClick = {},
                        )
                    }
                }
            }
        }
    }

    /** A made-up cover: a two-hue gradient. */
    private fun cover(name: String, seed: Int): CoverRef {
        val file = File(covers, "$name.png")
        if (!file.exists()) {
            val size = 240
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val hue = (seed * 47f) % 360f
            val a = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
            val b = android.graphics.Color.HSVToColor(floatArrayOf((hue + 50f) % 360f, 0.7f, 0.45f))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), a, b, Shader.TileMode.CLAMP)
            Canvas(bitmap).drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return CoverRef.Url(Uri.fromFile(file).toString())
    }

    private companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        val OneDecoder = Dispatchers.IO.limitedParallelism(1)

        val Pinned = LibraryPins(listOf("playlist:spotify:pl0", LibraryPinKey.blend("b1"), "artist:spotify:ar0", "artist:spotify:ar2"))
    }
}
