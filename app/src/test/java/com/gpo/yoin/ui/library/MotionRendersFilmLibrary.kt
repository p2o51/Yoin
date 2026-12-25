package com.gpo.yoin.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.detail.PlaylistSong
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the Library's and the playlist page's motion, as frame sequences (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder): `<YOIN_RENDER_OUT>/<spot>/<spot>-NN.png`, every second frame until settled,
 * 00 being the rest before. The pull-ups also show the finger's own frames.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersFilmLibrary'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w393dp-h852dp-notnight-hdpi")
class MotionRendersFilmLibrary {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionFilmLibrary")

    // ── the playlist page's pull-up ─────────────────────────────────────────────────────────────────────

    @Test
    fun pullUpThrow() {
        playlist(songs = 24)
        val shots = Shots("pullup-throw")
        shots.save()
        drag(shots, y = 700f, steps = List(8) { -26f })
        shots.untilSettled()
    }

    @Test
    fun pullDownThrow() {
        playlist(songs = 24)
        drag(null, y = 700f, steps = List(8) { -40f })
        frames(80)
        val shots = Shots("pulldown-throw")
        shots.save()
        drag(shots, y = 300f, steps = List(8) { 34f })
        shots.untilSettled()
    }

    /** The finger takes the list all the way down to the cover, lets go there, and throws it up again. */
    @Test
    fun pullDownByHand() {
        playlist(songs = 24)
        drag(null, y = 700f, steps = List(8) { -40f })
        frames(80)
        val shots = Shots("pulldown-by-hand")
        shots.save()
        drag(shots, y = 300f, steps = List(20) { 40f })
        shots.untilSettled()
        drag(shots, y = 1_000f, steps = List(8) { -40f })
        shots.untilSettled()
    }

    /** Let go slowly before half way: it goes back to the cover. */
    @Test
    fun pullUpLetGo() {
        playlist(songs = 24)
        val shots = Shots("pullup-let-go")
        shots.save()
        drag(shots, y = 700f, steps = List(8) { -26f } + List(6) { -1f })
        shots.untilSettled()
    }

    /** The album page: the same bands behind its cover, between the two blocks. */
    @Test
    fun albumPullUpLetGo() {
        covers()
        val content = AlbumDetailUiState.Content(
            albumId = "subsonic:al",
            albumName = "Bright Future",
            artistName = "Artist",
            artistId = null,
            coverArtId = null,
            coverArtUrl = cover(3, round = false),
            year = 2024,
            songCount = 14,
            totalDuration = 2_800,
            songs = List(14) { i -> AlbumSong("subsonic:t$i", SongTitles[i % SongTitles.size], "Artist", i + 1, 200, isStarred = false) },
        )
        show(393, 852) {
            AlbumDetailScreen(uiState = content, onBackClick = {}, onSongClick = {}, onToggleStar = {}, onRetry = {})
        }
        val shots = Shots("album-pullup-let-go")
        shots.save()
        drag(shots, y = 700f, steps = List(8) { -26f } + List(6) { -1f })
        shots.untilSettled()
    }

    /** Thrown up, caught three frames later and thrown back down. */
    @Test
    fun pullUpInterrupted() {
        playlist(songs = 24)
        val shots = Shots("pullup-interrupted")
        shots.save()
        drag(shots, y = 700f, steps = List(8) { -26f })
        repeat(2) { shots.next() }
        drag(shots, y = 500f, steps = List(6) { 30f })
        shots.untilSettled()
    }

    /** A landscape phone with a short playlist: its length and owner also close the list. */
    @Test
    @Config(qualifiers = "en-rUS-w852dp-h393dp-notnight-hdpi")
    fun pullUpLandscape() {
        playlist(songs = 3, width = 852, height = 393)
        val shots = Shots("pullup-landscape")
        shots.save()
        drag(shots, y = 400f, steps = List(8) { -12f })
        shots.untilSettled()
    }

    // ── the Library ─────────────────────────────────────────────────────────────────────────────────────

    private var tab by mutableStateOf(LibraryTab.All)
    private var layout by mutableStateOf(LibraryLayout.Grid)

    @Test
    fun gridToList() = library("grid-to-list") { layout = LibraryLayout.List }

    @Test
    fun listToGrid() {
        layout = LibraryLayout.List
        library("list-to-grid") { layout = LibraryLayout.Grid }
    }

    @Test
    fun gridToListInterrupted() = library(
        "grid-to-list-interrupted",
        interrupt = { layout = LibraryLayout.Grid },
    ) { layout = LibraryLayout.List }

    @Test
    fun filterAllToAlbums() = library("filter-all-to-albums") { tab = LibraryTab.Albums }

    @Test
    fun filterAlbumsToPlaylists() {
        tab = LibraryTab.Albums
        library("filter-albums-to-playlists") { tab = LibraryTab.Playlists }
    }

    @Test
    fun filterPlaylistsToAll() {
        tab = LibraryTab.Playlists
        library("filter-playlists-to-all") { tab = LibraryTab.All }
    }

    private fun library(spot: String, interrupt: (() -> Unit)? = null, change: () -> Unit) {
        covers()
        val artists = listOf("Aimer", "Remi Wolf", "The Long-Winded Orchestra of the North", "Muse", "SZA").mapIndexed { i, name ->
            Artist(MediaId.subsonic("ar$i"), name, albumCount = i + 1, coverArt = CoverRef.Url(cover(i, round = true)))
        }
        val albums = listOf(
            "Absolution", "Songs for the Quiet Hours Between Trains", "SOS", "Bright Future", "Preacher's Daughter", "Glow On",
        ).mapIndexed { i, name ->
            Album(
                id = MediaId.subsonic("al$i"),
                name = name,
                artist = "Artist $i",
                artistId = null,
                coverArt = CoverRef.Url(cover(i + 5, round = false)),
                songCount = 10,
                durationSec = null,
                year = 2024,
                genre = null,
            )
        }
        val playlists = listOf("Late night drive", "Everything I kept from last summer", "Run club", "Cotton").mapIndexed { i, name ->
            Playlist(MediaId.subsonic("pl$i"), name, "gpo", CoverRef.Url(cover(i + 11, round = false)), 12 + i, 3_000)
        }
        val all = (0 until 6).flatMap { i ->
            listOfNotNull(
                artists.getOrNull(i)?.let(LibraryItem::ArtistItem),
                albums.getOrNull(i)?.let(LibraryItem::AlbumItem),
                playlists.getOrNull(i)?.let(LibraryItem::PlaylistItem),
            )
        }
        show(393, 852) {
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
                ),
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
        val shots = Shots(spot)
        shots.save()
        change()
        if (interrupt != null) {
            repeat(4) { shots.next() }
            interrupt()
        }
        shots.untilSettled()
    }

    private fun playlist(songs: Int, width: Int = 393, height: Int = 852) {
        covers()
        val content = PlaylistDetailUiState.Content(
            playlistId = "subsonic:pl",
            playlistName = "Late night drive",
            owner = "gpo",
            comment = null,
            isPublic = null,
            songCount = songs,
            totalDuration = songs * 200,
            coverArtUrl = cover(3, round = false),
            songs = List(songs) { i ->
                PlaylistSong(
                    id = "subsonic:s$i",
                    title = SongTitles[i % SongTitles.size],
                    artist = "Artist ${i % 5}",
                    album = "Album ${i % 4}",
                    duration = 180 + i,
                    coverArtUrl = cover(i % 6, round = false),
                    rowKey = "row-$i",
                )
            },
            sleeveCoverUrls = listOf(cover(1, round = false), cover(5, round = false)),
        )
        show(width, height) {
            PlaylistDetailScreen(
                uiState = content,
                onBackClick = {},
                onPlayAllClick = {},
                onSongClick = {},
                onRetry = {},
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    private fun show(width: Int, height: Int, content: @Composable () -> Unit) {
        // Stopped from the start: a scrolling title never comes to rest.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme(darkTheme = false) { ProvidePreviewWindow(widthDp = width, heightDp = height, content = content) }
        }
        // The covers and their colours come off other threads: a few rounds of real time for them.
        repeat(20) {
            frames(10)
            runBlocking { delay(40) }
        }
    }

    private fun frames(count: Int) = repeat(count) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
    }

    /** A finger down at the page's middle, [steps] px a frame, and up at the speed it had. */
    private fun drag(shots: Shots?, y: Float, steps: List<Float>) {
        // Past the touch slop first, which the page doesn't follow.
        val slop = if (steps.first() < 0f) -30f else 30f
        rule.onRoot().performTouchInput {
            down(Offset(centerX, y))
            moveBy(Offset(0f, slop))
        }
        steps.forEachIndexed { i, dy ->
            rule.onRoot().performTouchInput { moveBy(Offset(0f, dy)) }
            rule.waitForIdle()
            if (i % 2 == 1) shots?.save()
        }
        rule.onRoot().performTouchInput { up() }
    }

    /** Numbered frames of one spot, in a folder of its own. */
    private inner class Shots(private val spot: String) {
        private var index = 0
        private var last: Bitmap? = null
        private var still = 0

        fun save() {
            rule.waitForIdle()
            val bitmap = rule.rootBitmap()
            still = if (last?.sameAs(bitmap) == true) still + 1 else 0
            last = bitmap
            Goldens.saveRender(bitmap, File(out, "$spot/$spot-%02d.png".format(index++)), golden = null)
        }

        fun next() {
            frames(2)
            save()
        }

        fun untilSettled() {
            still = 0
            var shown = 0
            while (still < 2 && shown++ < MaxFrames) next()
        }
    }

    // ── covers ──────────────────────────────────────────────────────────────────────────────────────────

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun covers() {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        // Native graphics looks its buffer classes up on first use. On a cover's worker that can fail, which ends
        // the whole test process, so it happens here first.
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(ByteBuffer.allocate(4))
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
    }

    /** A made-up cover: two hues with a soft disc. */
    private fun cover(seed: Int, round: Boolean): String {
        val file = File(context.cacheDir, "motion-cover-$seed-$round.png")
        if (!file.exists()) {
            val side = 300f
            val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
            fun hue(at: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf((seed * 47f + at) % 360f, s, v))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val canvas = Canvas(bitmap)
            paint.shader = LinearGradient(0f, 0f, side, side, hue(0f, 0.55f, 0.85f), hue(50f, 0.7f, 0.45f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, side, side, paint)
            val x = if (round) 0.5f else 0.68f
            paint.shader = RadialGradient(
                side * x, side * 0.36f, side * 0.28f, hue(180f, 0.35f, 0.95f), android.graphics.Color.TRANSPARENT, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, side, side, paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return Uri.fromFile(file).toString()
    }

    private companion object {
        const val MaxFrames = 26

        val SongTitles = listOf(
            "Rising", "slide and escape", "no context", "Ain't for you", "VORTEX", "Ryogoku", "偏執病", "golden slumbers",
        )
    }
}
