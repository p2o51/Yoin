package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Starred
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.ui.inbox.InboxInspection
import com.gpo.yoin.ui.inbox.InboxPane
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.inbox.InboxUiState
import com.gpo.yoin.ui.component.rememberSwipePillStates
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
 * Review renders of Library's tab row (YOI-92; not a check: skipped unless YOIN_RENDER_OUT names a folder): the
 * Inbox, All, Playlists, Albums (and Albums narrowed to Singles & EPs), Songs and Favorites, the chip on growing into
 * its split pill, on a phone (393dp) and a tablet in portrait (800dp), light and dark, in 中文, into
 * `<YOIN_RENDER_OUT>/library-tabs-<frame>-<theme>-<view>.png`; and Playlists → Albums a few frames at a time
 * (`library-tabs-motion-*`).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibraryTabRowRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryTabRowRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private enum class View { Inbox, All, Playlists, Albums, AlbumsSingles, Songs, Favorites }

    private var view by mutableStateOf(View.All)

    /** A motion run keeps one page across the switch, so the row animates instead of starting over. */
    private var motion = false

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 393, 852)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 393, 852)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet", "dark", 800, 1280)

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xxhdpi")
    @Test fun phoneMotionLight() = renderMotion("phone", "light", 393, 852)

    /** Playlists → Albums, a few frames: Playlists' pill folds back to a chip, Albums' grows. */
    private fun renderMotion(frame: String, theme: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        motion = true
        setUp(width, height)
        view = View.Playlists
        settle()
        rule.mainClock.autoAdvance = false
        view = View.Albums
        var elapsed = 0L
        for (at in MotionFramesMs) {
            rule.mainClock.advanceTimeBy(at - elapsed)
            elapsed = at
            capture(dir, "library-tabs-motion-$frame-$theme-${at.toString().padStart(3, '0')}ms")
        }
        rule.mainClock.autoAdvance = true
    }

    private fun render(frame: String, theme: String, width: Int, height: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        setUp(width, height)
        for (shownView in View.entries) {
            view = shownView
            settle()
            capture(dir, "library-tabs-$frame-$theme-${shownView.name.lowercase()}")
        }
    }

    private fun setUp(width: Int, height: Int) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        InboxInspection.still = true
        val covers = File(context.cacheDir, "yoi92-render-covers").apply { mkdirs() }
        val cover: (String, Int) -> String = { name, seed -> InboxRenders.coverFile(covers, name, seed) }
        val data = Data(cover)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    key(if (motion) Unit else view) { Page(data, cover) }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Page(data: Data, cover: (String, Int) -> String) {
        val inboxOn = view == View.Inbox
        val tab = when (view) {
            View.Inbox, View.All -> LibraryTab.All
            View.Playlists -> LibraryTab.Playlists
            View.Albums, View.AlbumsSingles -> LibraryTab.Albums
            View.Songs -> LibraryTab.Songs
            View.Favorites -> LibraryTab.Favorites
        }
        val kindFilter = remember {
            mutableStateOf(if (view == View.AlbumsSingles) ReleaseKindFilter.SinglesAndEps else ReleaseKindFilter.All)
        }
        // The Inbox's entries, a shared playlist among them: its pill offers each kind it holds.
        val inboxState = remember {
            val rows = InboxRenders.rows(cover)
            InboxUiState(rows.take(3) + rows[3].copy(kind = InboxKind.Playlist, title = "City Pop Essentials", artist = "Spotify") + rows.drop(4), loaded = true)
        }
        var inboxKind by remember { mutableStateOf<InboxKind?>(null) }
        val inboxKinds = inboxKindsOffered(inboxState.rows.map { it.kind })
        CompositionLocalProvider(LocalLibraryKindFilter provides kindFilter) {
            LibraryContent(
                uiState = LibraryUiState.Content(
                    selectedTab = tab,
                    artists = data.artists,
                    albums = data.albums,
                    songs = data.songs,
                    playlists = data.playlists,
                    favorites = data.favorites,
                    searchQuery = "",
                    searchResults = null,
                    isSearching = false,
                    availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs, LibraryTab.Favorites),
                    allItems = data.all,
                    sorts = Sorts,
                    sortOptions = SortOptions,
                    playlistsByYou = PlaylistsByYou(available = true),
                    // Navidrome's Songs: a random sample, with its reshuffle.
                    canReshuffleSongs = true,
                ),
                activeSongId = data.songs[1].id.toString(),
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
                libraryLayout = LibraryLayout.Grid,
                inbox = LibraryInboxSlot(
                    chip = LibraryInboxChip(
                        selected = inboxOn,
                        full = false,
                        onSelectedChange = {},
                        onFullClick = {},
                        parts = inboxTabParts(inboxKinds, inboxKind) { inboxKind = it },
                    ),
                ) { modifier ->
                    InboxPane(
                        state = inboxState,
                        onAddToLibrary = { _, _ -> },
                        onResearch = { _, _ -> },
                        onAddClick = {},
                        onCapacityClick = {},
                        modifier = modifier,
                        now = InboxRenders.NOW,
                        gridState = remember { LazyStaggeredGridState() },
                        swipeStates = rememberSwipePillStates(),
                        kindFilter = inboxKind,
                    )
                },
            )
        }
    }

    private fun settle() {
        // Covers come off the image loader's own threads: give them a few rounds.
        repeat(8) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(50)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    private fun capture(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The collection the renders show: LibraryCollectionRenders' made-up shelf, a little shorter. */
    private class Data(private val cover: (String, Int) -> String) {
        private fun ref(name: String, seed: Int) = CoverRef.Url(Uri.parse(cover(name, seed)).toString())

        val artists = ArtistNames.mapIndexed { i, name -> Artist(MediaId.spotify("ar$i"), name, albumCount = i % 5 + 1, coverArt = ref("ar$i", i)) }
        val albums = AlbumNames.mapIndexed { i, (name, artist) ->
            Album(
                id = MediaId.spotify("al$i"),
                name = name,
                artist = artist,
                artistId = null,
                coverArt = ref("al$i", i + 3),
                songCount = 10,
                durationSec = null,
                year = 2024,
                genre = null,
                releaseType = when (i % 5) {
                    1 -> ReleaseType.Single
                    3 -> ReleaseType.EP
                    else -> ReleaseType.Album
                },
            )
        }
        val playlists = PlaylistNames.mapIndexed { i, name ->
            Playlist(
                id = MediaId.spotify("pl$i"),
                name = name,
                owner = if (i % 3 == 0) "Spotify" else "gpo",
                coverArt = ref("pl$i", i + 7),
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
                coverArt = ref("al${i % AlbumNames.size}", i % AlbumNames.size + 3),
                durationSec = 150 + i * 17,
                trackNumber = null,
                year = null,
                genre = null,
                userRating = null,
            )
        }
        val favorites = Starred(tracks = songs.take(5), albums = albums.take(3), artists = artists.take(3))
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
    }

    private companion object {
        val MotionFramesMs = listOf(16L, 64L, 128L, 192L, 288L, 480L)
        val Sorts = mapOf(
            LibraryTab.All to LibrarySort.Recents,
            LibraryTab.Playlists to LibrarySort.Recents,
            LibraryTab.Artists to LibrarySort.Recents,
            LibraryTab.Albums to LibrarySort.Recents,
        )
        val SortOptions = mapOf(
            LibraryTab.All to listOf(LibrarySort.Recents, LibrarySort.Alphabetical, LibrarySort.Creator),
            LibraryTab.Playlists to listOf(LibrarySort.Recents, LibrarySort.Alphabetical, LibrarySort.Creator),
            LibraryTab.Artists to listOf(LibrarySort.Recents, LibrarySort.Alphabetical),
            LibraryTab.Albums to listOf(LibrarySort.Recents, LibrarySort.Alphabetical, LibrarySort.Creator),
        )
        val ArtistNames = listOf("Aimer", "Remi Wolf", "Muse", "IVE", "Hannah Jadagu", "SZA", "Adrianne Lenker", "Alvvays")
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
            "Ajala" to "Ezra Collective", "Liquor Store" to "Remi Wolf", "Starlight" to "Muse", "After LIKE" to "IVE",
            "Say It Now" to "Hannah Jadagu", "Kill Bill" to "SZA", "Sadness as a Gift" to "Adrianne Lenker",
            "Mystery" to "Turnstile", "Image" to "Magdalena Bay", "Pharmacist" to "Alvvays", "American Teenager" to "Ethel Cain",
            "Brave Shine" to "Aimer", "Fading" to "Alice Phoebe Lou", "Faded" to "Alan Walker",
        )
    }
}
