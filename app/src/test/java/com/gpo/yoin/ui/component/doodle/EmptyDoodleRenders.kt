package com.gpo.yoin.ui.component.doodle

import android.content.Context
import android.graphics.Bitmap
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.glance.material3.ColorProviders
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.HomeContent
import com.gpo.yoin.ui.home.HomeUiState
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryListsFailure
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.memories.MemoriesEmptyState
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.NoteDoodle
import com.gpo.yoin.ui.nowplaying.NoteEmptyDoodle
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingPresentation
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.nowplaying.QueueItem
import com.gpo.yoin.ui.settings.SmartAssistHeader
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.defaultColorScheme
import com.gpo.yoin.widget.MemoryContent
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of the empty / error states' doodles (2026-12-02; not a check: skipped unless YOIN_RENDER_OUT
 * names a folder). Each state as its real page on a phone (412 × 915), Chinese, light and dark:
 * `<out>/<n>-<state>-phone-zh-<theme>.png` (search: its full-screen dialog drawn over the page); the Memories widget's empty state at 2×2 and 4×2
 * (`<out>/widget-mem-empty-<size>-zh-<theme>.png`); and one sheet with every doodle (the Note page's three and
 * Smart assist's header beside them, for the hand) in light and dark (`<out>/sheet-zh.png`), plus the draw-in at
 * three moments (`<out>/sheet-draw-in-zh-light.png`); the friends' apps landing doodle on its own
 * (`<out>/9-elsewhere-doodle-zh-<theme>.png`).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*EmptyDoodleRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmptyDoodleRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("EmptyDoodle")
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun lyricsMissingLight() = page(Page.LyricsMissing, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun lyricsMissingDark() = page(Page.LyricsMissing, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun lyricsMissingRestLight() = page(Page.LyricsMissingRest, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun lyricsMissingRestDark() = page(Page.LyricsMissingRest, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun noResultsLight() = page(Page.NoResults, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun noResultsDark() = page(Page.NoResults, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun emptyLibraryLight() = page(Page.EmptyLibrary, "light")

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun emptyLibraryDark() = page(Page.EmptyLibrary, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun offlineLibraryLight() = page(Page.OfflineLibrary, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun offlineLibraryDark() = page(Page.OfflineLibrary, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun offlineHomeLight() = page(Page.OfflineHome, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun offlineHomeDark() = page(Page.OfflineHome, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun offlineAlbumLight() = page(Page.OfflineAlbum, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun offlineAlbumDark() = page(Page.OfflineAlbum, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun memoriesLight() = page(Page.Memories, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun memoriesDark() = page(Page.Memories, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun emptyPlaylistLight() = page(Page.EmptyPlaylist, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun emptyPlaylistDark() = page(Page.EmptyPlaylist, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun spotifyConnectingLight() = page(Page.SpotifyConnecting, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun spotifyConnectingDark() = page(Page.SpotifyConnecting, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun spotifyConnectErrorLight() = page(Page.SpotifyConnectError, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun spotifyConnectErrorDark() = page(Page.SpotifyConnectError, "dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun nothingPlayingLight() = page(Page.NothingPlaying, "light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun nothingPlayingDark() = page(Page.NothingPlaying, "dark")

    @Config(qualifiers = "zh-rCN-w411dp-h891dp-notnight-xhdpi")
    @Test fun widgetZhLight() = widget("light")

    @Config(qualifiers = "zh-rCN-w411dp-h891dp-night-xhdpi")
    @Test fun widgetZhDark() = widget("dark")

    @Config(qualifiers = "zh-rCN-w1040dp-h1260dp-notnight-xhdpi")
    @Test fun sheetZh() = sheet()

    @Config(qualifiers = "zh-rCN-w412dp-h400dp-notnight-xhdpi")
    @Test fun elsewhereLight() = elsewhere("light")

    @Config(qualifiers = "zh-rCN-w412dp-h400dp-night-xhdpi")
    @Test fun elsewhereDark() = elsewhere("dark")

    @Config(qualifiers = "zh-rCN-w1040dp-h560dp-notnight-xhdpi")
    @Test fun sheetDrawInZh() = drawIn()

    private enum class Page(val file: String) {
        LyricsMissing("1-lyrics-missing"),
        LyricsMissingRest("1b-lyrics-missing-rest"),
        NoResults("2-search-no-results"),
        EmptyLibrary("3-library-empty"),
        OfflineLibrary("4-offline-library"),
        OfflineHome("4b-offline-home"),
        OfflineAlbum("4c-offline-album"),
        Memories("5-memories-empty"),
        EmptyPlaylist("6-playlist-empty"),
        SpotifyConnecting("7-spotify-connecting"),
        SpotifyConnectError("7b-spotify-connect-error"),
        NothingPlaying("8-nothing-playing"),
    }

    /** One page per test: a page with its own windows (the detail pages' bar) keeps its frame into the next. */
    private fun page(page: Page, theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) { PageUnderTest(page) }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        // Long enough for the doodle to finish drawing and rest.
        rule.mainClock.advanceTimeBy(4_500L)
        // The topmost window: search opens in a dialog of its own.
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
            .let { main -> if (page == Page.NoResults) overDialog(main) else main }
        save(shot, File(root, "${page.file}-phone-zh-$theme.png"))
    }

    /** The full-screen search opens in a dialog window of its own: its view drawn over [main]. */
    private fun overDialog(main: Bitmap): Bitmap {
        val dialog = ShadowDialog.getLatestDialog() ?: return main
        val decor = dialog.window?.decorView ?: return main
        val out = main.copy(Bitmap.Config.ARGB_8888, true)
        decor.draw(android.graphics.Canvas(out))
        return out
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Composable
    private fun PageUnderTest(page: Page) {
        val unreachable = UiText.Res(R.string.cmp_error_unreachable_connect)
        when (page) {
            Page.SpotifyConnecting, Page.SpotifyConnectError, Page.NothingPlaying -> Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = 32.dp, bottom = 24.dp),
            ) {
                NowPlayingScreen(
                    uiState = when (page) {
                        Page.SpotifyConnecting -> NowPlayingUiState.Launching(
                            songTitle = "东京晚安",
                            artist = "子午线",
                            albumName = "玻璃果园",
                            coverArtUrl = null,
                            durationMs = 240_000L,
                            hint = UiText.Res(R.string.np_msg_connecting_spotify),
                        )
                        Page.SpotifyConnectError -> NowPlayingUiState.ConnectError(
                            songTitle = "东京晚安",
                            artist = "子午线",
                            coverArtUrl = null,
                            message = UiText.Res(R.string.np_msg_couldnt_start),
                            opensSpotify = true,
                        )
                        else -> NowPlayingUiState.Idle
                    },
                    positionMs = { 0L },
                    bufferedMs = { 0L },
                    hasAudioSpectrum = false,
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeek = {},
                    onRatingChange = {},
                    onToggleFavorite = {},
                    onAddCurrentToPlaylist = {},
                    onSkipToQueueItem = {},
                    aboutUiState = AboutUiState.Ready(emptyList()),
                    presentation = NowPlayingPresentation.Phone,
                )
            }
            Page.LyricsMissing, Page.LyricsMissingRest -> Box(
                // The system bars a phone keeps over the player (Robolectric draws none).
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(top = 32.dp, bottom = 24.dp),
            ) {
                NowPlayingScreen(
                    uiState = playingWithoutLyrics(),
                    positionMs = { 47_000L },
                    bufferedMs = { 80_000L },
                    hasAudioSpectrum = false,
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeek = {},
                    onRatingChange = {},
                    onToggleFavorite = {},
                    onAddCurrentToPlaylist = {},
                    onSkipToQueueItem = {},
                    aboutUiState = AboutUiState.Ready(emptyList()),
                    stageMode = if (page == Page.LyricsMissing) NowPlayingStageMode.Expanded else NowPlayingStageMode.Compact,
                    detailPage = NowPlayingDetailPage.Lyrics,
                    presentation = NowPlayingPresentation.Phone,
                )
            }
            // Robolectric never redraws the search's dialog window on its own, so its doodle is shown as reduced
            // motion shows it: finished, from the first frame.
            Page.NoResults -> CompositionLocalProvider(LocalMotionProfile provides MotionProfile.AdaptiveReduced) {
                Library(
                LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    artists = emptyList(),
                    albums = emptyList(),
                    songs = emptyList(),
                    playlists = emptyList(),
                    favorites = null,
                    searchQuery = "月光下的海",
                    searchResults = SearchResults(),
                    isSearching = false,
                    // Opens the search bar, keyboard down.
                    searchFocusRequestId = 1L,
                    searchHideKeyboardRequestId = 1L,
                    allItems = emptyList(),
                    ),
                )
            }
            Page.EmptyLibrary -> Library(
                LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    artists = emptyList(),
                    albums = emptyList(),
                    songs = emptyList(),
                    playlists = emptyList(),
                    favorites = null,
                    searchQuery = "",
                    searchResults = null,
                    isSearching = false,
                    allItems = emptyList(),
                ),
            )
            Page.OfflineLibrary -> Library(
                LibraryUiState.Content(
                    selectedTab = LibraryTab.All,
                    artists = null,
                    albums = null,
                    songs = null,
                    playlists = null,
                    favorites = null,
                    searchQuery = "",
                    searchResults = null,
                    isSearching = false,
                    listsFailure = LibraryListsFailure(unreachable),
                ),
            )
            Page.OfflineHome -> HomeContent(
                uiState = HomeUiState.Error(message = "", messageText = unreachable),
                isPlaying = false,
                onNavigateToSettings = {},
                onNavigateToMemories = {},
                onAlbumClick = { _, _ -> },
                onArtistClick = {},
                onPlaylistClick = {},
                onSongClick = { _ -> },
                onRetry = {},
                buildCoverArtUrl = { "" },
            )
            Page.OfflineAlbum -> AlbumDetailScreen(
                uiState = AlbumDetailUiState.Error(unreachable),
                onBackClick = {},
                onSongClick = {},
                onToggleStar = {},
                onRetry = {},
            )
            Page.Memories -> ExpressivePageBackground(modifier = Modifier.fillMaxSize()) { MemoriesEmptyState() }
            Page.EmptyPlaylist -> PlaylistDetailScreen(
                uiState = PlaylistDetailUiState.Content(
                    playlistId = "p1",
                    playlistName = "夜里慢慢听",
                    owner = "gpo",
                    comment = null,
                    isPublic = false,
                    songCount = 0,
                    totalDuration = 0,
                    coverArtUrl = null,
                    songs = emptyList(),
                    canWrite = true,
                ),
                onBackClick = {},
                onPlayAllClick = {},
                onSongClick = {},
                onRetry = {},
            )
        }
    }

    @Composable
    private fun Library(state: LibraryUiState) {
        LibraryContent(
            uiState = state,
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
        )
    }

    private fun playingWithoutLyrics() = NowPlayingUiState.Playing(
        songTitle = "东京晚安",
        artist = "子午线",
        albumName = "玻璃果园",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 0f,
        isStarred = false,
        lyrics = emptyList(),
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "东京晚安", "子午线", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.None,
    )

    // ── The Memories widget, empty ───────────────────────────────────────────────

    private fun widget(theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", root != null)
        root!!.mkdirs()
        var shot by mutableStateOf<Pair<Int, RemoteViews>?>(null)
        var size by mutableStateOf(DpSize(180.dp, 192.dp))
        rule.setContent {
            val current = shot ?: return@setContent
            Box(
                modifier = Modifier
                    .background(Brush.linearGradient(listOf(Color(0xFFB9D3E6), Color(0xFFD8E2EA), Color(0xFFE9D9CF))))
                    .padding(16.dp),
            ) {
                key(current.first) {
                    AndroidView(
                        factory = { ctx -> FrameLayout(ctx).also { frame -> frame.addView(current.second.apply(frame.context, frame)) } },
                        modifier = Modifier.size(size.width, size.height),
                    )
                }
            }
        }
        listOf("2x2" to DpSize(180.dp, 192.dp), "4x2" to DpSize(368.dp, 192.dp), "4x4" to DpSize(368.dp, 392.dp))
            .forEachIndexed { i, (name, dp) ->
                val widget = object : GlanceAppWidget() {
                    override suspend fun provideGlance(context: Context, id: GlanceId) {
                        provideContent {
                            GlanceTheme(
                                colors = ColorProviders(
                                    light = defaultColorScheme(context, dark = false),
                                    dark = defaultColorScheme(context, dark = true),
                                ),
                            ) { MemoryContent(null) }
                        }
                    }
                }
                val views = runBlocking { widget.compose(context, size = dp) }
                rule.runOnIdle {
                    size = dp
                    shot = i to views
                }
                rule.waitForIdle()
                save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, "widget-mem-empty-$name-zh-$theme.png"))
            }
    }

    // ── The sheet ────────────────────────────────────────────────────────────────

    private fun sheet() {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Row(Modifier.fillMaxSize()) {
                listOf(false, true).forEach { dark ->
                    YoinTheme(darkTheme = dark) {
                        Surface(Modifier.width(520.dp).fillMaxSize()) { SheetColumn() }
                    }
                }
            }
        }
        // Drawn in, and the header resting before its first turn.
        rule.mainClock.advanceTimeBy(4_600L)
        save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, "sheet-zh.png"))
    }

    @Composable
    private fun SheetColumn() {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Smart assist · Note (this morning's hand)", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SmartAssistHeader(Modifier.width(230.dp))
                Column {
                    NoteEmptyDoodle(NoteDoodle.Stroke, Modifier.size(120.dp, 78.dp))
                    NoteEmptyDoodle(NoteDoodle.Paper, Modifier.size(120.dp, 78.dp))
                }
            }
            Text("Empty / error states", style = MaterialTheme.typography.labelLarge)
            EmptyDoodle.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    pair.forEach { doodle -> Labeled(doodle, 230) }
                }
            }
        }
    }

    @Composable
    private fun Labeled(doodle: EmptyDoodle, widthDp: Int) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyStateDoodle(doodle, Modifier.size(widthDp.dp, (widthDp * DoodleViewBoxHeight / DoodleViewBoxWidth).dp))
            Text(
                doodle.name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    /** The friends' apps landing doodle on its own, page-sized, drawn in. */
    private fun elsewhere(theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ExpressivePageBackground(modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ElsewhereDoodle(Modifier.size(DoodleMaxWidth, DoodleMaxWidth * (DoodleViewBoxHeight / DoodleViewBoxWidth)))
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(4_800L)
        save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, "9-elsewhere-doodle-zh-$theme.png"))
    }

    /** Every doodle at 0.6 s, 1.4 s and 2.4 s into its draw-in, then finished (light). */
    private fun drawIn() {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        val moments = listOf(600L, 1_400L, 2_400L, 4_500L)
        val last = moments.last()
        rule.setContent {
            YoinTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        moments.forEach { ms ->
                            Text("$ms ms", style = MaterialTheme.typography.labelMedium)
                            // Each row starts late enough that, at the capture, it has run [ms].
                            var started by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) {
                                delay(last - ms)
                                started = true
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EmptyDoodle.entries.forEach { doodle ->
                                    if (started) {
                                        EmptyStateDoodle(doodle, Modifier.size(132.dp, 86.3.dp))
                                    } else {
                                        Box(Modifier.size(132.dp, 86.3.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(last)
        save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, "sheet-draw-in-zh-light.png"))
    }

    private fun save(bitmap: Bitmap, file: File) {
        Goldens.saveRender(bitmap, file, "EmptyDoodle/${file.nameWithoutExtension}")
    }
}
