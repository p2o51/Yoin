package com.gpo.yoin.ui.desktop

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumScrapbookUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.buildAlbumScrapbook
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.forPaneWidth
import com.gpo.yoin.ui.home.HomeEditorialContent
import com.gpo.yoin.ui.home.HomeLayout
import com.gpo.yoin.ui.home.HomeMemoryPill
import com.gpo.yoin.ui.home.HomeWidgetCard
import com.gpo.yoin.ui.home.HomeWidgetTarget
import com.gpo.yoin.ui.home.LocalHomeGreetingOverride
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.memories.MemoryScoreKind
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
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
 * Review renders of the desktop shell (not a check: skipped unless YOIN_RENDER_OUT names a folder),
 * built from the shell's own parts around the app's real pages: Home, Home with the Now Playing
 * panel on Lyrics and on Note, the album page before and after a song's click opens its scrapbook (and
 * with the panel open beside it: the narrow header), Focus, and the rail opened into a list; plus the
 * playback bar alone at three window widths (`<tag>-bar-<theme>.png`). Files are `<YOIN_RENDER_OUT>/<YOIN_RENDER_TAG>-<size>-<theme>-<state>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*DesktopShellRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesktopShellRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val tag: String = System.getenv("YOIN_RENDER_TAG") ?: "desktop"

    @Config(qualifiers = "w1280dp-h800dp-notnight-hdpi")
    @Test fun w1280Light() = render("1280x800", 1280, 800, "light")

    @Config(qualifiers = "w1280dp-h800dp-night-hdpi")
    @Test fun w1280Dark() = render("1280x800", 1280, 800, "dark")

    @Config(qualifiers = "w1440dp-h900dp-notnight-hdpi")
    @Test fun w1440Light() = render("1440x900", 1440, 900, "light")

    @Config(qualifiers = "w1440dp-h900dp-night-hdpi")
    @Test fun w1440Dark() = render("1440x900", 1440, 900, "dark")

    @Config(qualifiers = "w1920dp-h1080dp-notnight-hdpi")
    @Test fun w1920Light() = render("1920x1080", 1920, 1080, "light")

    @Config(qualifiers = "w1920dp-h1080dp-night-hdpi")
    @Test fun w1920Dark() = render("1920x1080", 1920, 1080, "dark")

    @Config(qualifiers = "w1920dp-h800dp-notnight-hdpi")
    @Test fun barLight() = renderBars("light")

    @Config(qualifiers = "w1920dp-h800dp-night-hdpi")
    @Test fun barDark() = renderBars("dark")

    /**
     * The playback bar alone, on its room, at the bar widths of 960, 1280 and 1920 windows: playing
     * (shuffle, volume 62%), paused (repeat one, muted, no devices), nothing playing, and playing on
     * repeat all (the play-mode key unlit); then the first one's play-mode key split.
     */
    private fun renderBars(theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme {
                    val room = desktopShellColors(MaterialTheme.colorScheme)
                    Column(
                        modifier = Modifier
                            .background(room.window)
                            .padding(DesktopShellMetrics.Gap),
                        verticalArrangement = Arrangement.spacedBy(DesktopShellMetrics.Gap),
                    ) {
                        for ((window, state) in listOf(1280 to 0, 960 to 1, 1280 to 2, 1920 to 3)) {
                            Box(
                                modifier = Modifier
                                    .width((window - 16).dp)
                                    .height(DesktopShellMetrics.BarHeight)
                                    .clip(RoundedCornerShape(DesktopShellMetrics.RoomCorner))
                                    .background(room.room),
                            ) {
                                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                                    BarSample(state)
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
        save(dir, "$tag-bar-$theme")
        // The first bar's play-mode key long-pressed: split into its shuffle and repeat halves.
        rule.onAllNodesWithContentDescription("Play mode").onFirst().performTouchInput { longClick() }
        rule.mainClock.advanceTimeBy(1_000L)
        save(dir, "$tag-bar-$theme-split")
    }

    @Composable
    private fun BarSample(state: Int) {
        val bar = DesktopBarActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        DesktopPlayerBar(
            playing = if (state == 2) {
                null
            } else {
                DesktopNowPlaying(
                    songId = "subsonic:s1",
                    title = if (state == 1) "A Much Longer Song Title That Runs On" else "灯塔",
                    artist = "林间",
                    coverUrl = null,
                    rating = if (state == 1) null else 9.2f,
                    isStarred = state == 0 || state == 3,
                    canLike = true,
                    isPlaying = state == 0 || state == 3,
                    durationMs = 247_000L,
                )
            },
            positionMs = { 96_000L },
            bufferedMs = { 150_000L },
            tools = DesktopBarTools(
                showDevices = state != 1,
                playMode = when (state) {
                    0 -> PlayMode.Shuffle
                    1 -> PlayMode.RepeatOne
                    else -> PlayMode.RepeatAll
                },
            ),
            actions = bar,
            volume = DesktopVolume(level = 0.62f, muted = state == 1),
        )
    }

    private enum class Scene { Home, PanelLyrics, PanelNote, Album, AlbumScrapbook, PanelAlbumScrapbook, Focus, RailExpanded }

    private fun render(size: String, widthDp: Int, heightDp: Int, theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        var scene by mutableStateOf(Scene.Home)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(
                LocalMotionProfile provides MotionProfile.Full,
                LocalHomeGreetingOverride provides "Good evening",
            ) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                        Shell(scene)
                    }
                }
            }
        }
        for (next in Scene.entries) {
            rule.runOnIdle {
                scene = when (next) {
                    Scene.AlbumScrapbook -> Scene.Album
                    else -> next
                }
            }
            rule.mainClock.advanceTimeBy(3_000L)
            if (next == Scene.AlbumScrapbook) {
                rule.onAllNodesWithText("Night Ferry").onFirst().performClick()
                rule.mainClock.advanceTimeBy(3_000L)
            }
            save(dir, "$tag-$size-$theme-${next.name.lowercase()}")
        }
    }

    @Composable
    private fun Shell(scene: Scene) {
        val panelOpen = scene == Scene.PanelLyrics || scene == Scene.PanelNote || scene == Scene.PanelAlbumScrapbook
        val focus = scene == Scene.Focus
        val album = scene == Scene.Album || scene == Scene.AlbumScrapbook || scene == Scene.PanelAlbumScrapbook
        val pages = remember { pages() }
        val bar = DesktopBarActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        CompositionLocalProvider(LocalDesktopShell provides true) {
            DesktopShellScaffold(
                panelOpen = panelOpen,
                focusOpen = focus,
                railExpanded = scene == Scene.RailExpanded,
                topStrip = {
                    DesktopTitleRow(
                        state = DesktopTitleRowState(
                            canGoBack = album,
                            canGoForward = false,
                            homeSelected = !album,
                            librarySelected = false,
                            greeting = "Good evening",
                        ),
                        onBack = {},
                        onForward = {},
                        onHome = {},
                        onLibrary = {},
                        onSearch = {},
                        onShortcuts = {},
                        onSettings = {},
                        account = { Avatar() },
                        captionControls = PaddingValues(0.dp),
                    )
                },
                rail = { expanded ->
                    DesktopRail(
                        items = railItems(),
                        expanded = expanded,
                        onToggleExpanded = {},
                        openKey = if (album) "subsonic:a2" else null,
                        playingKey = "subsonic:a1",
                        onOpen = {},
                    )
                },
                stage = { restingWidth ->
                    CompositionLocalProvider(
                        LocalYoinWindowInfo provides LocalYoinWindowInfo.current.forPaneWidth(restingWidth),
                        LocalShellChromeInsets provides PaddingValues(0.dp),
                    ) {
                        if (album) {
                            Box(Modifier.fillMaxSize()) {
                                CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Pane) {
                                    AlbumPage()
                                }
                                DesktopPagePlayActions(
                                    actions = BarPlaySplitActions(
                                        playContainer = MaterialTheme.colorScheme.primary,
                                        playContent = MaterialTheme.colorScheme.onPrimary,
                                        onPlay = {},
                                        onShuffle = {},
                                        menuItems = {},
                                    ),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp),
                                )
                            }
                        } else {
                            HomePage()
                        }
                    }
                },
                panel = {
                    DesktopNowPlayingPanel(
                        pages = pages,
                        page = if (scene == Scene.PanelNote) NowPlayingDetailPage.Note else NowPlayingDetailPage.Lyrics,
                        onPageChange = {},
                        onClose = {},
                    )
                },
                focus = { DesktopFocus(pages = pages, onExit = {}) },
                bar = {
                    DesktopPlayerBar(
                        playing = DesktopNowPlaying(
                            songId = pages.state.songId,
                            title = pages.state.songTitle,
                            artist = pages.state.artist,
                            coverUrl = null,
                            rating = 9.2f,
                            isStarred = true,
                            canLike = true,
                            isPlaying = true,
                            durationMs = pages.state.durationMs,
                        ),
                        positionMs = { 36_000L },
                        bufferedMs = { 120_000L },
                        tools = DesktopBarTools(
                            focusOpen = focus,
                            noteOpen = scene == Scene.PanelNote,
                            playMode = PlayMode.Shuffle,
                        ),
                        actions = bar,
                        volume = DesktopVolume(level = 0.62f),
                    )
                },
            )
        }
    }

    @Composable
    private fun Avatar() {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text("D", color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }

    @Composable
    private fun HomePage() {
        val controller = rememberStandaloneHomeEditController(HomeLayout.Default)
        HomeEditorialContent(
            activities = activities(),
            widgetGrid = jumpBackIn(),
            memoryPill = memoryPill(),
            editController = controller,
            onNavigateToSettings = {},
            onNavigateToMemories = {},
            onAlbumClick = { _, _ -> },
            onArtistClick = {},
            onPlaylistClick = {},
            onSongClick = {},
            buildCoverArtUrl = { "" },
        )
    }

    @Composable
    private fun AlbumPage() {
        val content = album()
        val book = remember { buildAlbumScrapbook(content, scrapbookData(), NOW) }
        AlbumDetailScreen(
            uiState = content,
            onBackClick = {},
            onSongClick = {},
            onToggleStar = {},
            onRetry = {},
            scrapbook = AlbumScrapbookUiState.Ready(book),
        )
    }

    private fun save(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pages(): DesktopNowPlayingPages {
        val state = NowPlayingUiState.Playing(
            songTitle = "灯塔",
            artist = "林间",
            albumName = "夜航",
            coverArtUrl = null,
            isPlaying = true,
            durationMs = 247_000L,
            songId = "subsonic:s1",
            rating = 9.2f,
            isStarred = true,
            lyrics = listOf(
                "雾从海面升起来", "灯塔数着每一艘船", "你说远方只是另一种近", "我把名字留在潮水里",
                "夜航的人不说再见", "只把灯光留给岸边", "风翻过旧船票的背面", "那一行字还没有褪色",
                "北方的信还在路上", "我们在回声里等待", "灯亮了，又暗了",
            ).mapIndexed { i, text -> LyricLine(startMs = 6_000L * i, text = text) },
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = emptyList(),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "subsonic:a1",
            artistId = null,
            activityContext = ActivityContext.None,
        )
        return DesktopNowPlayingPages(
            state = state,
            positionMs = { 20_000L },
            aboutUiState = AboutUiState.Idle,
            notes = listOf(
                note("n1", 12_000L, "雾声进来的那一下，像有人推开了窗"),
                note("n2", 58_000L, "Chorus lands on the second pass"),
            ),
            noteDraft = NoteDraftState(),
            onSeekToMs = {},
            onAboutOpened = {},
            onRetryAbout = {},
            onSaveNote = {},
            onDeleteNote = {},
        )
    }

    private fun note(id: String, at: Long, text: String) = SongNote(
        id = id,
        trackId = "s1",
        content = text,
        createdAt = NOW,
        updatedAt = NOW,
        title = "灯塔",
        artist = "林间",
        positionMs = at,
    )

    private fun railItems(): List<DesktopRailItem> = (1..14).map { i ->
        DesktopRailItem(
            key = "subsonic:a$i",
            kind = when (i % 5) {
                3 -> DesktopRailItem.Kind.Artist
                4 -> DesktopRailItem.Kind.Playlist
                else -> DesktopRailItem.Kind.Album
            },
            title = "Album $i",
            subtitle = "Artist $i",
            coverUrl = null,
        )
    }

    private fun activities(): List<ActivityEvent> {
        val rows = listOf(
            Triple(ActivityEntityType.ALBUM, "Glass Orchard", "The Meridians"),
            Triple(ActivityEntityType.ALBUM, "Harbor Lights", "Kiri Ono"),
            Triple(ActivityEntityType.ARTIST, "The Meridians", ""),
            Triple(ActivityEntityType.PLAYLIST, "雨天通勤", "demo"),
            Triple(ActivityEntityType.ALBUM, "午後のソーダ", "Sora Hayama"),
            Triple(ActivityEntityType.ALBUM, "Velvet Hours", "The Meridians"),
            Triple(ActivityEntityType.ALBUM, "Low Tide Static", "Kiri Ono"),
        )
        return rows.mapIndexed { i, (type, title, subtitle) ->
            ActivityEvent(
                id = i + 1L,
                entityType = type.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = "e$i",
                title = title,
                subtitle = subtitle,
                coverArtId = null,
                albumId = if (type == ActivityEntityType.ALBUM) "a$i" else null,
                timestamp = NOW - (i + 1) * 17 * 60_000L,
            )
        }
    }

    private fun jumpBackIn(): List<HomeWidgetCard> {
        val notes = listOf(
            Triple("Harbor Lights", "Kiri Ono", "Intro loud drums like Glass Orchard"),
            Triple("Satellites", "The Meridians", "the bridge echoes Neon Saints again"),
        )
        val signals = notes.mapIndexed { i, (title, artist, note) ->
            HomeWidgetCard(
                stableId = "s$i",
                entityType = MemoryEntityType.ALBUM,
                title = title,
                subtitle = artist,
                coverArtUrl = null,
                ratingText = listOf("8.4", "7.2")[i],
                ratingBasis = "Nov 23",
                comment = note,
                commentIsHeadline = true,
                expanded = true,
                target = HomeWidgetTarget.MemoryFocus(i.toLong()),
            )
        }
        val covers = (1..20).map { i ->
            HomeWidgetCard(
                stableId = "c$i",
                entityType = listOf(MemoryEntityType.ALBUM, MemoryEntityType.SONG, MemoryEntityType.PLAYLIST)[i % 3],
                title = "Album $i",
                subtitle = "Artist $i",
                coverArtUrl = null,
                target = HomeWidgetTarget.AlbumDetail("subsonic:c$i"),
            )
        }
        return signals + covers
    }

    private fun memoryPill() = HomeMemoryPill(
        latest = latest(1, "Harbor Lights", "Kiri Ono", "8.4"),
        noteCount = 12,
        recall = listOf(
            latest(2, "Glass Orchard", "The Meridians", "7.4"),
            latest(3, "夜航", "林间", "9.0"),
            latest(4, "Northern Field", "Ada Vale", null),
        ),
    )

    private fun latest(id: Long, album: String, artist: String, score: String?) = HomeMemoryPill.Latest(
        sessionId = id,
        albumId = MediaId("subsonic", "m$id"),
        albumName = album,
        artistName = artist,
        coverArtUrl = null,
        scoreKind = if (score == null) MemoryScoreKind.NONE else MemoryScoreKind.ALBUM_RATING,
        scoreText = score,
        writtenAtMillis = NOW - id * 86_400_000L,
    )

    private fun album() = AlbumDetailUiState.Content(
        albumId = "subsonic:a2",
        albumName = "Harbor Lights",
        artistName = "Kiri Ono",
        artistId = "subsonic:artist-1",
        coverArtId = null,
        coverArtUrl = null,
        year = 2021,
        songCount = 8,
        totalDuration = 32 * 60,
        songs = listOf(
            AlbumSong("subsonic:t1", "Morning Static", "Kiri Ono", 1, 245, false),
            AlbumSong("subsonic:t2", "Night Ferry", "Kiri Ono", 2, 211, true),
            AlbumSong("subsonic:t3", "Slow Tide", "Kiri Ono", 3, 239, false),
            AlbumSong("subsonic:t4", "Paper Lanterns", "Kiri Ono", 4, 252, false),
            AlbumSong("subsonic:t5", "Harbor Lights", "Kiri Ono", 5, 288, true),
            AlbumSong("subsonic:t6", "Postcards", "Kiri Ono", 6, 202, false),
            AlbumSong("subsonic:t7", "Pier", "Kiri Ono", 7, 177, false),
            AlbumSong("subsonic:t8", "Low Tide", "Kiri Ono", 8, 306, false),
        ),
        averageTrackRating = 8.4f,
        ratedTrackCount = 4,
        lastPlayedAt = NOW - 3_600_000L,
        userReview = "Warm harbor mornings; the brass sits just behind the voice.",
    )

    private fun scrapbookData() = AlbumScrapbookData(
        ratings = mapOf(t(1) to 8.6f, t(2) to 7.8f, t(3) to 9.1f, t(5) to 7.8f),
        notes = mapOf(
            t(1) to listOf(
                AlbumScrapbookNote("n1", "Static opening before the drums", 34_000, NOW),
                AlbumScrapbookNote("n2", "the kick finally lands here", 72_000, NOW),
            ),
            t(2) to listOf(AlbumScrapbookNote("n3", "Best with headphones, on the last ferry home.", 95_000, NOW)),
            t(5) to listOf(AlbumScrapbookNote("n4", "Side B is the morning after", 12_000, NOW)),
        ),
    )

    private fun t(n: Int) = MediaId("subsonic", "t$n")

    private companion object {
        const val NOW = 1_791_000_000_000L
    }
}
