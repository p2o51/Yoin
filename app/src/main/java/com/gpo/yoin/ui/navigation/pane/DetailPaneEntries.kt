package com.gpo.yoin.ui.navigation.pane

import com.gpo.yoin.ui.shareelsewhere.ShareElsewhere
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.BarExtraAction
import com.gpo.yoin.ui.component.BarPlaySplitActions
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumDetailViewModel
import com.gpo.yoin.ui.detail.ArtistDetailScreen
import com.gpo.yoin.ui.detail.ArtistDetailUiState
import com.gpo.yoin.ui.detail.ArtistDetailViewModel
import com.gpo.yoin.ui.detail.DetailMenuRows
import com.gpo.yoin.ui.detail.albumOfflineCollection
import com.gpo.yoin.ui.detail.playlistOfflineCollection
import com.gpo.yoin.ui.detail.rememberOfflineToggle
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistMenuRows
import com.gpo.yoin.ui.detail.rememberPlaylistPageMenuState
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.detail.PlaylistDetailViewModel
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.detail.detailShareText
import com.gpo.yoin.ui.detail.rememberDetailShare
import com.gpo.yoin.ui.detail.hasQueueableSongs
import com.gpo.yoin.ui.detail.playArtist
import com.gpo.yoin.ui.detail.rememberAlbumLinkHost
import com.gpo.yoin.ui.detail.albumLinkId
import com.gpo.yoin.ui.detail.rememberDetailMenu
import com.gpo.yoin.ui.detail.albumInboxAdd
import com.gpo.yoin.ui.detail.artistInboxAdd
import com.gpo.yoin.ui.detail.rememberDetailWebLink
import com.gpo.yoin.ui.navigation.trackCoverArtId
import com.gpo.yoin.ui.settings.SettingsActivity
import com.gpo.yoin.ui.theme.rememberCoverColorScheme

/*
 * The detail column's entries: the SAME page composables the detail
 * Activities render, wired to ViewModels scoped to the NavDisplay entry
 * (rememberViewModelStoreNavEntryDecorator) and to playback through the
 * shell's AppContainer. What a window page draws in its own bottom bar — the
 * Play split and its menu — an entry PUBLISHES instead, and the shell's one
 * bar renders it beside its nav buttons (adaptive principle 2).
 */

/** Playback facts the entries read (narrow projections the shell already holds — never the ticking state). */
internal class PanePlaybackFacts(
    val isPlaying: Boolean,
    val currentTrackId: String?,
)

/** Where an entry's Play split lands: the shell bar reads the TOP entry's. */
class PaneBarRegistry {
    private val actions = androidx.compose.runtime.mutableStateMapOf<NavKey, BarPlaySplitActions>()

    operator fun get(key: NavKey): BarPlaySplitActions? = actions[key]

    fun publish(key: NavKey, value: BarPlaySplitActions) {
        if (actions[key] !== value) actions[key] = value
    }

    fun retire(key: NavKey) {
        actions.remove(key)
    }
}

/** Publishes [actions] under [key] while composed; retired on dispose. */
@Composable
internal fun PublishPaneBarActions(registry: PaneBarRegistry, key: NavKey, actions: BarPlaySplitActions) {
    SideEffect { registry.publish(key, actions) }
    DisposableEffect(registry, key) {
        onDispose { registry.retire(key) }
    }
}

@Composable
internal fun AlbumPaneEntry(
    route: DetailPaneRoute.Album,
    app: YoinApplication,
    playback: PanePlaybackFacts,
    registry: PaneBarRegistry,
    onBack: () -> Unit,
    onOpenArtist: (artistId: String) -> Unit,
    onMessage: (String) -> Unit,
    onAddToPlaylist: (List<MediaId>) -> Unit,
) {
    val context = LocalContext.current
    val viewModel: AlbumDetailViewModel = viewModel(
        factory = AlbumDetailViewModel.Factory(route.albumId, app.container),
    )
    val uiState by viewModel.uiState.collectAsState()
    val notedSongIds by viewModel.notedSongIds.collectAsState()
    val scrapbook by viewModel.scrapbook.collectAsState()
    val neoDb by viewModel.neoDb.collectAsState()
    val currentOnMessage by rememberUpdatedState(onMessage)
    // A failed NeoDB sync surfaces on the shell's snackbar.
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message -> currentOnMessage(message.asString(context)) }
    }
    val content = uiState as? AlbumDetailUiState.Content

    // explicitStart = false for Play / Shuffle: they pick no song, so an Apple
    // Music import first in line gives way to the next that plays.
    fun playFrom(startIndex: Int, shuffle: Boolean, explicitStart: Boolean = true) {
        val ordered = viewModel.getAlbumSongs()
        if (ordered.isEmpty()) return
        val tracks = if (shuffle) ordered.shuffled() else ordered
        val activityContext = content?.let {
            ActivityContext.Album(
                albumId = it.albumId,
                albumName = it.albumName,
                artistName = it.artistName,
                artistId = it.artistId,
                coverArtId = it.coverArtId,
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
    val linkId = albumLinkId(route.albumId, uiState)
    val webLink = rememberDetailWebLink(app.container, WebLinkKind.Album, linkId)
    // ▾ 链接到… / 取消链接, and the picker while it is open (album links).
    val albumLink = rememberAlbumLinkHost(viewModel)
    val menu = rememberDetailMenu(
        container = app.container,
        link = webLink,
        provider = MediaId.parseOrNull(route.albumId)?.provider,
        tracks = { viewModel.getAlbumSongs() },
        onMessage = onMessage,
        onAddToPlaylist = onAddToPlaylist,
        library = content?.libraryRow,
        onToggleLibrary = viewModel::toggleLibrarySaved,
        queueAvailable = content?.hasQueueableSongs() == true,
        offline = rememberOfflineToggle(
            container = app.container,
            collection = albumOfflineCollection(content),
            tracks = { viewModel.getAlbumSongs() },
            onMessage = onMessage,
        ),
        albumLink = albumLink,
        onAddToInbox = albumInboxAdd(app.container, route.albumId),
    )
    val currentOnOpenArtist by rememberUpdatedState(onOpenArtist)
    val currentOnAddToPlaylist by rememberUpdatedState(onAddToPlaylist)
    // A song row's long-press menu; the column is the album, so no Go to album.
    val trackMenu = remember(app.container, viewModel) {
        TrackMenuHost(
            container = app.container,
            trackFor = { id -> viewModel.getAlbumSongs().firstOrNull { it.id.toString() == id } },
            onMessage = { currentOnMessage(it) },
            onAddToPlaylist = { ids -> currentOnAddToPlaylist(ids) },
            onGoToArtist = { id -> currentOnOpenArtist(id) },
        )
    }
    val shareAlbumLink = rememberDetailShare(app.container, WebLinkKind.Album, linkId, webLink)
    val share = {
        shareAlbumLink(
            content?.let {
                context.getString(R.string.shell_share_album_title, it.albumName, it.artistName)
            } ?: context.getString(R.string.shell_share_album_fallback),
        )
    }
    val artistId = content?.artistId

    // The bar's Play rides the cover-seeded primary (the shell bar animates
    // the colour change itself, so the registry only sees targets).
    val barScheme = rememberCoverColorScheme(content?.coverArtUrl) ?: MaterialTheme.colorScheme
    val goToArtist = stringResource(R.string.shell_pane_album_go_to_artist)
    val shareAlbum = stringResource(R.string.shell_pane_album_share)
    val shareElsewhereLabel = stringResource(R.string.share_elsewhere_entry)
    PublishPaneBarActions(
        registry = registry,
        key = route,
        actions = rememberPaneBarActions(
            playContainer = barScheme.primary,
            playContent = barScheme.onPrimary,
            onPlay = { playFrom(startIndex = 0, shuffle = false, explicitStart = false) },
            onShuffle = { playFrom(startIndex = 0, shuffle = true, explicitStart = false) },
            promotable = listOfNotNull(
                artistId?.let { id ->
                    BarExtraAction(icon = YoinSymbols.Artist, label = goToArtist) { onOpenArtist(id) }
                },
                BarExtraAction(
                    icon = YoinSymbols.Share,
                    label = shareAlbum,
                    onLongClick = content?.let { album ->
                        {
                            ShareElsewhere.open(
                                context,
                                ShareElsewhere.albumSubject(
                                    context,
                                    app.container,
                                    albumId = route.albumId,
                                    name = album.albumName,
                                    artist = album.artistName,
                                    year = album.year,
                                    trackCount = album.songCount,
                                    coverUrl = album.coverArtUrl,
                                    webLink = webLink,
                                ),
                            )
                        }
                    },
                    longClickLabel = shareElsewhereLabel,
                    onClick = share,
                ),
            ),
            menuItems = { dismissMenu -> DetailMenuRows(menu, dismissMenu) },
        ),
    )

    AlbumDetailScreen(
        uiState = uiState,
        onBackClick = onBack,
        onSongClick = { songId -> playSong(songId) },
        // Page 2 (the scrapbook), as the Activity host wires it.
        scrapbook = scrapbook,
        onNoteMomentClick = { songId, positionMs ->
            // Seek in place when that song is already current; otherwise play it and seek once it is ready.
            val inPlace = positionMs != null && viewModel.requestNoteSeek(songId, positionMs)
            if (!inPlace) playSong(songId)
        },
        onToggleStar = viewModel::toggleStar,
        onToggleKept = viewModel::toggleAlbumKept,
        onRetry = viewModel::retry,
        onResumed = viewModel::onResumed,
        onRenameMemoryTitle = viewModel::renameMemoryTitle,
        onRestoreMemoryTitle = viewModel::restoreMemoryTitle,
        onScrapEdit = viewModel::editScrapbook,
        scrapFeeds = viewModel.scrapFeeds,
        notedSongIds = notedSongIds,
        currentTrackId = playback.currentTrackId,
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
        onShare = share,
        menu = menu,
        onOpenArtist = artistId?.let { id -> { onOpenArtist(id) } },
        onOpenArtistPage = { id -> onOpenArtist(id) },
        isPlaying = playback.isPlaying,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
internal fun ArtistPaneEntry(
    route: DetailPaneRoute.Artist,
    app: YoinApplication,
    playback: PanePlaybackFacts,
    registry: PaneBarRegistry,
    isTop: Boolean,
    onBack: () -> Unit,
    onOpenAlbum: (albumId: String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val viewModel: ArtistDetailViewModel = viewModel(
        factory = ArtistDetailViewModel.Factory(route.artistId, app.container),
    )
    val uiState by viewModel.uiState.collectAsState()
    val content = uiState as? ArtistDetailUiState.Content

    // Plays made while this entry sat under another show up in Most Played
    // when it is the top entry again — the window page's ON_RESUME refresh.
    LaunchedEffect(isTop) { if (isTop) viewModel.refreshPersonal() }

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
    val webLink = rememberDetailWebLink(app.container, WebLinkKind.Artist, route.artistId)
    val menu = rememberDetailMenu(
        container = app.container,
        link = webLink,
        provider = MediaId.parseOrNull(route.artistId)?.provider,
        tracks = { viewModel.getAllTracks() },
        onMessage = onMessage,
        onAddToPlaylist = null,
        onAddToInbox = artistInboxAdd(app.container, route.artistId),
    )
    val share = {
        val title = content?.artistName ?: context.getString(R.string.shell_share_artist_fallback)
        context.startActivity(Intent.createChooser(shareIntent(detailShareText(title, webLink)), null))
    }

    val heroUrl = content?.heroUrl
    val scheme = rememberCoverColorScheme(heroUrl) ?: MaterialTheme.colorScheme
    PublishPaneBarActions(
        registry = registry,
        key = route,
        actions = rememberPaneBarActions(
            playContainer = scheme.primary,
            playContent = scheme.onPrimary,
            onPlay = { viewModel.playArtist(app.container, shuffle = false) },
            onShuffle = { viewModel.playArtist(app.container, shuffle = true) },
            promotable = listOf(
                BarExtraAction(
                    icon = YoinSymbols.Share,
                    label = stringResource(R.string.shell_pane_artist_share),
                    onLongClick = content?.let { artist ->
                        {
                            ShareElsewhere.open(
                                context,
                                ShareElsewhere.artistSubject(context, app.container, route.artistId, artist.artistName, artist.heroUrl, webLink),
                            )
                        }
                    },
                    longClickLabel = stringResource(R.string.share_elsewhere_entry),
                    onClick = share,
                ),
            ),
            menuItems = { dismissMenu -> DetailMenuRows(menu, dismissMenu) },
        ),
    )

    ArtistDetailScreen(
        uiState = uiState,
        onBackClick = onBack,
        onAlbumClick = onOpenAlbum,
        onRetry = viewModel::retry,
        onToggleFollow = viewModel::toggleFollow,
        onPlay = { viewModel.playArtist(app.container, shuffle = false) },
        onShuffle = { viewModel.playArtist(app.container, shuffle = true) },
        menu = menu,
        onMostPlayedClick = { index -> playMostPlayed(index) },
        onShare = share,
        isPlaying = playback.isPlaying,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
internal fun PlaylistPaneEntry(
    route: DetailPaneRoute.Playlist,
    app: YoinApplication,
    playback: PanePlaybackFacts,
    registry: PaneBarRegistry,
    onBack: () -> Unit,
    onOpenAlbum: (albumId: String) -> Unit,
    onOpenArtist: (artistId: String) -> Unit,
    onMessage: (String) -> Unit,
    onAddToPlaylist: (List<MediaId>) -> Unit,
) {
    val context = LocalContext.current
    val viewModel: PlaylistDetailViewModel = viewModel(
        factory = PlaylistDetailViewModel.Factory(route.playlistId, app.container),
    )
    val uiState by viewModel.uiState.collectAsState()
    val notedSongIds by viewModel.notedSongIds.collectAsState()
    val backingUp by viewModel.backingUp.collectAsState()
    val content = uiState as? PlaylistDetailUiState.Content
    val currentOnMessage by rememberUpdatedState(onMessage)
    val currentOnBack by rememberUpdatedState(onBack)
    // Rename/remove outcomes surface on the shell's snackbar. Delete leaves
    // the column at once; its outcome is an app notice, which the shell shows.
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message -> currentOnMessage(message.asString(context)) }
    }
    // A backup made: the shell's snackbar takes text only, so the column says it without View.
    LaunchedEffect(viewModel) {
        viewModel.backedUp.collect { done -> currentOnMessage(done.message.asString(context)) }
    }
    LaunchedEffect(viewModel) {
        viewModel.deleted.collect { currentOnBack() }
    }

    // explicitStart = false for Play / Shuffle: they pick no song, so an Apple
    // Music import first in line gives way to the next that plays.
    fun playFrom(startIndex: Int, shuffle: Boolean, explicitStart: Boolean = true) {
        val ordered = viewModel.getPlaylistSongs()
        if (ordered.isEmpty()) return
        val tracks = if (shuffle) ordered.shuffled() else ordered
        val activityContext = content?.let {
            ActivityContext.Playlist(
                playlistId = route.playlistId,
                playlistName = it.playlistName,
                owner = it.owner.takeIf { owner -> owner.isNotBlank() },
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
    val playlistWebLink = rememberDetailWebLink(app.container, WebLinkKind.Playlist, route.playlistId)
    val sharePlaylistLink = rememberDetailShare(app.container, WebLinkKind.Playlist, route.playlistId, playlistWebLink)
    val share = {
        sharePlaylistLink(content?.playlistName ?: context.getString(R.string.shell_share_playlist_fallback))
    }

    val offline = rememberOfflineToggle(
        container = app.container,
        collection = playlistOfflineCollection(
            content,
            viewModel.getPlaylistCoverArtKey()
                ?: viewModel.getPlaylistSongs().firstNotNullOfOrNull { CoverRef.toStorageKey(it.coverArt) },
        ),
        tracks = { viewModel.getPlaylistSongs() },
        onMessage = onMessage,
    )
    val onBackUp = viewModel::backUp.takeIf { viewModel.canBackUp }
    val blendEnabled by app.container.blendLabsStore.enabled.collectAsState()
    val addToBlendAction: (() -> Unit)? = content?.let {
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
    // The page's ▾ rows ride on the shell's one bar; their dialogs stay with the page.
    val menuState = rememberPlaylistPageMenuState()

    val scheme = rememberCoverColorScheme(content?.coverArtUrl) ?: MaterialTheme.colorScheme
    PublishPaneBarActions(
        registry = registry,
        key = route,
        actions = rememberPaneBarActions(
            playContainer = scheme.primary,
            playContent = scheme.onPrimary,
            onPlay = { playFrom(startIndex = 0, shuffle = false, explicitStart = false) },
            onShuffle = { playFrom(startIndex = 0, shuffle = true, explicitStart = false) },
            promotable = listOf(
                BarExtraAction(
                    icon = YoinSymbols.Share,
                    label = stringResource(R.string.shell_pane_playlist_share),
                    onClick = share,
                ),
            ),
            menuItems = { dismissMenu ->
                if (content != null) {
                    PlaylistMenuRows(
                        canWrite = content.canWrite,
                        offline = offline,
                        onBackUp = onBackUp,
                        backingUp = backingUp,
                        state = menuState,
                        dismissMenu = dismissMenu,
                        onAddToBlend = addToBlendAction,
                    )
                }
            },
        ),
    )

    PlaylistDetailScreen(
        uiState = uiState,
        onBackClick = onBack,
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
        onBackUp = onBackUp,
        backingUp = backingUp,
        onAddToBlend = addToBlendAction,
        offline = offline,
        menuState = menuState,
        onShare = share,
        isPlaying = playback.isPlaying,
        notedSongIds = notedSongIds,
        trackMenu = rememberPlaylistTrackMenu(
            app = app,
            songs = viewModel::getPlaylistSongs,
            onMessage = { currentOnMessage(it) },
            onAddToPlaylist = onAddToPlaylist,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
        ),
        onRemoveSong = viewModel::removeTrack,
        modifier = Modifier.fillMaxSize(),
    )
}

/** A playlist row's long-press sheet: songs from many albums, so it goes to each song's album and artist. */
@Composable
private fun rememberPlaylistTrackMenu(
    app: YoinApplication,
    songs: () -> List<Track>,
    onMessage: (String) -> Unit,
    onAddToPlaylist: (List<MediaId>) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
): TrackMenuHost {
    val currentOnMessage by rememberUpdatedState(onMessage)
    val currentOnAddToPlaylist by rememberUpdatedState(onAddToPlaylist)
    val currentOnOpenAlbum by rememberUpdatedState(onOpenAlbum)
    val currentOnOpenArtist by rememberUpdatedState(onOpenArtist)
    val currentSongs by rememberUpdatedState(songs)
    return remember(app.container) {
        TrackMenuHost(
            container = app.container,
            trackFor = { id -> currentSongs().firstOrNull { it.id.toString() == id } },
            onMessage = { currentOnMessage(it) },
            onAddToPlaylist = { ids -> currentOnAddToPlaylist(ids) },
            onGoToAlbum = { id -> currentOnOpenAlbum(id) },
            onGoToArtist = { id -> currentOnOpenArtist(id) },
        )
    }
}

/**
 * One [BarPlaySplitActions] instance per (target colour, extras) change: the
 * shell bar recomposes on a new instance, so the callbacks read the latest
 * lambdas through [rememberUpdatedState] instead of minting a new object per
 * frame — the colours are the palette's targets, never an animated value.
 */
@Composable
internal fun rememberPaneBarActions(
    playContainer: Color,
    playContent: Color,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    promotable: List<BarExtraAction>,
    menuItems: @Composable androidx.compose.foundation.layout.ColumnScope.(dismissMenu: () -> Unit) -> Unit = { _ -> },
): BarPlaySplitActions {
    val currentPlay by rememberUpdatedState(onPlay)
    val currentShuffle by rememberUpdatedState(onShuffle)
    val currentMenu by rememberUpdatedState(menuItems)
    val currentPromotable by rememberUpdatedState(promotable)
    val promotableKey = promotable.map { it.label to (it.onLongClick != null) }
    return remember(playContainer, playContent, promotableKey) {
        BarPlaySplitActions(
            playContainer = playContainer,
            playContent = playContent,
            onPlay = { currentPlay() },
            onShuffle = { currentShuffle() },
            menuItems = { dismissMenu -> currentMenu(this, dismissMenu) },
            promotable = currentPromotable.map { action ->
                BarExtraAction(
                    icon = action.icon,
                    label = action.label,
                    onLongClick = action.onLongClick?.let {
                        { currentPromotable.firstOrNull { it.label == action.label }?.onLongClick?.invoke() }
                    },
                    longClickLabel = action.longClickLabel,
                ) {
                    currentPromotable.firstOrNull { it.label == action.label }?.onClick?.invoke()
                }
            },
        )
    }
}

private fun shareIntent(text: String): Intent = Intent(Intent.ACTION_SEND).apply {
    type = "text/plain"
    putExtra(Intent.EXTRA_TEXT, text)
}
