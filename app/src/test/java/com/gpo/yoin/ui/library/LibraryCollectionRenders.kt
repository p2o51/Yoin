package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Library's collection (not a check: skipped unless YOIN_RENDER_OUT names a folder): All,
 * Playlists, Artists, Albums and Songs as grid and as list, on a phone (412dp) and a tablet in portrait
 * (800dp), light and dark, into `<YOIN_RENDER_OUT>/library-<frame>-<theme>-<view>-<layout>.png`; and the
 * motion's in-between frames (`library-motion-*`): a filter switch All → Playlists and the grid → list switch,
 * a few frames each.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibraryCollectionRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryCollectionRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("LibraryCollection")

    private var tab by mutableStateOf(LibraryTab.All)
    private var layout by mutableStateOf(LibraryLayout.Grid)

    @Category(GoldenTest::class)
    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = renderViews("phone", "light", 412, 915)

    @Config(qualifiers = "w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = renderViews("phone", "dark", 412, 915)

    @Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = renderViews("tablet", "light", 800, 1280)

    @Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = renderViews("tablet", "dark", 800, 1280)

    @Config(qualifiers = "w412dp-h915dp-night-xxhdpi")
    @Test fun phoneMotionDark() = renderMotion("phone", "dark", 412, 915)

    @Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletMotionLight() = renderMotion("tablet", "light", 800, 1280)

    private fun renderViews(frame: String, theme: String, width: Int, height: Int) {
        val dir = setUp() ?: return
        setLibrary(width, height)
        for (view in Views) {
            for (shown in LibraryLayout.entries) {
                tab = view
                layout = shown
                settle()
                capture(dir, "library-$frame-$theme-${view.name.lowercase()}-${shown.name.lowercase()}")
            }
        }
    }

    private fun renderMotion(frame: String, theme: String, width: Int, height: Int) {
        val dir = setUp() ?: return
        setLibrary(width, height)
        settle()
        rule.mainClock.autoAdvance = false
        // All → Playlists: the non-playlists fade, the playlists glide up to the top.
        tab = LibraryTab.Playlists
        captureFrames(dir, "library-motion-$frame-$theme-filter-all-to-playlists")
        rule.mainClock.autoAdvance = true
        tab = LibraryTab.All
        settle()
        rule.mainClock.autoAdvance = false
        // Grid → list: each cover shrinks to its row's thumbnail on its way to the row.
        layout = LibraryLayout.List
        captureFrames(dir, "library-motion-$frame-$theme-grid-to-list")
        rule.mainClock.autoAdvance = true
        settle()
        rule.mainClock.autoAdvance = false
        // List → grid, Albums: and back.
        layout = LibraryLayout.Grid
        captureFrames(dir, "library-motion-$frame-$theme-list-to-grid")
        rule.mainClock.autoAdvance = true
    }

    private fun captureFrames(dir: File, name: String) {
        var elapsed = 0L
        for (at in MotionFramesMs) {
            rule.mainClock.advanceTimeBy(at - elapsed)
            elapsed = at
            capture(dir, "$name-${at.toString().padStart(3, '0')}ms")
        }
    }

    private fun setUp(): File? {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        covers = File(context.cacheDir, "library-render-covers").apply { mkdirs() }
        return dir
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

    private fun capture(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        // Goldens: the albums grid and list (the other kinds stay review only, to keep the goldens small).
        val golden = name.endsWith("-albums-grid") || name.endsWith("-albums-list")
        Goldens.saveRender(bitmap, File(dir, "$name.png"), "LibraryCollection/$name".takeIf { golden })
    }

    private fun setLibrary(width: Int, height: Int) {
        val artists = ArtistNames.mapIndexed { i, name ->
            Artist(MediaId.spotify("ar$i"), name, albumCount = (i * 3) % 7 + 1, coverArt = cover("ar$i", i, round = true))
        }
        val albums = AlbumNames.mapIndexed { i, (name, artist) ->
            Album(
                id = MediaId.spotify("al$i"),
                name = name,
                artist = artist,
                artistId = null,
                coverArt = cover("al$i", i + 3, round = false),
                songCount = 10,
                durationSec = null,
                year = 2024,
                genre = null,
                releaseType = when (i % 5) {
                    1 -> ReleaseType.Single
                    3 -> ReleaseType.EP
                    else -> ReleaseType.Album
                },
                contentRating = if (i % 4 == 2) ContentRating.Explicit else null,
            )
        }
        val playlists = PlaylistNames.mapIndexed { i, name ->
            Playlist(
                id = MediaId.spotify("pl$i"),
                name = name,
                owner = if (i % 3 == 0) "Spotify" else "gpo",
                coverArt = cover("pl$i", i + 7, round = false),
                songCount = 12 + i * 7,
                durationSec = (12 + i * 7) * 210,
                ownedByMe = i % 3 != 0,
            )
        }
        val songs = SongNames.mapIndexed { i, (title, artist) ->
            Track(
                id = MediaId.spotify("s$i"),
                title = title,
                artist = artist,
                artistId = null,
                album = AlbumNames[i % AlbumNames.size].first,
                albumId = null,
                coverArt = cover("al${i % AlbumNames.size}", i % AlbumNames.size + 3, round = false),
                durationSec = 150 + i * 17,
                trackNumber = null,
                year = null,
                genre = null,
                userRating = null,
            )
        }
        // Recents: the kinds mixed, as a listener's last opens would leave them.
        val all = buildList {
            val a = artists.iterator()
            val b = albums.iterator()
            val p = playlists.iterator()
            while (a.hasNext() || b.hasNext() || p.hasNext()) {
                if (a.hasNext()) add(LibraryItem.ArtistItem(a.next()))
                if (b.hasNext()) add(LibraryItem.AlbumItem(b.next()))
                if (p.hasNext()) add(LibraryItem.PlaylistItem(p.next()))
            }
        }
        val sorts = mapOf(
            LibraryTab.All to LibrarySort.Recents,
            LibraryTab.Playlists to LibrarySort.Recents,
            LibraryTab.Artists to LibrarySort.Recents,
            LibraryTab.Albums to LibrarySort.Recents,
        )
        val options = mapOf(
            LibraryTab.All to listOf(LibrarySort.Recents, LibrarySort.Alphabetical, LibrarySort.Creator),
            LibraryTab.Playlists to listOf(LibrarySort.Recents, LibrarySort.Alphabetical, LibrarySort.Creator),
            LibraryTab.Artists to listOf(LibrarySort.Recents, LibrarySort.Alphabetical),
            LibraryTab.Albums to listOf(LibrarySort.Recents, LibrarySort.Alphabetical, LibrarySort.Creator),
        )
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    LibraryContent(
                        uiState = LibraryUiState.Content(
                            selectedTab = tab,
                            artists = artists,
                            albums = albums,
                            songs = songs,
                            playlists = playlists,
                            favorites = null,
                            searchQuery = "",
                            searchResults = null,
                            isSearching = false,
                            availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                            allItems = all,
                            sorts = sorts,
                            sortOptions = options,
                            playlistsByYou = PlaylistsByYou(available = true),
                        ),
                        activeSongId = songs[1].id.toString(),
                        isPlaying = false,
                        onTabSelected = { tab = it },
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
                        onLibraryLayoutChange = { layout = it },
                    )
                }
            }
        }
    }

    private lateinit var covers: File

    /** A made-up cover: a two-hue gradient with a soft disc, or a portrait-ish radial glow for an artist. */
    private fun cover(name: String, seed: Int, round: Boolean): CoverRef {
        val file = File(covers, "$name.png")
        if (!file.exists()) {
            val size = 300
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val hue = (seed * 47f) % 360f
            val a = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
            val b = android.graphics.Color.HSVToColor(floatArrayOf((hue + 50f) % 360f, 0.7f, 0.45f))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), a, b, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            val c = android.graphics.Color.HSVToColor(floatArrayOf((hue + 180f) % 360f, 0.35f, 0.95f))
            paint.shader = if (round) {
                RadialGradient(size * 0.5f, size * 0.42f, size * 0.32f, c, android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
            } else {
                RadialGradient(size * 0.68f, size * 0.32f, size * 0.26f, c, android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return CoverRef.Url(Uri.fromFile(file).toString())
    }

    private companion object {
        val Views = listOf(LibraryTab.All, LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs)
        val MotionFramesMs = listOf(16L, 64L, 128L, 192L, 288L, 480L)

        val ArtistNames = listOf(
            "(G)I-DLE", "ADÉLA", "Aimer", "Alice Phoebe Lou", "Alice Longyu Gao", "Alan Walker", "Aests",
            "Adrianne Lenker", "Remi Wolf", "Ezra Collective", "Muse", "IVE", "Hannah Jadagu", "SZA",
        )
        val AlbumNames = listOf(
            "Ajala (Single Edit)" to "Ezra Collective", "Big Ideas" to "Remi Wolf", "Absolution" to "Muse",
            "After LIKE" to "IVE", "Describe" to "Hannah Jadagu", "SOS" to "SZA", "Bright Future" to "Adrianne Lenker",
            "Glow On" to "Turnstile", "Mercurial World" to "Magdalena Bay", "Blue Rev" to "Alvvays",
            "Preacher's Daughter" to "Ethel Cain", "Cherry Blossom" to "Aimer",
        )
        val PlaylistNames = listOf(
            "Let It Roll", "早安，中野", "Endless Natsu", "お気に入りの曲", "My playlist #54", "久久爱听～2024全記録",
            "游戏电台 1", "Cotton", "Late night drive", "Run club",
        )
        val SongNames = listOf(
            "Ajala" to "Ezra Collective", "Liquor Store" to "Remi Wolf", "Starlight" to "Muse",
            "After LIKE" to "IVE", "Say It Now" to "Hannah Jadagu", "Kill Bill" to "SZA", "Sadness as a Gift" to "Adrianne Lenker",
            "Mystery" to "Turnstile", "Image" to "Magdalena Bay", "Pharmacist" to "Alvvays", "American Teenager" to "Ethel Cain",
            "Brave Shine" to "Aimer", "Fading" to "Alice Phoebe Lou", "Rollercoaster" to "Alice Longyu Gao",
            "Faded" to "Alan Walker", "Hourglass" to "(G)I-DLE", "Supernova" to "ADÉLA", "Snooze" to "SZA",
        )
    }
}
