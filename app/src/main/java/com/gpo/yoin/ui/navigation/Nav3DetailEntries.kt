package com.gpo.yoin.ui.navigation

import android.content.Intent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.perf.YoinPerf
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumDetailViewModel
import com.gpo.yoin.ui.detail.ArtistDetailScreen
import com.gpo.yoin.ui.detail.ArtistDetailUiState
import com.gpo.yoin.ui.detail.ArtistDetailViewModel
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.DetailNowPlayingWindow
import com.gpo.yoin.ui.detail.DetailPageKind
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.detail.PlaylistDetailViewModel
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.detail.albumOfflineCollection
import com.gpo.yoin.ui.detail.detailShareText
import com.gpo.yoin.ui.detail.hasQueueableSongs
import com.gpo.yoin.ui.detail.openFromHostedNowPlaying
import com.gpo.yoin.ui.detail.playArtist
import com.gpo.yoin.ui.detail.playlistOfflineCollection
import com.gpo.yoin.ui.detail.prefetchAlbumDetail
import com.gpo.yoin.ui.detail.prefetchArtistDetail
import com.gpo.yoin.ui.detail.prefetchPlaylistDetail
import com.gpo.yoin.ui.detail.rememberAlbumLinkHost
import com.gpo.yoin.ui.detail.rememberDetailIsPlaying
import com.gpo.yoin.ui.detail.rememberDetailMenu
import com.gpo.yoin.ui.detail.albumInboxAdd
import com.gpo.yoin.ui.detail.artistInboxAdd
import com.gpo.yoin.ui.detail.rememberDetailMiniPlayerProgress
import com.gpo.yoin.ui.detail.rememberDetailMiniPlayerState
import com.gpo.yoin.ui.detail.rememberDetailShare
import com.gpo.yoin.ui.detail.rememberDetailWebLink
import com.gpo.yoin.ui.detail.rememberOfflineToggle
import com.gpo.yoin.ui.experience.TakeNowPlayingRequests
import com.gpo.yoin.ui.nowplaying.NowPlayingOverlayHost
import com.gpo.yoin.ui.nowplaying.NowPlayingViewModel
import com.gpo.yoin.ui.nowplaying.ProvideBesidePanelWindowInfo
import com.gpo.yoin.ui.nowplaying.pageBesideNowPlayingPanel
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingFrame
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelInset
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingPanelMotion
import com.gpo.yoin.ui.settings.SettingsActivity
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhere
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Full-screen detail entries hosted directly inside `YoinNavHost`'s Navigation 3
 * `NavDisplay` when [DetailNav3Transitions.enabled] is true.
 *
 * Each entry runs under [DetailHostMode.Nav3]: it draws its own detail bottom bar
 * and hosts `NowPlayingOverlayHost` in-window, while delegating push, pop, and
 * 1:1 finger-tracking predictive back to `NavDisplay`. ViewModels are scoped to
 * each `NavEntry` via `rememberViewModelStoreNavEntryDecorator()`, and scroll /
 * UI state is preserved across pushes via `rememberSaveableStateHolderNavEntryDecorator()`.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Nav3AlbumDetailEntry(
    route: YoinRoute.Album,
    app: YoinApplication,
    nowPlayingViewModel: NowPlayingViewModel,
    isTop: Boolean,
    onBack: () -> Unit,
    onPushAlbum: (String) -> Unit,
    onPushArtist: (String) -> Unit,
    onPushPlaylist: (String) -> Unit,
    onPushBlend: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val albumId = route.albumId
    val viewModel: AlbumDetailViewModel = viewModel(
        factory = AlbumDetailViewModel.Factory(albumId, app.container),
    )
    val uiState by viewModel.uiState.collectAsState()
    val notedSongIds by viewModel.notedSongIds.collectAsState()
    val scrapbook by viewModel.scrapbook.collectAsState()
    val neoDb by viewModel.neoDb.collectAsState()
    val isPlaying by rememberDetailIsPlaying(app.container)
    val currentTrackIdSeed = remember(app) {
        app.container.playbackManager.playbackState.value.currentTrack?.id?.toString()
    }
    val currentTrackId by remember(app) {
        app.container.playbackManager.playbackState
            .map { state -> state.currentTrack?.id?.toString() }
            .distinctUntilChanged()
    }.collectAsState(initial = currentTrackIdSeed)

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            nowPlayingViewModel.postMessage(message.asString(context))
        }
    }
    LaunchedEffect(isTop) {
        if (isTop) viewModel.onResumed()
    }

    fun playFrom(startIndex: Int, shuffle: Boolean, explicitStart: Boolean = true) {
        val ordered = viewModel.getAlbumSongs()
        if (ordered.isEmpty()) return
        val tracks = if (shuffle) ordered.shuffled() else ordered
        val activityContext = (uiState as? AlbumDetailUiState.Content)?.let { content ->
            ActivityContext.Album(
                albumId = content.albumId,
                albumName = content.albumName,
                artistName = content.artistName,
                artistId = content.artistId,
                coverArtId = content.coverArtId,
            )
        } ?: ActivityContext.None
        app.container.profileManager.activeSource.value?.let { source ->
            app.container.playbackManager.play(
                tracks = tracks,
                startIndex = startIndex.coerceIn(0, tracks.lastIndex),
                source = source,
                activityContext = activityContext,
                shuffled = shuffle,
                explicitStart = explicitStart,
            )
        }
    }

    fun playSong(songId: String) {
        val index = viewModel.getAlbumSongs()
            .indexOfFirst { it.id.toString() == songId }
            .coerceAtLeast(0)
        playFrom(startIndex = index, shuffle = false)
    }

    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    if (isTop) {
        TakeNowPlayingRequests(app.container.experienceSessionStore) { nowPlayingOpen = true }
    }

    val miniPlayerState by rememberDetailMiniPlayerState(app.container)
    val miniPlayerProgress by rememberDetailMiniPlayerProgress(app.container)
    val nowPlayingFrame = rememberNowPlayingFrame(nowPlayingViewModel)
    val nowPlayingPanelMotion = rememberNowPlayingPanelMotion()
    val nowPlayingPanel = rememberNowPlayingPanelInset(nowPlayingFrame, nowPlayingOpen, nowPlayingPanelMotion)

    fun pushFromNowPlaying(kind: DetailPageKind, id: String) {
        openFromHostedNowPlaying(
            requested = kind,
            requestedId = id,
            shown = DetailPageKind.Album,
            shownIds = listOf(albumId, (uiState as? AlbumDetailUiState.Content)?.albumId),
            panelAvailable = nowPlayingFrame.panelAvailable,
            onStepBackToPanel = { nowPlayingViewModel.setMediumFullscreen(false) },
            onCollapse = { nowPlayingOpen = false },
        ) {
            nowPlayingOpen = false
            YoinPerf.detailClick(kind.perfKind, id, via = "nav3")
            when (kind) {
                DetailPageKind.Album -> {
                    app.container.repository.prefetchAlbumDetail(id)
                    onPushAlbum(id)
                }
                DetailPageKind.Artist -> {
                    app.container.repository.prefetchArtistDetail(id)
                    onPushArtist(id)
                }
                DetailPageKind.Playlist -> {
                    app.container.repository.prefetchPlaylistDetail(id)
                    onPushPlaylist(id)
                }
            }
        }
    }

    val webLink = rememberDetailWebLink(app.container, WebLinkKind.Album, albumId)
    val shareAlbum = rememberDetailShare(app.container, WebLinkKind.Album, albumId, webLink)
    val albumLink = rememberAlbumLinkHost(viewModel)
    val menu = rememberDetailMenu(
        container = app.container,
        link = webLink,
        provider = MediaId.parseOrNull(albumId)?.provider,
        tracks = { viewModel.getAlbumSongs() },
        onMessage = nowPlayingViewModel::postMessage,
        onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
        inLibrary = (uiState as? AlbumDetailUiState.Content)?.librarySaved,
        onToggleLibrary = viewModel::toggleLibrarySaved,
        queueAvailable = (uiState as? AlbumDetailUiState.Content)?.hasQueueableSongs() == true,
        offline = rememberOfflineToggle(
            container = app.container,
            collection = albumOfflineCollection(uiState as? AlbumDetailUiState.Content),
            tracks = { viewModel.getAlbumSongs() },
            onMessage = nowPlayingViewModel::postMessage,
        ),
        albumLink = albumLink,
        onAddToInbox = albumInboxAdd(app.container, albumId),
    )
    val currentOnPushArtist by rememberUpdatedState(onPushArtist)
    val trackMenu = remember(app.container, nowPlayingViewModel, viewModel) {
        TrackMenuHost(
            container = app.container,
            trackFor = { id -> viewModel.getAlbumSongs().firstOrNull { it.id.toString() == id } },
            onMessage = nowPlayingViewModel::postMessage,
            onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
            onGoToArtist = { artistId ->
                app.container.repository.prefetchArtistDetail(artistId)
                YoinPerf.detailClick("artist", artistId, via = "nav3")
                currentOnPushArtist(artistId)
            },
        )
    }

    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
        Box(modifier = Modifier.fillMaxSize().nav3SlideEdgeShadow()) {
            DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                ProvideBesidePanelWindowInfo(nowPlayingPanel) {
                    AlbumDetailScreen(
                        uiState = uiState,
                        onBackClick = onBack,
                        onLeavePage = onBack,
                        onSongClick = { songId -> playSong(songId) },
                        scrapbook = scrapbook,
                        onNoteMomentClick = { songId, positionMs ->
                            val inPlace = positionMs != null && viewModel.requestNoteSeek(songId, positionMs)
                            if (!inPlace) playSong(songId)
                        },
                        onToggleStar = viewModel::toggleStar,
                        onRetry = viewModel::retry,
                        onResumed = viewModel::onResumed,
                        onRenameMemoryTitle = viewModel::renameMemoryTitle,
                        onRestoreMemoryTitle = viewModel::restoreMemoryTitle,
                        onScrapEdit = viewModel::editScrapbook,
                        scrapFeeds = viewModel.scrapFeeds,
                        notedSongIds = notedSongIds,
                        currentTrackId = currentTrackId,
                        trackMenu = trackMenu,
                        onRatingCommit = viewModel::setUserRating,
                        onReviewDraftChange = viewModel::onReviewDraftChange,
                        neoDb = neoDb,
                        onRateSheetOpened = viewModel::onRateSheetOpened,
                        onRateSheetClosed = viewModel::onRateSheetClosed,
                        onNeoDbRetry = viewModel::retryNeoDbSync,
                        onNeoDbSignIn = { context.startActivity(SettingsActivity.intent(context, "neodb")) },
                        onPlayAlbum = { playFrom(startIndex = 0, shuffle = false, explicitStart = false) },
                        onShufflePlay = { playFrom(startIndex = 0, shuffle = true, explicitStart = false) },
                        onShare = {
                            val content = uiState as? AlbumDetailUiState.Content
                            val title = if (content != null) {
                                resources.getString(
                                    R.string.detail_share_album_title,
                                    content.albumName,
                                    content.artistName,
                                )
                            } else {
                                resources.getString(R.string.detail_share_album)
                            }
                            shareAlbum(title)
                        },
                        onShareElsewhere = (uiState as? AlbumDetailUiState.Content)?.let { content ->
                            {
                                ShareElsewhere.open(
                                    context,
                                    ShareElsewhere.albumSubject(
                                        context,
                                        app.container,
                                        albumId = albumId,
                                        name = content.albumName,
                                        artist = content.artistName,
                                        year = content.year,
                                        trackCount = content.songCount,
                                        coverUrl = content.coverArtUrl,
                                        webLink = webLink,
                                    ),
                                )
                            }
                        },
                        menu = menu,
                        onOpenArtist = (uiState as? AlbumDetailUiState.Content)?.artistId?.let { artistId ->
                            {
                                app.container.repository.prefetchArtistDetail(artistId)
                                YoinPerf.detailClick("artist", artistId, via = "nav3")
                                onPushArtist(artistId)
                            }
                        },
                        onOpenArtistPage = { artistId ->
                            app.container.repository.prefetchArtistDetail(artistId)
                            YoinPerf.detailClick("artist", artistId, via = "nav3")
                            onPushArtist(artistId)
                        },
                        isPlaying = isPlaying,
                        onOpenNowPlaying = { nowPlayingOpen = true },
                        nowPlayingOpen = nowPlayingOpen,
                        miniPlayerState = miniPlayerState,
                        playbackProgress = miniPlayerProgress,
                        modifier = Modifier
                            .fillMaxSize()
                            .pageBesideNowPlayingPanel(nowPlayingPanel),
                    )
                }

                NowPlayingOverlayHost(
                    viewModel = nowPlayingViewModel,
                    container = app.container,
                    expanded = nowPlayingOpen,
                    onExpandedChange = { nowPlayingOpen = it },
                    onAlbumClick = { id -> pushFromNowPlaying(DetailPageKind.Album, id) },
                    onArtistClick = { id -> pushFromNowPlaying(DetailPageKind.Artist, id) },
                    onPlaylistClick = { id -> pushFromNowPlaying(DetailPageKind.Playlist, id) },
                    onBlendClick = { blendId ->
                        nowPlayingOpen = false
                        onPushBlend(blendId)
                    },
                    panelMotion = nowPlayingPanelMotion,
                    sharedTransitionScope = nowPlayingMorph,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Nav3ArtistDetailEntry(
    route: YoinRoute.Artist,
    app: YoinApplication,
    nowPlayingViewModel: NowPlayingViewModel,
    isTop: Boolean,
    onBack: () -> Unit,
    onPushAlbum: (String) -> Unit,
    onPushArtist: (String) -> Unit,
    onPushPlaylist: (String) -> Unit,
    onPushBlend: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val artistId = route.artistId
    val viewModel: ArtistDetailViewModel = viewModel(
        factory = ArtistDetailViewModel.Factory(artistId, app.container),
    )
    val uiState by viewModel.uiState.collectAsState()
    val isPlaying by rememberDetailIsPlaying(app.container)

    LaunchedEffect(isTop) {
        if (isTop) viewModel.refreshPersonal()
    }

    fun playMostPlayed(startIndex: Int) {
        val tracks = viewModel.getMostPlayedTracks()
        if (tracks.isEmpty()) return
        app.container.profileManager.activeSource.value?.let { source ->
            app.container.playbackManager.play(
                tracks = tracks,
                startIndex = startIndex.coerceIn(0, tracks.lastIndex),
                source = source,
                activityContext = viewModel.playbackContext(),
            )
        }
    }

    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    if (isTop) {
        TakeNowPlayingRequests(app.container.experienceSessionStore) { nowPlayingOpen = true }
    }

    val miniPlayerState by rememberDetailMiniPlayerState(app.container)
    val miniPlayerProgress by rememberDetailMiniPlayerProgress(app.container)
    val nowPlayingFrame = rememberNowPlayingFrame(nowPlayingViewModel)
    val nowPlayingPanelMotion = rememberNowPlayingPanelMotion()
    val nowPlayingPanel = rememberNowPlayingPanelInset(nowPlayingFrame, nowPlayingOpen, nowPlayingPanelMotion)

    fun pushFromNowPlaying(kind: DetailPageKind, id: String) {
        openFromHostedNowPlaying(
            requested = kind,
            requestedId = id,
            shown = DetailPageKind.Artist,
            shownIds = listOf(artistId, (uiState as? ArtistDetailUiState.Content)?.artistId),
            panelAvailable = nowPlayingFrame.panelAvailable,
            onStepBackToPanel = { nowPlayingViewModel.setMediumFullscreen(false) },
            onCollapse = { nowPlayingOpen = false },
        ) {
            nowPlayingOpen = false
            YoinPerf.detailClick(kind.perfKind, id, via = "nav3")
            when (kind) {
                DetailPageKind.Album -> {
                    app.container.repository.prefetchAlbumDetail(id)
                    onPushAlbum(id)
                }
                DetailPageKind.Artist -> {
                    app.container.repository.prefetchArtistDetail(id)
                    onPushArtist(id)
                }
                DetailPageKind.Playlist -> {
                    app.container.repository.prefetchPlaylistDetail(id)
                    onPushPlaylist(id)
                }
            }
        }
    }

    val webLink = rememberDetailWebLink(app.container, WebLinkKind.Artist, artistId)
    val menu = rememberDetailMenu(
        container = app.container,
        link = webLink,
        provider = MediaId.parseOrNull(artistId)?.provider,
        tracks = { viewModel.getAllTracks() },
        onMessage = nowPlayingViewModel::postMessage,
        onAddToPlaylist = null,
        onAddToInbox = artistInboxAdd(app.container, artistId),
    )

    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
        Box(modifier = Modifier.fillMaxSize().nav3SlideEdgeShadow()) {
            DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                ProvideBesidePanelWindowInfo(nowPlayingPanel) {
                    ArtistDetailScreen(
                        uiState = uiState,
                        onBackClick = onBack,
                        onLeavePage = onBack,
                        onAlbumClick = { albumId ->
                            app.container.repository.prefetchAlbumDetail(albumId)
                            YoinPerf.detailClick("album", albumId, via = "nav3")
                            onPushAlbum(albumId)
                        },
                        onRetry = viewModel::retry,
                        onToggleFollow = viewModel::toggleFollow,
                        onPlay = { viewModel.playArtist(app.container, shuffle = false) },
                        onShuffle = { viewModel.playArtist(app.container, shuffle = true) },
                        menu = menu,
                        onMostPlayedClick = { index -> playMostPlayed(index) },
                        onShare = {
                            val title = (uiState as? ArtistDetailUiState.Content)?.artistName
                                ?: resources.getString(R.string.detail_share_artist)
                            val text = detailShareText(title, webLink)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(send, null))
                        },
                        onShareElsewhere = (uiState as? ArtistDetailUiState.Content)?.let { content ->
                            {
                                ShareElsewhere.open(
                                    context,
                                    ShareElsewhere.artistSubject(
                                        context,
                                        app.container,
                                        artistId,
                                        content.artistName,
                                        content.heroUrl,
                                        webLink,
                                    ),
                                )
                            }
                        },
                        isPlaying = isPlaying,
                        onOpenNowPlaying = { nowPlayingOpen = true },
                        nowPlayingOpen = nowPlayingOpen,
                        miniPlayerState = miniPlayerState,
                        playbackProgress = miniPlayerProgress,
                        modifier = Modifier
                            .fillMaxSize()
                            .pageBesideNowPlayingPanel(nowPlayingPanel),
                    )
                }

                NowPlayingOverlayHost(
                    viewModel = nowPlayingViewModel,
                    container = app.container,
                    expanded = nowPlayingOpen,
                    onExpandedChange = { nowPlayingOpen = it },
                    onAlbumClick = { id -> pushFromNowPlaying(DetailPageKind.Album, id) },
                    onArtistClick = { id -> pushFromNowPlaying(DetailPageKind.Artist, id) },
                    onPlaylistClick = { id -> pushFromNowPlaying(DetailPageKind.Playlist, id) },
                    onBlendClick = { blendId ->
                        nowPlayingOpen = false
                        onPushBlend(blendId)
                    },
                    panelMotion = nowPlayingPanelMotion,
                    sharedTransitionScope = nowPlayingMorph,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Nav3PlaylistDetailEntry(
    route: YoinRoute.Playlist,
    app: YoinApplication,
    nowPlayingViewModel: NowPlayingViewModel,
    isTop: Boolean,
    onBack: () -> Unit,
    onPushAlbum: (String) -> Unit,
    onPushArtist: (String) -> Unit,
    onPushPlaylist: (String) -> Unit,
    onPushBlend: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val playlistId = route.playlistId
    val viewModel: PlaylistDetailViewModel = viewModel(
        factory = PlaylistDetailViewModel.Factory(playlistId, app.container),
    )
    val uiState by viewModel.uiState.collectAsState()
    val notedSongIds by viewModel.notedSongIds.collectAsState()
    val backingUp by viewModel.backingUp.collectAsState()
    val isPlaying by rememberDetailIsPlaying(app.container)
    val currentOnBack by rememberUpdatedState(onBack)

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            nowPlayingViewModel.postMessage(message.asString(context))
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.backedUp.collect { done ->
            nowPlayingViewModel.postMessage(done.message.asString(context))
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.deleted.collect { currentOnBack() }
    }

    fun playFrom(startIndex: Int, shuffle: Boolean, explicitStart: Boolean = true) {
        val ordered = viewModel.getPlaylistSongs()
        if (ordered.isEmpty()) return
        val tracks = if (shuffle) ordered.shuffled() else ordered
        val activityContext = (uiState as? PlaylistDetailUiState.Content)?.let { content ->
            ActivityContext.Playlist(
                playlistId = playlistId,
                playlistName = content.playlistName,
                owner = content.owner.takeIf { it.isNotBlank() },
                coverArtId = viewModel.getPlaylistCoverArtKey()
                    ?: ordered.firstNotNullOfOrNull(::trackCoverArtId),
            )
        } ?: ActivityContext.None
        app.container.profileManager.activeSource.value?.let { source ->
            app.container.playbackManager.play(
                tracks = tracks,
                startIndex = startIndex.coerceIn(0, tracks.lastIndex),
                source = source,
                activityContext = activityContext,
                shuffled = shuffle,
                explicitStart = explicitStart,
            )
        }
    }

    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    if (isTop) {
        TakeNowPlayingRequests(app.container.experienceSessionStore) { nowPlayingOpen = true }
    }

    val miniPlayerState by rememberDetailMiniPlayerState(app.container)
    val miniPlayerProgress by rememberDetailMiniPlayerProgress(app.container)
    val nowPlayingFrame = rememberNowPlayingFrame(nowPlayingViewModel)
    val nowPlayingPanelMotion = rememberNowPlayingPanelMotion()
    val nowPlayingPanel = rememberNowPlayingPanelInset(nowPlayingFrame, nowPlayingOpen, nowPlayingPanelMotion)

    fun pushFromNowPlaying(kind: DetailPageKind, id: String) {
        openFromHostedNowPlaying(
            requested = kind,
            requestedId = id,
            shown = DetailPageKind.Playlist,
            shownIds = listOf(playlistId, (uiState as? PlaylistDetailUiState.Content)?.playlistId),
            panelAvailable = nowPlayingFrame.panelAvailable,
            onStepBackToPanel = { nowPlayingViewModel.setMediumFullscreen(false) },
            onCollapse = { nowPlayingOpen = false },
        ) {
            nowPlayingOpen = false
            YoinPerf.detailClick(kind.perfKind, id, via = "nav3")
            when (kind) {
                DetailPageKind.Album -> {
                    app.container.repository.prefetchAlbumDetail(id)
                    onPushAlbum(id)
                }
                DetailPageKind.Artist -> {
                    app.container.repository.prefetchArtistDetail(id)
                    onPushArtist(id)
                }
                DetailPageKind.Playlist -> {
                    app.container.repository.prefetchPlaylistDetail(id)
                    onPushPlaylist(id)
                }
            }
        }
    }

    val webLink = rememberDetailWebLink(app.container, WebLinkKind.Playlist, playlistId)
    val sharePlaylist = rememberDetailShare(app.container, WebLinkKind.Playlist, playlistId, webLink)
    val currentOnPushAlbum by rememberUpdatedState(onPushAlbum)
    val currentOnPushArtist by rememberUpdatedState(onPushArtist)
    val trackMenu = remember(app.container, nowPlayingViewModel, viewModel) {
        TrackMenuHost(
            container = app.container,
            trackFor = { id -> viewModel.getPlaylistSongs().firstOrNull { it.id.toString() == id } },
            onMessage = nowPlayingViewModel::postMessage,
            onAddToPlaylist = nowPlayingViewModel::requestAddTracksToPlaylist,
            onGoToAlbum = { id ->
                app.container.repository.prefetchAlbumDetail(id)
                YoinPerf.detailClick("album", id, via = "nav3")
                currentOnPushAlbum(id)
            },
            onGoToArtist = { id ->
                app.container.repository.prefetchArtistDetail(id)
                YoinPerf.detailClick("artist", id, via = "nav3")
                currentOnPushArtist(id)
            },
        )
    }

    val blendEnabled by app.container.blendLabsStore.enabled.collectAsState()
    val addToBlendAction: (() -> Unit)? = (uiState as? PlaylistDetailUiState.Content)?.let {
        viewModel.getPlaylist()?.takeIf { playlist ->
            com.gpo.yoin.ui.blend.canAddToBlend(blendEnabled, playlist.id.provider)
        }?.let { playlist ->
            {
                app.container.blendQuickAdd.requestPlaylist(
                    playlist = playlist,
                    profileId = app.container.profileManager.activeProfileId.value,
                )
            }
        }
    }

    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
        Box(modifier = Modifier.fillMaxSize().nav3SlideEdgeShadow()) {
            DetailNowPlayingWindow(nowPlayingFrame, nowPlayingOpen) { nowPlayingMorph ->
                ProvideBesidePanelWindowInfo(nowPlayingPanel) {
                    PlaylistDetailScreen(
                        uiState = uiState,
                        onBackClick = onBack,
                        onLeavePage = onBack,
                        leavePageRequests = viewModel.deleted,
                        onPlayAllClick = { playFrom(startIndex = 0, shuffle = false, explicitStart = false) },
                        onShufflePlay = { playFrom(startIndex = 0, shuffle = true, explicitStart = false) },
                        onSongClick = { songId ->
                            val index = viewModel.getPlaylistSongs()
                                .indexOfFirst { it.id.toString() == songId }
                                .coerceAtLeast(0)
                            playFrom(startIndex = index, shuffle = false)
                        },
                        onRetry = viewModel::retry,
                        onRename = viewModel::rename,
                        onDelete = viewModel::delete,
                        onBackUp = viewModel::backUp.takeIf { viewModel.canBackUp },
                        backingUp = backingUp,
                        onAddToBlend = addToBlendAction,
                        offline = rememberOfflineToggle(
                            container = app.container,
                            collection = playlistOfflineCollection(
                                uiState as? PlaylistDetailUiState.Content,
                                viewModel.getPlaylistCoverArtKey()
                                    ?: viewModel.getPlaylistSongs().firstNotNullOfOrNull {
                                        CoverRef.toStorageKey(it.coverArt)
                                    },
                            ),
                            tracks = { viewModel.getPlaylistSongs() },
                            onMessage = nowPlayingViewModel::postMessage,
                        ),
                        onShare = {
                            sharePlaylist(
                                (uiState as? PlaylistDetailUiState.Content)?.playlistName
                                    ?: resources.getString(R.string.detail_share_playlist),
                            )
                        },
                        isPlaying = isPlaying,
                        onOpenNowPlaying = { nowPlayingOpen = true },
                        nowPlayingOpen = nowPlayingOpen,
                        miniPlayerState = miniPlayerState,
                        playbackProgress = miniPlayerProgress,
                        notedSongIds = notedSongIds,
                        trackMenu = trackMenu,
                        onRemoveSong = viewModel::removeTrack,
                        modifier = Modifier
                            .fillMaxSize()
                            .pageBesideNowPlayingPanel(nowPlayingPanel),
                    )
                }

                NowPlayingOverlayHost(
                    viewModel = nowPlayingViewModel,
                    container = app.container,
                    expanded = nowPlayingOpen,
                    onExpandedChange = { nowPlayingOpen = it },
                    onAlbumClick = { id -> pushFromNowPlaying(DetailPageKind.Album, id) },
                    onArtistClick = { id -> pushFromNowPlaying(DetailPageKind.Artist, id) },
                    onPlaylistClick = { id -> pushFromNowPlaying(DetailPageKind.Playlist, id) },
                    onBlendClick = { blendId ->
                        nowPlayingOpen = false
                        onPushBlend(blendId)
                    },
                    panelMotion = nowPlayingPanelMotion,
                    sharedTransitionScope = nowPlayingMorph,
                )
            }
        }
    }
}
