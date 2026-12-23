package com.gpo.yoin.ui.tips

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.style.TextOverflow
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.library.LocalLibraryKindFilter

import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.library.SearchTileActions
import com.gpo.yoin.ui.library.SearchAllTiles
import com.gpo.yoin.shared.search.fragment
import com.gpo.yoin.data.search.buildSearchPage
import com.gpo.yoin.shared.search.SearchScore
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.data.search.SearchPage
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.shared.search.NoteSearchHit
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.shared.search.MemorySearchHit
import com.gpo.yoin.shared.search.MemoryHitField
import com.gpo.yoin.shared.search.MemoryAttachment
import com.gpo.yoin.shared.search.MatchTier
import com.gpo.yoin.shared.search.MatchStrength
import com.gpo.yoin.shared.search.LedgerMarkKind
import com.gpo.yoin.shared.search.LedgerMark
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInAccountChoice
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.release.ReleaseType
import com.gpo.yoin.ui.library.SearchLinkRewriteText
import com.gpo.yoin.ui.openin.OpenInCard
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.player.continueon.ContinueOnPrompt
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.continueon.ContinueOnCard
import com.gpo.yoin.ui.continueon.sampleContinueOnPrompt
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.AlbumBarHeaderTwin
import com.gpo.yoin.ui.detail.AlbumBarTitleLift
import com.gpo.yoin.ui.detail.AlbumTrackCountLabel
import com.gpo.yoin.ui.detail.AlbumTrackRow
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryItem
import com.gpo.yoin.ui.library.LibrarySearchFilter
import com.gpo.yoin.ui.library.LibrarySearchChipRow
import com.gpo.yoin.ui.library.LibrarySearchScope
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Library and an album page on the demo phone. Library is the real
 * LibraryContent over made-up albums, under the real bar; the album page is
 * the real header and track rows under the detail pose of the same bar.
 */

/** Long-press a song on an album → its song sheet. */
@Composable
internal fun SongMenuDemo(playing: Boolean) {
    var open by remember { mutableStateOf(false) }
    var openRow by remember { mutableIntStateOf(0) }
    val album = DemoAlbums[1]
    val cover = demoCoverUrl(album)
    DemoPhone(playing = playing, script = {
        open = false
        delay(300)
        moveTo("row2", fx = 0.45f)
        hold {
            openRow = 2
            open = true
        }
        lift()
        delay(1_800)
        moveTo("row0", fx = 0.5f)
        tap { open = false }
        delay(500)
    }) {
        DemoAlbumPage(album = album, cover = cover, onLongPressRow = {
            openRow = it
            open = true
        })
        DemoSongSheet(
            open = open,
            onDismiss = { open = false },
            track = demoTrack(openRow, album, cover),
            coverUrl = cover,
            groups = demoSongSheetRows(withGoToAlbum = false),
            quickActions = demoSongSheetQuickActions(nowPlaying = false),
        )
    }
}

/**
 * The desktop layout's album page (D8): a click selects a song (its scrapbook opens beside the list on the real
 * page), a double click plays it, a right click — a hold here — opens its menu.
 */
@Composable
internal fun DesktopAlbumClicksDemo(playing: Boolean) {
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var nowPlaying by remember { mutableStateOf<Int?>(null) }
    val album = DemoAlbums[1]
    val cover = demoCoverUrl(album)
    DemoPhone(playing = playing, script = {
        open = false
        selected = null
        nowPlaying = null
        delay(300)
        moveTo("row1", fx = 0.45f)
        tap { selected = 1 }
        delay(900)
        moveTo("row3", fx = 0.45f)
        tap { selected = 3 }
        tap { nowPlaying = 3 }
        delay(1_100)
        moveTo("row5", fx = 0.45f)
        hold { open = true }
        lift()
        delay(1_800)
        moveTo("row0", fx = 0.5f)
        tap { open = false }
        delay(500)
    }) {
        DemoAlbumPage(
            album = album,
            cover = cover,
            onLongPressRow = { open = true },
            selectedRow = selected,
            playingRow = nowPlaying,
        )
        DemoSongSheet(
            open = open,
            onDismiss = { open = false },
            track = demoTrack(5, album, cover),
            coverUrl = cover,
            groups = demoSongSheetRows(withGoToAlbum = false),
            quickActions = demoSongSheetQuickActions(nowPlaying = false),
        )
    }
}

/**
 * Long-press the mini player in the bar → the playing song's sheet, as Now
 * Playing's cover gives it but without the player group (owner 2026-11-03).
 */
@Composable
internal fun MiniPlayerMenuDemo(playing: Boolean) {
    var open by remember { mutableStateOf(false) }
    val album = DemoAlbums[0]
    val cover = demoCoverUrl(album)
    val track = remember(cover) { demoTrack(0, album, cover) }
    DemoPhone(playing = playing, script = {
        open = false
        delay(300)
        moveTo("bar", fx = MiniPlayerFx)
        hold { open = true }
        // Gone the frame the sheet starts up, so it never sits on a row.
        hide()
        delay(1_800)
        moveTo(0.5f, 0.12f)
        tap { open = false }
        lift()
        delay(500)
    }) {
        DemoLibraryPage(
            gridState = rememberLazyGridState(),
            onSearch = {},
            nowPlaying = track,
            playing = playing,
            onMiniPlayerLongPress = { open = true },
        )
        DemoSongSheet(
            open = open,
            onDismiss = { open = false },
            track = track,
            coverUrl = cover,
            groups = demoSongSheetRows(withGoToAlbum = true, nowPlaying = true),
            quickActions = demoSongSheetQuickActions(nowPlaying = true),
        )
    }
}

/**
 * Subsonic downloads from a song's sheet: long-press a song, tap Download,
 * and the next time the sheet says Remove download (OfflineToggle's labels).
 */
@Composable
internal fun DownloadsDemo(playing: Boolean) {
    var open by remember { mutableStateOf(false) }
    var downloaded by remember { mutableStateOf(false) }
    val album = DemoAlbums[1]
    val cover = demoCoverUrl(album)
    val addToPlaylist = stringResource(R.string.detail_menu_add_to_playlist)
    val download = stringResource(R.string.offline_download)
    val remove = stringResource(R.string.offline_remove_download)
    val baseRows = demoSongSheetRows(withGoToAlbum = false)
    val groups = remember(baseRows, downloaded, download, remove, addToPlaylist) {
        val offline = if (downloaded) {
            TrackMenuRow(remove, YoinSymbols.DownloadDone) { downloaded = false }
        } else {
            TrackMenuRow(download, YoinSymbols.Download) { downloaded = true }
        }
        listOf(listOf(TrackMenuRow(addToPlaylist, YoinSymbols.Playlist) {}, offline)) + baseRows.drop(1)
    }
    DemoPhone(playing = playing, script = {
        open = false
        downloaded = false
        delay(300)
        moveTo("row2", fx = 0.45f)
        hold { open = true }
        // Off the song the moment the sheet is up, so the dot never sits on its buttons.
        moveTo("offline", fx = 0.4f)
        delay(250)
        tap {}
        // The row answers first; the sheet goes down once the dot has left it.
        downloaded = true
        lift()
        open = false
        delay(900)
        moveTo("row2", fx = 0.45f)
        hold { open = true }
        moveTo("offline", fx = 0.4f)
        delay(300)
        lift()
        delay(1_800)
        // Close on the scrim above the sheet, not on the sheet's header.
        moveTo(0.5f, 0.12f)
        tap { open = false }
        hide()
        delay(500)
    }) {
        DemoAlbumPage(album = album, cover = cover, onLongPressRow = { open = true })
        DemoSongSheet(
            open = open,
            onDismiss = { open = false },
            track = demoTrack(2, album, cover),
            coverUrl = cover,
            groups = groups,
            quickActions = demoSongSheetQuickActions(nowPlaying = false),
            rowModifier = { row -> if (row.label == download || row.label == remove) Modifier.demoTarget("offline") else Modifier },
            onRowClick = { row -> row.onClick() },
        )
    }
}

/**
 * Continue On: another device hands its song over, the card comes up over Library, and
 * "Continue here" takes it (the other device pauses).
 */
@Composable
internal fun ContinueOnDemo(playing: Boolean) {
    var card by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    val album = DemoAlbums[2]
    val cover = demoCoverUrl(album)
    val prompt = remember(album, cover, starting) {
        sampleContinueOnPrompt(
            title = DemoTrackTitles[0],
            artist = album.artist,
            album = album.name,
            coverUrl = cover,
            stage = if (starting) ContinueOnPrompt.Stage.Starting else ContinueOnPrompt.Stage.Asking,
        )
    }
    DemoPhone(playing = playing, script = {
        card = false
        starting = false
        delay(700)
        card = true
        delay(1_400)
        moveTo("continueHere")
        tap { starting = true }
        lift()
        delay(700)
        card = false
        delay(1_600)
        hide()
    }) {
        DemoLibraryPage(gridState = rememberLazyGridState(), onSearch = {})
        ContinueOnCard(
            prompt = prompt.takeIf { card },
            onContinue = { starting = true },
            onDismiss = { card = false },
            continueModifier = Modifier.demoTarget("continueHere"),
        )
    }
}

/** Long-press Library in the bar → search. */
@Composable
internal fun LibrarySearchDemo(playing: Boolean) {
    var searching by remember { mutableStateOf(false) }
    DemoPhone(playing = playing, script = {
        searching = false
        delay(300)
        moveTo("bar", fx = 0.75f)
        hold { searching = true }
        lift()
        delay(1_800)
        moveTo("searchBack")
        tap { searching = false }
        delay(500)
    }) {
        DemoLibraryPage(
            gridState = rememberLazyGridState(),
            onSearch = { searching = true },
        )
        DemoLibrarySearch(visible = searching, onClose = { searching = false })
    }
}

/**
 * Pull Library down from the top: the view is read again, and the real pull
 * indicator turns under the chips meanwhile. The phone has no service behind
 * it, so a pull — the dot's, or the user's — reads for a moment and is done.
 */
@Composable
internal fun LibraryRefreshDemo(playing: Boolean) {
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            delay(DemoRefreshMs)
            refreshing = false
        }
    }
    DemoPhone(playing = playing, script = {
        refreshing = false
        delay(300)
        moveTo("libraryBody", fy = 0.3f)
        drag(at("libraryBody", fy = 0.3f).x, at("libraryBody", fy = 0.55f).y, ms = 700) {}
        refreshing = true
        lift()
        delay(DemoRefreshMs + 1_200)
    }) {
        DemoLibraryPage(
            gridState = rememberLazyGridState(),
            onSearch = {},
            isRefreshing = refreshing,
            onRefresh = { refreshing = true },
        )
    }
}

/**
 * Keyboard shortcuts: Space pauses and plays the mini player, Ctrl + → moves
 * it to the next song, Ctrl + K opens search — a keyboard's keys as keycaps
 * on a tray of their own that the bar sits on, pressed by the dot (or the user).
 */
@Composable
internal fun KeyboardShortcutsDemo(playing: Boolean) {
    var paused by remember { mutableStateOf(false) }
    var song by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf<DemoKey?>(null) }
    val grid = rememberLazyGridState()
    val density = LocalDensity.current
    // The keys' row as measured (the keycaps and the room under them for the bar),
    // and the tray's height around it: settled on the grid's rows as they lie.
    var keysPx by remember { mutableIntStateOf(0) }
    val trayPx = remember { Animatable(0f) }
    val traySpring = YoinMotion.spatialSpring<Float>()
    LaunchedEffect(grid, density) {
        snapshotFlow {
            val info = grid.layoutInfo
            keycapTrayHeightPx(
                rows = info.visibleItemsInfo.map { it.offset.y..(it.offset.y + it.size.height) },
                gridEndPx = info.viewportEndOffset,
                keysPx = keysPx,
                roomPx = with(density) { KeycapTrayPadding.roundToPx() },
                gapPx = with(density) { KeycapTrayRowGap.roundToPx() },
            )
        }.collect { target ->
            if (target <= 0) return@collect
            // The first height is the tray as it opens; a later one (the grid moved) springs.
            if (trayPx.value <= 0f) trayPx.snapTo(target.toFloat()) else trayPx.animateTo(target.toFloat(), traySpring)
        }
    }
    val album = DemoAlbums[0]
    val cover = demoCoverUrl(album)
    val track = remember(cover, song) { demoTrack(song, album, cover) }
    val press: (DemoKey) -> Unit = { key ->
        when (key) {
            DemoKey.Space -> paused = !paused
            DemoKey.Next -> song += 1
            DemoKey.Search -> searching = true
        }
    }
    DemoPhone(playing = playing, script = {
        paused = false
        song = 0
        searching = false
        delay(300)
        DemoKey.entries.forEach { key ->
            moveTo(key.name)
            tap {
                pressed = key
                press(key)
            }
            pressed = null
            delay(if (key == DemoKey.Search) 1_600 else 900)
        }
        moveTo("searchBack")
        tap { searching = false }
        delay(600)
        // Space again: the bar plays on.
        moveTo(DemoKey.Space.name)
        tap {
            pressed = DemoKey.Space
            press(DemoKey.Space)
        }
        pressed = null
        lift()
        delay(500)
    }) {
        DemoLibraryPage(
            gridState = grid,
            onSearch = { searching = true },
            nowPlaying = track,
            playing = !paused,
            underBar = {
                // The keys' own tray, filled, from the phone's bottom edge up past
                // the album grid's last row: the bar sits on it, the keys above the bar.
                // Its top edge falls between two rows of the grid, never across one.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(
                            if (trayPx.value > 0f) {
                                Modifier.height(with(density) { trayPx.value.toDp() })
                            } else {
                                Modifier.padding(top = KeycapTrayPadding)
                            },
                        )
                        .background(
                            MaterialTheme.colorScheme.surfaceContainer,
                            RoundedCornerShape(topStart = KeycapTrayCorner, topEnd = KeycapTrayCorner),
                        ),
                ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { keysPx = it.height }
                        .padding(bottom = KeycapLift),
                    horizontalArrangement = Arrangement.spacedBy(KeycapGap, Alignment.CenterHorizontally),
                ) {
                    DemoKey.entries.forEach { key ->
                        DemoKeycaps(
                            key = key,
                            pressed = pressed == key,
                            onPress = { press(key) },
                            modifier = Modifier.demoTarget(key.name),
                        )
                    }
                }
                }
            },
        )
        DemoLibrarySearch(visible = searching, onClose = { searching = false })
    }
}

/** The three chords the demo presses (ShellShortcut: PlayPause, Next, Search). */
private enum class DemoKey { Space, Next, Search }

/** One chord as a keyboard's keycaps side by side; pressing either presses the chord. */
@Composable
private fun DemoKeycaps(key: DemoKey, pressed: Boolean, onPress: () -> Unit, modifier: Modifier = Modifier) {
    val labels = when (key) {
        DemoKey.Space -> listOf(stringResource(R.string.shortcut_key_space))
        DemoKey.Next -> listOf("Ctrl", "→")
        DemoKey.Search -> listOf("Ctrl", "K")
    }
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (pressed) scheme.primaryContainer else scheme.surfaceContainerHighest,
        YoinMotion.fastEffectsSpec(),
        label = "keycap",
    )
    val content by animateColorAsState(
        if (pressed) scheme.onPrimaryContainer else scheme.onSurface,
        YoinMotion.fastEffectsSpec(),
        label = "keycapText",
    )
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(KeycapInnerGap)) {
        labels.forEach { label ->
            Surface(
                onClick = onPress,
                shape = MaterialTheme.shapes.small,
                color = container,
                contentColor = content,
                modifier = Modifier.handPointer(),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .defaultMinSize(minWidth = KeycapMinSize, minHeight = KeycapMinSize)
                        .wrapContentSize()
                        .padding(horizontal = 10.dp),
                )
            }
        }
    }
}

/** Scroll Library: the cards sink under the tide line below its header. */
@Composable
internal fun ScrollEdgeDemo(playing: Boolean) {
    val grid = rememberLazyGridState()
    val travel = with(LocalDensity.current) { ScrollTravel.toPx() }
    DemoPhone(playing = playing, script = {
        grid.scrollToItem(0)
        delay(300)
        moveTo("libraryBody", fy = 0.7f)
        coroutineScope {
            launch { grid.animateScrollBy(travel, tween(1_100)) }
            drag(at("libraryBody", fy = 0.25f).x, at("libraryBody", fy = 0.25f).y, ms = 1_100) {}
        }
        lift()
        delay(1_200)
        grid.animateScrollBy(-travel, tween(900))
        delay(400)
    }) {
        DemoLibraryPage(gridState = grid, onSearch = {})
    }
}

@Composable
internal fun BoxScope.DemoLibraryPage(
    gridState: LazyGridState,
    onSearch: () -> Unit,
    nowPlaying: Track? = null,
    playing: Boolean = false,
    onMiniPlayerLongPress: (() -> Unit)? = null,
    underBar: @Composable BoxScope.() -> Unit = {},
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    initialTab: LibraryTab = LibraryTab.All,
    withReleaseKinds: Boolean = false,
    // False for a scene that lays out the bar itself.
    withBar: Boolean = true,
) {
    val baseAlbums = demoLibraryAlbums()
    val albums = remember(baseAlbums, withReleaseKinds) {
        if (!withReleaseKinds) {
            baseAlbums
        } else {
            val kinds = listOf(
                ReleaseType.Album,
                ReleaseType.EP,
                ReleaseType.Single,
                ReleaseType.Compilation,
                ReleaseType.Album,
                ReleaseType.EP,
            )
            baseAlbums.mapIndexed { i, album -> album.copy(releaseType = kinds[i % kinds.size]) }
        }
    }
    var tab by remember(initialTab) { mutableStateOf(initialTab) }
    val state = remember(albums, tab, isRefreshing) {
        val items = buildList<LibraryItem> {
            albums.forEachIndexed { i, album ->
                add(LibraryItem.AlbumItem(album))
                if (i % 3 == 1) DemoLibraryArtists.getOrNull(i / 3)?.let { add(LibraryItem.ArtistItem(it)) }
            }
        }
        LibraryUiState.Content(
            selectedTab = tab,
            artists = DemoLibraryArtists,
            albums = albums,
            songs = emptyList(),
            playlists = emptyList(),
            favorites = null,
            searchQuery = "",
            searchResults = null,
            isSearching = false,
            allItems = items,
            isRefreshing = isRefreshing,
        )
    }
    LibraryContent(
        uiState = state,
        onTabSelected = { tab = if (tab == it) LibraryTab.All else it },
        onSearchQueryChanged = {},
        onClearSearch = {},
        onNavigateToSettings = {},
        onArtistClick = {},
        onAlbumClick = {},
        onPlaylistClick = {},
        onSongClick = {},
        onRetry = {},
        onRefresh = onRefresh,
        coverArtUrlBuilder = null,
        allGridState = gridState,
        modifier = Modifier.matchParentSize().demoTarget("libraryBody"),
    )
    // The search pill opens the app's full-screen search, a window of its
    // own: here it opens the phone's search instead.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .topBarsPadding()
            .height(SearchPillBand)
            .pointerInput(onSearch) {
                awaitEachGesture {
                    awaitFirstDown(pass = PointerEventPass.Initial).consume()
                    val up = awaitPointerEvent(PointerEventPass.Initial)
                    up.changes.forEach { it.consume() }
                    onSearch()
                }
            },
    )
    underBar()
    if (withBar) YoinButtonGroup(
        selectedSection = YoinSection.LIBRARY,
        currentTrackId = nowPlaying?.id?.toString(),
        currentTrackTitle = nowPlaying?.title,
        currentTrackArtist = nowPlaying?.artist,
        currentTrackCoverArtUrl = (nowPlaying?.coverArt as? CoverRef.Url)?.url,
        isPlaybackReady = nowPlaying != null,
        connectionErrorMessage = null,
        playbackProgress = if (nowPlaying != null) MiniPlayerProgress else 0f,
        isPlaying = playing && nowPlaying != null,
        onHomeClick = {},
        onNowPlayingClick = {},
        onLibraryClick = {},
        onLibraryLongClick = onSearch,
        onNowPlayingLongClick = onMiniPlayerLongPress,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .demoTarget("bar"),
    )
}

/**
 * Library's full-screen search as it opens (M3's ExpandedFullScreenSearchBar
 * is a window of its own, so the phone draws its look): the input row with
 * the back arrow and the library placeholder, and the real filter chips.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.DemoLibrarySearch(visible: Boolean, onClose: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = YoinMotion.fadeIn(YoinMotionRole.Standard) +
            YoinMotion.scaleIn(YoinMotionRole.Expressive, initialScale = 0.94f),
        exit = YoinMotion.fadeOut(YoinMotionRole.Standard) +
            YoinMotion.scaleOut(YoinMotionRole.Standard, targetScale = 0.94f),
        modifier = Modifier.matchParentSize(),
    ) {
        Surface(color = SearchBarDefaults.colors().containerColor, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.topBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SearchBarDefaults.InputFieldHeight + 16.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.demoTarget("searchBack").handPointer()) {
                        Icon(imageVector = YoinSymbols.Back, contentDescription = null)
                    }
                    Text(
                        text = stringResource(R.string.library_search_placeholder_library),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                var filter by remember { mutableStateOf(LibrarySearchFilter.All) }
                LibrarySearchChipRow(
                    catalogScope = null,
                    selectedScope = LibrarySearchScope.CurrentLibrary,
                    onScopeSelected = {},
                    filters = LibrarySearchFilter.entries,
                    selectedFilter = filter,
                    onFilterSelected = { filter = it },
                    extra = null,
                    onExtraSelected = {},
                    fillCanvas = false,
                    showInbox = true,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
    }
}

/** The album page with its track list up: the header on the album's band, the rows, the detail bar. */
@Composable
internal fun BoxScope.DemoAlbumPage(
    album: DemoAlbum,
    cover: String,
    onLongPressRow: (Int) -> Unit,
    selectedRow: Int? = null,
    playingRow: Int? = null,
) {
    val accent = DemoAlbumAccent
    val songs = remember(album) {
        List(7) { i ->
            AlbumSong(
                id = "tip-song-$i",
                title = DemoTrackTitles[i],
                artist = album.artist,
                trackNumber = i + 1,
                duration = 180 + i * 23,
                isStarred = i == 1,
            )
        }
    }
    ExpressivePageBackground(modifier = Modifier.matchParentSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxWidth().background(accent)) {
                AlbumBarHeaderTwin(
                    albumName = album.name,
                    artistName = album.artist,
                    releaseDate = "2024",
                    pageFraction = { 0f },
                    selectedPage = 0,
                    pageCount = 2,
                    titleEndRoom = 64.dp,
                    titleEndProgress = { 1f },
                    // Docked: the title has risen into the bar, as on the real page.
                    lift = { 1f },
                )
                ExpressiveMediaArtwork(
                    model = cover,
                    contentDescription = null,
                    shape = YoinArtworkShapes.Thumb,
                    fallbackIcon = YoinSymbols.Album,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .topBarsPadding()
                        .padding(top = 12.dp - AlbumBarTitleLift, end = 16.dp)
                        .size(48.dp),
                )
            }
            Column(modifier = Modifier.padding(horizontal = 8.dp)) {
                AlbumTrackCountLabel(
                    count = songs.size,
                    totalDurationSeconds = songs.sumOf { it.duration ?: 0 },
                    modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 10.dp),
                )
                songs.forEachIndexed { index, song ->
                    AlbumTrackRow(
                        index = index,
                        song = song,
                        hasNote = index == 3,
                        isNowPlaying = index == playingRow,
                        accent = accent,
                        onClick = {},
                        onLongClick = { onLongPressRow(index) },
                        onToggleStar = {},
                        showArtist = false,
                        isPlaying = index == playingRow,
                        isHighlighted = index == selectedRow,
                        modifier = Modifier.demoTarget("row$index"),
                    )
                }
            }
        }
        YoinButtonGroup(
            selectedSection = YoinSection.HOME,
            currentTrackId = null,
            currentTrackTitle = null,
            currentTrackArtist = null,
            currentTrackCoverArtUrl = null,
            isPlaybackReady = false,
            connectionErrorMessage = null,
            chromeProgress = { 1f },
            playSplitActions = remember {
                BarPlaySplitActions(
                    playContainer = accent,
                    playContent = Color.White,
                    onPlay = {},
                    onShuffle = {},
                    menuItems = {},
                )
            },
            onHomeClick = {},
            onNowPlayingClick = {},
            onLibraryClick = {},
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/** The album page's band and accent, as the cover of [DemoAlbums]`[1]` gives it. */
private val DemoAlbumAccent = Color(0xFF9C3826)

/** Where the mini player sits across the bar (Home | mini player | Library). */
internal const val MiniPlayerFx = 0.5f

/** How far into its song the mini player's ring stands. */
internal const val MiniPlayerProgress = 0.35f

/** The collapsed search pill's band under the status bar. */
private val SearchPillBand = 64.dp

/** How long a pull on the demo phone "reads" before the indicator goes. */
private const val DemoRefreshMs = 1_400L

/** How far the scroll-edge demo scrolls Library. */
private val ScrollTravel = 360.dp

/** The keycaps sit this far above the phone's bottom edge, clear of the bar. */
private val KeycapLift = 132.dp

/** The keycaps' tray: its top corners and the room above the keys. */
private val KeycapTrayCorner = 28.dp
private val KeycapTrayPadding = 16.dp

/** The tray's edge sits this far above a row it would have crossed (half the grid's row gap). */
private val KeycapTrayRowGap = 8.dp

/**
 * The keycap tray's height in px, so its top edge falls between two rows of
 * the album grid, never across one. [rows] are the grid's items, top to bottom
 * in px from the same origin as [gridEndPx] (the grid's bottom edge, where the
 * tray's bottom is); [keysPx] is the keys' row with the room under it for the
 * bar. The tray holds [roomPx] above the keys; where its edge would cross a
 * row, it covers that row too, its edge [gapPx] above it. 0 before the keys
 * are measured.
 */
internal fun keycapTrayHeightPx(
    rows: List<IntRange>,
    gridEndPx: Int,
    keysPx: Int,
    roomPx: Int,
    gapPx: Int,
): Int {
    if (keysPx <= 0) return 0
    val natural = keysPx + roomPx
    val edge = gridEndPx - natural
    val crossed = rows.filter { it.first < edge && it.last > edge }
    if (crossed.isEmpty()) return natural
    return gridEndPx - crossed.minOf { it.first } + gapPx
}
private val KeycapGap = 12.dp
private val KeycapInnerGap = 4.dp
private val KeycapMinSize = 40.dp


/**
 * Search finds what you wrote (#Yoin:#18): "light" typed, the songs and albums come up as Home's tiles —
 * a note on Lanterns and a review of Golden Hour beside their covers, the hit inked like a marker pen.
 */
@Composable
internal fun MemorySearchDemo(playing: Boolean) {
    val word = "light"
    var typed by remember { mutableStateOf(0) }
    val covers = demoCoverUrls()
    val page = remember(covers) { memorySearchDemoPage(word, covers) }
    DemoPhone(playing = playing, script = {
        typed = 0
        delay(500)
        repeat(word.length) {
            delay(140)
            typed++
        }
        delay(3_200)
    }) {
        Surface(color = SearchBarDefaults.colors().containerColor, modifier = Modifier.matchParentSize()) {
            Column(modifier = Modifier.topBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SearchBarDefaults.InputFieldHeight + 16.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(imageVector = YoinSymbols.Back, contentDescription = null, modifier = Modifier.padding(12.dp))
                    Text(
                        text = word.take(typed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                AnimatedVisibility(
                    visible = typed == word.length,
                    enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
                    exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
                ) {
                    SearchAllTiles(
                        page = page,
                        query = SearchQuery(word),
                        listState = rememberLazyListState(),
                        actions = MemorySearchDemoActions,
                        coverArtUrlBuilder = null,
                    )
                }
            }
        }
    }
}

private val MemorySearchDemoActions = SearchTileActions(
    onSong = {},
    onSongLongClick = null,
    onNote = { _, _ -> },
    onAlbum = { _, _ -> },
    onLedgerAlbum = {},
    onArtist = {},
    onPlaylist = {},
    onShowAll = {},
)

private fun memorySearchDemoPage(word: String, covers: List<String>): SearchPage {
    val query = SearchQuery(word)
    val profile = "tip"
    fun album(index: Int) = DemoAlbums[index].let { demo ->
        Album(
            id = MediaId.subsonic("tip-album-$index"),
            name = demo.name,
            artist = demo.artist,
            artistId = null,
            coverArt = CoverRef.Url(covers[index]),
            songCount = 10,
            durationSec = null,
            year = 2024,
            genre = null,
        )
    }
    val harbour = album(0)
    val golden = album(4)
    val night = album(3)
    val tracks = listOf(
        demoTrack(0, DemoAlbums[0], covers[0]),
        demoTrack(7, DemoAlbums[4], covers[4]),
        demoTrack(5, DemoAlbums[1], covers[1]),
    )
    val noteText = "The light through the blinds, right here"
    val note = NoteSearchHit(
        entryId = "tip-note",
        profileId = profile,
        provider = MediaId.PROVIDER_SUBSONIC,
        songId = tracks[2].id.rawId,
        trackTitle = tracks[2].title,
        album = null,
        positionMs = 84_000L,
        fragment = query.fragment(query.match(noteText)) ?: SearchFragment(noteText, IntRange.EMPTY),
        score = SearchScore(MatchTier.Body, MatchStrength.WordPrefix),
        at = 0L,
        isOtherAccount = false,
    )
    val reviewText = "Late summer, the last light on the water"
    val ledgerGolden = MemoryLedgerAlbum(profile, MediaId.PROVIDER_SUBSONIC, golden.id.rawId, golden.name, golden.artist.orEmpty(), null)
    val memory = MemorySearchHit(
        album = ledgerGolden,
        field = MemoryHitField.Review,
        entryId = "tip-review",
        fragment = query.fragment(query.match(reviewText)) ?: SearchFragment(reviewText, IntRange.EMPTY),
        score = SearchScore(MatchTier.Body, MatchStrength.WordPrefix),
        title = "Summer's end",
        albumScore = 8.8f,
        lastAt = 0L,
        isOtherAccount = false,
        mark = LedgerMark(LedgerMarkKind.AlbumRating, 8.8f, 2),
    )
    val attachments = mapOf(
        golden.id to MemoryAttachment(ledgerGolden.key, "Summer's end", 8.8f, 0L, LedgerMark(LedgerMarkKind.AlbumRating, 8.8f, 2)),
        harbour.id to MemoryAttachment("tip|subsonic|${harbour.id.rawId}", null, null, 0L, LedgerMark(LedgerMarkKind.NotesOnly, null, 3)),
    )
    return buildSearchPage(
        query = query,
        results = SearchResults(tracks = tracks, albums = listOf(harbour, golden, night)),
        memories = MemorySearchMatches(memories = listOf(memory), notes = listOf(note)),
        attachments = attachments,
        activeProfileId = profile,
    )
}

/**
 * Search by link: Library's search open, the keyboard up. A tap on the keyboard's clipboard chip pastes a
 * music link into the field; a tap on its search key and the link turns into the song and its artist, the
 * keyboard goes down and the results come up under them (SearchLinkRewriteText, as Library Search runs it).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchByLinkDemo(playing: Boolean) {
    val link = DemoSearchLink
    val keyword = "${DemoTrackTitles[0]} ${DemoAlbums[0].artist}"
    var pasted by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val morph = remember { Animatable(0f) }
    val morphSpec = YoinMotion.slowEffectsSpec<Float>(YoinMotionRole.Expressive)
    val covers = demoCoverUrls()
    val page = remember(covers, keyword) { linkSearchDemoPage(keyword, covers) }
    LaunchedEffect(submitted) {
        if (submitted) morph.animateTo(1f, morphSpec) else morph.snapTo(0f)
    }
    DemoPhone(playing = playing, script = {
        pasted = false
        submitted = false
        delay(900)
        moveTo("clipChip", fx = 0.35f)
        delay(250)
        tap { pasted = true }
        delay(900)
        moveTo("searchKey")
        delay(250)
        tap { submitted = true }
        lift()
        delay(3_600)
    }) {
        Surface(color = SearchBarDefaults.colors().containerColor, modifier = Modifier.matchParentSize()) {
            Column(modifier = Modifier.topBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SearchBarDefaults.InputFieldHeight + 16.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(imageVector = YoinSymbols.Back, contentDescription = null, modifier = Modifier.padding(12.dp))
                    Box(modifier = Modifier.weight(1f).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
                        when {
                            submitted -> SearchLinkRewriteText(
                                fromQuery = link,
                                toQuery = keyword,
                                progress = morph.value,
                                modifier = Modifier.fillMaxWidth().height(SearchBarDefaults.InputFieldHeight),
                            )
                            pasted -> Text(
                                text = link,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            else -> Text(
                                text = stringResource(R.string.library_search_placeholder_library),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (pasted) {
                        Icon(imageVector = YoinSymbols.Close, contentDescription = null, modifier = Modifier.padding(12.dp))
                    }
                }
                LibrarySearchChipRow(
                    catalogScope = null,
                    selectedScope = LibrarySearchScope.CurrentLibrary,
                    onScopeSelected = {},
                    filters = LibrarySearchFilter.entries,
                    selectedFilter = LibrarySearchFilter.All,
                    onFilterSelected = {},
                    extra = null,
                    onExtraSelected = {},
                    fillCanvas = false,
                    showInbox = true,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                AnimatedVisibility(
                    visible = submitted && morph.value >= 0.6f,
                    enter = YoinMotion.fadeIn(YoinMotionRole.Standard) +
                        YoinMotion.slideInVertically(YoinMotionRole.Expressive) { it / 8 },
                    exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
                ) {
                    SearchAllTiles(
                        page = page,
                        query = SearchQuery(keyword),
                        listState = rememberLazyListState(),
                        actions = MemorySearchDemoActions,
                        coverArtUrlBuilder = null,
                    )
                }
            }
            AnimatedVisibility(
                visible = !submitted,
                enter = YoinMotion.slideInVertically(YoinMotionRole.Standard) { it },
                exit = YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
                modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.BottomCenter),
            ) {
                DemoKeyboard(
                    clip = link,
                    clipShown = !pasted,
                    onClip = { pasted = true },
                    onSearch = { if (pasted) submitted = true },
                )
            }
        }
    }
}

/**
 * The system keyboard under Library's search (or the Ask card), as a phone shows it: the clipboard chip in its
 * top strip (a link just copied), three rows of letters and the bottom row whose action key is [action].
 */
@Composable
internal fun DemoKeyboard(
    clip: String,
    clipShown: Boolean,
    onClip: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    action: ImageVector = YoinSymbols.Search,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainerHigh)
            .navigationBarsPadding()
            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
            androidx.compose.animation.AnimatedVisibility(
                visible = clipShown,
                enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
                exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
            ) {
                Surface(
                    onClick = onClip,
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.secondaryContainer,
                    contentColor = scheme.onSecondaryContainer,
                    modifier = Modifier.widthIn(max = 260.dp).demoTarget("clipChip").handPointer(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(imageVector = YoinSymbols.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = clip, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        DemoKeyRows.forEachIndexed { row, keys ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = if (row == 1) 16.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                keys.forEach { key -> DemoKey(label = key.toString(), modifier = Modifier.weight(1f)) }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            DemoKey(label = "?123", modifier = Modifier.weight(1.5f), muted = true)
            DemoKey(label = ",", modifier = Modifier.weight(1f), muted = true)
            DemoKey(label = "", modifier = Modifier.weight(4.5f))
            DemoKey(label = ".", modifier = Modifier.weight(1f), muted = true)
            Surface(
                onClick = onSearch,
                shape = RoundedCornerShape(50),
                color = scheme.primary,
                contentColor = scheme.onPrimary,
                modifier = Modifier.weight(1.6f).height(DemoKeyHeight).demoTarget("searchKey").handPointer(),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(imageVector = action, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun DemoKey(label: String, modifier: Modifier = Modifier, muted: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .height(DemoKeyHeight)
            .background(if (muted) scheme.surfaceContainerHighest else scheme.surfaceBright, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
    }
}

private val DemoKeyRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
private val DemoKeyHeight = 44.dp

private const val DemoSearchLink = "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"

/** What Library search finds for the link's song and artist: the song, its album and hers, the artist. */
private fun linkSearchDemoPage(keyword: String, covers: List<String>): SearchPage {
    fun album(index: Int) = DemoAlbums[index].let { demo ->
        Album(
            id = MediaId.subsonic("tip-album-$index"),
            name = demo.name,
            artist = demo.artist,
            artistId = null,
            coverArt = CoverRef.Url(covers[index]),
            songCount = 10,
            durationSec = null,
            year = 2024,
            genre = null,
        )
    }
    val tracks = listOf(
        demoTrack(0, DemoAlbums[0], covers[0]),
        demoTrack(5, DemoAlbums[4], covers[4]),
    )
    return buildSearchPage(
        query = SearchQuery(keyword),
        results = SearchResults(
            tracks = tracks,
            albums = listOf(album(0), album(4)),
            artists = DemoLibraryArtists.filter { it.name == DemoAlbums[0].artist },
        ),
        memories = MemorySearchMatches(),
        attachments = emptyMap(),
        activeProfileId = "tip",
    )
}

/**
 * Open in Yoin: a music link copied in another app (or shared to Yoin) comes up over Library as the Open in
 * Yoin card — the album's cover, title and artist, the account it opens on. A tap on Open in Yoin and the
 * album's own page comes in.
 */
@Composable
internal fun OpenInYoinDemo(playing: Boolean) {
    var card by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    DemoPhone(playing = playing, script = {
        card = false
        opened = false
        delay(900)
        // The link was just copied: the card comes up.
        card = true
        delay(1_300)
        moveTo("openInCard", fx = OpenButtonFx, fy = OpenButtonFy)
        delay(300)
        tap {
            card = false
            opened = true
        }
        lift()
        delay(3_200)
    }) {
        DemoOpenInScene(
            card = card,
            opened = opened,
            onOpen = {
                card = false
                opened = true
            },
            onDismiss = { card = false },
            onBack = { opened = false },
        )
    }
}

/**
 * A music link just copied, over Library: the Open in Yoin card while [card] (the album's cover, title and
 * artist, the account it opens on), and the album's own page once [opened]. Open in Yoin's tap calls [onOpen].
 */
@Composable
internal fun BoxScope.DemoOpenInScene(
    card: Boolean,
    opened: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
) {
    val covers = demoCoverUrls()
    val album = DemoAlbums[0]
    val link = remember {
        YoinMusicLinkParser.parse(DemoOpenInLink) ?: YoinMusicLink(
            service = YoinMusicLinkService.Spotify,
            kind = YoinMusicLinkKind.Album,
            id = "4yP0hdKOZPNshxUOjY0cZj",
            storefront = null,
            url = DemoOpenInLink,
        )
    }
    val prompt = remember(link, covers) {
        OpenInPrompt(
            serial = 1L,
            link = link,
            target = OpenInTarget.Hit("demo-b", "Okto", MediaId.PROVIDER_SPOTIFY),
            metadata = MusicLinkMetadata(
                kind = YoinMusicLinkKind.Album,
                title = album.name,
                artist = album.artist,
                artworkUrl = covers[0],
            ),
            accounts = listOf(
                OpenInAccountChoice("demo-b", "Okto", MediaId.PROVIDER_SPOTIFY, isCurrent = true, directOpen = true),
                OpenInAccountChoice("demo-a", "Mira", MediaId.PROVIDER_SUBSONIC, isCurrent = false, directOpen = false),
            ),
            fromShare = false,
        )
    }
    val page = remember(covers) { demoAlbumPageContent(0, covers[0], review = "") }
    DemoLibraryPage(gridState = rememberLazyGridState(), onSearch = {})
    OpenInCard(
        prompt = prompt.takeIf { card },
        onAccept = onOpen,
        onDismiss = onDismiss,
        currentProvider = MediaId.PROVIDER_SPOTIFY,
        modifier = Modifier
            .padding(LocalShellChromeInsets.current)
            .demoTarget("openInCard"),
    )
    AnimatedVisibility(
        visible = opened,
        enter = YoinMotion.slideInHorizontally(YoinMotionRole.Expressive) { it / 3 } + YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            DemoDetailHost {
                AlbumDetailScreen(
                    uiState = page,
                    onBackClick = onBack,
                    onSongClick = {},
                    onToggleStar = {},
                    onRetry = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
            DemoDetailBar(cover = covers[0])
        }
    }
}

private const val DemoOpenInLink = "https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"

/** Open in Yoin on the card (the split button's wide half), as fractions of the card's box. */
internal const val OpenButtonFx = 0.63f
internal const val OpenButtonFy = 0.9f

/**
 * Filter by release type: Library › Albums carries the kinds its albums are (All, Albums, Singles & EPs,
 * Compilations). A tap on Singles & EPs leaves only those in the grid; another on Albums swaps them for the
 * albums; All brings the shelf back.
 */
@Composable
internal fun LibraryKindFilterDemo(playing: Boolean) {
    val gridState = rememberLazyGridState()
    val filter = remember { mutableStateOf(ReleaseKindFilter.All) }
    DemoPhone(playing = playing, script = {
        filter.value = ReleaseKindFilter.All
        delay(1_000)
        moveTo("libraryTabPart-Albums-2")
        delay(250)
        tap { filter.value = ReleaseKindFilter.SinglesAndEps }
        delay(1_900)
        moveTo("libraryTabPart-Albums-1")
        delay(250)
        tap { filter.value = ReleaseKindFilter.Albums }
        delay(1_900)
        moveTo("libraryTabPart-Albums-0")
        delay(250)
        tap { filter.value = ReleaseKindFilter.All }
        lift()
        delay(1_200)
    }) {
        CompositionLocalProvider(LocalLibraryKindFilter provides filter) {
            DemoLibraryPage(
                gridState = gridState,
                onSearch = {},
                initialTab = LibraryTab.Albums,
                withReleaseKinds = true,
            )
        }
    }
}

