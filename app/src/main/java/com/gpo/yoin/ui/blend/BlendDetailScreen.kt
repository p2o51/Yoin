@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendCoverRef
import com.gpo.yoin.data.blend.BlendDetail
import com.gpo.yoin.data.blend.BlendTrackItem
import com.gpo.yoin.data.blend.BlendUnavailableReason
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.BarExtraAction
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.detail.DetailMiniPlayerState
import com.gpo.yoin.ui.detail.PlaylistDetailScreen
import com.gpo.yoin.ui.detail.PlaylistDetailUiState
import com.gpo.yoin.ui.detail.PlaylistPageParts
import com.gpo.yoin.ui.detail.PlaylistSleeveCount
import com.gpo.yoin.ui.detail.PlaylistSong
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.detail.TrackMenuSheet
import com.gpo.yoin.ui.navigation.YoinSection
import kotlinx.coroutines.flow.Flow

/** How the window a Blend opens in shows and leaves it: the playlist page's own launch facts, passed through. */
@Immutable
internal data class BlendPageWindow(
    val onLeavePage: () -> Unit,
    val morphBarOnBack: Boolean = false,
    val bridgeBackToShell: Boolean = false,
    val navSection: YoinSection = YoinSection.HOME,
    val enterBarHandoff: Boolean = false,
    val barExitsOnBack: Boolean = false,
)

@Composable
internal fun BlendDetailRoute(
    viewModel: BlendViewModel,
    profileManager: ProfileManager,
    currentTrackId: String?,
    isPlaying: Boolean,
    onBackClick: () -> Unit,
    onMessage: (String) -> Unit,
    // A song's long-press sheet for a song of that account; null leaves the sheet to the Blend's own rows.
    songMenu: ((track: Track, profileId: String?) -> TrackMenuHost)?,
    window: BlendPageWindow = BlendPageWindow(onLeavePage = onBackClick),
    // The shell's detail column hoists it: its bar carries this page's rows ([BlendMenuRows]).
    menu: BlendPageMenuState = rememberBlendPageMenuState(),
    // Deleting closes the page; the window beneath says so ([onDeleted] gets the line).
    onDeleted: ((UiText) -> Unit)? = null,
    miniPlayerState: DetailMiniPlayerState? = null,
    playbackProgress: Float = 0f,
    nowPlayingOpen: Boolean = false,
    onOpenNowPlaying: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    var deleting by remember(viewModel) { mutableStateOf<BlendDetailUiState.Content?>(null) }
    val uiState = blendShownWhileDeleting(state, deleting)
    val context = LocalContext.current
    val currentOnMessage by rememberUpdatedState(onMessage)
    val currentOnDeleted by rememberUpdatedState(onDeleted)

    LaunchedEffect(viewModel, context) {
        viewModel.messages.collect { message ->
            val leaving = currentOnDeleted.takeIf { deleting != null }
            if (leaving != null) leaving(message) else currentOnMessage(message.asString(context))
        }
    }

    BlendDetailScreen(
        uiState = uiState,
        coverResolver = viewModel.coverResolver,
        currentTrackId = currentTrackId,
        isPlaying = isPlaying,
        nowMs = viewModel.nowMs(),
        onBackClick = onBackClick,
        window = window,
        leavePageRequests = viewModel.deleted,
        menu = menu,
        songMenu = songMenu,
        onPlayAll = { viewModel.playAll(shuffled = false) },
        onShufflePlay = { viewModel.playAll(shuffled = true) },
        onRefresh = viewModel::refresh,
        onRename = viewModel::rename,
        onDelete = {
            deleting = state as? BlendDetailUiState.Content
            viewModel.delete()
        },
        onToggleReorderMode = viewModel::toggleReorderMode,
        onMoveBlockByDelta = viewModel::moveBlockByDelta,
        onPlayTrackBlock = viewModel::playTrackBlock,
        onPlayPlaylistTrack = viewModel::playPlaylistTrack,
        onUnavailableClick = viewModel::notifyUnavailableTrack,
        onRemoveBlock = viewModel::removeBlock,
        onUnlinkPlaylistBlock = viewModel::unlinkPlaylistBlock,
        onSetPlaylistTrackHidden = viewModel::setPlaylistTrackHidden,
        onToggleHiddenTracksVisible = viewModel::toggleHiddenTracksVisible,
        miniPlayerState = miniPlayerState,
        playbackProgress = playbackProgress,
        nowPlayingOpen = nowPlayingOpen,
        onOpenNowPlaying = onOpenNowPlaying,
        modifier = modifier,
    )

    SheetPresence(menu.adding) {
        BlendPickerSheet(
            profileManager = profileManager,
            onAddTrack = viewModel::addTrackBlock,
            onAddPlaylist = viewModel::addPlaylistBlock,
            onDismiss = { menu.adding = false },
        )
    }
}

/**
 * A Blend's page: the playlist page with a Blend's parts ([PlaylistPageParts]) — its covers' collage, its sources in
 * Owner's place, its rows ([BlendSongRow], [BlendPlaylistRow]) and its own ▾ rows ([BlendMenuRows]).
 */
@Composable
internal fun BlendDetailScreen(
    uiState: BlendDetailUiState,
    coverResolver: BlendCoverResolver,
    currentTrackId: String?,
    nowMs: Long,
    onBackClick: () -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onRefresh: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onToggleReorderMode: () -> Unit,
    onMoveBlockByDelta: (blockId: String, delta: Int) -> Unit,
    onPlayTrackBlock: (blockId: String) -> Unit,
    onPlayPlaylistTrack: (blockId: String, trackRowId: String) -> Unit,
    onUnavailableClick: () -> Unit,
    onRemoveBlock: (blockId: String) -> Unit,
    onUnlinkPlaylistBlock: (blockId: String) -> Unit,
    onSetPlaylistTrackHidden: (trackRowId: String, hidden: Boolean) -> Unit,
    onToggleHiddenTracksVisible: (blockId: String) -> Unit,
    isPlaying: Boolean = false,
    window: BlendPageWindow = BlendPageWindow(onLeavePage = onBackClick),
    leavePageRequests: Flow<Unit>? = null,
    menu: BlendPageMenuState = rememberBlendPageMenuState(),
    songMenu: ((track: Track, profileId: String?) -> TrackMenuHost)? = null,
    miniPlayerState: DetailMiniPlayerState? = null,
    playbackProgress: Float = 0f,
    nowPlayingOpen: Boolean = false,
    onOpenNowPlaying: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val content = uiState as? BlendDetailUiState.Content
    val savedBlocks = content?.detail?.blocks.orEmpty()
    val listState = rememberLazyListState()
    val reorder = rememberBlendReorderState(listState, savedBlocks, onMoveBlockByDelta)
    val reordering = content?.isReorderMode == true
    val turn = rememberBlendListTurn(reordering)
    val sources = rememberBlendSources(savedBlocks)
    var held by remember { mutableStateOf<BlendRowMenu?>(null) }

    // A tap on a song, wherever it is: its row, or its title on the hero.
    val songs = remember(content?.detail) { content?.detail?.let(::blendSongs).orEmpty() }
    val play: (BlendSong) -> Unit = { song ->
        val item = song.item
        when {
            !song.playable -> onUnavailableClick()
            item == null -> onPlayTrackBlock(song.block.id)
            else -> onPlayPlaylistTrack(song.block.id, item.id)
        }
    }

    val pageState = when (uiState) {
        BlendDetailUiState.Loading -> PlaylistDetailUiState.Loading
        BlendDetailUiState.NotFound -> PlaylistDetailUiState.Error(UiText.Res(R.string.blend_detail_not_found))
        is BlendDetailUiState.Content -> blendAsPlaylist(
            detail = uiState.detail,
            songs = songs,
            cover = rememberBlendPageCover(uiState, coverResolver),
            sleeves = rememberBlendSleeves(uiState, coverResolver),
        )
    }

    val parts = PlaylistPageParts(
        kind = stringResource(R.string.blend_tab),
        perfKind = "blend",
        cover = { coverModifier, shape, requestSizePx ->
            BlendCoverCollage(
                coverRefs = content?.coverRefs.orEmpty(),
                resolver = coverResolver,
                size = Dp.Unspecified,
                shape = shape,
                requestSizePx = CoverSizes.heroPx,
                title = content?.detail?.title,
                decodeSizePx = requestSizePx,
                modifier = coverModifier.semantics { contentDescription = content?.detail?.title.orEmpty() },
            )
        },
        metaAside = content?.takeIf { sources.isNotEmpty() }?.let {
            {
                val resources = LocalResources.current
                val synced = if (it.isRefreshing) {
                    stringResource(R.string.detail_neodb_syncing)
                } else {
                    remember(it.detail.lastRefreshedAt, nowMs, resources) {
                        formatBlendRefreshedLabel(it.detail.lastRefreshedAt, nowMs, resources)
                    }
                }
                BlendSourcesMeta(sources = sources, synced = synced)
            }
        },
        listState = listState,
        rows = {
            if (content != null) {
                blendRows(
                    content = content,
                    reorder = reorder,
                    turn = turn,
                    sources = sources,
                    coverResolver = coverResolver,
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    onSongClick = play,
                    onHold = { held = it },
                    onMoveBlockByDelta = onMoveBlockByDelta,
                    onRestore = { onSetPlaylistTrackHidden(it, false) },
                    onToggleSkipped = onToggleHiddenTracksVisible,
                    onAddClick = { menu.adding = true },
                )
            }
        },
        listTop = { BlendReorderBar(visible = reordering, onDone = onToggleReorderMode) },
        listAtWork = reordering,
        onListClosed = { if (reordering) onToggleReorderMode() },
        empty = { BlendEmpty(onAddClick = { menu.adding = true }) },
        menuRows = { dismissMenu ->
            BlendMenuRows(
                content = content,
                state = menu,
                onToggleReorderMode = onToggleReorderMode,
                onRefresh = onRefresh,
                dismissMenu = dismissMenu,
            )
        },
        promotable = blendBarActions(content, menu),
    )

    PlaylistDetailScreen(
        uiState = pageState,
        onBackClick = onBackClick,
        onLeavePage = window.onLeavePage,
        leavePageRequests = leavePageRequests,
        onPlayAllClick = onPlayAll,
        onShufflePlay = onShufflePlay,
        onSongClick = { id -> songs.firstOrNull { it.entryId == id }?.let(play) },
        onRetry = null,
        isPlaying = isPlaying,
        onOpenNowPlaying = onOpenNowPlaying,
        nowPlayingOpen = nowPlayingOpen,
        morphBarOnBack = window.morphBarOnBack,
        bridgeBackToShell = window.bridgeBackToShell,
        navSection = window.navSection,
        enterBarHandoff = window.enterBarHandoff,
        barExitsOnBack = window.barExitsOnBack,
        miniPlayerState = miniPlayerState,
        playbackProgress = playbackProgress,
        parts = parts,
        modifier = modifier,
    )

    held?.let { row ->
        BlendRowSheet(
            row = row,
            coverResolver = coverResolver,
            songMenu = songMenu,
            onSkip = { onSetPlaylistTrackHidden(it, true) },
            onRemoveBlock = onRemoveBlock,
            onUnlink = onUnlinkPlaylistBlock,
            onDismiss = { held = null },
        )
    }

    if (menu.renaming && content != null) {
        BlendTitleDialog(
            title = stringResource(R.string.blend_rename_title),
            confirmLabel = stringResource(R.string.blend_rename_confirm),
            initialValue = content.detail.title,
            onConfirm = { newTitle ->
                menu.renaming = false
                onRename(newTitle)
            },
            onDismiss = { menu.renaming = false },
        )
    }

    if (menu.confirmingDelete && content != null) {
        BlendDeleteDialog(
            blendTitle = content.detail.title,
            onConfirm = {
                menu.confirmingDelete = false
                onDelete()
            },
            onDismiss = { menu.confirmingDelete = false },
        )
    }
}

/** One song of a Blend, as the page plays it: a block of its own, or [item] of a linked playlist. */
@Immutable
internal data class BlendSong(val block: BlendBlockDetail, val item: BlendTrackItem? = null) {
    val entryId: String get() = item?.let { playlistTrackEntryId(block.id, it.id) } ?: trackBlockEntryId(block.id)
    val track: Track? get() = item?.track ?: block.track
    val title: String get() = item?.track?.title ?: block.title
    val artist: String get() = (item?.track?.artist ?: block.subtitle).orEmpty()
    val album: String get() = track?.album.orEmpty()
    val durationSec: Int? get() = (item?.track?.durationSec ?: block.durationSec)?.takeIf { it > 0 }
    val cover: CoverRef? get() = item?.track?.coverArt ?: block.coverArt
    val provider: String get() = item?.provider ?: block.provider
    val profileId: String? get() = item?.resolvedProfileId ?: block.resolvedProfileId
    val playable: Boolean get() = item?.isPlayable ?: block.isAvailable
    val unavailableReason: BlendUnavailableReason? get() = item?.unavailableReason ?: block.unavailableReason
}

/** The songs [detail] plays, in its order: a linked playlist's in its place, without the skipped ones. */
internal fun blendSongs(detail: BlendDetail): List<BlendSong> = detail.blocks.flatMap { block ->
    when (block.kind) {
        BlendBlockKind.TRACK -> listOf(BlendSong(block))
        BlendBlockKind.PLAYLIST -> block.tracks.filterNot { it.isHidden }.map { BlendSong(block, it) }
    }
}

/** [detail] in the playlist page's terms: what its header, hero and count read. */
internal fun blendAsPlaylist(
    detail: BlendDetail,
    songs: List<BlendSong>,
    cover: String?,
    sleeves: List<String>,
): PlaylistDetailUiState.Content = PlaylistDetailUiState.Content(
    playlistId = detail.id,
    playlistName = detail.title,
    owner = "",
    comment = null,
    isPublic = null,
    songCount = songs.size,
    totalDuration = songs.sumOf { it.durationSec ?: 0 },
    coverArtUrl = cover,
    songs = songs.map { song ->
        PlaylistSong(
            id = song.entryId,
            title = song.title,
            artist = song.artist,
            album = song.album,
            duration = song.durationSec,
            coverArtUrl = null,
            rowKey = song.entryId,
        )
    },
    sleeveCoverUrls = sleeves,
)

/** The cover the page takes its colours from: the collage's first. */
@Composable
internal fun rememberBlendPageCover(content: BlendDetailUiState.Content?, resolver: BlendCoverResolver): String? {
    val first = content?.coverRefs?.firstOrNull()
    return key(first) { rememberBlendCoverUrl(resolver, first?.profileId, first?.coverRef, CoverSizes.heroPx) }
}

/** The sleeves fanned behind the cover, as a playlist's: the next covers the front one doesn't show. */
@Composable
private fun rememberBlendSleeves(content: BlendDetailUiState.Content, resolver: BlendCoverResolver): List<String> {
    val picked = remember(content.detail, content.coverRefs) { blendSleeveCovers(content.detail, content.coverRefs) }
    return picked.mapNotNull { ref ->
        key(ref) { rememberBlendCoverUrl(resolver, ref.profileId, ref.coverRef, CoverSizes.rowPx) }
    }
}

/** A collage shows four covers, anything less only the first ([BlendCoverCollage]). */
internal fun blendSleeveCovers(detail: BlendDetail, front: List<BlendCoverRef>): List<BlendCoverRef> {
    fun BlendCoverRef.id() = provider to CoverRef.toStorageKey(coverRef)
    val shown = (if (front.size >= 4) front.take(4) else front.take(1)).mapTo(mutableSetOf()) { it.id() }
    return blendSongs(detail).asSequence()
        .mapNotNull { song -> song.cover?.let { BlendCoverRef(song.provider, song.profileId, it) } }
        .distinctBy { it.id() }
        .filter { it.id() !in shown }
        .take(PlaylistSleeveCount)
        .toList()
}

/** The rows of the list: blocks in their order, a linked playlist's songs under it. */
private fun LazyListScope.blendRows(
    content: BlendDetailUiState.Content,
    reorder: BlendReorderState,
    turn: BlendListTurn,
    sources: List<BlendSource>,
    coverResolver: BlendCoverResolver,
    currentTrackId: String?,
    isPlaying: Boolean,
    onSongClick: (BlendSong) -> Unit,
    onHold: (BlendRowMenu) -> Unit,
    onMoveBlockByDelta: (blockId: String, delta: Int) -> Unit,
    onRestore: (trackRowId: String) -> Unit,
    onToggleSkipped: (blockId: String) -> Unit,
    onAddClick: () -> Unit,
) {
    val blocks = reorder.arrange(content.detail.blocks)
    val reordering = content.isReorderMode
    val rows = blendDetailRows(blocks, reordering, content.expandedHiddenBlocks)
    fun mark(song: BlendSong): Boolean? =
        isPlaying.takeIf { currentTrackId != null && song.track?.id?.toString() == currentTrackId }

    items(items = rows, key = { it.key }, contentType = { it::class }) { row ->
        when (row) {
            is BlendDetailRow.Block -> {
                val block = row.block
                val card = reorder.card(block.id)
                val index = blocks.indexOfFirst { it.id == block.id }
                fun move(delta: Int): (() -> Unit)? = if (index + delta !in blocks.indices) {
                    null
                } else {
                    {
                        reorder.passInFront(block.id)
                        onMoveBlockByDelta(block.id, delta)
                    }
                }
                val moves = if (reordering) BlendRowMoves(reorder, block.id, up = move(-1), down = move(+1)) else null
                val rowModifier = blendItemMotion(turn, glides = !card.raised)
                    .zIndex(reorder.zIndex(block.id))
                    // In hand or landing, the row's own offset moves it.
                    .graphicsLayer { translationY = reorder.drawnOffset(block.id) }
                if (block.kind == BlendBlockKind.PLAYLIST) {
                    BlendPlaylistRow(
                        block = block,
                        sources = sources,
                        coverResolver = coverResolver,
                        moves = moves,
                        onOpenMenu = { onHold(BlendRowMenu.Playlist(block)) },
                        modifier = rowModifier,
                    )
                } else {
                    val song = BlendSong(block)
                    BlendSongRow(
                        song = song,
                        sources = sources,
                        coverResolver = coverResolver,
                        nowPlaying = mark(song),
                        moves = moves,
                        onClick = { onSongClick(song) },
                        onLongClick = { onHold(BlendRowMenu.Song(song)) },
                        modifier = rowModifier,
                    )
                }
            }

            is BlendDetailRow.PlaylistTrack -> {
                val song = BlendSong(row.block, row.item)
                BlendSongRow(
                    song = song,
                    // Its playlist's row says where it comes from.
                    sources = emptyList(),
                    coverResolver = coverResolver,
                    nowPlaying = mark(song),
                    onClick = { onSongClick(song) },
                    onLongClick = { onHold(BlendRowMenu.Song(song)) },
                    modifier = blendItemMotion(turn).blendInPlaylist(),
                )
            }

            is BlendDetailRow.SkippedToggle -> BlendSkippedToggleRow(
                count = row.count,
                expanded = row.expanded,
                onToggle = { onToggleSkipped(row.blockId) },
                modifier = blendItemMotion(turn).blendInPlaylist(),
            )

            is BlendDetailRow.SkippedTrack -> BlendSkippedSongRow(
                song = BlendSong(row.block, row.item),
                coverResolver = coverResolver,
                onRestore = { onRestore(row.item.id) },
                modifier = blendItemMotion(turn).blendInPlaylist(),
            )
        }
    }
    if (blocks.isNotEmpty() && !reordering) {
        item(key = "blend-add") { BlendAddRow(onClick = onAddClick, modifier = blendItemMotion(turn)) }
    }
}

/** What a held row's sheet is about. */
internal sealed interface BlendRowMenu {
    data class Song(val song: BlendSong) : BlendRowMenu

    data class Playlist(val block: BlendBlockDetail) : BlendRowMenu
}

/** A held row's sheet: a song's is the app's own ([TrackMenuSheet]) with the Blend's row last. */
@Composable
private fun BlendRowSheet(
    row: BlendRowMenu,
    coverResolver: BlendCoverResolver,
    songMenu: ((track: Track, profileId: String?) -> TrackMenuHost)?,
    onSkip: (trackRowId: String) -> Unit,
    onRemoveBlock: (blockId: String) -> Unit,
    onUnlink: (blockId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    when (row) {
        is BlendRowMenu.Playlist -> BlendEntrySheet(
            title = row.block.title,
            subtitle = row.block.accountDisplayName,
            cover = row.block.shownCover,
            profileId = row.block.resolvedProfileId,
            coverResolver = coverResolver,
            groups = listOf(
                listOf(
                    TrackMenuRow(stringResource(R.string.blend_block_unlink), YoinSymbols.Link) { onUnlink(row.block.id) },
                ),
                listOf(
                    TrackMenuRow(stringResource(R.string.blend_block_remove_playlist), YoinSymbols.Delete) {
                        onRemoveBlock(row.block.id)
                    },
                ),
            ),
            onDismiss = onDismiss,
        )

        is BlendRowMenu.Song -> {
            val song = row.song
            val item = song.item
            val own = if (item != null) {
                TrackMenuRow(stringResource(R.string.blend_block_skip_track), YoinSymbols.VisibilityOff) { onSkip(item.id) }
            } else {
                TrackMenuRow(stringResource(R.string.blend_block_remove_track), YoinSymbols.Delete) { onRemoveBlock(song.block.id) }
            }
            val track = song.track
            if (track != null && song.playable && songMenu != null) {
                TrackMenuSheet(
                    songId = track.id.toString(),
                    onDismissRequest = onDismiss,
                    host = remember(song) { songMenu(track, song.profileId) },
                    lastRows = listOf(own),
                )
            } else {
                BlendEntrySheet(
                    title = song.title,
                    // Whose account is missing: the row has only its mark.
                    subtitle = listOf(song.artist, song.block.accountDisplayName).filter { it.isNotBlank() }.joinToString(", "),
                    cover = song.cover,
                    profileId = song.profileId,
                    coverResolver = coverResolver,
                    groups = listOf(listOf(own)),
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

/** What the bar gives a button of its own where it has room; a ▾ row elsewhere. */
@Composable
internal fun blendBarActions(content: BlendDetailUiState.Content?, menu: BlendPageMenuState): List<BarExtraAction> =
    if (content == null) {
        emptyList()
    } else {
        listOf(BarExtraAction(icon = YoinSymbols.Add, label = stringResource(R.string.blend_detail_add_music)) { menu.adding = true })
    }

/**
 * What the page shows once its Blend is being deleted ([deleting]: the page as it was then): the same page until
 * it has left, not the "not found" line or a list emptied on the way out.
 */
internal fun blendShownWhileDeleting(
    state: BlendDetailUiState,
    deleting: BlendDetailUiState.Content?,
): BlendDetailUiState = when {
    deleting == null -> state
    state is BlendDetailUiState.NotFound -> deleting
    state is BlendDetailUiState.Content && state.detail.blocks.isEmpty() -> deleting
    else -> state
}
