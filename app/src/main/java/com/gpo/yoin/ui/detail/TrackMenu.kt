package com.gpo.yoin.ui.detail

import android.content.res.Resources
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.RatingSlider
import com.gpo.yoin.ui.component.hidePaced
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.nowplaying.PlayingFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import androidx.compose.ui.platform.LocalContext
import com.gpo.yoin.ui.component.alsoOnLongPress
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.takesNoTaps
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhere
import com.gpo.yoin.ui.tips.demoTarget
import com.gpo.yoin.ui.component.audioFormatTags
import com.gpo.yoin.ui.component.AudioFormatTagRow
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.SongLinks
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.offline.OfflineStatus
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.symbols.rememberFavoriteSymbolPainter
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.blend.canAddToBlend
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable

/**
 * What a song's long-press sheet can reach, built once by its window (owner,
 * 2026-10-17 launch sprint; Spotify's song sheet as the reference). [trackFor]
 * looks a song up when its sheet opens; the go-to callbacks are the window's
 * own navigation, null where the sheet should leave the row out (an album row
 * has no Go to album — it is that album).
 */
@Stable
class TrackMenuHost(
    val container: AppContainer,
    val trackFor: (songId: String) -> Track?,
    val onMessage: (String) -> Unit,
    val onAddToPlaylist: ((List<MediaId>) -> Unit)?,
    val onGoToAlbum: ((albumId: String) -> Unit)? = null,
    val onGoToArtist: ((artistId: String) -> Unit)? = null,
    /**
     * The album page's own "View in Scrapbook": move to page 2 at this song. Null elsewhere —
     * there the row opens the album ([onGoToAlbum]) with a [ScrapbookFocusRequest].
     */
    val onViewInScrapbook: ((songId: String) -> Unit)? = null,
    /**
     * The song is of an account that isn't in use (an Inbox entry's version there): only what needs no account in use
     * is offered, sharing it and opening it in its own app.
     */
    val otherAccount: Boolean = false,
    /** The song is an Inbox entry already: no row to put it there. */
    val inInbox: Boolean = false,
) {
    /** This host on an album page whose Scrapbook can show [songId] in place. */
    fun withViewInScrapbook(view: (songId: String) -> Unit): TrackMenuHost = TrackMenuHost(
        container = container,
        trackFor = trackFor,
        onMessage = onMessage,
        onAddToPlaylist = onAddToPlaylist,
        onGoToAlbum = onGoToAlbum,
        onGoToArtist = onGoToArtist,
        onViewInScrapbook = view,
        otherAccount = otherAccount,
        inInbox = inInbox,
    )

    /** This host for [track] alone: a card that has the song itself (Home's). */
    fun withTrack(track: Track): TrackMenuHost = TrackMenuHost(
        container = container,
        trackFor = { id -> track.takeIf { it.id.toString() == id } },
        onMessage = onMessage,
        onAddToPlaylist = onAddToPlaylist,
        onGoToAlbum = onGoToAlbum,
        onGoToArtist = onGoToArtist,
        onViewInScrapbook = onViewInScrapbook,
        otherAccount = otherAccount,
        inInbox = inInbox,
    )
}

/** One row of the sheet: a symbol and a label; [onClick] runs as the sheet goes down. */
internal class TrackMenuRow(
    val label: String,
    val icon: ImageVector,
    /** A hold does something else (Share's Share elsewhere); TalkBack hears [longClickLabel]. */
    val onLongClick: (() -> Unit)? = null,
    val longClickLabel: String? = null,
    val onClick: () -> Unit,
)

/**
 * One button of the sheet's top row: an action on the song itself that lands
 * in one tap and has a short name (owner 2026-11-03, after Apple Music's
 * Add / Favorite / Share row). [keepsOpen]: the sheet stays up after it (a
 * toggle, a queue add with its own snackbar); otherwise it goes down as a
 * row's does. [checked] draws the button selected (Favorite on).
 */
internal class TrackMenuQuickAction(
    val label: String,
    val icon: @Composable () -> Painter,
    val keepsOpen: Boolean,
    val checked: Boolean = false,
    /** A hold does something else (Share's Share elsewhere, docs/share-elsewhere.md); TalkBack hears [longClickLabel]. */
    val onLongClick: (() -> Unit)? = null,
    val longClickLabel: String? = null,
    val onClick: () -> Unit,
)

/**
 * A song's long-press sheet, rising from the bottom (owner 2026-10-17: a
 * bottom sheet, not a dropdown): the song (cover, title, artist), then its
 * record row (notes and About counts in its rating bar, and the note button to
 * its Scrapbook; owner 2026-12-03, [TrackMenuRecordRow]), then a top
 * row of one-tap actions on the song — Play next / Add to queue / Favorite /
 * Share (owner 2026-11-03) — then Add to playlist, then Go to album /
 * Go to artist / Open in …, then Remove from playlist on a
 * playlist page whose playlist the account can edit ([onRemoveFromPlaylist]),
 * then [playerSection] when the host has player settings (Now Playing's Keep
 * screen on). The queue actions are the detail ▾ rows for one song
 * ([rememberDetailMenu], so the provider rules and the snackbar lines are the
 * same).
 *
 * [nowPlaying]: the sheet is about the song that is playing (the mini player's
 * and the Now Playing cover's long-press). Queueing it again makes no sense, so
 * Play next / Add to queue leave and Add to playlist takes their place on top:
 * Favorite / Add to playlist / Share.
 *
 * A row or button the song or provider can't do is left out, and so is an
 * empty group; a top row that would hold fewer than two buttons folds into the
 * list instead. Compose it only while open; [onDismissRequest] clears that.
 * Back, a tap on the scrim or a drag down close it the M3 way
 * ([YoinModalBottomSheet]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackMenuSheet(
    songId: String,
    onDismissRequest: () -> Unit,
    host: TrackMenuHost,
    nowPlaying: Boolean = false,
    // The Now Playing cover's: the format as it plays, in place of the file's own.
    playing: PlayingFormat? = null,
    // The playlist page's own: takes this row's entry out of its playlist. Null leaves the row out.
    onRemoveFromPlaylist: (() -> Unit)? = null,
    playerSection: (@Composable () -> Unit)? = null,
    // A Home card's own rows (YOI-163): a group right under the song, and one at the end.
    firstRows: List<TrackMenuRow> = emptyList(),
    lastRows: List<TrackMenuRow> = emptyList(),
    // Directly over "Open in …": another song for the one it is (an Inbox picture's 换一首).
    beforeOpenIn: List<TrackMenuRow> = emptyList(),
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val repository = host.container.repository
    // Read once as the sheet opens, so it is the song as it is now.
    val track = remember(songId) { host.trackFor(songId) }
    val coverUrl = remember(track) { track?.coverArt?.let { repository.resolveCoverUrl(it, com.gpo.yoin.data.model.CoverSizes.rowPx) } }
    // Its album and artist: the song's own, or asked of its service (Apple Music's playlist, library and
    // search songs come without them) so "Go to album / artist" are there for them too.
    val links by produceState(track?.let { SongLinks(it.albumId, it.artistId) }, track) {
        if (track != null && !host.otherAccount && (track.albumId == null || track.artistId == null)) value = repository.songLinks(track)
    }
    val albumId = links?.albumId
    val link = rememberDetailWebLink(host.container, WebLinkKind.Track, songId)
    val menu = rememberDetailMenu(
        container = host.container,
        link = link,
        provider = MediaId.parseOrNull(songId)?.provider,
        tracks = { listOfNotNull(track) },
        onMessage = host.onMessage,
        onAddToPlaylist = host.onAddToPlaylist.takeUnless { host.otherAccount },
        queueAvailable = !nowPlaying && !host.otherAccount && track != null && !track.isUnplayableAppleImport,
    )
    val hide: () -> Job = {
        scope.launch { sheetState.hidePaced() }.also { job ->
            job.invokeOnCompletion {
                if (!sheetState.isVisible) onDismissRequest()
            }
        }
    }
    val close: () -> Unit = { hide() }
    val shareTrack = rememberDetailShare(host.container, WebLinkKind.Track, songId, link)
    val share: (() -> Unit)? = track?.let { song ->
        { shareTrack(listOfNotNull(song.title, song.artist).joinToString(" — ")) }
    }
    // Hold Share: the song's links on the other services (docs/share-elsewhere.md). This sheet goes
    // down once the panel is over it: gone before, the bare page would show between the two. Until it is down its
    // rows are done: a tap on one would open a second thing together with the panel. Back and the scrim still close it.
    val context = LocalContext.current
    var openingShare by remember { mutableStateOf(false) }
    val shareElsewhere: (() -> Unit)? = track?.takeIf { !it.title.isNullOrBlank() }?.let { song ->
        {
            if (!openingShare) {
                openingShare = true
                haptics.performLongPress()
                scope.launch {
                    ShareElsewhere.openAndAwaitUp(context, ShareElsewhere.trackSubject(context, host.container, song, coverUrl, link))
                    hide().join()
                    // Still up when a finger on it stopped it: its rows work again.
                    openingShare = false
                }
            }
        }
    }
    val shareElsewhereLabel = stringResource(R.string.share_elsewhere_entry)
    // Download this song alone. A song kept as part of a downloaded album or
    // playlist has no row: that page's own Download says it, and removes it.
    val songCollection = remember(track) { songOfflineCollection(track) }
    val offlineLibrary by host.container.offlineDownloads.library.collectAsState()
    val offline = rememberOfflineToggle(
        container = host.container,
        collection = songCollection,
        tracks = { listOfNotNull(track) },
        onMessage = host.onMessage,
    )?.takeUnless { toggle ->
        host.otherAccount || toggle.status == OfflineStatus.None && offlineLibrary.isDownloaded(songId)
    }

    // Favorite: the heart as Yoin resolves it (a write in flight, what the
    // service answered, Spotify's library mirror, then the flag the song was
    // read with), as Now Playing reads it. A tap shows its state at once
    // ([pendingFavorite]) until the resolved state catches up, and drops it if
    // the service refuses. The write outlives the sheet.
    val canFavorite = track != null && !host.otherAccount && track.id.rawId.isNotBlank() &&
        Capability.FAVORITES in repository.currentCapabilities()
    val resolvedFavorite by remember(track) {
        track?.let { song -> repository.observeFavoriteState(song).map { it.isStarred } } ?: flowOf(false)
    }.collectAsState(
        initial = track?.let { repository.favoriteOverrides.value[it.id] ?: it.isStarred } ?: false,
    )
    var pendingFavorite by remember(track) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(resolvedFavorite) {
        if (pendingFavorite == resolvedFavorite) pendingFavorite = null
    }
    val favorite = pendingFavorite ?: resolvedFavorite
    val couldntSaveFavorite = stringResource(R.string.np_msg_couldnt_save_favorite)
    val couldntRemoveFavorite = stringResource(R.string.np_msg_couldnt_remove_favorite)
    val toggleFavorite: (() -> Unit)? = track?.takeIf { canFavorite }?.let { song ->
        {
            val next = !favorite
            pendingFavorite = next
            scope.launch(NonCancellable) {
                repository.setFavorite(song, next).onFailure {
                    pendingFavorite = null
                    host.onMessage(if (next) couldntSaveFavorite else couldntRemoveFavorite)
                }
            }
        }
    }

    // The row above the buttons (owner 2026-12-03): the song's notes, its About entries and its score, live. It
    // starts at nothing so the row is there as the sheet rises; the counts and the fill arrive on their springs.
    val record by remember(track) {
        track?.takeIf { !host.otherAccount && it.id.rawId.isNotBlank() }?.let { song -> trackMenuRecordCounts(host.container, song) } ?: flowOf(null)
    }.collectAsState(initial = track?.takeIf { !host.otherAccount && it.id.rawId.isNotBlank() }?.let { TrackMenuRecordCounts() })
    // The song's cards on its album's second page: in place on the album page, or the album opened at page 2
    // from anywhere else. Was the "View in Scrapbook" row; now the note button at the record row's end.
    val viewInScrapbook = host.onViewInScrapbook
    val goToAlbum = host.onGoToAlbum
    val openScrapbook: (() -> Unit)? = when {
        viewInScrapbook != null -> fun() { viewInScrapbook(songId) }
        goToAlbum != null && albumId != null -> {
            val id = albumId.toString()
            fun() {
                ScrapbookFocusRequest.request(songId)
                goToAlbum(id)
            }
        }
        else -> null
    }
    val recordRow = record?.let { counts ->
        val song = track ?: return@let null
        TrackMenuRecord(
            songId = songId,
            notes = counts.notes,
            about = counts.about,
            rating = counts.rating,
            onRatingCommit = { value -> repository.setRating(song.id, value) },
            onRatingClear = { repository.clearRating(song.id) },
            onOpenScrapbook = openScrapbook?.let { open ->
                {
                    haptics.performContextClick()
                    open()
                    close()
                }
            },
        )
    }

    val playNextLabel = stringResource(R.string.detail_menu_play_next)
    val addToQueueLabel = stringResource(R.string.detail_menu_add_to_queue)
    val addToPlaylistLabel = stringResource(R.string.detail_menu_add_to_playlist)
    val favoriteLabel = stringResource(R.string.track_menu_favorite)
    val favoritedLabel = stringResource(R.string.track_menu_favorited)
    val shareLabel = stringResource(R.string.track_menu_share)
    val favoriteAction = toggleFavorite?.let {
        TrackMenuQuickAction(
            label = if (favorite) favoritedLabel else favoriteLabel,
            icon = { rememberFavoriteSymbolPainter(favorite = favorite) },
            keepsOpen = true,
            checked = favorite,
            onClick = it,
        )
    }
    val shareAction = share?.let {
        TrackMenuQuickAction(
            shareLabel,
            { rememberVectorPainter(YoinSymbols.Share) },
            keepsOpen = false,
            onClick = it,
            onLongClick = shareElsewhere,
            longClickLabel = shareElsewhereLabel,
        )
    }
    val playlistAction = menu.onAddToPlaylist?.let {
        TrackMenuQuickAction(
            addToPlaylistLabel,
            { rememberVectorPainter(YoinSymbols.Playlist) },
            keepsOpen = false,
            onClick = it,
        )
    }
    val candidates = if (nowPlaying) {
        listOfNotNull(favoriteAction, playlistAction, shareAction)
    } else {
        listOfNotNull(
            menu.onPlayNext?.let {
                TrackMenuQuickAction(playNextLabel, { rememberVectorPainter(YoinSymbols.SkipNext) }, keepsOpen = true, onClick = it)
            },
            menu.onAddToQueue?.let {
                TrackMenuQuickAction(addToQueueLabel, { rememberVectorPainter(YoinSymbols.Queue) }, keepsOpen = true, onClick = it)
            },
            favoriteAction,
            shareAction,
        )
    }
    // One button alone is not a row: it goes back to the list.
    val quickActions = candidates.takeIf { it.size >= 2 }.orEmpty()
    val folded = if (quickActions.isEmpty()) {
        candidates.filter { it !== favoriteAction }.map { action ->
            val vector = when (action) {
                shareAction -> YoinSymbols.Share
                playlistAction -> YoinSymbols.Playlist
                else -> if (action.label == playNextLabel) YoinSymbols.SkipNext else YoinSymbols.Queue
            }
            TrackMenuRow(action.label, vector, action.onLongClick, action.longClickLabel, action.onClick)
        }
    } else {
        emptyList()
    }
    val blendEnabled by host.container.blendLabsStore.enabled.collectAsState()
    val addToBlendRow = track?.takeIf {
        !host.otherAccount &&
            !it.title.isNullOrBlank() &&
            it.id.rawId.isNotBlank() &&
            canAddToBlend(blendEnabled, it.id.provider)
    }?.let { song ->
        TrackMenuRow(stringResource(R.string.blend_menu_add), YoinSymbols.Waves) {
            host.container.blendQuickAdd.requestTrack(
                track = song,
                profileId = host.container.profileManager.activeProfileId.value,
            )
        }
    }
    val playlistRows = listOfNotNull(
        playlistAction?.takeIf { !nowPlaying && quickActions.isNotEmpty() }?.let {
            TrackMenuRow(addToPlaylistLabel, YoinSymbols.Playlist, onClick = it.onClick)
        },
        addToBlendRow,
        offline?.let { TrackMenuRow(it.label, it.icon, onClick = it.onClick) },
        // 加入收件箱 (YOI-63): the song as the sheet has it, into the Inbox (a notice says so, with Undo).
        track?.takeIf { !host.inInbox && !it.title.isNullOrBlank() && it.id.rawId.isNotBlank() }?.let { song ->
            TrackMenuRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) { host.container.inboxQuickAdd.song(song) }
        },
    )
    val goRows = listOfNotNull(
        host.onGoToAlbum?.takeUnless { host.otherAccount }?.let { go ->
            albumId?.let { id ->
                TrackMenuRow(stringResource(R.string.track_menu_go_to_album), YoinSymbols.Album) { go(id.toString()) }
            }
        },
        *goToArtistRows(
            track?.let { song -> if (song.artistId == null) song.copy(artistId = links?.artistId) else song },
            host.onGoToArtist.takeUnless { host.otherAccount },
        ).toTypedArray(),
        *beforeOpenIn.toTypedArray(),
        menu.onOpenIn?.let { open -> menu.openInLabel?.let { TrackMenuRow(it, YoinSymbols.Launch, onClick = open) } },
    )
    // Last and on its own: the one row that takes something away.
    val editRows = listOfNotNull(
        onRemoveFromPlaylist?.let {
            TrackMenuRow(stringResource(R.string.track_menu_remove_from_playlist), YoinSymbols.Delete, onClick = it)
        },
    )

    YoinModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        // The navigation bar is padded inside the scroll, so the last row clears it.
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        TrackMenuSheetBody(
            track = track,
            coverUrl = coverUrl,
            playing = playing,
            record = recordRow,
            quickActions = quickActions,
            onQuickActionClick = { action ->
                if (action.keepsOpen) {
                    haptics.performTick()
                    action.onClick()
                } else {
                    haptics.performContextClick()
                    action.onClick()
                    close()
                }
            },
            firstRows = firstRows,
            groups = listOf(folded + playlistRows, goRows, editRows, lastRows),
            onRowClick = { row ->
                haptics.performContextClick()
                row.onClick()
                close()
            },
            bottomPadding = 16.dp + navBottom,
            playerSection = playerSection,
            modifier = if (openingShare) Modifier.takesNoTaps() else Modifier,
        )
    }
}

/**
 * What the sheet shows: the song, then each non-empty group of [groups], then
 * [playerSection]. Shared by [TrackMenuSheet] and the tip page's demo phone,
 * which shows it in a sheet of its own.
 */
@Composable
internal fun TrackMenuSheetBody(
    track: Track?,
    coverUrl: String?,
    groups: List<List<TrackMenuRow>>,
    onRowClick: (TrackMenuRow) -> Unit,
    bottomPadding: Dp,
    playerSection: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    quickActions: List<TrackMenuQuickAction> = emptyList(),
    onQuickActionClick: (TrackMenuQuickAction) -> Unit = {},
    // Tips' demo phone names a row for its touch dot; the app passes none.
    rowModifier: (TrackMenuRow) -> Modifier = { Modifier },
    record: TrackMenuRecord? = null,
    playing: PlayingFormat? = null,
    // Above the record and the quick row: what the sheet was opened for (a lyric card's line).
    firstRows: List<TrackMenuRow> = emptyList(),
) {
    val group: @Composable (List<TrackMenuRow>) -> Unit = { rows ->
        if (rows.isNotEmpty()) {
            TrackMenuGroup(count = rows.size) { index, shape ->
                val row = rows[index]
                TrackMenuRowItem(
                    label = row.label,
                    icon = row.icon,
                    shape = shape,
                    onClick = { onRowClick(row) },
                    modifier = rowModifier(row).alsoOnLongPress(row.longClickLabel ?: row.label, row.onLongClick),
                )
            }
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            // The sheets' one top edge (SheetScrollEdge.kt): rows sink under the tide line, never cut flat.
            .sheetScrollEdge(scrollState)
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(TrackMenuGroupGap),
    ) {
        TrackMenuHeader(track = track, coverUrl = coverUrl, playing = playing)
        group(firstRows)
        record?.let { TrackMenuRecordRow(it) }
        if (quickActions.isNotEmpty()) {
            TrackMenuQuickRow(actions = quickActions, onClick = onQuickActionClick)
        }
        groups.forEach { rows -> group(rows) }
        playerSection?.invoke()
    }
}

/** The song the sheet is about: its cover, its title and artist. */
@Composable
private fun TrackMenuHeader(track: Track?, coverUrl: String?, playing: PlayingFormat? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveMediaArtwork(
            model = coverUrl,
            contentDescription = null,
            modifier = Modifier.size(TrackMenuCoverSize),
            shape = YoinArtworkShapes.Thumb,
            fallbackIcon = YoinSymbols.MusicNote,
            tonalElevation = 0.dp,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            // The sheet's song and artist scroll rather than ending in "…" (YOI-71).
            val running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced
            MarqueeText(
                text = track?.title.orEmpty(),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                running = running,
            )
            track?.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                MarqueeText(
                    text = artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    running = running,
                )
            }
            // The file's own format (Subsonic). From the Now Playing cover, the format as it plays instead (a
            // transcode, Spatial): its tags beside the artist only stand for a moment after the player opens.
            AudioFormatTagRow(
                tags = playing?.tags ?: audioFormatTags(track?.audioFormat),
                transcodedFrom = playing?.transcodedFrom,
                accentTag = if (playing?.spatialized == true) stringResource(R.string.np_format_spatial) else null,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * The top row: an MD3 Expressive connected button group. Outer corners round,
 * inner corners tight; a press squeezes the button's corners (the toggle
 * button's own shape morph) and a checked button rounds into a pill in the
 * tonal colour, its heart beating in ([rememberFavoriteSymbolPainter]).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TrackMenuQuickRow(actions: List<TrackMenuQuickAction>, onClick: (TrackMenuQuickAction) -> Unit) {
    val colors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    // Every button fits: the group never overflows, so it has no overflow menu.
    ButtonGroup(
        overflowIndicator = {},
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        actions.forEachIndexed { index, action ->
            customItem(
                buttonGroupContent = {
                    val interaction = remember { MutableInteractionSource() }
                    ToggleButton(
                        checked = action.checked,
                        onCheckedChange = { onClick(action) },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            actions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = colors,
                        elevation = null,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
                        interactionSource = interaction,
                        // The pressed button widens and its neighbours give way.
                        modifier = Modifier
                            .weight(1f)
                            .animateWidth(interaction)
                            .heightIn(min = TrackMenuQuickHeight)
                            .handPointer()
                            .demoTarget("trackMenuQuick$index")
                            .alsoOnLongPress(action.longClickLabel ?: action.label, action.onLongClick),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                painter = action.icon(),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            // A neighbour squeezed by a press shrinks its label rather than cut it.
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.labelMedium,
                                autoSize = TextAutoSize.StepBased(
                                    minFontSize = 9.sp,
                                    maxFontSize = MaterialTheme.typography.labelMedium.fontSize,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                },
                menuContent = {},
            )
        }
    }
}

/** What the record row reads, live: non-blank notes, About entries (questions and the listener's own), the score. */
internal data class TrackMenuRecordCounts(val notes: Int = 0, val about: Int = 0, val rating: Float? = null)

/**
 * [song]'s notes on the active account, its About entries (questions asked and the listener's own entries; the
 * AI's credits and paragraph are not counted) and its score: its own, else a linked album's copy's (as Now Playing
 * reads it).
 */
private fun trackMenuRecordCounts(container: AppContainer, song: Track): Flow<TrackMenuRecordCounts> {
    val repository = container.repository
    val notes = repository.observeNotes(song.id).map { rows -> rows.count { it.content.isNotBlank() } }
    val about = repository.observeAbout(song.title.orEmpty(), song.artist.orEmpty(), song.album.orEmpty())
        .map { rows -> rows.count { it.kind != SongAboutEntry.KIND_CANONICAL && it.answerText.isNotBlank() } }
    val rating = combine(
        repository.getRating(song.id).map { it?.rating },
        container.linkedSongRatings.observe(song).onStart { emit(null) },
    ) { own, linked -> own ?: linked }
    return combine(notes, about, rating) { n, a, r -> TrackMenuRecordCounts(n, a, r) }
        .catch { emit(TrackMenuRecordCounts()) }
}

/**
 * The record row's content: the song ([songId]), its counts and score, what a committed score writes, and the
 * way to its Scrapbook (null: there is none, and no button).
 */
@Immutable
internal class TrackMenuRecord(
    val songId: String,
    val notes: Int,
    val about: Int,
    val rating: Float?,
    val onRatingCommit: (Float) -> Unit,
    val onRatingClear: (() -> Unit)? = null,
    val onOpenScrapbook: (() -> Unit)? = null,
)

/**
 * "4 notes, 2 About" ("4 条笔记，2 条关于"): a part that is 0 is left out, and with both 0 there are no words.
 */
internal fun trackMenuRecordLine(notes: Int, about: Int, resources: Resources): String? {
    val parts = listOfNotNull(
        notes.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.track_menu_record_notes, it, it) },
        about.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.track_menu_record_about, it, it) },
    )
    return when (parts.size) {
        0 -> null
        1 -> parts.single()
        else -> resources.getString(R.string.track_menu_record_both, parts[0], parts[1])
    }
}

/**
 * The row above the sheet's buttons (owner 2026-12-03, c.png; replaces the "View in Scrapbook" row): Now Playing's
 * rating bar lying down and thinner, the counts inside its start and the score inside its end, both split along the
 * fill's edge as Now Playing's number is (onSurfaceVariant over the track, onPrimary over the fill), so they read on
 * a cover's colours too; unrated, an empty track and no number. It rates as Now Playing's does, draft then commit:
 * a tap or a sideways drag past touch slop (the album rate sheet's [RatingSlider] `claimOnDown = false`, so a
 * vertical swipe still scrolls or drags the sheet), written once as the finger lifts. At its end, the note button
 * to the song's Scrapbook.
 */
@Composable
internal fun TrackMenuRecordRow(record: TrackMenuRecord, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val line = remember(record.notes, record.about, configuration) { trackMenuRecordLine(record.notes, record.about, resources) }
    var draft by remember(record.songId) { mutableStateOf<Float?>(null) }
    var cleared by remember(record.songId) { mutableStateOf(false) }
    var held by remember(record.songId) { mutableStateOf(false) }
    val latestCommit by rememberUpdatedState(record.onRatingCommit)
    // The stored score moved (the commit landed, or a write elsewhere): it is what the bar shows again.
    LaunchedEffect(record.songId, record.rating) {
        if (!held) {
            draft = null
            cleared = false
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RatingSlider(
            rating = when {
                draft != null -> draft
                cleared -> null
                else -> record.rating
            },
            onRatingChange = { value ->
                draft = value
                cleared = false
            },
            orientation = Orientation.Horizontal,
            onInteractionChange = { active ->
                held = active
                if (!active) draft?.let { latestCommit(it) }
            },
            claimOnDown = false,
            gestureKey = record.songId,
            onClear = record.onRatingClear?.let { clear ->
                {
                    draft = null
                    cleared = true
                    clear()
                }
            },
            thickness = TrackMenuRecordHeight,
            labelStyle = MaterialTheme.typography.titleMedium,
            startLabel = line,
            // The whole score inside the end cap, flush to its padding; the fill's edge splits its colour, never its glyphs.
            labelEndPadding = TrackMenuRecordScoreEndPadding,
            modifier = Modifier.weight(1f).testTag(TrackMenuRecordBarTag),
        )
        record.onOpenScrapbook?.let { open ->
            FilledTonalIconButton(
                onClick = open,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.size(TrackMenuRecordHeight).handPointer(),
            ) {
                Icon(YoinSymbols.Note, contentDescription = stringResource(R.string.track_menu_view_in_scrapbook))
            }
        }
    }
}

/** The record row's rating bar, for tests. */
internal const val TrackMenuRecordBarTag = "trackMenuRecordBar"

/**
 * "Go to artist", or one "Go to <name>" per credited artist with a page of
 * their own when the service names several (OpenSubsonic `artists`).
 */
@Composable
private fun goToArtistRows(track: Track?, go: ((String) -> Unit)?): List<TrackMenuRow?> {
    if (go == null || track == null) return emptyList()
    val credits = track.artistCredits.filter { it.id != null }
    if (credits.size > 1) {
        return credits.map { credit ->
            TrackMenuRow(stringResource(R.string.track_menu_go_to_named_artist, credit.name), YoinSymbols.Artist) {
                go(credit.id.toString())
            }
        }
    }
    val id = track.artistId ?: return emptyList()
    return listOf(TrackMenuRow(stringResource(R.string.track_menu_go_to_artist), YoinSymbols.Artist) { go(id.toString()) })
}

/** A group of rows, segmented like Settings: outer corners round, inner corners tight. */
@Composable
internal fun TrackMenuGroup(count: Int, row: @Composable (index: Int, shape: Shape) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TrackMenuRowGap)) {
        repeat(count) { index -> row(index, settingsSegmentShape(index, count)) }
    }
}

@Composable
internal fun TrackMenuRowItem(
    label: String,
    icon: ImageVector,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().handPointer(),
    ) {
        TrackMenuRowContent(label = label, icon = icon)
    }
}

@Composable
private fun TrackMenuRowContent(label: String, icon: ImageVector, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TrackMenuRowHeight)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/**
 * A row that switches a setting and keeps the sheet up: the whole row toggles
 * the [Switch] at its end (one target for touch and TalkBack).
 */
@Composable
internal fun TrackMenuToggleRow(
    label: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape,
) {
    val haptics = rememberYoinHaptics()
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .handPointer()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = {
                    haptics.performTick()
                    onCheckedChange(it)
                },
            ),
    ) {
        TrackMenuRowContent(label = label, icon = icon) {
            Switch(checked = checked, onCheckedChange = null, modifier = Modifier.handPointer())
        }
    }
}

private val TrackMenuCoverSize = 56.dp
private val TrackMenuRowHeight = 56.dp
private val TrackMenuRowGap = 2.dp
private val TrackMenuGroupGap = 12.dp
private val TrackMenuQuickHeight = 76.dp

/** The record row's bar across, and its note button: Now Playing's bar (48dp), smaller. */
private val TrackMenuRecordHeight = 40.dp

/** The score's room from the record bar's end: inside the 20dp end cap's straight part. */
private val TrackMenuRecordScoreEndPadding = 16.dp
