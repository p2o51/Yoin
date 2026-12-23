package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberShellChromeInsets
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.library.EntityRow
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryEntityMenuBody
import com.gpo.yoin.ui.library.LibraryEntityMenuTarget
import com.gpo.yoin.ui.library.LocalLibraryEntityLongClick
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Library's long-press (YOI-63), on a Spotify account: a playlist held raises its sheet (置顶, Share, Open in Spotify),
 * a tap beside it closes it; an album held raises its own, with 加入收件箱 too, and a tap on that puts it in the
 * Inbox: the sheet goes and the shell's snackbar says so. The real page, sheet body and snackbar.
 */
@Composable
internal fun LibraryLongPressDemo(playing: Boolean) {
    val library = rememberDemoCollection()
    val gridState = rememberLazyGridState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val added = stringResource(R.string.inbox_quick_add_added)
    val undo = stringResource(R.string.inbox_card_undo)
    var open by remember { mutableStateOf(false) }
    // The item the sheet is (or last was) about: it keeps it on the way out.
    var target by remember { mutableStateOf<LibraryEntityMenuTarget?>(null) }
    val show: (LibraryEntityMenuTarget) -> Unit = {
        target = it
        open = true
    }
    val onAdded: () -> Unit = {
        scope.launch { snackbar.showSnackbar(added, actionLabel = undo, duration = SnackbarDuration.Long) }
    }
    val album = library.albums.orEmpty().first()
    val playlist = library.playlists.orEmpty()[1]
    DemoPhone(playing = playing, script = {
        open = false
        gridState.scrollToItem(0)
        snackbar.currentSnackbarData?.dismiss()
        delay(400)
        // A playlist: held, its sheet up while the finger is still down; a tap on the page behind closes it.
        val playlistCell = "libraryCell-playlist:${playlist.id}"
        moveTo(playlistCell, fy = 0.35f)
        delay(200)
        hold(pressOn(playlistCell)) { show(LibraryEntityMenuTarget.PlaylistTarget(playlist, playlist.coverArt.demoUrl())) }
        delay(1_300)
        moveTo(0.5f, 0.3f)
        delay(150)
        tap { open = false }
        delay(500)
        // An album: the same, with the Inbox too.
        val albumCell = "libraryCell-album:${album.id}"
        moveTo(albumCell, fy = 0.35f)
        delay(200)
        hold(pressOn(albumCell)) { show(LibraryEntityMenuTarget.AlbumTarget(album, album.coverArt.demoUrl())) }
        delay(1_100)
        moveTo("entityInbox", fx = 0.3f)
        delay(200)
        tap {
            onAdded()
            open = false
        }
        lift()
        delay(1_800)
        snackbar.currentSnackbarData?.dismiss()
        delay(300)
    }) {
        CompositionLocalProvider(LocalLibraryEntityLongClick provides show) {
            LibraryContent(
                uiState = library,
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
                headerAction = { HomeAccountButton(card = DemoLibraryAccount, onClick = {}, modifier = it) },
                inbox = DemoInboxSlot,
                allGridState = gridState,
                modifier = Modifier.fillMaxSize(),
            )
        }
        YoinButtonGroup(
            selectedSection = YoinSection.LIBRARY,
            currentTrackId = null,
            currentTrackTitle = null,
            currentTrackArtist = null,
            currentTrackCoverArtUrl = null,
            isPlaybackReady = false,
            connectionErrorMessage = null,
            onHomeClick = {},
            onNowPlayingClick = {},
            onLibraryClick = {},
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        // Where the shell puts it: over the page, on top of the bar.
        val chromeBottom = rememberShellChromeInsets(LocalYoinWindowInfo.current).calculateBottomPadding()
        YoinSnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chromeBottom, start = 12.dp, end = 12.dp),
        )
        DemoEntitySheet(open = open, target = target, onDismiss = { open = false }, onAddToInbox = onAdded)
    }
}

/** LibraryEntityMenuSheet on the phone: M3's sheet is a window of its own, so only its body is the app's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.DemoEntitySheet(
    open: Boolean,
    target: LibraryEntityMenuTarget?,
    onDismiss: () -> Unit,
    onAddToInbox: () -> Unit,
) {
    val inbox = stringResource(R.string.inbox_menu_add)
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BottomSheetDefaults.ScrimColor)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.slideInVertically(YoinMotionRole.Expressive) { it },
        exit = YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        if (target == null) return@AnimatedVisibility
        val (title, subtitle) = when (target) {
            is LibraryEntityMenuTarget.AlbumTarget -> target.album.name to target.album.artist
            is LibraryEntityMenuTarget.ArtistTarget -> target.artist.name to stringResource(R.string.library_kind_artist)
            is LibraryEntityMenuTarget.PlaylistTarget -> target.playlist.name to target.playlist.owner
            is LibraryEntityMenuTarget.BlendTarget -> target.blend.title to null
        }
        Surface(
            shape = BottomSheetDefaults.ExpandedShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().topBarsPadding().demoSheetFoot(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BottomSheetDefaults.DragHandle()
                LibraryEntityMenuBody(
                    target = target,
                    title = title,
                    subtitle = subtitle,
                    rows = listOfNotNull(
                        EntityRow(stringResource(R.string.library_menu_pin), YoinSymbols.Pin) {},
                        EntityRow(inbox, YoinSymbols.WatchLater, onClick = onAddToInbox)
                            .takeIf { target !is LibraryEntityMenuTarget.PlaylistTarget },
                        EntityRow(stringResource(R.string.track_menu_share), YoinSymbols.Share) {},
                        EntityRow(stringResource(R.string.detail_menu_open_spotify), YoinSymbols.Launch) {},
                    ),
                    onRowClick = { row ->
                        row.onClick()
                        onDismiss()
                    },
                    rowModifier = { row -> if (row.label == inbox) Modifier.demoTarget("entityInbox") else Modifier },
                    modifier = Modifier.padding(
                        bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    ),
                )
            }
        }
    }
}

private fun CoverRef?.demoUrl(): String? = (this as? CoverRef.Url)?.url
