package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.AddPanelButton
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.newname.NewNameKind
import com.gpo.yoin.ui.newname.NewNamePanel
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
 * Review renders of YOI-162 (not a check: skipped unless YOIN_RENDER_OUT names a folder), Chinese, into
 * `<YOIN_RENDER_OUT>/<scene>-<frame>-<theme>.png`: Blends among everything (全部), among the playlists (播放列表) and
 * on their own (拼配, also empty), as grid and list; the 新建 sheet on both kinds; the switch between them frame by
 * frame; a Blend's long-press menu. Phone, tablet and both landscapes.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibraryBlendRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryBlendRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File
    private var scene by mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)
    private var kind by mutableStateOf(NewNameKind.Playlist)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = everything("phone-light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = everything("phone-dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = wide("tablet-light", 800, 1280)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night-xhdpi")
    @Test fun tabletLandscapeDark() = wide("tablet-landscape-dark", 1280, 800)

    @Config(qualifiers = "zh-rCN-w915dp-h412dp-land-notnight-xxhdpi")
    @Test fun phoneLandscapeLight() = wide("phone-landscape-light", 915, 412)

    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun english() {
        shot("playlists-list-phone-en", 412, 915) { Library(LibraryTab.Playlists, LibraryLayout.List) }
        shot("sheet-blend-phone-en", 412, 915) { Sheet(NewNameKind.Blend) }
    }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun switchFrames() {
        shot("switch-0-phone-light", 412, 915) { Sheet(kind) }
        rule.mainClock.autoAdvance = false
        kind = NewNameKind.Blend
        listOf(48L, 80L, 96L, 160L).forEachIndexed { i, step ->
            rule.mainClock.advanceTimeBy(step)
            save("switch-${i + 1}-phone-light")
        }
        rule.mainClock.autoAdvance = true
    }

    private fun everything(frame: String, width: Int, height: Int) {
        for (tab in listOf(LibraryTab.All, LibraryTab.Playlists, LibraryTab.Blends)) {
            for (layout in LibraryLayout.entries) {
                shot("${tab.name.lowercase()}-${layout.name.lowercase()}-$frame", width, height) { Library(tab, layout) }
            }
        }
        shot("blends-empty-$frame", width, height) { Library(LibraryTab.Blends, LibraryLayout.Grid, blends = emptyList()) }
        shot("menu-$frame", width, height) { Menu() }
        shot("sheet-playlist-$frame", width, height) { Sheet(NewNameKind.Playlist) }
        shot("sheet-blend-$frame", width, height) { Sheet(NewNameKind.Blend) }
        shot("sheet-blend-named-$frame", width, height) { Sheet(NewNameKind.Blend, name = "深夜通勤") }
    }

    private fun wide(frame: String, width: Int, height: Int) {
        shot("all-grid-$frame", width, height) { Library(LibraryTab.All, LibraryLayout.Grid) }
        shot("playlists-list-$frame", width, height) { Library(LibraryTab.Playlists, LibraryLayout.List) }
        shot("blends-grid-$frame", width, height) { Library(LibraryTab.Blends, LibraryLayout.Grid) }
        shot("sheet-blend-$frame", width, height) { Sheet(NewNameKind.Blend) }
    }

    private fun shot(name: String, width: Int, height: Int, content: @Composable () -> Unit) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val first = scene == null
        if (first) {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
            SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
            covers = File(context.cacheDir, "library-blend-covers").apply { mkdirs() }
        }
        scene = name to content
        if (first) {
            rule.setContent {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = width, heightDp = height) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            scene?.let { (shown, body) -> key(shown) { body() } }
                        }
                    }
                }
            }
        }
        // Covers come off the image loader's own threads: give them a few rounds.
        repeat(8) {
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        save(name)
    }

    private fun save(name: String) {
        val page = rule.onRoot().captureToImage().asAndroidBitmap()
        // A sheet is a dialog window of its own: its view drawn over the page (Robolectric doesn't compose them).
        val decor = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
        val shown = if (decor == null) page else page.copy(Bitmap.Config.ARGB_8888, true).also { decor.draw(Canvas(it)) }
        File(out, "$name.png").outputStream().use { shown.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Sheet(shown: NewNameKind, name: String = "") {
        Library(LibraryTab.Playlists, LibraryLayout.List)
        AddPanelHost {
            Box(Modifier.fillMaxSize().padding(16.dp), Alignment.BottomEnd) {
                AddPanelButton(open = true, label = "新建", onClick = {}) {
                    NewNamePanel(
                        state = it,
                        kind = shown,
                        choices = NewNameKind.entries,
                        onKindChange = {},
                        onDismiss = {},
                        onCreate = { _, _ -> },
                        initialName = name,
                    )
                }
            }
        }
    }

    @Composable
    private fun Menu() {
        val target = LibraryEntityMenuTarget.BlendTarget(blends()[0], slot(LibraryTab.All))
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow), Alignment.BottomCenter) {
            LibraryEntityMenuBody(
                target = target,
                title = target.blend.title,
                subtitle = "5 首歌曲",
                rows = listOf(EntityRow("重命名", YoinSymbols.Edit) {}, EntityRow("删除", YoinSymbols.Delete) {}),
                onRowClick = {},
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
    }

    private fun slot(tab: LibraryTab) = LibraryBlendSlot(chip = LibraryBlendChip(selected = tab == LibraryTab.Blends) {})

    private fun blends() = listOf(
        blend("b1", "通勤混一混", songs = 5, covers = 4, seed = 2),
        blend("b2", "周日早晨", songs = 8, covers = 2, seed = 9),
        blend("b3", "还没放歌", songs = 0, covers = 0, seed = 0),
    )

    private fun blend(id: String, title: String, songs: Int, covers: Int, seed: Int) = BlendSummary(
        id = id,
        title = title,
        blockCount = covers,
        trackCount = songs,
        coverRefs = (0 until covers).map { BlendCoverRef(MediaId.PROVIDER_SUBSONIC, null, cover("$id$it", seed + it * 2)) },
        providers = setOf(MediaId.PROVIDER_SUBSONIC),
        createdAt = 0L,
        updatedAt = 0L,
        lastRefreshedAt = 0L,
    )

    @Composable
    private fun Library(tab: LibraryTab, layout: LibraryLayout, blends: List<BlendSummary> = blends()) {
        val playlists = PlaylistNames.mapIndexed { i, name ->
            Playlist(
                id = MediaId.subsonic("pl$i"),
                name = name,
                owner = "Dana",
                coverArt = cover("pl$i", i + 7),
                songCount = 12 + i * 7,
                durationSec = (12 + i * 7) * 210,
                ownedByMe = true,
            )
        }
        val albums = AlbumNames.mapIndexed { i, (name, artist) ->
            Album(
                id = MediaId.subsonic("al$i"),
                name = name,
                artist = artist,
                artistId = null,
                coverArt = cover("al$i", i + 3),
                songCount = 10,
                durationSec = null,
                year = 2024,
                genre = null,
                releaseType = if (i == 0) ReleaseType.EP else ReleaseType.Album,
            )
        }
        val artists = ArtistNames.mapIndexed { i, name ->
            Artist(MediaId.subsonic("ar$i"), name, albumCount = i + 1, coverArt = cover("ar$i", i + 5))
        }
        val listItems = buildList {
            playlists.forEachIndexed { i, playlist ->
                add(LibraryItem.PlaylistItem(playlist))
                blends.getOrNull(i)?.let { add(LibraryItem.BlendItem(it)) }
            }
        }
        val all = listItems.take(2) + artists.take(1).map(LibraryItem::ArtistItem) + albums.map(LibraryItem::AlbumItem) +
            listItems.drop(2) + artists.drop(1).map(LibraryItem::ArtistItem)
        val orders = listOf(LibrarySort.Recents, LibrarySort.Alphabetical)
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = tab,
                artists = artists,
                albums = albums,
                songs = emptyList(),
                playlists = playlists,
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                allItems = all,
                playlistItems = listItems,
                blends = blends,
                sorts = listOf(LibraryTab.All, LibraryTab.Playlists, LibraryTab.Blends).associateWith { LibrarySort.Recents },
                sortOptions = listOf(LibraryTab.All, LibraryTab.Playlists, LibraryTab.Blends).associateWith { orders },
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
            inbox = LibraryInboxSlot(chip = LibraryInboxChip(selected = false, full = false, onSelectedChange = {}, onFullClick = {})) {},
            blend = slot(tab),
        )
    }

    /** A made-up cover: a two-hue gradient with a soft disc. */
    private fun cover(name: String, seed: Int): CoverRef {
        val file = File(covers, "$name.png")
        if (!file.exists()) {
            val size = 300
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val hue = (seed * 47f) % 360f
            val a = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
            val b = android.graphics.Color.HSVToColor(floatArrayOf((hue + 50f) % 360f, 0.7f, 0.45f))
            val c = android.graphics.Color.HSVToColor(floatArrayOf((hue + 180f) % 360f, 0.35f, 0.95f))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), a, b, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            paint.shader = RadialGradient(
                size * 0.68f, size * 0.32f, size * 0.26f, c, android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return CoverRef.Url(Uri.fromFile(file).toString())
    }

    private companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        val OneDecoder = Dispatchers.IO.limitedParallelism(1)

        val PlaylistNames = listOf("Late Night Drive", "雨天通勤", "Slow Swim", "白天听的", "Run club", "お気に入りの曲")
        val AlbumNames = listOf("午後のソーダ" to "Sora Hayama", "夜航" to "林间", "Low Tide Static" to "Kiri Ono", "Glow On" to "Turnstile")
        val ArtistNames = listOf("Kiri Ono", "林间")
    }
}
