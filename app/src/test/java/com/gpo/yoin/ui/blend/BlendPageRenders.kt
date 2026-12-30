package com.gpo.yoin.ui.blend

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.blend.BlendDetail
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.blend.BlendTrackItem
import com.gpo.yoin.data.blend.BlendUnavailableReason
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.golden.rootBitmap
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.component.YoinChromeGroup
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.DetailMiniPlayerState
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.detail.PlaylistSong
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibraryBlendChip
import com.gpo.yoin.ui.library.LibraryBlendSlot
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryItem
import com.gpo.yoin.ui.library.LibraryLayout
import com.gpo.yoin.ui.library.LibrarySort
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.navigation.DetailNav3Transitions
import com.gpo.yoin.ui.navigation.StackPage
import com.gpo.yoin.ui.navigation.YoinRoute
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.navigation.back.rememberDetailBackEnteringModifier
import com.gpo.yoin.ui.navigation.back.rememberShellBarChromeMorph
import com.gpo.yoin.ui.navigation.nav3SlideEdgeShadow
import com.gpo.yoin.ui.navigation.pane.DetailPaneDisplay
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * Review renders of the Blend page (YOI-235; not a check: skipped unless YOIN_RENDER_OUT names a folder), with the
 * playlist page beside it and its opening frame by frame. Songs, names and covers are made up.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*BlendPageRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xhdpi")
class BlendPageRenders {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File
    private var state by mutableStateOf<BlendDetailUiState>(BlendDetailUiState.Loading)
    private val resolver = BlendCoverResolver { _, ref, _ -> (ref as? CoverRef.Url)?.url }

    @Before
    fun onlyWhenAsked() {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
        covers = File(context.cacheDir, "blend-page-covers").apply { mkdirs() }
        rule.mainClock.autoAdvance = false
    }

    // ── phone ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun phoneLight() = phone("light")

    @Config(qualifiers = "en-rUS-w412dp-h915dp-night-xhdpi")
    @Test fun phoneDark() = phone("dark")

    @Test fun playlistLight() = playlistPhone("light")

    @Config(qualifiers = "en-rUS-w412dp-h915dp-night-xhdpi")
    @Test fun playlistDark() = playlistPhone("dark")

    private fun phone(theme: String) {
        state = blend()
        show { BlendPage() }
        save("blend-phone-$theme-1-open")
        pullUp()
        save("blend-phone-$theme-2-list")
        scroll(-520f)
        save("blend-phone-$theme-3-scrolled")
    }

    private fun playlistPhone(theme: String) {
        show { PlaylistPage() }
        save("playlist-phone-$theme-1-open")
        pullUp()
        save("playlist-phone-$theme-2-list")
        scroll(-520f)
        save("playlist-phone-$theme-3-scrolled")
    }

    // ── what else the page can be ───────────────────────────────────────────────────────────────────────

    /** The skipped songs open, and reordering with a row in hand. */
    @Test fun atWork() {
        state = blend()
        show { BlendPage() }
        pullUp()
        state = blend(expanded = setOf("night"))
        settle()
        save("states/skipped-open")
        state = blend(reordering = true)
        settle()
        save("states/reorder")
        val handle = { rule.onAllNodesWithContentDescription("Drag to reorder", useUnmergedTree = true)[1] }
        handle().performTouchInput {
            down(center)
            moveBy(Offset(0f, 40f))
        }
        repeat(8) {
            frame()
            handle().performTouchInput { moveBy(Offset(0f, 16f)) }
        }
        repeat(10) { frame() }
        save("states/reorder-in-hand")
        handle().performTouchInput { up() }
        settle()
    }

    @Test fun edgesEnglish() = edges("en", 1f)

    @Test fun edgesEnglishLarge() = edges("en-large", 1.5f)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun edgesChinese() = edges("zh", 1f)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun edgesChineseLarge() = edges("zh-large", 1.5f)

    private fun edges(frame: String, fontScale: Float) {
        val long = Account(MediaId.PROVIDER_SUBSONIC, "Grandparents' basement Navidrome on the old laptop")
        val pages = mapOf(
            "long-names" to blend(
                title = "Everything for the long way home through the rain, volume two",
                blocks = listOf(song(4, long), playlist("night", "Night ferry and every other boat we ever missed", long, 4, 2..4), song(7, Home), song(8, Gone, BlendUnavailableReason.PROFILE_MISSING)),
            ),
            "200-songs" to blend(blocks = List(200) { song(it, if (it % 3 == 0) Apple else Home) }),
            "one-source" to blend(blocks = listOf(song(0, Home), song(1, Home), playlist("night", "Night ferry", Home, 4, 2..6), song(7, Home))),
            "empty" to blend(blocks = emptyList()),
            "all-unavailable" to blend(
                blocks = listOf(
                    song(0, Gone, BlendUnavailableReason.PROFILE_MISSING),
                    song(8, Gone, BlendUnavailableReason.PROFILE_MISSING),
                    playlist("night", "Night ferry", Gone, 4, 2..5, unavailable = BlendUnavailableReason.PROFILE_MISSING),
                ),
            ),
            "not-found" to BlendDetailUiState.NotFound,
        )
        var shown by mutableStateOf(pages.keys.first())
        state = pages.getValue(shown)
        show {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) { key(shown) { BlendPage() } }
        }
        for ((name, page) in pages) {
            state = page
            shown = name
            settle()
            save("edges/$frame-$name-1-open")
            if (page is BlendDetailUiState.Content && page.detail.blocks.isNotEmpty()) {
                pullUp()
                save("edges/$frame-$name-2-list")
                if (name == "200-songs") {
                    rule.onNode(hasScrollToIndexAction()).performScrollToIndex(200)
                    settle()
                    save("edges/$frame-$name-3-end")
                }
            }
        }
    }

    // ── wide windows, and the detail column beside the shell ────────────────────────────────────────────

    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-notnight-hdpi")
    @Test fun wide() = wideWindow("wide-light", 1280, 800)

    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-night-hdpi")
    @Test fun wideDark() = wideWindow("wide-dark", 1280, 800)

    @Config(qualifiers = "en-rUS-w800dp-h1280dp-port-notnight-hdpi")
    @Test fun medium() = wideWindow("medium-light", 800, 1280)

    @Config(qualifiers = "en-rUS-w915dp-h412dp-land-notnight-xhdpi")
    @Test fun phoneOnItsSide() = wideWindow("phone-side-light", 915, 412)

    /** The narrowest window with the hero row. */
    @Config(qualifiers = "en-rUS-w600dp-h960dp-port-notnight-hdpi")
    @Test fun mediumNarrow() = wideWindow("medium-narrow", 600, 960)

    @Config(qualifiers = "en-rUS-w600dp-h960dp-port-notnight-hdpi")
    @Test fun mediumNarrowLarge() = wideWindow("medium-narrow-large", 600, 960, fontScale = 1.5f)

    private fun wideWindow(name: String, width: Int, height: Int, fontScale: Float = 1f) {
        state = blend()
        var playlist by mutableStateOf(true)
        show(width, height) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                if (playlist) PlaylistPage() else BlendPage()
            }
        }
        save("wide/$name-playlist")
        playlist = false
        settle()
        save("wide/$name-blend")
        state = blend(reordering = true)
        settle()
        save("wide/$name-blend-reorder")
        state = blend(blocks = emptyList())
        settle()
        save("wide/$name-blend-empty")
    }

    /** The column's own display ([DetailPaneDisplay]): a page pushed onto another, left again, and one put in another's place. */
    @Config(qualifiers = "en-rUS-w560dp-h800dp-notnight-hdpi")
    @Test fun columnBlend() = column("pane/blend") { BlendPage() }

    @Config(qualifiers = "en-rUS-w560dp-h800dp-notnight-hdpi")
    @Test fun columnPlaylist() = column("pane/playlist") { PlaylistPage() }

    private fun column(name: String, page: @Composable () -> Unit) {
        val beneath = YoinRoute.Blend(blendId = "beneath", instanceId = 1)
        val onTop = YoinRoute.Blend(blendId = "top", instanceId = 2)
        val stack = mutableStateListOf<NavKey>(beneath)
        state = blend()
        show(560, 800) {
            CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Pane) {
                DetailPaneDisplay(
                    backStack = stack,
                    onBack = { stack.removeAt(stack.lastIndex) },
                    modifier = Modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.background),
                ) { key -> NavEntry(key) { if (key == onTop) page() else PlaylistPage() } }
            }
        }
        film("$name-push", 20) { stack.add(onTop) }
        settle()
        film("$name-pop", 20) { stack.removeAt(stack.lastIndex) }
        settle()
        film("$name-swap", 20) {
            stack.clear()
            stack.add(onTop)
        }
        settle()
        save("$name-rest")
    }

    // ── the sheets ──────────────────────────────────────────────────────────────────────────────────────

    @Test fun sheetsEnglish() = sheets("en-light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun sheetsChinese() = sheets("zh-dark")

    private fun sheets(frame: String) {
        val summaries = listOf(
            summary("b1", "Harbour lights", 11, 0..3),
            summary("b2", "Sunday slow", 8, 5..8),
            summary("b3", "Everything for the long way home through the rain, volume two", 23, 7..10),
        )
        val playlists = listOf("Paper boats", "Night ferry", "Warm static", "Salt air").mapIndexed { i, name ->
            BlendPickerPlaylistItem(Playlist(MediaId.subsonic("pl$i"), name, "Mika", CoverRef.Url(coverUrl(i + 4)), 12 + i * 5, 3_000), coverUrl(i + 4))
        }
        val songs = (0..8).map { BlendPickerTrackItem(track(it, Home), coverUrl(it)) }
        val songsState = BlendPickerUiState(
            selectedProfileId = "home",
            selectedTab = BlendPickerTab.SONGS,
            songs = songs,
            addedKeys = setOf(trackPickerKey("home", songs[1].track.id)),
            addingKeys = setOf(trackPickerKey("home", songs[3].track.id)),
        )
        val sheets = listOf<Pair<String, @Composable () -> Unit>>(
            "add-to-blend" to { AddToBlendContent(summaries, null, resolver, {}, {}) },
            "add-to-blend-empty" to { AddToBlendContent(emptyList(), null, resolver, {}, {}) },
            "linked-playlist" to {
                BlendEntryMenu(
                    title = "Night ferry",
                    subtitle = Home.name,
                    cover = CoverRef.Url(coverUrl(4)),
                    profileId = null,
                    coverResolver = resolver,
                    groups = blendPlaylistMenu("night", {}, {}),
                    onPicked = {},
                )
            },
            "picker-playlists" to {
                BlendPickerSheetBody(BlendPickerUiState(selectedProfileId = "home", playlists = playlists), emptyList(), {}, {}, {}, {}, {}, {}, {})
            },
            "picker-songs" to { BlendPickerSheetBody(songsState, emptyList(), {}, {}, {}, {}, {}, {}, {}) },
            "picker-no-accounts" to { BlendPickerSheetBody(BlendPickerUiState(), emptyList(), {}, {}, {}, {}, {}, {}, {}) },
        )
        var shown by mutableStateOf(sheets.first())
        show {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)), contentAlignment = Alignment.BottomCenter) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) { Box(Modifier.padding(top = 24.dp)) { key(shown.first) { shown.second() } } }
            }
        }
        for (sheet in sheets) {
            shown = sheet
            settle()
            save("sheets/$frame-${sheet.first}")
        }
    }

    // ── opening, frame by frame ─────────────────────────────────────────────────────────────────────────

    /**
     * As the shell opened and closed a Blend until YOI-235: a page of its own stack ([YoinRoute]). Twice, with and
     * without `nav3SlideEdgeShadow`: the two differ by the shadow alone.
     */
    @Test fun openingOnTheStack() = stack("film-stack", shadow = true)

    @Test fun openingOnTheStackWithoutItsShadow() = stack("film-stack-no-shadow", shadow = false)

    private fun stack(name: String, shadow: Boolean) {
        val route = YoinRoute.Blend(blendId = "blend", instanceId = 1)
        val stack = mutableStateListOf<NavKey>(YoinRoute.Shell)
        state = blend()
        show {
            NavDisplay(
                backStack = stack,
                modifier = Modifier.fillMaxSize().background(Color.Black),
                onBack = { stack.removeAt(stack.lastIndex) },
                transitionSpec = { DetailNav3Transitions.stackPush(initialState, targetState, false) },
                popTransitionSpec = { DetailNav3Transitions.stackPop(initialState, targetState, false) },
                entryProvider = { key ->
                    NavEntry(key) {
                        StackPage(stack, key) {
                            if (key == YoinRoute.Shell) {
                                Shell()
                            } else {
                                CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
                                    Box(Modifier.fillMaxSize().then(if (shadow) Modifier.nav3SlideEdgeShadow() else Modifier)) { BlendPage() }
                                }
                            }
                        }
                    }
                },
            )
        }
        film("$name-open", 26) { stack.add(route) }
        settle()
        film("$name-close", 26) { stack.removeAt(stack.lastIndex) }
    }

    /** In a window over the shell, as BlendDetailActivity: opened, then closed with the back button. */
    @Test fun openingInAWindow() = inWindow("film-window", playlist = false) {
        film("film-window-close", 32) { rule.activity.onBackPressedDispatcher.onBackPressed() }
    }

    /** The same window, left with a back swipe held on the way. */
    @Test fun swipedBackInAWindow() = inWindow("film-swipe", playlist = false) {
        val back = rule.activity.onBackPressedDispatcher
        fun event(progress: Float) = BackEventCompat(progress * 400f, 900f + progress * 200f, progress, BackEventCompat.EDGE_LEFT)
        rule.runOnUiThread { back.dispatchOnBackStarted(event(0f)) }
        repeat(12) { i ->
            rule.runOnUiThread { back.dispatchOnBackProgressed(event((i + 1) / 12f)) }
            repeat(2) { frame() }
            save("film-swipe-back/%02d".format(i))
        }
        film("film-swipe-back", 26, from = 12) { back.onBackPressed() }
    }

    @Test fun playlistOpeningInAWindow() = inWindow("film-playlist", playlist = true) {}

    /** The shell and the page move as their two windows do: the shell steps behind, its bar turns into the page's. */
    private fun inWindow(name: String, playlist: Boolean, then: () -> Unit) {
        val store = (ApplicationProvider.getApplicationContext<android.content.Context>() as YoinApplication)
            .container.experienceSessionStore
        store.setSelectedSection(YoinSection.LIBRARY)
        state = blend()
        var open by mutableStateOf(false)
        val leave = {
            store.setDetailChromeActive(false)
            open = false
        }
        show {
            val session by store.state.collectAsState()
            Shell(
                contentModifier = rememberDetailBackEnteringModifier(store, session.detailChromeActive),
                chrome = rememberShellBarChromeMorph(store, session.detailChromeActive),
            )
            if (open && playlist) PlaylistPage(leave, inWindow = true)
            if (open && !playlist) {
                BlendPage(
                    BlendPageWindow(
                        onLeavePage = leave,
                        morphBarOnBack = true,
                        bridgeBackToShell = true,
                        navSection = YoinSection.LIBRARY,
                        enterBarHandoff = true,
                    ),
                )
            }
        }
        film("$name-open", 44) {
            store.beginDetailHandoff()
            open = true
        }
        settle()
        then()
    }

    private fun film(name: String, frames: Int, from: Int = 0, start: () -> Unit) {
        save("$name/%02d".format(from))
        rule.runOnUiThread(start)
        for (i in 1..frames) {
            repeat(2) { frame() }
            save("$name/%02d".format(from + i))
        }
    }

    // ── the pages ───────────────────────────────────────────────────────────────────────────────────────

    @Composable
    private fun BlendPage(
        window: BlendPageWindow = BlendPageWindow(onLeavePage = {}),
    ) = BlendDetailScreen(
        uiState = state,
        coverResolver = resolver,
        currentTrackId = "subsonic:s2",
        nowMs = Now,
        isPlaying = true,
        window = window,
        onBackClick = {},
        onPlayAll = {},
        onShufflePlay = {},
        onRefresh = {},
        onRename = {},
        onDelete = {},
        onToggleReorderMode = {},
        onMoveBlockByDelta = { _, _ -> },
        onPlayTrackBlock = {},
        onPlayPlaylistTrack = { _, _ -> },
        onUnavailableClick = {},
        onRemoveBlock = {},
        onUnlinkPlaylistBlock = {},
        onSetPlaylistTrackHidden = { _, _ -> },
        onToggleHiddenTracksVisible = {},
        miniPlayerState = mini(),
        playbackProgress = 0.4f,
        modifier = Modifier.fillMaxSize(),
    )

    @Composable
    private fun PlaylistPage(onLeavePage: () -> Unit = {}, inWindow: Boolean = false) = PlaylistDetailScreen(
        uiState = PlaylistDetailUiState.Content(
            playlistId = "subsonic:pl",
            playlistName = "Harbour lights",
            owner = "Mika",
            comment = null,
            isPublic = false,
            songCount = Songs.size,
            totalDuration = Songs.size * 214,
            coverArtUrl = coverUrl(3),
            songs = Songs.indices.map { i ->
                val (title, artist, album) = Songs[i]
                PlaylistSong("subsonic:s$i", title, artist, album, 180 + i * 7, coverUrl(i), rowKey = "row-$i")
            },
            canWrite = true,
            sleeveCoverUrls = listOf(coverUrl(0), coverUrl(1)),
        ),
        onBackClick = {},
        onLeavePage = onLeavePage,
        morphBarOnBack = inWindow,
        enterBarHandoff = inWindow,
        navSection = YoinSection.LIBRARY,
        onPlayAllClick = {},
        onSongClick = {},
        onRetry = {},
        miniPlayerState = mini(),
        playbackProgress = 0.4f,
        modifier = Modifier.fillMaxSize(),
    )

    private fun mini() = DetailMiniPlayerState("subsonic:s2", Songs[2].first, Songs[2].second, coverUrl(2), isPlaying = true)

    @Composable
    private fun Shell(contentModifier: Modifier = Modifier, chrome: () -> Float = { 0f }) =
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val blends = listOf(
            summary("b1", "Harbour lights", 11, 0..3),
            summary("b2", "Sunday slow", 8, 5..8),
            summary("b3", "Long way home", 23, 7..10),
        )
        val playlists = listOf("Paper boats", "Night ferry", "Warm static", "Salt air").mapIndexed { i, name ->
            Playlist(MediaId.subsonic("pl$i"), name, "Mika", CoverRef.Url(coverUrl(i + 4)), 12 + i * 5, 3_000)
        }
        val items = blends.map(LibraryItem::BlendItem) + playlists.map(LibraryItem::PlaylistItem)
        Box(contentModifier.fillMaxSize()) { LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = LibraryTab.Playlists,
                artists = emptyList(),
                albums = emptyList<Album>(),
                songs = emptyList(),
                playlists = playlists,
                favorites = null,
                searchQuery = "",
                searchResults = null,
                isSearching = false,
                availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
                allItems = items,
                playlistItems = items,
                blends = blends,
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
            libraryLayout = LibraryLayout.Grid,
            onLibraryLayoutChange = {},
            blend = LibraryBlendSlot(chip = LibraryBlendChip(selected = false) {}, covers = resolver),
        ) }
        val window = LocalYoinWindowInfo.current
        YoinChromeGroup(
            form = window.chromeForm,
            selectedSection = YoinSection.LIBRARY,
            currentTrackId = "subsonic:s2",
            currentTrackTitle = Songs[2].first,
            currentTrackArtist = Songs[2].second,
            currentTrackCoverArtUrl = coverUrl(2),
            isPlaybackReady = true,
            connectionErrorMessage = null,
            playbackProgress = 0.4f,
            isPlaying = true,
            chromeProgress = chrome,
            playSplitActions = BarPlaySplitActions(
                playContainer = MaterialTheme.colorScheme.primary,
                playContent = MaterialTheme.colorScheme.onPrimary,
                onPlay = {},
                onShuffle = {},
                menuItems = {},
            ),
            onHomeClick = {},
            onNowPlayingClick = {},
            onLibraryClick = {},
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // ── what they show ──────────────────────────────────────────────────────────────────────────────────

    private fun blend(
        reordering: Boolean = false,
        blocks: List<BlendBlockDetail> = blocks(),
        expanded: Set<String> = emptySet(),
        title: String = "Harbour lights",
    ): BlendDetailUiState.Content {
        val detail = BlendDetail("blend", title, blocks, 0L, 0L, Now - 3 * 3_600_000L)
        return BlendDetailUiState.Content(
            detail = detail,
            playableEntries = emptyList(),
            playableIndexByEntryId = emptyMap(),
            coverRefs = extractBlendHeaderCovers(detail),
            providers = blocks.mapTo(linkedSetOf()) { it.provider },
            isReorderMode = reordering,
            expandedHiddenBlocks = expanded,
        )
    }

    private fun blocks() = listOf(
        song(0, Apple),
        song(1, Home),
        playlist("night", "Night ferry", Home, cover = 4, songs = 2..6, hidden = setOf(5)),
        song(7, Apple),
        song(8, Gone, BlendUnavailableReason.PROFILE_MISSING),
        playlist("sunday", "Sunday slow", Apple, cover = 9, songs = 9..12),
    )

    private class Account(val provider: String, val name: String)

    private fun song(i: Int, account: Account, unavailable: BlendUnavailableReason? = null): BlendBlockDetail {
        val track = track(i, account)
        return BlendBlockDetail(
            id = "song-$i",
            blendId = "blend",
            position = i,
            kind = BlendBlockKind.TRACK,
            provider = account.provider,
            accountKey = null,
            localProfileId = account.name,
            resolvedProfileId = account.name.takeIf { unavailable == null },
            accountDisplayName = account.name,
            sourceId = track.id.rawId,
            title = track.title.orEmpty(),
            subtitle = track.artist,
            coverArt = track.coverArt,
            durationSec = track.durationSec,
            track = track,
            tracks = emptyList(),
            lastSyncedAt = 0L,
            unavailableReason = unavailable,
        )
    }

    private fun playlist(id: String, title: String, account: Account, cover: Int, songs: IntRange, hidden: Set<Int> = emptySet(), unavailable: BlendUnavailableReason? = null) =
        BlendBlockDetail(
            id = id,
            blendId = "blend",
            position = 0,
            kind = BlendBlockKind.PLAYLIST,
            provider = account.provider,
            accountKey = null,
            localProfileId = account.name,
            resolvedProfileId = account.name.takeIf { unavailable == null },
            accountDisplayName = account.name,
            sourceId = id,
            title = title,
            subtitle = null,
            coverArt = CoverRef.Url(coverUrl(cover)),
            durationSec = null,
            track = null,
            tracks = songs.map { i ->
                BlendTrackItem(
                    id = "$id-$i",
                    blockId = id,
                    position = i,
                    track = track(i, account),
                    isHidden = i in hidden,
                    resolvedProfileId = account.name.takeIf { unavailable == null },
                    provider = account.provider,
                    accountDisplayName = account.name,
                    unavailableReason = unavailable,
                )
            },
            lastSyncedAt = 0L,
            unavailableReason = unavailable,
        )

    private fun track(i: Int, account: Account): Track {
        val (title, artist, album) = Songs[i % Songs.size]
        return Track(
            id = MediaId(account.provider, "s$i"),
            title = title,
            artist = artist,
            artistId = null,
            album = album,
            albumId = null,
            coverArt = CoverRef.Url(coverUrl(i % 42)),
            durationSec = 180 + i % 13 * 7,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
    }

    private fun summary(id: String, title: String, songs: Int, covers: IntRange) = BlendSummary(
        id = id,
        title = title,
        blockCount = 4,
        trackCount = songs,
        coverRefs = covers.map { BlendCoverRef(MediaId.PROVIDER_SUBSONIC, null, CoverRef.Url(coverUrl(it))) },
        providers = setOf(MediaId.PROVIDER_SUBSONIC),
        createdAt = 0L,
        updatedAt = 0L,
        lastRefreshedAt = 0L,
    )

    // ── the hands and the camera ────────────────────────────────────────────────────────────────────────

    private fun show(width: Int = 412, height: Int = 915, content: @Composable () -> Unit) {
        rule.setContent { YoinTheme { ProvidePreviewWindow(widthDp = width, heightDp = height, content = content) } }
        settle()
    }

    /** Covers and their colours come off other threads: a few rounds of real time for them. */
    private fun settle() = repeat(16) {
        repeat(12) { frame() }
        Thread.sleep(40)
    }

    private fun frame() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        // A detail window's page waits for its window to have drawn; Robolectric never says so.
        rule.runOnUiThread {
            val drawn: List<Runnable>? =
                ReflectionHelpers.callInstanceMethod(rule.activity.window.decorView.viewTreeObserver, "captureFrameCommitCallbacks")
            drawn?.forEach(Runnable::run)
        }
    }

    private fun pullUp() {
        drag(List(12) { -60f })
        settle()
    }

    private fun scroll(by: Float) {
        drag(List(10) { by / 5 } + List(4) { 0f })
        settle()
    }

    private fun drag(steps: List<Float>) {
        rule.onRoot().performTouchInput {
            down(Offset(centerX, height * 0.72f))
            moveBy(Offset(0f, -40f))
        }
        steps.forEach { dy ->
            rule.onRoot().performTouchInput { moveBy(Offset(0f, dy)) }
            frame()
        }
        rule.onRoot().performTouchInput { up() }
    }

    private fun save(name: String) {
        rule.waitForIdle()
        val file = File(out, "$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { rule.rootBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A made-up cover, one of six kinds of picture in one of many colours. */
    private fun coverUrl(seed: Int): String {
        val file = File(covers, "cover-$seed.png")
        if (!file.exists()) file.outputStream().use { drawCover(seed).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file).toString()
    }

    private fun drawCover(seed: Int): Bitmap {
        val size = 480f
        val bitmap = Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val (paper, ink, spot) = Palettes[seed % Palettes.size]
        fun paint(color: Long) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toInt() }
        canvas.drawColor(paper.toInt())
        when (seed % 6) {
            0 -> {
                canvas.drawCircle(size * 0.5f, size * 0.62f, size * 0.3f, paint(spot))
                canvas.drawRect(0f, size * 0.62f, size, size, paint(ink))
            }
            1 -> for (i in 0 until 6) canvas.drawRect(size * i / 6, size * (i % 3) / 8, size * i / 6 + size / 11, size, paint(if (i == 2) spot else ink))
            2 -> {
                val hill = Path().apply {
                    moveTo(0f, size * 0.7f)
                    cubicTo(size * 0.3f, size * 0.3f, size * 0.5f, size * 0.9f, size, size * 0.45f)
                    lineTo(size, size)
                    lineTo(0f, size)
                    close()
                }
                canvas.drawCircle(size * 0.72f, size * 0.26f, size * 0.1f, paint(spot))
                canvas.drawPath(hill, paint(ink))
            }
            3 -> for (r in 5 downTo 1) canvas.drawCircle(size * 0.3f, size * 0.4f, size * 0.13f * r, paint(if (r % 2 == 0) paper else if (r == 1) spot else ink))
            4 -> {
                canvas.drawRect(size * 0.18f, size * 0.18f, size * 0.62f, size * 0.62f, paint(ink))
                canvas.drawCircle(size * 0.64f, size * 0.64f, size * 0.22f, paint(spot))
            }
            else -> {
                val leaf = Path().apply {
                    moveTo(size * 0.5f, size * 0.1f)
                    quadTo(size * 0.95f, size * 0.5f, size * 0.5f, size * 0.92f)
                    quadTo(size * 0.05f, size * 0.5f, size * 0.5f, size * 0.1f)
                    close()
                }
                canvas.drawPath(leaf, paint(ink))
                canvas.drawRect(size * 0.49f, size * 0.1f, size * 0.51f, size * 0.92f, paint(spot))
            }
        }
        return bitmap
    }

    private companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        val OneDecoder = Dispatchers.IO.limitedParallelism(1)

        const val Now = 1_780_315_200_000L

        val Apple = Account(MediaId.PROVIDER_APPLE_MUSIC, "Apple Music")
        val Home = Account(MediaId.PROVIDER_SUBSONIC, "Attic server")

        /** Removed from this device. */
        val Gone = Account(MediaId.PROVIDER_SUBSONIC, "Old server")

        val Songs = listOf(
            Triple("Harbour Lights", "Odd Lanterns", "Tidebook"),
            Triple("Paper Weather", "Sora Hayama", "午後のソーダ"),
            Triple("Glass Elevator", "Kiri Ono", "Low Tide Static"),
            Triple("夜航", "林间", "夜航"),
            Triple("Everything We Left on the Last Train North", "The Slow Parade", "Timetables"),
            Triple("Marigold", "Juniper Vale", "Small Rooms"),
            Triple("Kerosene Sky", "Odd Lanterns", "Tidebook"),
            Triple("Cold Brew", "Nori & Finch", "Counter Service"),
            Triple("Half Moon Street", "Juniper Vale", "Small Rooms"),
            Triple("Soft Machinery", "Kiri Ono", "Low Tide Static"),
            Triple("Postcards", "Mesa Bloom", "Postcards"),
            Triple("Undertow", "The Slow Parade", "Timetables"),
            Triple("Last Ferry", "Sora Hayama", "午後のソーダ"),
        )

        val Palettes = listOf(
            Triple(0xFFF2C14E, 0xFF1D3557, 0xFFE4572E),
            Triple(0xFFE8E1D5, 0xFF2F4B3C, 0xFFD96C4A),
            Triple(0xFF22334F, 0xFF6FA3C8, 0xFFF4D6A0),
            Triple(0xFFDCE6EC, 0xFFB23A48, 0xFF20242C),
            Triple(0xFF35524A, 0xFFE9D8A6, 0xFFEE9B00),
            Triple(0xFFF7D9D4, 0xFF7A3E65, 0xFFF08A5D),
            Triple(0xFF1B1B1E, 0xFFB8C480, 0xFFF25F5C),
        )
    }
}
