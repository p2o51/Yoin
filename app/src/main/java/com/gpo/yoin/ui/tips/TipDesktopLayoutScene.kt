package com.gpo.yoin.ui.tips

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.desktop.DesktopBarActions
import com.gpo.yoin.ui.desktop.DesktopBarTools
import com.gpo.yoin.ui.desktop.DesktopLayoutMode
import com.gpo.yoin.ui.desktop.DesktopNowPlaying
import com.gpo.yoin.ui.desktop.DesktopPagePlayActions
import com.gpo.yoin.ui.desktop.DesktopPlayerBar
import com.gpo.yoin.ui.desktop.DesktopRail
import com.gpo.yoin.ui.desktop.DesktopRailItem
import com.gpo.yoin.ui.desktop.DesktopShellScaffold
import com.gpo.yoin.ui.desktop.DesktopTitleRow
import com.gpo.yoin.ui.desktop.DesktopTitleRowState
import com.gpo.yoin.ui.desktop.DesktopVolume
import com.gpo.yoin.ui.desktop.LocalDesktopShell
import com.gpo.yoin.ui.detail.AlbumDesktopDemo
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.AlbumScrapbookUiState
import com.gpo.yoin.ui.detail.LocalAlbumDesktopDemo
import com.gpo.yoin.ui.detail.TrackMenuRecord
import com.gpo.yoin.ui.detail.buildAlbumScrapbook
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.forPaneWidth
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.settings.AppearancePageContent
import com.gpo.yoin.ui.settings.DesktopLayoutSection
import com.gpo.yoin.ui.settings.SettingsContent
import com.gpo.yoin.ui.settings.SettingsFeature
import com.gpo.yoin.ui.settings.SettingsFeaturePageFrame
import com.gpo.yoin.ui.settings.SettingsUiState
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.rememberCoverColorScheme
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The desktop layout: Settings › Appearance on a tablet, the dot turns it on and goes back, and the shell under
 * Settings is the desktop one, on an album. There a tap on a song opens its scrapbook beside the list, a double tap
 * plays it, and a right click (a hold, on a touch screen) opens its menu, which a tap beside it closes.
 *
 * Both screens are the app's: the Settings list and its Appearance page side by side as the window splits them, and
 * the desktop shell's own parts put together as DesktopShellHost does. The choice stays in the demo.
 */
@Composable
internal fun DesktopLayoutDemo(playing: Boolean) {
    val covers = demoCoverUrls()
    val content = remember(covers) {
        demoAlbumPageContent(DesktopAlbum, covers[DesktopAlbum], tracks = DesktopTracks, review = DesktopReview)
            .copy(lastPlayedAt = desktopLastPlayed())
    }
    val records = remember(content) { desktopScrapbookData(content) }
    var step by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf(DesktopLayoutMode.Auto) }
    var settings by remember { mutableStateOf(true) }
    var playingSong by remember { mutableStateOf<String?>(null) }
    var menuSong by remember { mutableStateOf<Int?>(null) }
    val page = remember(content) {
        AlbumDesktopDemo(onSongMenu = { id -> menuSong = content.songs.indexOfFirst { it.id == id } })
    }
    // Both at their ends, where the row and the setting are.
    val listScroll = rememberScrollState(Int.MAX_VALUE)
    val pageScroll = rememberScrollState(Int.MAX_VALUE)
    DemoSteps(step = step, lines = DesktopLayoutSteps) {
        DemoPhone(playing = playing, wide = true, script = {
            menuSong = null
            settings = true
            mode = DesktopLayoutMode.Auto
            step = 0
            listScroll.scrollTo(listScroll.maxValue)
            pageScroll.scrollTo(pageScroll.maxValue)
            delay(400)
            // The shell under Settings starts over once Settings covers it.
            playingSong = null
            page.select(null)
            page.listState.scrollToItem(0)
            // 1. On, then back.
            moveTo("desktopLayout-${DesktopLayoutMode.On.name}")
            delay(250)
            tap { mode = DesktopLayoutMode.On }
            delay(500)
            moveTo("settingsBack")
            delay(200)
            tap { settings = false }
            delay(900)
            // Down to the songs.
            val hero = page.listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }?.size ?: 0
            moveTo("albumStage", fx = 0.42f, fy = 0.8f)
            coroutineScope {
                launch { page.listState.animateScrollBy(hero.toFloat(), tween(ScrollMs)) }
                drag(x.value, y.value - HeroShare, ScrollMs) {}
            }
            // 2. A tap: the song's scrapbook.
            step = 1
            moveTo("albumRow-1", fx = 0.3f)
            delay(300)
            tap { page.select(content.songs[1].id) }
            delay(1_300)
            // 3. A double tap: it plays.
            step = 2
            moveTo("albumRow-3", fx = 0.3f)
            delay(300)
            // As quick as a double tap is: the first press takes no ripple to wait for.
            press.animateTo(1f, tween(60))
            press.animateTo(0f, tween(60))
            delay(40)
            tap { playingSong = content.songs[3].id }
            delay(1_200)
            // 4. A right click, a hold on a touch screen: its menu.
            step = 3
            moveTo("albumRow-0", fx = 0.3f)
            delay(200)
            hold { menuSong = 0 }
            lift()
            delay(900)
            // Beside the menu, on the scrim: it goes down over the shell before the film starts again.
            moveTo(ScrimFx, ScrimFy)
            delay(150)
            tap { menuSong = null }
            lift()
            delay(200)
        }) {
            DemoDesktopShell(
                content = content,
                records = records,
                cover = covers[DesktopAlbum],
                covers = covers,
                page = page,
                playingSong = playingSong,
                onPlaySong = { playingSong = it },
            )
            val menuIndex = menuSong
            // The song stays on the sheet while it goes down.
            var shownIndex by remember { mutableIntStateOf(0) }
            if (menuIndex != null) shownIndex = menuIndex
            val song = content.songs[shownIndex.coerceIn(content.songs.indices)]
            DemoSongSheet(
                open = menuIndex != null,
                onDismiss = { menuSong = null },
                track = demoTrack(0, DemoAlbums[DesktopAlbum], covers[DesktopAlbum]).copy(title = song.title),
                coverUrl = covers[DesktopAlbum],
                groups = demoSongSheetRows(withGoToAlbum = false),
                quickActions = demoSongSheetQuickActions(nowPlaying = false),
                record = TrackMenuRecord(
                    songId = song.id,
                    notes = records.notes[song.recordId()]?.size ?: 0,
                    about = 0,
                    rating = records.ratings[song.recordId()],
                    onRatingCommit = {},
                    onOpenScrapbook = {},
                ),
            )
            AnimatedVisibility(
                visible = settings,
                enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
                exit = YoinMotion.slideOutHorizontally(YoinMotionRole.Standard) { it / 3 } + YoinMotion.fadeOut(YoinMotionRole.Standard),
                modifier = Modifier.matchParentSize(),
            ) {
                DemoSettingsSplit(
                    mode = mode,
                    onChoose = { mode = it },
                    // Back out of Settings: only the demo's desktop shell is behind it.
                    onBack = { if (mode == DesktopLayoutMode.On) settings = false },
                    listScroll = listScroll,
                    pageScroll = pageScroll,
                )
            }
        }
    }
}

/** The four steps' captions (draft copy, pending review). */
internal val DesktopLayoutSteps = listOf(
    R.string.tip_desktop_layout_step_1,
    R.string.tip_desktop_layout_step_2,
    R.string.tip_desktop_layout_step_3,
    R.string.tip_desktop_layout_step_4,
)

/** Settings in a wide window: its list, and the Appearance page open beside it (settingsSplitRatio's 40% at this width). */
@Composable
private fun DemoSettingsSplit(
    mode: DesktopLayoutMode,
    onChoose: (DesktopLayoutMode) -> Unit,
    onBack: () -> Unit,
    listScroll: ScrollState,
    pageScroll: ScrollState,
) {
    val context = LocalContext.current
    val standIn = remember(context) { DemoSettingsContext(context) }
    val window = LocalYoinWindowInfo.current
    CompositionLocalProvider(LocalContext provides standIn) {
        Row(modifier = Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalYoinWindowInfo provides window.forPaneWidth(SettingsListWidth)) {
                SettingsContent(
                    uiState = remember {
                        SettingsUiState.Content(
                            profileCards = DemoAccounts,
                            activeProfileId = DemoAccounts.first().id,
                            canAddProfile = true,
                        )
                    },
                    switchingState = ProfileManager.SwitchState.Idle,
                    providerPickerVisible = false,
                    deleteConfirmState = com.gpo.yoin.ui.settings.DeleteConfirmState.Hidden,
                    onBackClick = onBack,
                    onSwitchToProfile = {},
                    onOpenService = {},
                    onRequestDeleteProfile = {},
                    onShowProviderPicker = {},
                    onHideProviderPicker = {},
                    onDismissSwitchError = {},
                    onDismissDeleteConfirm = {},
                    onConfirmDeleteProfile = {},
                    onClearCache = {},
                    listDetail = true,
                    openFeature = SettingsFeature.Appearance,
                    scrollState = listScroll,
                    backModifier = Modifier.demoTarget("settingsBack"),
                    modifier = Modifier.width(SettingsListWidth).fillMaxHeight(),
                )
            }
            CompositionLocalProvider(LocalYoinWindowInfo provides window.forPaneWidth(SettingsPageWidth)) {
                SettingsFeaturePageFrame(
                    title = stringResource(R.string.settings_section_appearance),
                    onBackClick = {},
                    scrollState = pageScroll,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    AppearancePageContent(
                        demoDesktopLayout = { DesktopLayoutSection(mode = mode, onChoose = onChoose) },
                    )
                }
            }
        }
    }
}

/** The app's context without its container: the Settings rows show their own fallbacks, not this device's sync and storage. */
private class DemoSettingsContext(base: Context) : ContextWrapper(base) {
    override fun getApplicationContext(): Context = this
}

/** The desktop shell on an album's page, assembled as DesktopShellHost assembles it. */
@Composable
private fun DemoDesktopShell(
    content: AlbumDetailUiState.Content,
    records: AlbumScrapbookData,
    cover: String,
    covers: List<String>,
    page: AlbumDesktopDemo,
    playingSong: String?,
    onPlaySong: (String) -> Unit,
) {
    val book = remember(content, records) { buildAlbumScrapbook(content, records, nowMillis = DesktopNow) }
    val railItems = remember(covers) { desktopDemoRail(covers) }
    // Before the double tap, the song of another album waits in the bar.
    val song = content.songs.firstOrNull { it.id == playingSong }
    val bar = DesktopNowPlaying(
        songId = song?.id ?: "tip-desktop-before",
        title = song?.title ?: DemoTrackTitles[0],
        artist = song?.artist ?: DemoAlbums[0].artist,
        coverUrl = if (song != null) cover else covers[0],
        rating = if (song != null) records.ratings[song.recordId()] else 8.6f,
        isStarred = false,
        canLike = true,
        isPlaying = song != null,
        durationMs = (song?.duration ?: 214) * 1_000L,
    )
    val position = remember(playingSong) { mutableLongStateOf(0L) }
    LaunchedEffect(playingSong) {
        while (playingSong != null) {
            delay(TickMs)
            position.longValue += TickMs
        }
    }
    val scheme = rememberCoverColorScheme(cover) ?: MaterialTheme.colorScheme
    CompositionLocalProvider(LocalDesktopShell provides true, LocalAlbumDesktopDemo provides page) {
        DesktopShellScaffold(
            panelOpen = false,
            focusOpen = false,
            topStrip = {
                DesktopTitleRow(
                    state = DesktopTitleRowState(
                        canGoBack = true,
                        canGoForward = false,
                        homeSelected = false,
                        librarySelected = false,
                        greeting = stringResource(R.string.home_greeting_evening),
                    ),
                    onBack = {},
                    onForward = {},
                    onHome = {},
                    onLibrary = {},
                    onSearch = {},
                    onShortcuts = {},
                    onSettings = {},
                    account = { HomeAccountButton(card = DemoAccounts.first(), onClick = {}) },
                    captionControls = PaddingValues(0.dp),
                )
            },
            rail = { expanded ->
                DesktopRail(
                    items = railItems,
                    expanded = expanded,
                    onToggleExpanded = {},
                    openKey = railItems[DesktopAlbum].key,
                    playingKey = if (song != null) railItems[DesktopAlbum].key else railItems[0].key,
                    onOpen = {},
                )
            },
            stage = { restingWidth ->
                CompositionLocalProvider(
                    LocalYoinWindowInfo provides LocalYoinWindowInfo.current.forPaneWidth(restingWidth),
                    LocalShellChromeInsets provides PaddingValues(0.dp),
                ) {
                    Box(modifier = Modifier.fillMaxSize().consumeWindowInsets(WindowInsets.safeDrawing).demoTarget("albumStage")) {
                        DemoDetailHost {
                            AlbumDetailScreen(
                                uiState = content,
                                onBackClick = {},
                                onSongClick = onPlaySong,
                                onToggleStar = {},
                                onRetry = {},
                                currentTrackId = song?.id,
                                isPlaying = song != null,
                                notedSongIds = remember(content) { setOf(content.songs[1].id) },
                                scrapbook = AlbumScrapbookUiState.Ready(book),
                            )
                        }
                        DesktopPagePlayActions(
                            actions = BarPlaySplitActions(
                                playContainer = scheme.primary,
                                playContent = scheme.onPrimary,
                                onPlay = {},
                                onShuffle = {},
                                menuItems = {},
                            ),
                            modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp),
                        )
                    }
                }
            },
            panel = {},
            focus = {},
            bar = {
                DesktopPlayerBar(
                    playing = bar,
                    positionMs = { if (song != null) position.longValue else DemoStartMs },
                    bufferedMs = { bar.durationMs },
                    tools = DesktopBarTools(playMode = PlayMode.RepeatAll),
                    actions = DesktopBarActions(),
                    volume = DesktopVolume(level = 0.62f),
                )
            },
        )
    }
}

private fun desktopDemoRail(covers: List<String>): List<DesktopRailItem> = DemoAlbums.mapIndexed { i, album ->
    DesktopRailItem(
        key = "${MediaId.PROVIDER_SUBSONIC}:tip-al$i",
        kind = DesktopRailItem.Kind.Album,
        title = album.name,
        subtitle = album.artist,
        coverUrl = covers[i],
    )
}

private fun AlbumSong.recordId() = MediaId(MediaId.PROVIDER_SUBSONIC, id.substringAfter(':'))

private fun desktopScrapbookData(content: AlbumDetailUiState.Content): AlbumScrapbookData {
    val ids = content.songs.map { it.recordId() }
    return AlbumScrapbookData(
        ratings = mapOf(ids[0] to 8.2f, ids[1] to 8.8f, ids[3] to 9.1f),
        notes = mapOf(ids[1] to listOf(AlbumScrapbookNote("tip-dn-1", DesktopSongNote, 64_000, 1L))),
        playCounts = mapOf(ids[0] to 6, ids[1] to 9, ids[3] to 4),
    )
}

/** Last night, so the header has a time for the plays the scrapbook counts. */
private fun desktopLastPlayed(): Long =
    LocalDate.now().minusDays(1).atTime(21, 40).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

private const val DesktopAlbum = 1
private const val DesktopTracks = 8
private const val DesktopReview = "Paper lanterns in every chorus." // i18n-allow: demo note words
private const val DesktopSongNote = "The brushes come in like rain" // i18n-allow: demo note words
private const val DesktopNow = 1_797_000_000_000L
private const val TickMs = 200L

/** settingsSplitRatio for this window, and the page beside it. */
private val SettingsListWidth = 384.dp
private val SettingsPageWidth = 576.dp

/** The pull that brings the songs up: how long, and how far the dot goes (fraction of the screen's height). */
private const val ScrollMs = 600
private const val HeroShare = 0.36f

/** Beside the song's menu, which is 640dp wide in the middle of 960. */
private const val ScrimFx = 0.92f
private const val ScrimFy = 0.5f
