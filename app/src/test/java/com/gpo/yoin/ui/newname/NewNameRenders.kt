package com.gpo.yoin.ui.newname

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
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
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.blend.BlendCoverResolver
import com.gpo.yoin.ui.blend.BlendListContent
import com.gpo.yoin.ui.blend.BlendListUiState
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.detail.PlaylistSong
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryItem
import com.gpo.yoin.ui.library.LibraryLayout
import com.gpo.yoin.ui.library.LibrarySort
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.nowplaying.PickerLikedKind
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
import com.gpo.yoin.ui.nowplaying.PlaylistPickerRow
import com.gpo.yoin.ui.nowplaying.PlaylistPickerSheet
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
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
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of YOI-146's naming sheet and the letter cover every playlist without artwork wears (not a check:
 * skipped unless YOIN_RENDER_OUT names a folder), Chinese, light and dark, into `<YOIN_RENDER_OUT>/<frame>-<theme>.png`:
 * the 新建 Blend sheet (empty and named) over the Blend list, the Blend list with a new Blend's letter card,
 * Library's playlists as grid and list with some covers missing (phone and tablet), a coverless playlist's page
 * header (phone and tablet), and 加入播放列表 with coverless rows.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*NewNameRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewNameRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun blendSheetLight() = blendSheet("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun blendSheetDark() = blendSheet("dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun blendListLight() = shot("blend-list-phone", "light", 412, 915) { BlendList(withNew = true) }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun blendListDark() = shot("blend-list-phone", "dark", 412, 915) { BlendList(withNew = true) }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun libraryPhoneLight() = library("phone", "light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun libraryPhoneDark() = library("phone", "dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun libraryTabletLight() = library("tablet", "light", 800, 1280)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun libraryTabletDark() = library("tablet", "dark", 800, 1280)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun headerPhoneLight() = shot("playlist-header-phone", "light", 412, 915) { Header() }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun headerPhoneDark() = shot("playlist-header-phone", "dark", 412, 915) { Header() }

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun headerTabletLight() = shot("playlist-header-tablet-landscape", "light", 1280, 800) { Header() }

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night-xhdpi")
    @Test fun headerTabletDark() = shot("playlist-header-tablet-landscape", "dark", 1280, 800) { Header() }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun pickerLight() = shot("picker-phone", "light", 412, 915) { Picker() }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun pickerDark() = shot("picker-phone", "dark", 412, 915) { Picker() }

    private fun blendSheet(theme: String) {
        shot("blend-sheet-empty-phone", theme, 412, 915) {
            BlendList(withNew = false)
            NewNameSheet(kind = NewNameKind.Blend, onDismiss = {}, onCreate = {})
        }
        shot("blend-sheet-named-phone", theme, 412, 915) {
            BlendList(withNew = false)
            NewNameSheet(kind = NewNameKind.Blend, onDismiss = {}, onCreate = {}, initialName = "深夜通勤")
        }
    }

    private fun library(frame: String, theme: String, width: Int, height: Int) {
        for (layout in LibraryLayout.entries) {
            shot("library-playlists-$frame-${layout.name.lowercase()}", theme, width, height) { Library(layout) }
        }
    }

    private var scene by mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)

    private fun shot(frame: String, theme: String, width: Int, height: Int, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val first = scene == null
        if (first) {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
            covers = File(context.cacheDir, "newname-render-covers").apply { mkdirs() }
        }
        scene = frame to content
        if (first) {
            rule.setContent {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = width, heightDp = height) {
                        // The Blend list draws no page of its own (Library's does): the theme's background under it.
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            scene?.let { (name, shown) -> key(name) { shown() } }
                        }
                    }
                }
            }
        }
        settle()
        val page = rule.onRoot().captureToImage().asAndroidBitmap()
        save(overDialog(page), File(dir, "$frame-$theme.png"))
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

    /** A sheet is a dialog window of its own: its view drawn over the page (Robolectric doesn't compose them). */
    private fun overDialog(main: Bitmap): Bitmap {
        val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } ?: return main
        val decor = dialog.window?.decorView ?: return main
        val shot = main.copy(Bitmap.Config.ARGB_8888, true)
        decor.draw(Canvas(shot))
        return shot
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun BlendList(withNew: Boolean) {
        val blends = buildList {
            if (withNew) add(blend("b0", "深夜通勤", covered = false))
            add(blend("b1", "Late night mix", covered = true))
            add(blend("b2", "周末", covered = true))
        }
        BlendListContent(
            state = BlendListUiState.Ready(blends),
            coverResolver = BlendCoverResolver { _, ref, _ -> (ref as? CoverRef.Url)?.url },
            nowMs = 0L,
            onBlendClick = {},
            onCreateBlend = {},
            onRenameBlend = { _, _ -> },
            onDeleteBlend = { _, _ -> },
        )
    }

    private fun blend(id: String, title: String, covered: Boolean) = BlendSummary(
        id = id,
        title = title,
        blockCount = if (covered) 3 else 0,
        trackCount = if (covered) 31 else 0,
        coverRefs = if (covered) (0 until 4).map { BlendCoverRef(MediaId.PROVIDER_SUBSONIC, null, cover("$id$it", id.hashCode() + it * 3)) } else emptyList(),
        providers = if (covered) setOf(MediaId.PROVIDER_SUBSONIC) else emptySet(),
        createdAt = 0L,
        updatedAt = 0L,
        lastRefreshedAt = 0L,
    )

    @Composable
    private fun Library(layout: LibraryLayout) {
        val playlists = PlaylistNames.mapIndexed { i, name ->
            Playlist(
                id = MediaId.subsonic("pl$i"),
                name = name,
                owner = "gpo",
                // Every other playlist without a cover: a new one, or one the server makes no cover for.
                coverArt = if (i % 2 == 0) null else cover("pl$i", i + 7),
                songCount = 12 + i * 7,
                durationSec = (12 + i * 7) * 210,
                ownedByMe = true,
            )
        }
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = LibraryTab.Playlists,
                artists = emptyList(),
                albums = emptyList(),
                songs = emptyList(),
                playlists = playlists,
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                allItems = playlists.map { LibraryItem.PlaylistItem(it) },
                sorts = mapOf(LibraryTab.Playlists to LibrarySort.Recents),
                sortOptions = mapOf(LibraryTab.Playlists to listOf(LibrarySort.Recents, LibrarySort.Alphabetical)),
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
        )
    }

    @Composable
    private fun Header() {
        val songs = SongNames.mapIndexed { i, (title, artist) ->
            PlaylistSong(
                id = "s$i",
                title = title,
                artist = artist,
                album = "",
                duration = 180 + i * 13,
                coverArtUrl = (cover("s$i", i + 2) as CoverRef.Url).url,
                rowKey = "r$i",
            )
        }
        PlaylistDetailScreen(
            uiState = PlaylistDetailUiState.Content(
                playlistId = "p1",
                playlistName = "夜里慢慢听",
                owner = "gpo",
                comment = null,
                isPublic = false,
                songCount = songs.size,
                totalDuration = songs.sumOf { it.duration ?: 0 },
                coverArtUrl = null,
                songs = songs,
                canWrite = true,
            ),
            onBackClick = {},
            onPlayAllClick = {},
            onSongClick = {},
            onRetry = {},
        )
    }

    @Composable
    private fun Picker() {
        val rows = listOf(
            PlaylistPickerRow("s:1", MediaId.subsonic("p1"), "Late drives", 27, (cover("pk1", 4) as CoverRef.Url).url, 0L, 0, false),
            PlaylistPickerRow("s:2", MediaId.subsonic("p2"), "玉山公园", 6, null, 0L, 1, false),
            PlaylistPickerRow("s:3", MediaId.subsonic("p3"), "Road Trip", 18, null, 0L, 2, false),
            PlaylistPickerRow("s:4", MediaId.subsonic("p4"), "Rainy Sunday", 41, (cover("pk4", 9) as CoverRef.Url).url, 0L, 3, false),
        )
        PlaylistPickerSheet(
            state = PlaylistPickerUiState(
                targets = listOf(MediaId.subsonic("t")),
                songTitle = "blade bird",
                songArtist = "Oklou",
                likedKind = PickerLikedKind.Favorites,
                rows = rows.associateBy { it.key },
                order = rows.map { it.key },
                list = PlaylistPickerUiState.ListState.Ready,
                picks = PlaylistPicks(holding = mapOf("s:2" to true), likedInitial = false),
                canCreate = true,
            ),
            actions = PlaylistPickerActions(
                onToggle = {},
                onToggleLiked = {},
                onNewPlaylist = {},
                onUnstageNew = {},
                onQuery = {},
                onSort = {},
                onDismiss = {},
            ),
        )
    }

    /** A made-up cover: a two-hue gradient. */
    private fun cover(name: String, seed: Int): CoverRef {
        val file = File(covers, "$name.png")
        if (!file.exists()) {
            val size = 240
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val hue = ((seed * 47f) % 360f + 360f) % 360f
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

        val PlaylistNames = listOf(
            "夜里慢慢听", "Let It Roll", "早安，中野", "Endless Natsu", "お気に入りの曲", "My playlist #54",
            "Cotton", "游戏电台 1", "Run club", "Late night drive",
        )
        val SongNames = listOf(
            "Ajala" to "Ezra Collective", "Liquor Store" to "Remi Wolf", "Say It Now" to "Hannah Jadagu",
            "Kill Bill" to "SZA", "Image" to "Magdalena Bay", "Pharmacist" to "Alvvays", "Brave Shine" to "Aimer",
        )
    }
}
